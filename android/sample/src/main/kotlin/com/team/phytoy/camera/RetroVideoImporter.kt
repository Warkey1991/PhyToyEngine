package com.team.phytoy.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Offline gallery video -> 8mm retro MP4 converter.
 *
 * Runs every sampled 12 FPS video frame through the real 5-stage C++ PhyToyEngine profile,
 * applies optional Light Leak, glowing Quartz Date Stamp, and Retro Frame, and processes
 * the audio track through [LoFiAudioProcessor] (or synthesizes subtle 8mm projector ambience
 * when the clip is silent) before remuxing cleanly into Movies/PhyToy.
 */
internal class RetroVideoImporter(private val context: Context) {
    private val cancelled = AtomicBoolean(false)

    fun prepare() { cancelled.set(false) }

    fun cancel() {
        cancelled.set(true)
    }

    data class ImportedVideo(
        val uri: Uri,
        val displayName: String,
        val durationSeconds: Int,
        val hasLoFiAudio: Boolean,
        val hasAudio: Boolean,
    )

    fun convert(
        sourceUri: Uri,
        toyProfileAsset: String,
        styleCode: String,
        styleName: String,
        dateStampMode: DateStampMode,
        frameMode: RetroFrameMode,
        lightLeakEnabled: Boolean,
        lofiAudioEnabled: Boolean,
        brandName: String = RetroFinishingRenderer.resolveBrandWordmark(BuildConfig.PHOTO_SOFTWARE_NAME),
        isoLabel: String = "ISO 200",
        onProgress: (Int) -> Unit,
    ): ImportedVideo {
        if (cancelled.get()) throw CancellationException()
        cleanupStaleCacheFiles()
        val uniqueId = "${SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())}_${java.lang.Long.toHexString(System.nanoTime()).takeLast(4)}"
        val displayName = "PT_8MM_IMP_$uniqueId.mp4"
        val videoOnlyFile = File(context.cacheDir, "tmp_vid_$uniqueId.mp4")
        val audioOnlyFile = File(context.cacheDir, "tmp_aud_$uniqueId.m4a")
        val finalFile = File(context.cacheDir, displayName)
        val seed = System.currentTimeMillis()
        val dateStampText = DateStampRenderer.formatStamp(dateStampMode, seed)

        try {
            val info = probeVideo(sourceUri)
            val durationMs = info.durationMs.coerceIn(500L, MAX_DURATION_MS)
            val durationUs = durationMs * 1_000L
            val portrait = info.effectiveHeight >= info.effectiveWidth
            val outWidth = if (portrait) 480 else 640
            val outHeight = if (portrait) 640 else 480

            onProgress(2)
            // Step 1: Process audio track (or synthesize 8mm ambience) into temp M4A
            val hasAudio = runCatching {
                encodeAudioTrack(sourceUri, durationUs, lofiAudioEnabled, seed, audioOnlyFile)
            }.onFailure {
                Log.w(LOG_TAG, "Audio Lo-Fi pass skipped; continuing video-only", it)
            }.getOrDefault(false)

            onProgress(12)
            // Step 2: Decode & develop 12 FPS video frames via C++ PhyToyEngine into temp MP4
            encode8mmVideoTrack(
                sourceUri = sourceUri,
                durationMs = durationMs,
                outWidth = outWidth,
                outHeight = outHeight,
                toyProfileAsset = toyProfileAsset,
                styleCode = styleCode,
                styleName = styleName,
                dateStampText = dateStampText,
                frameMode = frameMode,
                lightLeakEnabled = lightLeakEnabled,
                seed = seed,
                brandName = brandName,
                isoLabel = isoLabel,
                outputFile = videoOnlyFile,
                onProgress = { pct -> onProgress(12 + (pct * 0.82f).roundToInt()) },
            )

            onProgress(95)
            // Step 3: Fast packet-copy mux of video + Lo-Fi audio into final MP4
            val audioIncluded = hasAudio && audioOnlyFile.exists() && audioOnlyFile.length() > 0L
            if (audioIncluded) {
                muxTracks(videoOnlyFile, audioOnlyFile, finalFile)
            } else {
                videoOnlyFile.copyTo(finalFile, overwrite = true)
            }

            if (cancelled.get()) throw CancellationException()
            val uri = publishVideo(finalFile, displayName)
            val seconds = ((durationMs + 500L) / 1_000L).toInt().coerceAtLeast(1)
            onProgress(100)
            Log.i(LOG_TAG, "Converted imported video $displayName duration=${seconds}s lofiAudio=$hasAudio uri=$uri")
            return ImportedVideo(uri, displayName, seconds, audioIncluded && lofiAudioEnabled, audioIncluded)
        } finally {
            videoOnlyFile.delete()
            audioOnlyFile.delete()
            finalFile.delete()
        }
    }

