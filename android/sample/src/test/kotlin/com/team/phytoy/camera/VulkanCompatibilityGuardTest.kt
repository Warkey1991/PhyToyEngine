package com.team.phytoy.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VulkanCompatibilityGuardTest {
    private class MemoryStore : VulkanCompatibilityGuard.Store {
        private var build: String? = null
        private var attempts: Int = 0
        private var verified: Boolean = false

        override fun getString(key: String): String? = build
        override fun getInt(key: String, defaultValue: Int): Int = if (build == null) defaultValue else attempts
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean = if (build == null) defaultValue else verified
        override fun writeSync(key: String, attempts: Int, verified: Boolean) {
            this.build = key
            this.attempts = attempts
            this.verified = verified
        }
    }

    @Test fun freshDeviceAttemptsVulkanFirst() {
        val guard = VulkanCompatibilityGuard(MemoryStore(), "socA/14|48")
        assertFalse(guard.shouldPreferCpuFallback())
    }

    @Test fun twoConsecutiveDriverCrashesBeforeFirstFrameTripPersistedCpuFallback() {
        val store = MemoryStore()
        val launch1 = VulkanCompatibilityGuard(store, "mali-g52/10|48")
        assertFalse(launch1.shouldPreferCpuFallback())
        launch1.beginVulkanAttempt()
        // Simulated SIGSEGV inside vendor Vulkan driver before markVulkanHealthy().

        val launch2 = VulkanCompatibilityGuard(store, "mali-g52/10|48")
        assertFalse(launch2.shouldPreferCpuFallback())
        launch2.beginVulkanAttempt()
        // Second consecutive SIGSEGV inside vendor Vulkan driver.

        val launch3 = VulkanCompatibilityGuard(store, "mali-g52/10|48")
        assertTrue(launch3.shouldPreferCpuFallback())
    }

    @Test fun healthyFirstFrameClearsAttemptCounterAndLocksVerified() {
        val store = MemoryStore()
        val guard = VulkanCompatibilityGuard(store, "sd8gen3/15|48")
        guard.beginVulkanAttempt()
        guard.markVulkanHealthy()
        guard.beginVulkanAttempt()
        guard.beginVulkanAttempt()
        assertFalse(VulkanCompatibilityGuard(store, "sd8gen3/15|48").shouldPreferCpuFallback())
    }

    @Test fun nonFatalCleanOpenFailureDoesNotCountAsNativeCrash() {
        val store = MemoryStore()
        val guard = VulkanCompatibilityGuard(store, "exynos/12|48")
        repeat(5) {
            guard.beginVulkanAttempt()
            guard.clearInflightAttemptIfUnverified()
        }
        assertFalse(VulkanCompatibilityGuard(store, "exynos/12|48").shouldPreferCpuFallback())
    }

    @Test fun runtimeFailureBeforeFirstFramePersistsCpuFallbackAcrossRestarts() {
        val store = MemoryStore()
        val first = VulkanCompatibilityGuard(store, "powervr/11|48")
        first.tripRuntimeFallback(persist = true)
        assertTrue(first.shouldPreferCpuFallback())
        assertTrue(VulkanCompatibilityGuard(store, "powervr/11|48").shouldPreferCpuFallback())
    }

    @Test fun transientRuntimeFailureAfterHealthyVulkanOnlyFallsBackForCurrentProcess() {
        val store = MemoryStore()
        val session1 = VulkanCompatibilityGuard(store, "sd8gen3/15|48")
        session1.beginVulkanAttempt()
        session1.markVulkanHealthy()
        session1.tripRuntimeFallback(persist = false)
        assertTrue(session1.shouldPreferCpuFallback())
        assertFalse(VulkanCompatibilityGuard(store, "sd8gen3/15|48").shouldPreferCpuFallback())
    }

    @Test fun appOrOsUpdateResetsPersistedFallbackToRetestFixedDrivers() {
        val store = MemoryStore()
        val oldBuild = VulkanCompatibilityGuard(store, "mali-g52/10|48")
        oldBuild.tripRuntimeFallback(persist = true)
        assertTrue(oldBuild.shouldPreferCpuFallback())

        assertFalse(VulkanCompatibilityGuard(store, "mali-g52/10|49").shouldPreferCpuFallback())
        assertFalse(VulkanCompatibilityGuard(store, "mali-g52/11|48").shouldPreferCpuFallback())
    }

    @Test fun multiChipsetMatrixAlwaysProducesValidPreviewAndStillPlansAcrossAllTenCameras() {
        data class ChipsetProfile(
            val name: String,
            val memoryClassMb: Int,
            val lowRam: Boolean,
            val is64Bit: Boolean,
            val availableMb: Long,
            val streams: List<PreviewSize>,
            val fpsRanges: List<PreviewFpsRange>,
        )
        val mib = 1_048_576L
        val profiles = listOf(
            ChipsetProfile(
                name = "Snapdragon 8 Gen 3 (12GB)",
                memoryClassMb = 512, lowRam = false, is64Bit = true, availableMb = 4_096,
                streams = listOf(PreviewSize(4000, 3000), PreviewSize(3264, 2448), PreviewSize(1920, 1440), PreviewSize(1440, 1080), PreviewSize(960, 720), PreviewSize(640, 480)),
                fpsRanges = listOf(PreviewFpsRange(15, 15), PreviewFpsRange(15, 30), PreviewFpsRange(30, 30)),
            ),
            ChipsetProfile(
                name = "Exynos / Mali-G78 (8GB, 128MiB SSBO)",
                memoryClassMb = 256, lowRam = false, is64Bit = true, availableMb = 2_400,
                streams = listOf(PreviewSize(4032, 3024), PreviewSize(3264, 2448), PreviewSize(1920, 1080), PreviewSize(1280, 960), PreviewSize(640, 480)),
                fpsRanges = listOf(PreviewFpsRange(15, 30), PreviewFpsRange(30, 30)),
            ),
            ChipsetProfile(
                name = "MediaTek Helio G85 / Mali-G52 (4GB)",
                memoryClassMb = 192, lowRam = false, is64Bit = true, availableMb = 1_024,
                streams = listOf(PreviewSize(4000, 3000), PreviewSize(2560, 1920), PreviewSize(1600, 1200), PreviewSize(1280, 960), PreviewSize(640, 480)),
                fpsRanges = listOf(PreviewFpsRange(10, 30), PreviewFpsRange(30, 30)),
            ),
            ChipsetProfile(
                name = "Unisoc / Android Go 32-bit (2GB, low availMem 280MiB)",
                memoryClassMb = 128, lowRam = true, is64Bit = false, availableMb = 280,
                streams = listOf(PreviewSize(3264, 2448), PreviewSize(1280, 960), PreviewSize(640, 480), PreviewSize(320, 240)),
                fpsRanges = listOf(PreviewFpsRange(15, 15), PreviewFpsRange(15, 30)),
            ),
            ChipsetProfile(
                name = "Legacy Android 8.0 HAL (LIMITED/LEGACY)",
                memoryClassMb = 128, lowRam = false, is64Bit = false, availableMb = 640,
                streams = listOf(PreviewSize(1280, 960), PreviewSize(640, 480)),
                fpsRanges = listOf(PreviewFpsRange(15, 15)),
            ),
            ChipsetProfile(
                name = "Pixel Tensor / 16KB + ARM64 MTE",
                memoryClassMb = 512, lowRam = false, is64Bit = true, availableMb = 3_500,
                streams = listOf(PreviewSize(4080, 3072), PreviewSize(2048, 1536), PreviewSize(1440, 1080), PreviewSize(1280, 720), PreviewSize(640, 480)),
                fpsRanges = listOf(PreviewFpsRange(15, 30), PreviewFpsRange(30, 30)),
            ),
            ChipsetProfile(
                name = "x86_64 Emulator / Software GPU",
                memoryClassMb = 256, lowRam = false, is64Bit = true, availableMb = 1_500,
                streams = listOf(PreviewSize(1280, 720), PreviewSize(640, 480)),
                fpsRanges = listOf(PreviewFpsRange(7, 30), PreviewFpsRange(30, 30)),
            ),
        )

        for (chipset in profiles) {
            val rawBudget = StillCaptureBudget.maximumPixels(
                memoryClassMb = chipset.memoryClassMb,
                lowRamDevice = chipset.lowRam,
                availableMemoryBytes = chipset.availableMb * mib,
                lowMemory = chipset.availableMb < 320,
                configuredMaximum = 12_500_000L,
            )
            val budget = if (chipset.is64Bit) rawBudget else minOf(rawBudget, 3_200_000L)
            assertNotNull("${chipset.name} FPS range", selectPreviewFpsRange(chipset.fpsRanges, 30))

            for (style in CameraStyle.entries) {
                val bounded = StillCaptureBudget.supportedSizes(
                    supported = chipset.streams,
                    deviceMaximumPixels = budget,
                    requestedMaximumPixels = style.maximumCapturePixels,
                ) { it.pixels }
                // Even under extreme low-RAM where hard budget yields empty, the VGA rescue picks <= 640x480.
                val still = bounded.firstOrNull() ?: chipset.streams
                    .filter { it.pixels <= 640L * 480L }
                    .maxByOrNull { it.pixels }
                    ?: chipset.streams.minBy { it.pixels }
                val preview = selectPreviewSize(chipset.streams, still.aspect, PreviewQualityTier.HIGH)
                assertTrue("${chipset.name}/${style.name} preview valid", preview.width >= 320 && preview.height >= 240)
                assertTrue("${chipset.name}/${style.name} still valid", still.width >= 320 && still.height >= 240)
                style.sensorGrid?.let { gridTarget ->
                    val grid = gridTarget.fitSensorGrid(preview, still)
                    assertTrue("${chipset.name}/${style.name} even Bayer grid", grid.width % 2 == 0 && grid.height % 2 == 0)
                    assertEquals("${chipset.name}/${style.name} 4:3 grid", grid.width * 3, grid.height * 4)
                    assertTrue(grid.width <= minOf(preview.width, still.width))
                    assertTrue(grid.height <= minOf(preview.height, still.height))
                }
            }
        }
    }
}
