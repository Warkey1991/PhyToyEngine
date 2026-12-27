package com.team.phytoy.camera

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.os.SystemClock
import android.view.PixelCopy
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.widget.TextView
import com.phytoy.engine.PhyToyCameraSession
import java.io.File
import org.json.JSONArray

/** Opt-in, empty emulator only. Drive the actual activity, provider and private index. */
internal class LibraryUiTest(private val test: Instrumentation, private val host: Activity) {
    private val store = PhotoStore(host.applicationContext)
    private val library = PhotoLibrary(host)
    private val favorites = PhotoFavorites(host)
    private val owned = mutableListOf<PhotoStore.SavedPhoto>()
    private val folder = host.getExternalFilesDir(null)
    private val stamp = System.currentTimeMillis()

    private fun make(style: CameraStyle, index: Int, pair: Boolean): PhotoStore.SavedPhoto {
        val width = 480
        val height = 600
        val pixels = IntArray(width * height) { 0xff7089b0.toInt() }
        val fixture = File(host.filesDir, "travel.png").takeIf { it.canRead() } ?: File(folder, "store/travel.png")
        BitmapFactory.decodeFile(fixture.path)?.let { sheet ->
            val sample = Bitmap.createBitmap(sheet, index % 2 * sheet.width / 2, index / 2 * sheet.height / 2,
                sheet.width / 2, sheet.height / 2)
            val scaled = Bitmap.createScaledBitmap(sample, width, height, true)
            scaled.getPixels(pixels, 0, width, 0, 0, width, height)
            scaled.recycle()
            sample.recycle()
            sheet.recycle()
        }
        val edit = IntArray(pixels.size) { pixels[it] and 0xffffdd99.toInt() }
        val meta = CaptureMetadata(200, 10000000L, 4f, "back", style.uiName(host), style.shortCode,
            style.profileVersion, .8f, 500000L, stamp + index, 1f, 0f, CameraFlashMode.OFF)
        val result = store.save(PhyToyCameraSession.CapturedFrame(width, height, 0, edit, if (pair) pixels else null),
            meta, 1f, width, height, trial = index == 2)
        result.review.recycle()
        result.thumbnail.recycle()
        owned.add(result.photo)
        result.photo.original?.let { owned.add(it) }
        check(result.originalSaved == pair)
        check(library.record(result.photo, stamp + index))
        return result.photo
    }

