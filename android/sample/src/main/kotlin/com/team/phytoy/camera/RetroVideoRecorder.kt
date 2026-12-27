package com.team.phytoy.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import com.phytoy.engine.PhyToyCameraSession
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Records 8mm-inspired 480p 12 FPS MP4 clips directly from processed PhyToyCameraSession frames.
 * Uses MediaCodec COLOR_FormatSurface + Canvas blit so it works uniformly on Vulkan and CPU
 * fallback devices across all ABIs and SoC encoders (API 26+).
 */
internal class RetroVideoRecorder(private val context: Context) {
    data class SavedVideo(val uri: Uri, val displayName: String, val durationSeconds: Int)

    // Keep the session busy until the MP4 is published and its trial is accounted for.
    private val active = AtomicBoolean(false)
    private val running = AtomicBoolean(false)
    private var worker: Thread? = null

    fun isRecording(): Boolean = active.get()

    fun start(
        engineProvider: () -> PhyToyCameraSession?,
        portrait: Boolean,
        digitalZoom: () -> Float,
        dateStampMode: DateStampMode = DateStampMode.OFF,
        frameMode: RetroFrameMode = RetroFrameMode.NONE,
        lightLeakEnabled: Boolean = false,
        styleCode: String = "8MM",
        styleName: String = "8MM FILM",
        brandName: String = RetroFinishingRenderer.resolveBrandWordmark(BuildConfig.PHOTO_SOFTWARE_NAME),
        isoLabel: String = "ISO 200",
        beforeRecord: (() -> Boolean)? = null,
        onTickSeconds: (Int) -> Unit,
        onFinished: (Result<SavedVideo>) -> Unit,
    ) {
        if (!active.compareAndSet(false, true)) return
        running.set(true)
        val width = if (portrait) 480 else 640
        val height = if (portrait) 640 else 480
        worker = Thread({
            val result = runCatching {
                if (beforeRecord != null) {
                    check(beforeRecord()) { "Camera profile is still switching" }
                }
                recordLoop(
                    engineProvider, width, height, digitalZoom,
                    dateStampMode, frameMode, lightLeakEnabled, styleCode, styleName, brandName, isoLabel, onTickSeconds,
                )
            }
            running.set(false)
            try { onFinished(result) } finally { active.set(false) }
        }, "PhyToy8mmVideo").also { it.start() }
    }

    fun stop() {
        running.set(false)
    }

