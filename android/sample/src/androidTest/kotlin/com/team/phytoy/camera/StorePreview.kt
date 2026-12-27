package com.team.phytoy.camera

import android.app.Activity
import android.app.Instrumentation
import android.graphics.*
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.phytoy.engine.PhyToyCameraSession
import java.io.File
import kotlin.math.roundToInt

/** Emulator-only product photography. The viewfinder receives a fixed scene rather than a camera stream.
 * Uses the shipping views, native profiles and finishing code. No MediaStore or billing writes. */
internal class StorePreview(private val test: Instrumentation, private val host: Activity) {
    // ADB-created external directories can be unreadable to the app on Android 13.
    private val folder = File(host.filesDir, "store").takeIf { File(it, "travel.png").canRead() }
        ?: File(host.getExternalFilesDir(null), "store")
    private val scenes = requireNotNull(BitmapFactory.decodeFile(File(folder, "travel.png").path))
    private val rendered = mutableMapOf<Pair<Int,CameraStyle>, Bitmap>()
    private val seed = 1786754220000L

    private fun develop(scene: Int, style: CameraStyle): Bitmap = rendered.getOrPut(scene to style) {
        val w = scenes.width / 2
        val h = scenes.height / 2
        val sw = minOf(w - 10, ((h - 10) * style.portraitAspect).toInt()) / 2 * 2
        val sh = (sw / style.portraitAspect).roundToInt() / 2 * 2
        val pixels = IntArray(sw * sh)
        scenes.getPixels(pixels, 0, sw, scene % 2 * w + (w-sw)/2, scene / 2 * h + (h-sh)/2, sw, sh)
        val output = PhyToyCameraSession.renderArgb(host, pixels, sw, sh, style.toyProfileAsset, seed = seed)
        Bitmap.createBitmap(output, sw, sh, Bitmap.Config.ARGB_8888)
    }

    private fun Bitmap.save(name: String) {
        File(folder, "$name.png").outputStream().use { check(compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    private fun compose(name: String, build: () -> View) {
        lateinit var scene: View
        test.runOnMainSync {
            scene = build()
            host.setContentView(scene, FrameLayout.LayoutParams(-1, -1))
        }
        test.waitForIdleSync()
        // Wait for artwork loading and the camera strip's initial scroll animation.
        android.os.SystemClock.sleep(1200)
        test.waitForIdleSync()
        lateinit var bitmap: Bitmap
        test.runOnMainSync {
            bitmap = Bitmap.createBitmap(scene.width, scene.height, Bitmap.Config.ARGB_8888)
            scene.draw(Canvas(bitmap))
        }
        bitmap.save(name)
        bitmap.recycle()
    }

    private fun finder(name: String, index: Int, style: CameraStyle,
                       frame: RetroFrameMode = RetroFrameMode.NONE, leak: Boolean = false) {
        val image = develop(index, style)
        val thumb = develop((index + 1) % 4, CameraStyle.HARINEZUMI_2PP)
        val stamp = DateStampMode.Y2006
        image.save("photo-$name")
        compose(name) {
            val chrome = CameraChrome(host).apply {
                setStyleAvailability { true }
                setProBadgeVisible(false)
                setStyle(style)
                setCaptureSize(image.height, image.width)
                setExposureRange(-6, 6, 1f/3)
                setExposureCompensation(0f, true)
                setZoomRange(1f, 4f)
                setZoomRatio(1f)
                setLensSwitchAvailable(true)
                setFlashAvailable(true)
                setFlashMode(CameraFlashMode.OFF)
                setFocusMode(CameraFocusMode.AUTO)
                setTimerSeconds(0)
                setRetroFxState(frame, leak, stamp)
                setReady(true)
                showThumbnail(thumb)
                if (name == "video") setVideoRecording(true, 8)
                if (name == "darkroom") fxDock.showFx(frame, leak, stamp, onChanged = { _, _, _ -> })
                if (name == "import") fxDock.showImport(style.uiName(host), "", "Lo-Fi", {}, {})
            }
            val d = host.resources.displayMetrics.density
            val area = object : FrameLayout(host) {
                override fun onMeasure(ws: Int, hs: Int) {
                    val maxH = MeasureSpec.getSize(hs) - ((chrome.previewTopInsetDp + chrome.previewBottomInsetDp) * d).roundToInt()
                    val w = minOf(MeasureSpec.getSize(ws), (maxH * style.portraitAspect).roundToInt())
                    val h = (w / style.portraitAspect).roundToInt()
                    val top = (chrome.previewTopInsetDp * d).roundToInt() + (maxH - h) / 2
                    val lp = getChildAt(0).layoutParams as LayoutParams
                    lp.width = w
                    lp.height = h
                    lp.topMargin = top
                    super.onMeasure(ws, hs)
                }
            }
            val panel = FrameLayout(host)
            panel.addView(ImageView(host).apply {
                setImageBitmap(image)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }, FrameLayout.LayoutParams(-1,-1))
            if (style.sensorGrid != null) panel.addView(LcdMask(host), FrameLayout.LayoutParams(-1,-1))
            panel.addView(object: View(host) {
                override fun onDraw(canvas: Canvas) {
                    RetroFinishingRenderer.drawLivePreviewOverlay(canvas, width, height,
                        frame, leak, stamp, style.shortCode, style.uiName(host))
                }
            },FrameLayout.LayoutParams(-1,-1))
            area.setBackgroundColor(Color.BLACK)
            area.addView(panel, FrameLayout.LayoutParams(-1,-1,Gravity.CENTER_HORIZONTAL or Gravity.TOP))
            area.addView(chrome, FrameLayout.LayoutParams(-1,-1))
            area
        }
    }

    fun capture() {
        finder("hero",0,CameraStyle.CCD_2003)
        finder("city",3,CameraStyle.DIGITAL_01)
        finder("darkroom",2,CameraStyle.AGFA_505,RetroFrameMode.FILM_35MM,true)
        finder("wide",1,CameraStyle.FISHEYE_05)
        finder("video",2,CameraStyle.HARINEZUMI_2PP)
        finder("import",3,CameraStyle.CLASSIC_NC)
        for ((name, scene, style, frame) in listOf(
            Print("instant", 0, CameraStyle.PLASTIC_82, RetroFrameMode.POLAROID),
            Print("film", 2, CameraStyle.AGFA_505, RetroFrameMode.FILM_35MM),
            Print("ccd", 3, CameraStyle.CCD_2003, RetroFrameMode.CCD_VIEWFINDER),
            Print("mono", 0, CameraStyle.HARINEZUMI_2PP_MONO, RetroFrameMode.NONE),
            Print("cat", 1, CameraStyle.PLASTIC_82, RetroFrameMode.POLAROID),
            Print("street", 3, CameraStyle.STREET_84, RetroFrameMode.NONE),
        )) {
            RetroFinishingRenderer.applyToBitmap(develop(scene,style), frame, false, DateStampMode.Y2006,
                style.shortCode, style.uiName(host), seed).save(name)
        }
        val model = CameraStyle.PLASTIC_82
        val file = File(folder, "instant.png")
        val print = BitmapFactory.decodeFile(file.path)
        compose("review") {
            PhotoReviewOverlay(host).apply {
                onReuseStyle = {}
                setNavigation(true,true)
                setPhotoPosition(1,4)
                show(print, PhotoStore.SavedPhoto(Uri.fromFile(file),file.name,print.width,print.height,
                    model.uiName(host),model.shortCode))
            }
        }
    }

    private data class Print(val name: String, val scene: Int, val style: CameraStyle, val frame: RetroFrameMode)
}