    private fun view(id: Int) = host.findViewById<View>(id)
    private fun ui(action: () -> Unit) {
        var error: Throwable? = null
        test.runOnMainSync { try { action() } catch (t: Throwable) { error = t } }
        error?.let { throw it }
    }
    private fun waitFor(label: String, condition: () -> Boolean) {
        repeat(160) {
            var ok = false
            ui { ok = condition() }
            if (ok) return
            Thread.sleep(100)
        }
        error("Timed out waiting for $label")
    }
    private fun click(id: Int) {
        waitFor(host.resources.getResourceEntryName(id)) { view(id)?.let { it.isShown && it.isEnabled } == true }
        ui { check(view(id).performClick()) }
    }
    private fun shot(name: String) {
        Thread.sleep(450)
        val window = host.window
        val root = window.decorView
        val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val ready = CountDownLatch(1)
        var status = -1
        ui {
            PixelCopy.request(window, image, { status = it; ready.countDown() }, Handler(Looper.getMainLooper()))
        }
        check(ready.await(15, TimeUnit.SECONDS) && status == PixelCopy.SUCCESS) { "Window capture failed: $status" }
        File(folder, "album-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }
    private fun descendants(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(descendants(root.getChildAt(i)))
    }

    @Suppress("DEPRECATION")
    fun run() {
        check(library.list().isEmpty()) { "Use an empty test album" }
        val gallery = host.findViewById<PhotoGalleryOverlay>(R.id.gallery_page)
        val image = host.findViewById<ZoomablePhotoView>(R.id.review_photo)
        val ccd = CameraStyle.CCD_2003
        try {
            val quota = ProTrialStore(host).remainingPhotos()
            val old = make(CameraStyle.HARINEZUMI_2PP, 0, true)
            val oldSource = checkNotNull(old.original)
            // Simulate v1 index and a favorite on the previously separate original.
            val prefs = host.getSharedPreferences("phytoy_photo_library", Context.MODE_PRIVATE)
            val rows = JSONArray(prefs.getString("photos_v1", null))
            for (i in 0 until rows.length()) for (key in listOf("originalId", "legacy", "trial")) rows.getJSONObject(i).remove(key)
            check(prefs.edit().putString("photos_v1", rows.toString()).commit())
            favorites.toggle(oldSource)
            make(CameraStyle.HARINEZUMI_2PP_MONO, 1, false)
            val trial = make(ccd, 2, true)
            val source = checkNotNull(trial.original)
            val saved = PhotoLibrary(host).list()
            check(saved.size == 3 && saved.first() == trial && saved.last() == old) { "Unexpected grouping: $saved" }
            check(favorites.contains(saved.last()))
            val share = store.createShareIntent(saved.first())
            check(share.clipData?.itemCount == 1 && share.clipData?.getItemAt(0)?.uri == trial.uri)
            check(share.getParcelableExtra<Uri>(android.content.Intent.EXTRA_STREAM) == trial.uri)
            click(R.id.last_photo)
            waitFor("gallery") { gallery.photos().size == 3 }
            waitFor("thumbnails") {
                descendants(gallery).filterIsInstance<android.widget.ImageView>().count {
                    it.isShown && it.drawable is BitmapDrawable
                } >= 3
            }
            shot("gallery")
            click(R.id.gallery_favorites)
            ui { check(gallery.photos().single().uri == old.uri) }
            click(R.id.gallery_camera_filter)
            ui { descendants(gallery).filterIsInstance<TextView>().first { it.isShown && it.text == ccd.uiName(host) }.performClick() }
            ui { check(gallery.photos().isEmpty()) }
            click(R.id.gallery_favorites)
            ui { check(gallery.photos().single().uri == trial.uri) }
            waitFor("filtered tile") { view(R.id.gallery_item)?.contentDescription?.contains(ccd.uiName(host)) == true }
            click(R.id.gallery_item)
            waitFor("trial loaded") { image.isShown && image.drawable != null && view(R.id.review_compare).isShown }
            click(R.id.review_more)
            ui { check(!view(R.id.review_next).isEnabled && !view(R.id.review_previous).isEnabled) }
            ui { descendants(host.window.decorView).filterIsInstance<PhotoReviewOverlay>().first().dismiss() }
            click(R.id.review_favorite)
            shot("review")
            ui {
                val action = view(R.id.review_continue)
                val visible = android.graphics.Rect()
                check(action.getLocalVisibleRect(visible) && visible.height() >= action.height - 1) {
                    "Primary review action is clipped: $visible / ${action.height}"
                }
            }
            lateinit var before: Bitmap
            ui {
                check(favorites.contains(trial))
                before = (image.drawable as BitmapDrawable).bitmap
                check(image.performAccessibilityAction(R.id.review_zoom_in, null))
            }
            val matrix = android.graphics.Matrix()
            ui { matrix.set(image.imageMatrix) }
            click(R.id.review_compare)
            waitFor("original") { (image.drawable as BitmapDrawable).bitmap !== before }
            shot("original")
            click(R.id.review_compare)
            ui { check((image.drawable as BitmapDrawable).bitmap === before && image.imageMatrix == matrix) }
            val down = SystemClock.uptimeMillis()
            fun touch(action: Int) = ui {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    image.width / 2f, image.height / 2f, 0)
                image.dispatchTouchEvent(event)
                event.recycle()
            }
            touch(MotionEvent.ACTION_DOWN)
            waitFor("hold to compare") { (image.drawable as BitmapDrawable).bitmap !== before }
            touch(MotionEvent.ACTION_UP)
            ui { check((image.drawable as BitmapDrawable).bitmap === before && image.imageMatrix == matrix) }
            if (BuildConfig.HAS_IN_APP_PURCHASES) {
                ui {
                    val banner = descendants(host.window.decorView).filterIsInstance<TextView>().first {
                        it.isShown && it.text.contains(host.getString(R.string.photos_left, quota)) &&
                            it.text.contains(ccd.uiName(host))
                    }
                    check(banner.performClick())
                }
                click(R.id.purchase_back)
                ui { check(image.isShown && (image.drawable as BitmapDrawable).bitmap === before && image.imageMatrix == matrix) }
            }
            click(R.id.review_favorite)
            ui { check(!favorites.contains(trial)) }
            click(R.id.review_favorite)
            click(R.id.review_delete)
            shot("delete")
            click(R.id.review_delete_original)
            waitFor("source removed") { gallery.photos().singleOrNull()?.original == null && image.isShown && !view(R.id.review_compare).isShown }
            check(library.list().first().uri == trial.uri && store.loadThumbnail(source.uri) == null)
            click(R.id.review_continue)
            waitFor("reuse") { !gallery.isShowing() && view(R.id.style_ccd_2003).isSelected }
            check(ProTrialStore(host).remainingPhotos() == quota)
            click(R.id.camera_pin)
            ui { check(ccd.name in PhotoFavorites(host).pinnedStyles()) }
            ui { check(view(R.id.camera_pin).isSelected && (view(R.id.style_ccd_2003).parent as ViewGroup).getChildAt(0).id == R.id.style_ccd_2003) }
            shot("pinned")
            click(R.id.camera_pin)
            click(R.id.last_photo)
            click(R.id.gallery_camera_filter)
            ui { descendants(gallery).filterIsInstance<TextView>().first { it.isShown && it.text == CameraStyle.HARINEZUMI_2PP.uiName(host) }.performClick() }
            waitFor("old tile") { view(R.id.gallery_item)?.contentDescription?.contains(old.styleName) == true }
            click(R.id.gallery_item)
            waitFor("old pair") { view(R.id.review_compare).isShown }
            click(R.id.review_delete)
            click(R.id.review_delete_finished)
            waitFor("filter excludes orphan") { gallery.photos().isEmpty() }
            check(library.list().last().uri == oldSource.uri && favorites.contains(oldSource))
            click(R.id.gallery_state_action)
            ui { check(gallery.photos().size == 3 && gallery.photos().last().isOriginal) }
            waitFor("remaining photo") {
                descendants(gallery).filterIsInstance<android.widget.ImageView>().count {
                    it.isShown && it.drawable is BitmapDrawable
                } >= 3
            }
            shot("orphan")
        } finally {
            for (photo in owned) {
                if (store.delete(photo) == PhotoStore.DeleteResult.Deleted) library.remove(photo.uri)
                favorites.onDeleted(photo.uri, null)
            }
        }
    }
}