    private fun recordLoop(
        engineProvider: () -> PhyToyCameraSession?,
        width: Int,
        height: Int,
        digitalZoom: () -> Float,
        dateStampMode: DateStampMode,
        frameMode: RetroFrameMode,
        lightLeakEnabled: Boolean,
        styleCode: String,
        styleName: String,
        brandName: String,
        isoLabel: String,
        onTickSeconds: (Int) -> Unit,
    ): SavedVideo {
        val uniqueId = "${SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())}_${java.lang.Long.toHexString(System.nanoTime()).takeLast(4)}"
        val seed = System.currentTimeMillis()
        val dateStampText = DateStampRenderer.formatStamp(dateStampMode, seed)
        val displayName = "PT_8MM_$uniqueId.mp4"
        cleanupStaleCacheFiles()
        val tempFile = File(context.cacheDir, displayName)
        var codec: MediaCodec? = null
        var inputSurface: Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val startedAt = SystemClock.elapsedRealtime()
        var lastTick = -1
        var frameCount = 0L

        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, BITRATE_BPS)
                setInteger(MediaFormat.KEY_FRAME_RATE, TARGET_FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = codec.createInputSurface()
            codec.start()
            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val bufferInfo = MediaCodec.BufferInfo()
            val frameIntervalMs = 1_000L / TARGET_FPS
            var nextFrameAt = SystemClock.elapsedRealtime()

            while (running.get()) {
                val elapsedSeconds = ((SystemClock.elapsedRealtime() - startedAt) / 1_000L).toInt()
                if (elapsedSeconds != lastTick) {
                    lastTick = elapsedSeconds
                    onTickSeconds(elapsedSeconds)
                }
                if (elapsedSeconds >= MAX_DURATION_SECONDS) {
                    running.set(false)
                    break
                }
                val engine = engineProvider() ?: break
                val frame = runCatching { engine.captureNextFrame(1_200) }.getOrNull() ?: continue
                val bitmap = frameToOrientedBitmap(frame)
                try {
                    val canvas = inputSurface.lockCanvas(null)
                    try {
                        val srcRect = centerCropRect(bitmap.width, bitmap.height, width.toFloat() / height)
                        val zoom = digitalZoom()
                        paint.isFilterBitmap = zoom <= 1f
                        RetroFinishingRenderer.drawVideoFrame(
                            canvas = canvas,
                            outWidth = width,
                            outHeight = height,
                            source = bitmap,
                            srcRect = srcRect.digitalCrop(zoom),
                            paint = paint,
                            frameMode = frameMode,
                            lightLeakEnabled = lightLeakEnabled,
                            dateStampText = dateStampText,
                            styleCode = styleCode,
                            styleName = styleName,
                            seed = seed,
                            frameIndex = frameCount,
                            brandName = brandName,
                            isoLabel = isoLabel,
                        )
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }
                    frameCount += 1L
                } finally {
                    bitmap.recycle()
                }
                drainEncoder(codec, muxer, bufferInfo, endOfStream = false, trackIndex = trackIndex, muxerStarted = muxerStarted)
                    .let { (t, s) -> trackIndex = t; muxerStarted = s }

                nextFrameAt += frameIntervalMs
                val sleepMs = nextFrameAt - SystemClock.elapsedRealtime()
                if (sleepMs > 0L) Thread.sleep(minOf(sleepMs, frameIntervalMs))
                else nextFrameAt = SystemClock.elapsedRealtime()
            }

            check(frameCount > 0L) { "No processed video frames were recorded" }
            codec.signalEndOfInputStream()
            drainEncoder(codec, muxer, bufferInfo, endOfStream = true, trackIndex = trackIndex, muxerStarted = muxerStarted)
                .let { (t, s) -> trackIndex = t; muxerStarted = s }

            if (muxerStarted) muxer.stop()
            muxer.release()
            muxer = null
            codec.stop()
            codec.release()
            codec = null
            inputSurface.release()
            inputSurface = null

            check(muxerStarted && tempFile.length() > 0L) { "Recorded MP4 file is empty" }
            val uri = publishVideo(tempFile, displayName)
            val duration = ((SystemClock.elapsedRealtime() - startedAt) / 1_000L).toInt().coerceAtLeast(1)
            Log.i(LOG_TAG, "Saved 8mm retro video $displayName frames=$frameCount duration=${duration}s uri=$uri")
            return SavedVideo(uri, displayName, duration)
        } finally {
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { inputSurface?.release() }
            tempFile.delete()
        }
    }

    private fun drainEncoder(
        codec: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        trackIndex: Int,
        muxerStarted: Boolean,
    ): Pair<Int, Boolean> {
        var currentTrack = trackIndex
        var started = muxerStarted
        val timeoutUs = if (endOfStream) 10_000L else 0L
        val deadlineMs = SystemClock.elapsedRealtime() + EOS_DRAIN_TIMEOUT_MS
        var iterations = 0
        while (true) {
            if (endOfStream && (iterations >= MAX_EOS_DRAIN_ITERATIONS || SystemClock.elapsedRealtime() > deadlineMs)) {
                throw IllegalStateException("8mm video encoder timed out draining end-of-stream")
            }
            iterations += 1
            val index = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!started) {
                        currentTrack = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        started = true
                    }
                }
                index >= 0 -> {
                    val encoded = codec.getOutputBuffer(index)
                    if (encoded != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                        bufferInfo.size > 0 && started && currentTrack >= 0
                    ) {
                        encoded.position(bufferInfo.offset)
                        encoded.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(currentTrack, encoded, bufferInfo)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
        return currentTrack to started
    }

    private fun publishVideo(source: File, displayName: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.DATE_TAKEN, System.currentTimeMillis())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$ALBUM_NAME")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), ALBUM_NAME)
                check(dir.exists() || dir.mkdirs()) { "Unable to create PhyToy Movies directory" }
                @Suppress("DEPRECATION")
                put(MediaStore.Video.Media.DATA, File(dir, displayName).absolutePath)
            }
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)) {
            "MediaStore rejected new 8mm video"
        }
        try {
            resolver.openOutputStream(uri, "w").use { out ->
                checkNotNull(out) { "Unable to open MediaStore video output" }
                source.inputStream().use { input -> input.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                check(resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
                    null,
                    null,
                ) == 1) { "Unable to publish recorded 8mm video" }
            }
            return uri
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
    }

    private fun frameToOrientedBitmap(frame: PhyToyCameraSession.CapturedFrame): Bitmap {
        val raw = Bitmap.createBitmap(frame.argb8888, frame.width, frame.height, Bitmap.Config.ARGB_8888)
        if (frame.rotationDegrees == 0) return raw
        val matrix = Matrix().apply { postRotate(frame.rotationDegrees.toFloat()) }
        return try {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, false)
        } finally {
            raw.recycle()
        }
    }

    private fun centerCropRect(width: Int, height: Int, targetAspect: Float): Rect {
        val current = width.toFloat() / height
        return if (current > targetAspect) {
            val cropW = (height * targetAspect).toInt().coerceIn(1, width)
            val left = (width - cropW) / 2
            Rect(left, 0, left + cropW, height)
        } else {
            val cropH = (width / targetAspect).toInt().coerceIn(1, height)
            val top = (height - cropH) / 2
            Rect(0, top, width, top + cropH)
        }
    }

    private fun cleanupStaleCacheFiles() {
        val cutoff = System.currentTimeMillis() - STALE_CACHE_TTL_MS
        runCatching {
            context.cacheDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.startsWith("PT_8MM_") && file.lastModified() < cutoff) {
                    file.delete()
                }
            }
        }
    }

    companion object {
        private const val LOG_TAG = "PhyToy8mmVideo"
        private const val ALBUM_NAME = "PhyToy"
        private const val TARGET_FPS = 12
        private const val BITRATE_BPS = 1_500_000
        private const val MAX_DURATION_SECONDS = 60
        private const val EOS_DRAIN_TIMEOUT_MS = 3_000L
        private const val MAX_EOS_DRAIN_ITERATIONS = 300
        private const val STALE_CACHE_TTL_MS = 60L * 60L * 1_000L
    }
}
