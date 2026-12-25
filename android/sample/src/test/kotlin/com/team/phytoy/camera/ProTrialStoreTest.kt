package com.team.phytoy.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ProTrialStoreTest {
    private class MemoryStorage : ProTrialStore.Storage {
        private val values = mutableMapOf<String, Int>()
        override fun getInt(key: String, defaultValue: Int): Int = values[key] ?: defaultValue
        override fun putInt(key: String, value: Int) {
            values[key] = value
        }
    }

    @Test
    fun freshInstallReceivesFullTrialQuotas() {
        val store = ProTrialStore(MemoryStorage())
        assertEquals(ProTrialStore.PRO_CAMERA_TRIAL_LIMIT, store.remainingCameraShots())
        assertEquals(ProTrialStore.PRO_DARKROOM_TRIAL_LIMIT, store.remainingDarkroomShots())
        assertEquals(ProTrialStore.PRO_VIDEO_IMPORT_TRIAL_LIMIT, store.remainingVideoImports())
    }

    @Test
    fun consumingTrialsDecrementsAndFloorsAtZero() {
        val storage = MemoryStorage()
        val store = ProTrialStore(storage)

        assertEquals(2, store.consumeCameraShot())
        assertEquals(1, store.consumeCameraShot())
        assertEquals(0, store.consumeCameraShot())
        assertEquals(0, store.consumeCameraShot())

        assertEquals(2, store.consumeDarkroomShot())
        assertEquals(1, store.consumeDarkroomShot())
        assertEquals(0, store.consumeDarkroomShot())
        assertEquals(0, store.consumeDarkroomShot())

        assertEquals(1, store.consumeVideoImport())
        assertEquals(0, store.consumeVideoImport())
        assertEquals(0, store.consumeVideoImport())

        // Persisted counts survive re-instantiation
        val reopened = ProTrialStore(storage)
        assertEquals(0, reopened.remainingCameraShots())
        assertEquals(0, reopened.remainingDarkroomShots())
        assertEquals(0, reopened.remainingVideoImports())
    }

    @Test
    fun tieringRebalanceKeepsFourFreeAndFiveStoreSkus() {
        assertEquals(
            setOf(
                CameraStyle.HARINEZUMI_2PP,
                CameraStyle.HARINEZUMI_2PP_MONO,
                CameraStyle.AGFA_505,
                CameraStyle.PIENI_8,
            ),
            StyleProducts.freeStyles,
        )
        assertFalse(CameraStyle.CCD_2003 in StyleProducts.freeStyles)
        assertFalse(CameraStyle.CLASSIC_NC in StyleProducts.freeStyles)
        assertEquals(5, StyleProducts.allProductIds.size)
        // High-conversion interleaved tray: Free, Pro, Pro, Free, Pro...
        assertEquals(CameraStyle.HARINEZUMI_2PP, CameraStyle.entries[0])
        assertEquals(CameraStyle.CCD_2003, CameraStyle.entries[1])
        assertEquals(CameraStyle.CLASSIC_NC, CameraStyle.entries[2])
        assertEquals(CameraStyle.HARINEZUMI_2PP_MONO, CameraStyle.entries[3])
    }

    @Test
    fun silentContinuousShootingIsDefaultAndFourLanguagesResolve() {
        val snapshot = SettingsSnapshot()
        assertFalse(snapshot.reviewAfterCapture)
        val previous = java.util.Locale.getDefault()
        try {
            listOf(
                java.util.Locale.SIMPLIFIED_CHINESE,
                java.util.Locale.KOREA,
                java.util.Locale.JAPAN,
                java.util.Locale.US,
            ).forEach { locale ->
                java.util.Locale.setDefault(locale)
                assertEquals(4, ToviStrings.proBenefitsBullets().size)
                assertEquals(3, ToviStrings.sceneTags().size)
                assertFalse(ToviStrings.bestValueBadge().isBlank())
                assertFalse(ToviStrings.reviewTrialBanner("CCD 2003", 2).isBlank())
                assertFalse(ToviStrings.galleryVideosTab().isBlank())
            }
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

    @Test
    fun concurrentTrialConsumptionIsThreadSafeAndExact() {
        val storage = MemoryStorage()
        val threads = 16
        val ready = CountDownLatch(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val cameraResults = Collections.synchronizedList(mutableListOf<Int>())
        val darkroomResults = Collections.synchronizedList(mutableListOf<Int>())
        val videoResults = Collections.synchronizedList(mutableListOf<Int>())

        repeat(threads) {
            Thread {
                // Separate instances sharing the same backing storage verify the global lock.
                val store = ProTrialStore(storage)
                ready.countDown()
                start.await(5, TimeUnit.SECONDS)
                cameraResults.add(store.consumeCameraShot())
                darkroomResults.add(store.consumeDarkroomShot())
                videoResults.add(store.consumeVideoImport())
                done.countDown()
            }.start()
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS))
        start.countDown()
        assertTrue(done.await(5, TimeUnit.SECONDS))

        assertEquals(listOf(2, 1) + List(threads - 2) { 0 }, cameraResults.sortedDescending())
        assertEquals(listOf(2, 1) + List(threads - 2) { 0 }, darkroomResults.sortedDescending())
        assertEquals(listOf(1) + List(threads - 1) { 0 }, videoResults.sortedDescending())

        val reopened = ProTrialStore(storage)
        assertEquals(0, reopened.remainingCameraShots())
        assertEquals(0, reopened.remainingDarkroomShots())
        assertEquals(0, reopened.remainingVideoImports())
    }

    @Test
    fun brandWordmarkAndHeadingRespectChannelAndNeverLeakToviInFullEdition() {
        assertEquals("TOVI", RetroFinishingRenderer.resolveBrandWordmark("ToviCam"))
        assertEquals("POMI", RetroFinishingRenderer.resolveBrandWordmark("Pomi Camera"))
        assertEquals("POMI", RetroFinishingRenderer.resolveBrandWordmark("PomiCamera"))
        assertEquals("FILM", RetroFinishingRenderer.resolveBrandWordmark("   "))

        val previous = java.util.Locale.getDefault()
        try {
            listOf(
                java.util.Locale.SIMPLIFIED_CHINESE,
                java.util.Locale.KOREA,
                java.util.Locale.JAPAN,
                java.util.Locale.US,
            ).forEach { locale ->
                java.util.Locale.setDefault(locale)
                val fullHeading = ToviStrings.proBenefitsHeading(
                    hasInAppPurchases = false,
                    softwareName = "Pomi Camera",
                )
                val proToken = Regex("\\bPRO\\b", RegexOption.IGNORE_CASE)
                assertTrue("Expected POMI in $fullHeading", fullHeading.contains("POMI"))
                assertFalse("Unexpected TOVI in $fullHeading", fullHeading.contains("TOVI", ignoreCase = true))
                assertFalse("Unexpected PRO in $fullHeading", proToken.containsMatchIn(fullHeading))
                val fullBullets = ToviStrings.proBenefitsBullets(hasInAppPurchases = false)
                assertEquals(4, fullBullets.size)
                fullBullets.forEach { bullet ->
                    assertFalse("Unexpected TOVI in $bullet", bullet.contains("TOVI", ignoreCase = true))
                    assertFalse("Unexpected PRO in $bullet", proToken.containsMatchIn(bullet))
                }

                val freemiumHeading = ToviStrings.proBenefitsHeading(
                    hasInAppPurchases = true,
                    softwareName = "ToviCam",
                )
                assertTrue("Expected TOVI in $freemiumHeading", freemiumHeading.contains("TOVI"))
                assertTrue("Expected PRO in $freemiumHeading", freemiumHeading.contains("PRO"))

                if (!BuildConfig.HAS_IN_APP_PURCHASES) {
                    val activeBrand = RetroFinishingRenderer.resolveBrandWordmark()
                    val activeHeading = ToviStrings.proBenefitsHeading()
                    assertFalse(activeBrand.contains("TOVI", ignoreCase = true))
                    assertFalse(activeHeading.contains("TOVI", ignoreCase = true))
                    assertFalse(proToken.containsMatchIn(activeHeading))
                }
            }
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }
}