    private data class VideoProbe(val durationMs: Long, val effectiveWidth: Int, val effectiveHeight: Int)

    private fun probeVideo(uri: Uri): VideoProbe {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 3_000L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 640
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 480
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) VideoProbe(duration, h, w) else VideoProbe(duration, w, h)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun encode8mmVideoTrack(
        sourceUri: Uri,
        durationMs: Long,
        outWidth: Int,
        outHeight: Int,
        toyProfileAsset: String,
        styleCode: String,
        styleName: String,
        dateStampText: String?,
        frameMode: RetroFrameMode,
        lightLeakEnabled: Boolean,
        seed: Long,
        brandName: String,
        isoLabel: String,
        outputFile: File,
        onProgress: (Int) -> Unit,
    ) {
        val totalFrames = ((durationMs / 1000.0) * TARGET_FPS).roundToInt().coerceIn(2, MAX_FRAMES)
        val frameDurationUs = 1_000_000L / TARGET_FPS
        val retriever = MediaMetadataRetriever()
        var codec: MediaCodec? = null
        var inputSurface: Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        var encodedFrameIndex = 0L
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        try {
            retriever.setDataSource(context, sourceUri)
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outWidth, outHeight).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE_BPS)
                setInteger(MediaFormat.KEY_FRAME_RATE, TARGET_FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = codec.createInputSurface()
            codec.start()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val bufferInfo = MediaCodec.BufferInfo()
            var lastGoodBitmap: Bitmap? = null

            for (i in 0 until totalFrames) {
                if (cancelled.get()) throw CancellationException("8mm video import cancelled")
                val timeUs = (i.toLong() * frameDurationUs).coerceAtMost((durationMs - 10L).coerceAtLeast(0L) * 1_000L)
                val sampled = extractScaledFrame(retriever, timeUs, outWidth, outHeight)
                val sourceFrame = if (sampled != null) {
                    lastGoodBitmap?.recycle()
                    lastGoodBitmap = sampled
                    sampled
                } else {
                    lastGoodBitmap ?: continue
                }

                // Run real 5-stage physical C++ PhyToyEngine profile on this frame
                val w = sourceFrame.width
                val h = sourceFrame.height
                val pixels = IntArray(w * h)
                sourceFrame.getPixels(pixels, 0, w, 0, 0, w, h)
                val developedPixels = PhyToyCameraSession.renderArgb(
                    context = context,
                    argb8888 = pixels,
                    width = w,
                    height = h,
                    toyProfileAsset = toyProfileAsset,
                )
                val developedBitmap = Bitmap.createBitmap(developedPixels, w, h, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = inputSurface.lockCanvas(null)
                    try {
                        // Subtle 8mm mechanical gate-weave (±1px vertical micro-jitter)
                        val weaveY = (sin(i * 1.7 + 0.3) * 1.2).roundToInt()
                        val srcRect = centerCropRect(w, h, outWidth.toFloat() / outHeight.toFloat())
                        canvas.save()
                        canvas.translate(0f, weaveY.toFloat())
                        RetroFinishingRenderer.drawVideoFrame(
                            canvas = canvas,
                            outWidth = outWidth,
                            outHeight = outHeight,
                            source = developedBitmap,
                            srcRect = srcRect,
                            paint = paint,
                            frameMode = frameMode,
                            lightLeakEnabled = lightLeakEnabled,
                            dateStampText = dateStampText,
                            styleCode = styleCode,
                            styleName = styleName,
                            seed = seed,
                            frameIndex = i.toLong(),
                            brandName = brandName,
                            isoLabel = isoLabel,
                        )
                        canvas.restore()
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }
                } finally {
                    developedBitmap.recycle()
                }

                val drain = drainVideoEncoder(
                    codec = codec,
                    muxer = muxer,
                    bufferInfo = bufferInfo,
                    endOfStream = false,
                    trackIndex = trackIndex,
                    muxerStarted = muxerStarted,
                    encodedFrameIndex = encodedFrameIndex,
                    frameDurationUs = frameDurationUs,
                )
                trackIndex = drain.trackIndex
                muxerStarted = drain.muxerStarted
                encodedFrameIndex = drain.encodedFrameIndex

                onProgress(((i + 1) * 100 / totalFrames).coerceIn(1, 99))
            }

            val decodedAnyFrame = lastGoodBitmap != null
            lastGoodBitmap?.recycle()
            lastGoodBitmap = null
            check(totalFrames > 0 && decodedAnyFrame) { "No frames decoded from selected video" }
            if (cancelled.get()) throw CancellationException("8mm video import cancelled")
            codec.signalEndOfInputStream()
            val finalDrain = drainVideoEncoder(
                codec = codec,
                muxer = muxer,
                bufferInfo = bufferInfo,
                endOfStream = true,
                trackIndex = trackIndex,
                muxerStarted = muxerStarted,
                encodedFrameIndex = encodedFrameIndex,
                frameDurationUs = frameDurationUs,
            )
            muxerStarted = finalDrain.muxerStarted
            check(finalDrain.encodedFrameIndex > 0L) { "8mm video encoder produced no frames" }
        } finally {
            runCatching { retriever.release() }
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { inputSurface?.release() }
        }
    }

    private fun extractScaledFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        targetW: Int,
        targetH: Int,
    ): Bitmap? {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, targetW, targetH)
                ?: retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetW, targetH)
        } else {
            val full = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            full?.let { bmp ->
                val scale = min(targetW.toFloat() / bmp.width, targetH.toFloat() / bmp.height).coerceAtMost(1f)
                val sw = (bmp.width * scale).roundToInt().coerceAtLeast(16)
                val sh = (bmp.height * scale).roundToInt().coerceAtLeast(16)
                if (sw != bmp.width || sh != bmp.height) {
                    Bitmap.createScaledBitmap(bmp, sw, sh, true).also { if (it !== bmp) bmp.recycle() }
                } else bmp
            }
        } ?: return null
        if (raw.config == Bitmap.Config.ARGB_8888) return raw
        return raw.copy(Bitmap.Config.ARGB_8888, false).also { raw.recycle() }
    }

    private data class DrainState(val trackIndex: Int, val muxerStarted: Boolean, val encodedFrameIndex: Long)

    private fun drainVideoEncoder(
        codec: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        trackIndex: Int,
        muxerStarted: Boolean,
        encodedFrameIndex: Long,
        frameDurationUs: Long,
    ): DrainState {
        var currentTrack = trackIndex
        var started = muxerStarted
        var frameIdx = encodedFrameIndex
        val timeoutUs = if (endOfStream) 10_000L else 0L
        val deadlineMs = SystemClock.elapsedRealtime() + EOS_DRAIN_TIMEOUT_MS
        var iterations = 0
        while (true) {
            if (endOfStream && (iterations >= MAX_EOS_DRAIN_ITERATIONS || SystemClock.elapsedRealtime() > deadlineMs)) {
                throw IllegalStateException("8mm video import encoder timed out draining end-of-stream")
            }
            iterations += 1
            val idx = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!started) {
                        currentTrack = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        started = true
                    }
                }
                idx >= 0 -> {
                    val encoded = codec.getOutputBuffer(idx)
                    if (encoded != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                        bufferInfo.size > 0 && started && currentTrack >= 0
                    ) {
                        encoded.position(bufferInfo.offset)
                        encoded.limit(bufferInfo.offset + bufferInfo.size)
                        // Enforce deterministic 12.0 FPS presentation timestamps independent of CPU speed
                        bufferInfo.presentationTimeUs = frameIdx * frameDurationUs
                        muxer.writeSampleData(currentTrack, encoded, bufferInfo)
                        frameIdx += 1L
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
        return DrainState(currentTrack, started, frameIdx)
    }

    /**
     * Decodes source audio (if present), applies [LoFiAudioProcessor] DSP (if enabled),
     * or synthesizes subtle 8mm projector ambience for silent clips, then encodes to AAC-LC M4A.
     */
    private fun encodeAudioTrack(
        sourceUri: Uri,
        maxDurationUs: Long,
        lofiAudioEnabled: Boolean,
        seed: Long,
        outputM4a: File,
    ): Boolean {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, sourceUri, null)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }

            if (audioTrackIndex < 0 || inputFormat == null) {
                if (!lofiAudioEnabled) return false
                // Silent video -> synthesize cozy 8mm Super-8 projector ambience
                val sr = 44_100
                val totalSamples = ((maxDurationUs / 1_000_000.0) * sr).roundToInt().coerceIn(sr / 2, sr * 31)
                val processor = LoFiAudioProcessor(sr, seed)
                val pcm = processor.synthesizeProjectorAmbience(totalSamples)
                return encodeMonoPcmToAac(pcm, sr, outputM4a)
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return false
            val sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 48_000)
            val channels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 6)
            } else 1

            val maxMonoSamples = ((maxDurationUs / 1_000_000.0) * sampleRate).roundToInt().coerceIn(sampleRate / 2, sampleRate * 31)
            val collected = ShortArray(maxMonoSamples)
            var writtenMono = 0
            val processor = LoFiAudioProcessor(sampleRate, seed)

            val decoder = MediaCodec.createDecoderByType(mime)
            try {
                decoder.configure(inputFormat, null, null, 0)
                decoder.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var actualChannels = channels
                var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
                val decodeDeadlineMs = SystemClock.elapsedRealtime() + AUDIO_CODEC_TIMEOUT_MS

                while (!outputDone && writtenMono < maxMonoSamples) {
                    if (cancelled.get()) return false
                    if (SystemClock.elapsedRealtime() > decodeDeadlineMs) {
                        Log.w(LOG_TAG, "Audio decode timed out; continuing video-only")
                        return false
                    }
                    if (!inputDone) {
                        val inIdx = decoder.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = decoder.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            val pts = extractor.sampleTime
                            if (sampleSize < 0 || pts > maxDurationUs + 250_000L) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = decoder.dequeueOutputBuffer(info, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val fmt = decoder.outputFormat
                            if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                actualChannels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 6)
                            }
                            if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                pcmEncoding = fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                if (pcmEncoding != AudioFormat.ENCODING_PCM_16BIT &&
                                    pcmEncoding != AudioFormat.ENCODING_PCM_FLOAT
                                ) {
                                    Log.w(LOG_TAG, "Unsupported PCM encoding=$pcmEncoding; skipping audio")
                                    return false
                                }
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = decoder.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val rawShorts = when (pcmEncoding) {
                                    AudioFormat.ENCODING_PCM_FLOAT -> {
                                        val floatCount = info.size / 4
                                        val floats = FloatArray(floatCount)
                                        outBuf.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
                                        ShortArray(floatCount) { i ->
                                            (floats[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                                        }
                                    }
                                    AudioFormat.ENCODING_PCM_16BIT -> {
                                        val shortCount = info.size / 2
                                        ShortArray(shortCount).also { buf ->
                                            outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(buf)
                                        }
                                    }
                                    else -> {
                                        decoder.releaseOutputBuffer(outIdx, false)
                                        Log.w(LOG_TAG, "Unsupported PCM encoding=$pcmEncoding; skipping audio")
                                        return false
                                    }
                                }

                                val monoChunk = if (lofiAudioEnabled) {
                                    processor.processToMono(rawShorts, rawShorts.size, actualChannels)
                                } else {
                                    foldToMono(rawShorts, rawShorts.size, actualChannels)
                                }
                                val toCopy = min(monoChunk.size, maxMonoSamples - writtenMono)
                                if (toCopy > 0) {
                                    System.arraycopy(monoChunk, 0, collected, writtenMono, toCopy)
                                    writtenMono += toCopy
                                }
                            }
                            decoder.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            } finally {
                runCatching { decoder.stop() }
                runCatching { decoder.release() }
            }

            if (writtenMono < sampleRate / 10) return false
            val trimmed = if (writtenMono == collected.size) collected else collected.copyOf(writtenMono)
            return encodeMonoPcmToAac(trimmed, sampleRate, outputM4a)
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun foldToMono(input: ShortArray, count: Int, channels: Int): ShortArray {
        val ch = channels.coerceAtLeast(1)
        val frames = count / ch
        val out = ShortArray(frames)
        for (i in 0 until frames) {
            var sum = 0
            val base = i * ch
            for (c in 0 until ch) sum += input[base + c].toInt()
            out[i] = (sum / ch).coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun encodeMonoPcmToAac(pcm: ShortArray, sampleRate: Int, outputM4a: File): Boolean {
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE_BPS)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            muxer = MediaMuxer(outputM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val info = MediaCodec.BufferInfo()
            var offset = 0
            var inputDone = false
            var outputDone = false
            val encodeDeadlineMs = SystemClock.elapsedRealtime() + AUDIO_CODEC_TIMEOUT_MS
            var eosDeadlineMs = Long.MAX_VALUE

            while (!outputDone) {
                if (cancelled.get()) return false
                val now = SystemClock.elapsedRealtime()
                if (now > encodeDeadlineMs || now > eosDeadlineMs) {
                    Log.w(LOG_TAG, "AAC encode timed out; continuing video-only")
                    return false
                }
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        if (offset >= pcm.size) {
                            val ptsUs = offset.toLong() * 1_000_000L / sampleRate
                            encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                            eosDeadlineMs = SystemClock.elapsedRealtime() + EOS_DRAIN_TIMEOUT_MS
                        } else {
                            val maxShorts = inBuf.capacity() / 2
                            val count = min(maxShorts, pcm.size - offset)
                            val ptsUs = offset.toLong() * 1_000_000L / sampleRate
                            inBuf.order(ByteOrder.LITTLE_ENDIAN)
                            val sb = inBuf.asShortBuffer()
                            sb.put(pcm, offset, count)
                            encoder.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                            offset += count
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                            info.size > 0 && muxerStarted && trackIndex >= 0
                        ) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, outBuf, info)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            return muxerStarted
        } finally {
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
        }
    }

    private fun muxTracks(videoFile: File, audioFile: File, outFile: File) {
        val vExtractor = MediaExtractor()
        val aExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        try {
            vExtractor.setDataSource(videoFile.absolutePath)
            aExtractor.setDataSource(audioFile.absolutePath)
            vExtractor.selectTrack(0)
            aExtractor.selectTrack(0)
            val vFormat = vExtractor.getTrackFormat(0)
            val aFormat = aExtractor.getTrackFormat(0)

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val vTrack = muxer.addTrack(vFormat)
            val aTrack = muxer.addTrack(aFormat)
            muxer.start()
            started = true

            val buffer = ByteBuffer.allocateDirect(512 * 1024)
            val info = MediaCodec.BufferInfo()
            var maxVideoPts = 0L

            while (true) {
                val size = vExtractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = vExtractor.sampleTime.coerceAtLeast(0L)
                info.flags = extractorFlagsToCodecFlags(vExtractor.sampleFlags)
                maxVideoPts = maxOf(maxVideoPts, info.presentationTimeUs)
                muxer.writeSampleData(vTrack, buffer, info)
                vExtractor.advance()
            }

            val audioLimitUs = maxVideoPts + 120_000L
            while (true) {
                val size = aExtractor.readSampleData(buffer, 0)
                if (size < 0) break
                val pts = aExtractor.sampleTime.coerceAtLeast(0L)
                if (pts > audioLimitUs) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = pts
                info.flags = extractorFlagsToCodecFlags(aExtractor.sampleFlags)
                muxer.writeSampleData(aTrack, buffer, info)
                aExtractor.advance()
            }
        } finally {
            runCatching { vExtractor.release() }
            runCatching { aExtractor.release() }
            runCatching { if (started) muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun extractorFlagsToCodecFlags(sampleFlags: Int): Int {
        var flags = 0
        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        return flags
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
            "MediaStore rejected imported 8mm video"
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
                ) == 1) { "Unable to publish imported 8mm video" }
            }
            return uri
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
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
                if (file.isFile && file.lastModified() < cutoff &&
                    (file.name.startsWith("tmp_vid_") || file.name.startsWith("tmp_aud_") || file.name.startsWith("PT_8MM_"))
                ) {
                    file.delete()
                }
            }
        }
    }

    companion object {
        private const val LOG_TAG = "PhyToy8mmImporter"
        private const val ALBUM_NAME = "PhyToy"
        private const val TARGET_FPS = 12
        private const val MAX_DURATION_MS = 30_000L
        private const val MAX_FRAMES = 360
        private const val VIDEO_BITRATE_BPS = 1_600_000
        private const val AUDIO_BITRATE_BPS = 64_000
        private const val EOS_DRAIN_TIMEOUT_MS = 3_000L
        private const val MAX_EOS_DRAIN_ITERATIONS = 300
        private const val AUDIO_CODEC_TIMEOUT_MS = 15_000L
        private const val STALE_CACHE_TTL_MS = 60L * 60L * 1_000L
    }
}
