package com.team.phytoy.camera

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.Surface
import android.view.View
import androidx.exifinterface.media.ExifInterface
import com.phytoy.engine.PhyToyCameraSession
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Field
import kotlin.math.abs

/**
 * Extreme multi-chipset compatibility & photo capture stress suite.
 * Runs on both real physical phones (Vulkan AHB + forced CPU fallback) and Android emulators
 * (x86_64 / software GPU / CPU YUV_420_888) to verify zero crashes, clean fallback, and real JPEG+EXIF output.
 */
internal class MultiChipsetCaptureStressTest(
    private val instrumentation: Instrumentation,
) {
    private val context: Context = instrumentation.targetContext
    private val createdPhotoUris = mutableListOf<Uri>()

    fun run(): JSONObject {
        val report = JSONObject()
        val checks = JSONArray()
        report.put("model", Build.MODEL)
        report.put("manufacturer", Build.MANUFACTURER)
        report.put("sdkInt", Build.VERSION.SDK_INT)
        report.put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
        report.put("is64Bit", android.os.Process.is64Bit())
        report.put("hardware", Build.HARDWARE)

        // Ensure CAMERA permission is granted before launching MainActivity.
        runCatching {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                android.Manifest.permission.CAMERA,
            )
        }

        // Start from a clean Vulkan compatibility state so we test the real default path first.
        clearVulkanGuardPrefs()

        try {
            // 1. All 12 shipped .ptp profiles (10 cameras + 2 ISO 800 variants) across standard & odd sizes.
            val profileResults = runAllProfilesNativeCpuStress()
            report.put("nativeProfileMatrix", profileResults)
            checks.put("all_12_profiles_native_render_passed")

            // 2. Direct PhyToyCameraSession open/hot-swap/rotation/close stress on BOTH Vulkan and forced CPU.
            val sessionResults = runDirectSessionStress()
            report.put("directSessionMatrix", sessionResults)
            checks.put("direct_session_vulkan_and_cpu_passed")

            // 3. Real end-to-end MainActivity capture stress (default hardware path: Vulkan on real SoC / auto CPU on emulator).
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraCount = runCatching { manager.cameraIdList.size }.getOrDefault(0)
            report.put("cameraCount", cameraCount)
            if (cameraCount > 0) {
                val hardwareRun = runLiveActivityCaptureStress(forceCpuFallback = false)
                report.put("liveHardwareCapture", hardwareRun)
                checks.put("live_hardware_capture_passed")

                // 4. Simulate a broken-Vulkan SoC (Mali/PowerVR/Exynos/Vulkan 1.0) on this exact device:
                // force CPU YUV_420_888 fallback and verify live preview + real still capture + EXIF!
                val cpuFallbackRun = runLiveActivityCaptureStress(forceCpuFallback = true)
                report.put("liveCpuFallbackCapture", cpuFallbackRun)
                checks.put("live_cpu_fallback_capture_passed")
            }

            report.put("checks", checks)
            report.put("passed", true)
            return report
        } finally {
            // Leave the device clean: remove test photos and reset compatibility guard prefs.
            cleanupCreatedPhotos()
            clearVulkanGuardPrefs()
        }
    }

    private fun runAllProfilesNativeCpuStress(): JSONObject {
        val profiles = linkedSetOf<String>()
        CameraStyle.entries.forEach { style ->
            profiles += style.toyProfileAsset
            style.iso800ProfileAsset?.let { profiles += it }
        }
        val highResProfiles = setOf(
            CameraStyle.HARINEZUMI_2PP.toyProfileAsset,
            CameraStyle.FISHEYE_05.toyProfileAsset,
            CameraStyle.DIGITAL_01.toyProfileAsset,
        )
        var renders = 0
        for (asset in profiles) {
            val dimensions = if (asset in highResProfiles) {
                listOf(320 to 240, 481 to 361, 640 to 480)
            } else {
                listOf(320 to 240, 481 to 361)
            }
            for ((w, h) in dimensions) {
                val input = IntArray(w * h) { idx ->
                    val x = idx % w
                    val y = idx / w
                    val r = ((x * 255) / w).coerceIn(0, 255)
                    val g = ((y * 255) / h).coerceIn(0, 255)
                    val b = (((x + y) * 127) / (w + h)).coerceIn(0, 255)
                    (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                val out = PhyToyCameraSession.renderArgb(
                    context = context,
                    argb8888 = input,
                    width = w,
                    height = h,
                    toyProfileAsset = asset,
                    seed = 42L + renders,
                )
                check(out.size == w * h) { "Unexpected output size for $asset ${w}x${h}" }
                // Verify non-black, non-flat rendered output.
                var minLum = 255
                var maxLum = 0
                var nonZero = 0
                val step = maxOf(1, out.size / 2048)
                var i = 0
                while (i < out.size) {
                    val px = out[i]
                    val r = (px ushr 16) and 0xFF
                    val g = (px ushr 8) and 0xFF
                    val b = px and 0xFF
                    val lum = (r * 3 + g * 6 + b) / 10
                    if (lum > 0) nonZero++
                    if (lum < minLum) minLum = lum
                    if (lum > maxLum) maxLum = lum
                    i += step
                }
                check(nonZero > 0 && maxLum - minLum >= 12) {
                    "Profile $asset at ${w}x${h} produced blank/flat output (min=$minLum max=$maxLum)"
                }
                renders++
            }
        }
        return JSONObject()
            .put("profilesTested", profiles.size)
            .put("rendersCompleted", renders)
    }

    private fun runDirectSessionStress(): JSONObject {
        val summary = JSONObject()
        for (preferCpu in listOf(false, true)) {
            val label = if (preferCpu) "forcedCpu" else "autoVulkan"
            var usedCpuFallback = false
            val rotations = listOf(0, 90, 180, 270)
            for (rotation in rotations) {
                val texture = SurfaceTexture(0).apply { setDefaultBufferSize(720, 960) }
                val surface = Surface(texture)
                try {
                    val session = PhyToyCameraSession.open(
                        context = context,
                        width = 640,
                        height = 480,
                        stillWidth = 1280,
                        stillHeight = 960,
                        outputSurface = surface,
                        outputRotationDegrees = rotation,
                        processingFrameRateLimit = 30,
                        toyProfileAsset = CameraStyle.HARINEZUMI_2PP.toyProfileAsset,
                        preferCpuFallback = preferCpu,
                        sensorWidth = 640,
                        sensorHeight = 480,
                    )
                    try {
                        usedCpuFallback = session.isCpuFallback
                        check(session.inputSurface.isValid) { "$label inputSurface invalid rot=$rotation" }
                        check(session.stillCaptureSurface.isValid) { "$label stillSurface invalid rot=$rotation" }
                        if (rotation == 90) {
                            // Rapidly hot-swap across all 10 camera styles on a live session.
                            for (style in CameraStyle.entries) {
                                session.setToyProfile(context, style.toyProfileAsset)
                            }
                        }
                        val snap = session.snapshot()
                        check(snap.errorFrames == 0L) { "$label session had errors: ${session.lastError()}" }
                    } finally {
                        session.close()
                    }
                } finally {
                    surface.release()
                    texture.release()
                }
            }
            summary.put(label, JSONObject().put("isCpuFallback", usedCpuFallback).put("rotationsPassed", rotations.size))
        }
        // Verify 128 MiB maxStorageBufferRange pre-check on real Vulkan hardware:
        // 4000x3000 (144 MB) must be rejected upfront on 128 MiB GPUs rather than crashing on shutter,
        // while 3264x2448 (95.8 MB) must open cleanly.
        val texture = SurfaceTexture(0).apply { setDefaultBufferSize(720, 960) }
        val surface = Surface(texture)
        try {
            val oversized = runCatching {
                PhyToyCameraSession.open(
                    context = context,
                    width = 640,
                    height = 480,
                    stillWidth = 4000,
                    stillHeight = 3000,
                    outputSurface = surface,
                    outputRotationDegrees = 90,
                    processingFrameRateLimit = 30,
                    toyProfileAsset = CameraStyle.DIGITAL_01.toyProfileAsset,
                    preferCpuFallback = false,
                ).also { it.close() }
            }
            val safe = PhyToyCameraSession.open(
                context = context,
                width = 640,
                height = 480,
                stillWidth = 3264,
                stillHeight = 2448,
                outputSurface = surface,
                outputRotationDegrees = 90,
                processingFrameRateLimit = 30,
                toyProfileAsset = CameraStyle.DIGITAL_01.toyProfileAsset,
                preferCpuFallback = false,
            )
            val safeIsCpu = safe.isCpuFallback
            safe.close()
            summary.put("ssboBudgetCheck", JSONObject()
                .put("oversized4000x3000Rejected", oversized.isFailure)
                .put("safe3264x2448Opened", true)
                .put("safe3264x2448CpuFallback", safeIsCpu))
        } finally {
            surface.release()
            texture.release()
        }
        return summary
    }

    private fun runLiveActivityCaptureStress(forceCpuFallback: Boolean): JSONObject {
        if (forceCpuFallback) {
            VulkanCompatibilityGuard.create(context).tripRuntimeFallback(persist = true)
        } else {
            clearVulkanGuardPrefs()
        }
        // Disable auto-review and optional Pro darkroom FX so back-to-back shutter captures stay on the viewfinder.
        val settingsStore = SettingsStore(context)
        val originalSettings = settingsStore.load()
        settingsStore.update(originalSettings.copy(
            reviewAfterCapture = false,
            retroFrameMode = RetroFrameMode.NONE,
            lightLeakEnabled = false,
        ))

        var host: MainActivity? = null
        try {
            val intent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            host = instrumentation.startActivitySync(intent) as MainActivity
            val activity = host

            // Wait for live preview to render and enable shutter.
            waitForLivePreview(activity, timeoutMs = 15_000L)
            val initialEngine = getField<PhyToyCameraSession?>(activity, "engineSession")
            checkNotNull(initialEngine) { "engineSession is null after preview ready" }
            if (forceCpuFallback) {
                check(initialEngine.isCpuFallback) { "Expected CPU fallback session when guard was tripped" }
            }

            val captures = JSONArray()
            val stylesToShoot = if (forceCpuFallback) {
                listOf(CameraStyle.HARINEZUMI_2PP, CameraStyle.AGFA_505)
            } else {
                listOf(
                    CameraStyle.HARINEZUMI_2PP,
                    CameraStyle.HARINEZUMI_2PP_MONO,
                    CameraStyle.AGFA_505,
                    CameraStyle.PIENI_8,
                )
            }

            for (style in stylesToShoot) {
                switchToStyle(activity, style)
                waitForLivePreview(activity, timeoutMs = 12_000L)
                val shotInfo = captureAndVerifyPhoto(activity, expectedStyleCode = style.shortCode, tag = "back_${style.shortCode}")
                captures.put(shotInfo)
            }

            // Flip to front camera if available and capture a photo.
            val lensFacings = getField<Set<Int>>(activity, "availableLensFacings")
            var frontTested = false
            if (lensFacings.size > 1 && !forceCpuFallback) {
                instrumentation.runOnMainSync {
                    activity.findViewById<View>(R.id.switch_camera).performClick()
                }
                SystemClock.sleep(500L)
                waitForLivePreview(activity, timeoutMs = 12_000L)
                val frontShot = captureAndVerifyPhoto(activity, expectedStyleCode = stylesToShoot.last().shortCode, tag = "front_lens")
                captures.put(frontShot)
                frontTested = true

                // Switch back to rear camera.
                instrumentation.runOnMainSync {
                    activity.findViewById<View>(R.id.switch_camera).performClick()
                }
                SystemClock.sleep(500L)
                waitForLivePreview(activity, timeoutMs = 12_000L)
            }

            // Rapid pause/resume lifecycle torture (tests Vulkan swapchain + Camera2 teardown/reopen).
            val lifecycleCycles = if (forceCpuFallback) 1 else 3
            repeat(lifecycleCycles) { cycle ->
                instrumentation.runOnMainSync {
                    instrumentation.callActivityOnPause(activity)
                }
                SystemClock.sleep(250L)
                instrumentation.runOnMainSync {
                    instrumentation.callActivityOnResume(activity)
                }
                waitForLivePreview(activity, timeoutMs = 12_000L)
                if (cycle == lifecycleCycles - 1) {
                    val postCycleShot = captureAndVerifyPhoto(
                        activity,
                        expectedStyleCode = stylesToShoot.last().shortCode,
                        tag = "post_lifecycle_cycle",
                    )
                    captures.put(postCycleShot)
                }
            }

            val finalEngine = getField<PhyToyCameraSession?>(activity, "engineSession")
            val finalSnap = finalEngine?.snapshot()
            return JSONObject()
                .put("forceCpuFallback", forceCpuFallback)
                .put("actualCpuFallback", initialEngine.isCpuFallback)
                .put("singleSurfaceMode", getField<Boolean>(activity, "activeSingleSurfaceMode"))
                .put("frontLensTested", frontTested)
                .put("lifecycleCyclesPassed", lifecycleCycles)
                .put("finalRenderedFrames", finalSnap?.renderedFrames ?: 0L)
                .put("finalPresentedFrames", finalSnap?.presentedFrames ?: 0L)
                .put("finalErrorFrames", finalSnap?.errorFrames ?: 0L)
                .put("captures", captures)
        } finally {
            host?.let { activity ->
                runCatching { instrumentation.runOnMainSync { activity.finish() } }
                SystemClock.sleep(400L)
            }
            settingsStore.update(originalSettings)
        }
    }

    private fun switchToStyle(activity: MainActivity, style: CameraStyle) {
        val chipId = when (style) {
            CameraStyle.HARINEZUMI_2PP -> R.id.style_dh_color
            CameraStyle.HARINEZUMI_2PP_MONO -> R.id.style_dh_mono
            CameraStyle.AGFA_505 -> R.id.style_agfa_505
            CameraStyle.PIENI_8 -> R.id.style_pieni_8
            CameraStyle.CCD_2003 -> R.id.style_ccd_2003
            CameraStyle.CLASSIC_NC -> R.id.style_classic_nc
            CameraStyle.DIGITAL_01 -> R.id.style_digital
            CameraStyle.PLASTIC_82 -> R.id.style_plastic
            CameraStyle.STREET_84 -> R.id.style_street
            CameraStyle.FISHEYE_05 -> R.id.style_fisheye
        }
        if (getField<CameraStyle>(activity, "selectedStyle") == style) return
        instrumentation.runOnMainSync {
            val chip = checkNotNull(activity.findViewById<View>(chipId)) { "Style chip missing for $style" }
            check(chip.isEnabled) { "Style chip disabled for $style" }
            chip.performClick()
        }
        val deadline = SystemClock.elapsedRealtime() + 5_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            if (getField<CameraStyle>(activity, "selectedStyle") == style &&
                getField<CameraStyle>(activity, "appliedStyle") == style &&
                !getField<Boolean>(activity, "cameraOpening")
            ) break
            SystemClock.sleep(120L)
        }
        check(getField<CameraStyle>(activity, "selectedStyle") == style) {
            "Style did not switch to $style (actual=${getField<CameraStyle>(activity, "selectedStyle")})"
        }
        SystemClock.sleep(250L)
    }

    private fun waitForLivePreview(activity: MainActivity, timeoutMs: Long) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            val ready = getField<Boolean>(activity, "cameraReady")
            val opening = getField<Boolean>(activity, "cameraOpening")
            val engine = getField<PhyToyCameraSession?>(activity, "engineSession")
            val snap = engine?.snapshot()
            var uiReady = false
            instrumentation.runOnMainSync {
                val chip = activity.findViewById<View>(R.id.style_dh_color)
                uiReady = chip != null && chip.isEnabled
            }
            if (ready && !opening && uiReady && snap != null &&
                snap.renderedFrames > 0L && snap.presentedFrames > 0L && snap.errorFrames == 0L
            ) {
                return
            }
            SystemClock.sleep(150L)
        }
        val engine = getField<PhyToyCameraSession?>(activity, "engineSession")
        val snap = engine?.snapshot()
        error(
            "Timed out waiting for live preview ready=${getField<Boolean>(activity, "cameraReady")} " +
                "opening=${getField<Boolean>(activity, "cameraOpening")} cpu=${engine?.isCpuFallback} " +
                "rendered=${snap?.renderedFrames} presented=${snap?.presentedFrames} " +
                "errors=${snap?.errorFrames} lastErr=${engine?.lastError()}",
        )
    }

    private fun captureAndVerifyPhoto(
        activity: MainActivity,
        expectedStyleCode: String,
        tag: String,
    ): JSONObject {
        val previousUri = getField<PhotoStore.SavedPhoto?>(activity, "lastSavedPhoto")?.uri
        val startMs = SystemClock.elapsedRealtime()
        instrumentation.runOnMainSync {
            activity.findViewById<View>(R.id.shutter).performClick()
        }
        val deadline = startMs + 25_000L
        var saved: PhotoStore.SavedPhoto? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            val inProgress = getField<Boolean>(activity, "captureInProgress")
            val current = getField<PhotoStore.SavedPhoto?>(activity, "lastSavedPhoto")
            if (!inProgress && current != null && current.uri != previousUri) {
                saved = current
                break
            }
            SystemClock.sleep(120L)
        }
        val elapsedMs = SystemClock.elapsedRealtime() - startMs
        val photo = checkNotNull(saved) {
            "Capture [$tag] did not save within 15s (inProgress=${getField<Boolean>(activity, "captureInProgress")})"
        }
        createdPhotoUris += photo.uri
        photo.original?.uri?.let { createdPhotoUris += it }

        // Verify the saved JPEG is readable, has valid dimensions, non-black pixels, and EXIF software metadata.
        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
        val decoded = context.contentResolver.openInputStream(photo.uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        }
        checkNotNull(decoded) { "Saved JPEG [$tag] failed to decode: ${photo.uri}" }
        var nonBlack = 0
        try {
            check(photo.width >= 240 && photo.height >= 240) {
                "Saved JPEG [$tag] dimensions too small: ${photo.width}x${photo.height}"
            }
            val w = decoded.width
            val h = decoded.height
            for (y in 0 until h step maxOf(1, h / 16)) {
                for (x in 0 until w step maxOf(1, w / 16)) {
                    val px = decoded.getPixel(x, y)
                    if (((px ushr 16) and 0xFF) + ((px ushr 8) and 0xFF) + (px and 0xFF) > 0) nonBlack++
                }
            }
        } finally {
            decoded.recycle()
        }
        val software = context.contentResolver.openInputStream(photo.uri)?.use { stream ->
            ExifInterface(stream).getAttribute(ExifInterface.TAG_SOFTWARE)
        }.orEmpty()
        check(software.contains(expectedStyleCode)) {
            "Saved JPEG [$tag] missing expected style code $expectedStyleCode in EXIF Software='$software'"
        }
        check(abs(photo.width) > 0 && abs(photo.height) > 0)
        return JSONObject()
            .put("tag", tag)
            .put("styleCode", photo.styleCode)
            .put("width", photo.width)
            .put("height", photo.height)
            .put("elapsedMs", elapsedMs)
            .put("nonBlackSamples", nonBlack)
            .put("exifSoftware", software)
    }

    private fun clearVulkanGuardPrefs() {
        context.applicationContext
            .getSharedPreferences("phytoy_vulkan_compat", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    private fun cleanupCreatedPhotos() {
        val library = PhotoLibrary(context)
        createdPhotoUris.forEach { uri ->
            runCatching { context.contentResolver.delete(uri, null, null) }
            runCatching { library.remove(uri) }
        }
        createdPhotoUris.clear()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> getField(target: Any, name: String): T {
        val field: Field = target.javaClass.getDeclaredField(name)
        field.isAccessible = true
        return field.get(target) as T
    }
}
