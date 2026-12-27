package com.team.phytoy.camera

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Applies vintage optical Light Leaks and collectible social-ready Retro Frames
 * (35mm Film Sprockets, Polaroid Instant Border, Early-2000s CCD Viewfinder HUD)
 * onto still photos and 8mm video frames.
 */
internal object RetroFinishingRenderer {

    private val lcdTilePaints = ConcurrentHashMap<Int, Paint>()

    /** Returns true for toy cameras equipped with the classic Harinezumi LCD pixel-grid aesthetic. */
    fun hasLcdGrid(styleCode: String): Boolean =
        CameraStyle.entries.any { it.shortCode == styleCode && it.sensorGrid != null }

    /** Computes resolution-proportional LCD cell pitch (~135 cells across the short edge). */
    fun lcdGridPitch(width: Int, height: Int): Int {
        val minDim = min(width, height).coerceAtLeast(1)
        return (minDim / 135f).roundToInt().coerceIn(4, 20)
    }

    /**
     * Draws a resolution-proportional vintage LCD subpixel grid directly onto [canvas].
     * Shared by live viewfinder [LcdMask], captured stills, imported photos, and 8mm videos
     * so preview and saved output match in grid density and look.
     */
    fun drawLcdGrid(canvas: Canvas, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val pitch = lcdGridPitch(width, height)
        val paint = lcdTilePaints.getOrPut(pitch) {
            val line = max(1, (pitch / 6f).roundToInt())
            val tile = Bitmap.createBitmap(pitch, pitch, Bitmap.Config.ARGB_8888)
            for (i in 0 until pitch) {
                for (t in 0 until line) {
                    tile.setPixel(t, i, 0x1E081817)
                    tile.setPixel(i, t, 0x2E071614)
                }
            }
            Paint().apply {
                shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            }
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    /** Derives the uppercase short imprint wordmark from the flavor's software name (e.g. ToviCam -> TOVI, Pomi Camera -> POMI). */
    fun resolveBrandWordmark(softwareName: String = BuildConfig.PHOTO_SOFTWARE_NAME): String {
        val firstWord = softwareName.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        val stripped = when {
            firstWord.length > 6 && firstWord.endsWith("Camera", ignoreCase = true) -> firstWord.dropLast(6)
            firstWord.length > 3 && firstWord.endsWith("Cam", ignoreCase = true) -> firstWord.dropLast(3)
            else -> firstWord
        }
        return stripped.uppercase(Locale.US).ifBlank { "FILM" }
    }

    /**
     * Draws an optical film-door light leak onto [canvas] using SCREEN blending so highlights
     * bloom warmly without muddying shadows. [phase] allows subtle organic motion across 8mm frames.
     */
    fun drawLightLeak(canvas: Canvas, width: Int, height: Int, seed: Long, phase: Float = 0f) {
        if (width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val variant = abs((seed xor (seed ushr 17)).toInt()) % 4
        val drift = sin(phase.toDouble()).toFloat() * 0.04f
        val screenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        }

        when (variant) {
            0 -> {
                // Classic left-edge crimson-to-amber film door leak
                val edgeW = w * (0.34f + drift)
                screenPaint.shader = LinearGradient(
                    0f, 0f, edgeW, h * 0.14f,
                    intArrayOf(0xD6FF2A14.toInt(), 0xAAFF7A18.toInt(), 0x38FFD060, 0x00FFAA20),
                    floatArrayOf(0f, 0.34f, 0.70f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, edgeW * 1.15f, h, screenPaint)

                // Secondary warm orange hotspot near top-left
                val cx = w * 0.08f
                val cy = h * (0.28f + drift * 0.6f)
                val r = max(w, h) * 0.42f
                screenPaint.shader = RadialGradient(
                    cx, cy, r,
                    intArrayOf(0x88FF9E2C.toInt(), 0x30FF4E1A, 0x00FF2A14),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, screenPaint)
            }
            1 -> {
                // Right-side golden-orange vertical streak + lower corner burn
                val startX = w * (0.64f - drift)
                screenPaint.shader = LinearGradient(
                    w, h * 0.1f, startX, h * 0.25f,
                    intArrayOf(0xD0FF4810.toInt(), 0x99FFA028.toInt(), 0x2AFFD878, 0x00FFA020),
                    floatArrayOf(0f, 0.36f, 0.72f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(startX * 0.9f, 0f, w, h, screenPaint)

                val cx = w * 0.88f
                val cy = h * (0.76f - drift * 0.5f)
                val r = max(w, h) * 0.46f
                screenPaint.shader = RadialGradient(
                    cx, cy, r,
                    intArrayOf(0x90FF5820.toInt(), 0x34FFB440, 0x00FF6020),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, screenPaint)
            }
            2 -> {
                // Diagonal peach-magenta sunset corner flare
                val cx = w * (0.14f + drift * 0.4f)
                val cy = h * 0.86f
                val r = max(w, h) * 0.58f
                screenPaint.shader = RadialGradient(
                    cx, cy, r,
                    intArrayOf(0xC8FF3A52.toInt(), 0x7AFF8A30, 0x26FFCF70, 0x00FF4020),
                    floatArrayOf(0f, 0.36f, 0.68f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, screenPaint)

                // Soft opposing top-right amber whisper
                screenPaint.shader = RadialGradient(
                    w * 0.92f, h * 0.12f, max(w, h) * 0.34f,
                    intArrayOf(0x64FFB840, 0x00FF8020),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, screenPaint)
            }
            else -> {
                // Dual film-back edge bleed (subtle warm red top-left + amber bottom-right)
                screenPaint.shader = LinearGradient(
                    0f, 0f, w * 0.28f, 0f,
                    intArrayOf(0xB8FF3018.toInt(), 0x58FF8C24, 0x00FF8020),
                    floatArrayOf(0f, 0.48f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w * 0.32f, h, screenPaint)

                screenPaint.shader = RadialGradient(
                    w * 0.86f, h * (0.42f + drift), max(w, h) * 0.44f,
                    intArrayOf(0x8CFF6A1E.toInt(), 0x38FFBE4A, 0x00FF7020),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, screenPaint)
            }
        }
    }

    /**
     * Applies optional light leak, glowing quartz date stamp, and retro border frame to [source].
     * Always returns a bitmap ready to save; may return [source] unmodified if all effects are off.
     */
    fun applyToBitmap(
        source: Bitmap,
        frameMode: RetroFrameMode,
        lightLeakEnabled: Boolean,
        dateStampMode: DateStampMode,
        styleCode: String,
        styleName: String,
        capturedAtMillis: Long,
        brandName: String = resolveBrandWordmark(),
        isoLabel: String = "ISO 200",
        lcdGridEnabled: Boolean = hasLcdGrid(styleCode),
    ): Bitmap {
        val stampText = DateStampRenderer.formatStamp(dateStampMode, capturedAtMillis)
        if (frameMode == RetroFrameMode.NONE && !lightLeakEnabled && !lcdGridEnabled && stampText == null) {
            return source
        }

        // Render LCD pixel grid, light leak, and date stamp onto the exposed image area in the exact preview order.
        val exposed = if (lcdGridEnabled || lightLeakEnabled || stampText != null) {
            val copy = source.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = Canvas(copy)
            if (lcdGridEnabled) {
                drawLcdGrid(canvas, copy.width, copy.height)
            }
            if (lightLeakEnabled) {
                drawLightLeak(canvas, copy.width, copy.height, capturedAtMillis)
            }
            if (stampText != null) {
                DateStampRenderer.drawOnCanvas(canvas, copy.width, copy.height, stampText)
            }
            copy
        } else {
            source
        }

        if (frameMode == RetroFrameMode.NONE) return exposed

        val framed = when (frameMode) {
            RetroFrameMode.NONE -> exposed
            RetroFrameMode.FILM_35MM -> wrap35mmFilmFrame(exposed, styleCode, capturedAtMillis, brandName)
            RetroFrameMode.POLAROID -> wrapPolaroidFrame(exposed, styleName, capturedAtMillis, brandName)
            RetroFrameMode.CCD_VIEWFINDER -> wrapCcdViewfinderFrame(exposed, styleCode, styleName, isoLabel)
        }
        if (exposed !== source && framed !== exposed) {
            exposed.recycle()
        }
        return framed
    }

    /**
     * Renders a single processed video frame onto a fixed-size [canvas] (e.g. 480x640 or 640x480),
     * cleanly inset inside the selected [frameMode], with optional light leak & date stamp.
     */
    fun drawVideoFrame(
        canvas: Canvas,
        outWidth: Int,
        outHeight: Int,
        source: Bitmap,
        srcRect: Rect,
        paint: Paint,
        frameMode: RetroFrameMode,
        lightLeakEnabled: Boolean,
        dateStampText: String?,
        styleCode: String,
        styleName: String,
        seed: Long,
        frameIndex: Long,
        brandName: String = resolveBrandWordmark(),
        isoLabel: String = "ISO 200",
        lcdGridEnabled: Boolean = hasLcdGrid(styleCode),
    ) {
        val phase = frameIndex * 0.14f
        when (frameMode) {
            RetroFrameMode.NONE -> {
                val dst = Rect(0, 0, outWidth, outHeight)
                canvas.drawBitmap(source, srcRect, dst, paint)
                if (lcdGridEnabled) drawLcdGrid(canvas, outWidth, outHeight)
                if (lightLeakEnabled) drawLightLeak(canvas, outWidth, outHeight, seed, phase)
                if (dateStampText != null) DateStampRenderer.drawOnCanvas(canvas, outWidth, outHeight, dateStampText)
            }
            RetroFrameMode.FILM_35MM -> {
                canvas.drawColor(0xFF0A0A0B.toInt())
                val landscape = outWidth > outHeight
                val rail = (min(outWidth, outHeight) * 0.115f).roundToInt().coerceAtLeast(36)
                val gap = (min(outWidth, outHeight) * 0.025f).roundToInt()
                val inner = if (landscape) {
                    Rect(gap, rail, outWidth - gap, outHeight - rail)
                } else {
                    Rect(rail, gap, outWidth - rail, outHeight - gap)
                }
                val save = canvas.save()
                canvas.clipRect(inner)
                canvas.drawBitmap(source, srcRect, inner, paint)
                if (lcdGridEnabled || lightLeakEnabled) {
                    canvas.translate(inner.left.toFloat(), inner.top.toFloat())
                    if (lcdGridEnabled) drawLcdGrid(canvas, inner.width(), inner.height())
                    if (lightLeakEnabled) drawLightLeak(canvas, inner.width(), inner.height(), seed, phase)
                }
                canvas.restoreToCount(save)
                if (dateStampText != null) {
                    val stampSave = canvas.save()
                    canvas.translate(inner.left.toFloat(), inner.top.toFloat())
                    DateStampRenderer.drawOnCanvas(canvas, inner.width(), inner.height(), dateStampText)
                    canvas.restoreToCount(stampSave)
                }
                if (landscape) {
                    draw35mmHorizontalRails(canvas, outWidth, outHeight, rail, styleCode, seed, brandName)
                } else {
                    draw35mmSideRails(canvas, outWidth, outHeight, rail, styleCode, seed, brandName)
                }
            }
            RetroFrameMode.POLAROID -> {
                canvas.drawColor(0xFFF3EFE6.toInt())
                val side = (outWidth * 0.065f).roundToInt().coerceAtLeast(20)
                val top = (outHeight * 0.055f).roundToInt().coerceAtLeast(24)
                val bottom = (outHeight * 0.185f).roundToInt().coerceAtLeast(72)
                val inner = Rect(side, top, outWidth - side, outHeight - bottom)
                val save = canvas.save()
                canvas.clipRect(inner)
                canvas.drawBitmap(source, srcRect, inner, paint)
                if (lcdGridEnabled || lightLeakEnabled) {
                    canvas.translate(inner.left.toFloat(), inner.top.toFloat())
                    if (lcdGridEnabled) drawLcdGrid(canvas, inner.width(), inner.height())
                    if (lightLeakEnabled) drawLightLeak(canvas, inner.width(), inner.height(), seed, phase)
                }
                canvas.restoreToCount(save)
                if (dateStampText != null) {
                    val stampSave = canvas.save()
                    canvas.translate(inner.left.toFloat(), inner.top.toFloat())
                    DateStampRenderer.drawOnCanvas(canvas, inner.width(), inner.height(), dateStampText)
                    canvas.restoreToCount(stampSave)
                }
                drawPolaroidDecor(canvas, outWidth, outHeight, inner, styleName, brandName)
            }
            RetroFrameMode.CCD_VIEWFINDER -> {
                canvas.drawColor(0xFF07080A.toInt())
                val bezel = (min(outWidth, outHeight) * 0.032f).roundToInt().coerceAtLeast(10)
                val inner = Rect(bezel, bezel, outWidth - bezel, outHeight - bezel)
                val save = canvas.save()
                canvas.clipRect(inner)
                canvas.drawBitmap(source, srcRect, inner, paint)
                if (lcdGridEnabled || lightLeakEnabled) {
                    canvas.translate(inner.left.toFloat(), inner.top.toFloat())
                    if (lcdGridEnabled) drawLcdGrid(canvas, inner.width(), inner.height())
                    if (lightLeakEnabled) drawLightLeak(canvas, inner.width(), inner.height(), seed, phase)
                }
                canvas.restoreToCount(save)
                if (dateStampText != null) {
                    val stampSave = canvas.save()
                    canvas.translate(inner.left.toFloat(), inner.top.toFloat())
                    DateStampRenderer.drawOnCanvas(canvas, inner.width(), inner.height(), dateStampText)
                    canvas.restoreToCount(stampSave)
                }
                drawCcdHudOverlay(canvas, inner, styleCode, styleName, isVideo = true, frameIndex = frameIndex, isoLabel = isoLabel)
            }
        }
    }

    private fun drawLightLeakPreview(canvas: Canvas, inner: Rect) {
        if (inner.width() <= 0 || inner.height() <= 0) return
        val save = canvas.save()
        canvas.clipRect(inner)
        val leakW = inner.width() * 0.24f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
            shader = LinearGradient(
                inner.left.toFloat(), inner.top.toFloat(),
                inner.left + leakW, inner.top + inner.height() * 0.12f,
                intArrayOf(0x66FF4E14, 0x33FF982C, 0x00FF5818),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(inner.left.toFloat(), inner.top.toFloat(), inner.left + leakW * 1.15f, inner.bottom.toFloat(), paint)
        canvas.restoreToCount(save)
    }

    /** Subtle viewfinder preview overlay so the user sees the active frame & date stamp before pressing shutter. */
    fun drawLivePreviewOverlay(
        canvas: Canvas,
        width: Int,
        height: Int,
        frameMode: RetroFrameMode,
        lightLeakEnabled: Boolean,
        dateStampMode: DateStampMode = DateStampMode.OFF,
        styleCode: String,
        styleName: String,
        brandName: String = resolveBrandWordmark(),
        isoLabel: String = "ISO 200",
    ) {
        if (width <= 0 || height <= 0) return
        val stampText = DateStampRenderer.formatStamp(dateStampMode)
        when (frameMode) {
            RetroFrameMode.NONE -> {
                val inner = Rect(0, 0, width, height)
                if (lightLeakEnabled) drawLightLeakPreview(canvas, inner)
                if (stampText != null) {
                    DateStampRenderer.drawLivePreviewOnCanvas(canvas, width, height, stampText)
                }
            }
            RetroFrameMode.FILM_35MM -> {
                val landscape = width > height
                val rail = (min(width, height) * 0.105f).roundToInt().coerceAtLeast(24)
                val railPaint = Paint().apply { color = 0xCC0A0A0B.toInt() }
                val inner = if (landscape) {
                    canvas.drawRect(0f, 0f, width.toFloat(), rail.toFloat(), railPaint)
                    canvas.drawRect(0f, (height - rail).toFloat(), width.toFloat(), height.toFloat(), railPaint)
                    draw35mmHorizontalRails(canvas, width, height, rail, styleCode, 24L, brandName)
                    Rect(0, rail, width, (height - rail).coerceAtLeast(rail + 1))
                } else {
                    canvas.drawRect(0f, 0f, rail.toFloat(), height.toFloat(), railPaint)
                    canvas.drawRect((width - rail).toFloat(), 0f, width.toFloat(), height.toFloat(), railPaint)
                    draw35mmSideRails(canvas, width, height, rail, styleCode, 24L, brandName)
                    Rect(rail, 0, (width - rail).coerceAtLeast(rail + 1), height)
                }
                if (lightLeakEnabled) drawLightLeakPreview(canvas, inner)
                if (stampText != null) {
                    val save = canvas.save()
                    canvas.translate(inner.left.toFloat(), inner.top.toFloat())
                    DateStampRenderer.drawLivePreviewOnCanvas(canvas, inner.width().coerceAtLeast(1), inner.height().coerceAtLeast(1), stampText)
                    canvas.restoreToCount(save)
                }
            }
            RetroFrameMode.POLAROID -> {
                val minDim = min(width, height)
                val side = (minDim * 0.062f).roundToInt().coerceAtLeast(14)
                val top = (minDim * 0.062f).roundToInt().coerceAtLeast(16)
                val bottom = (height * 0.165f).roundToInt().coerceAtLeast((side * 2.6f).roundToInt())
                val paper = Paint().apply { color = 0xDDF3EFE6.toInt() }
                canvas.drawRect(0f, 0f, width.toFloat(), top.toFloat(), paper)
                canvas.drawRect(0f, 0f, side.toFloat(), height.toFloat(), paper)
                canvas.drawRect((width - side).toFloat(), 0f, width.toFloat(), height.toFloat(), paper)
                canvas.drawRect(0f, (height - bottom).toFloat(), width.toFloat(), height.toFloat(), paper)
                val inner = Rect(side, top, (width - side).coerceAtLeast(side + 1), (height - bottom).coerceAtLeast(top + 1))
                if (lightLeakEnabled) drawLightLeakPreview(canvas, inner)
                if (stampText != null) {
                    val save = canvas.save()
                    canvas.translate(inner.left.toFloat(), inner.top.toFloat())
                    DateStampRenderer.drawLivePreviewOnCanvas(canvas, inner.width().coerceAtLeast(1), inner.height().coerceAtLeast(1), stampText)
                    canvas.restoreToCount(save)
                }
                drawPolaroidDecor(canvas, width, height, inner, styleName, brandName)
            }
            RetroFrameMode.CCD_VIEWFINDER -> {
                val pad = (min(width, height) * 0.025f).roundToInt().coerceAtLeast(8)
                val inner = Rect(pad, pad, (width - pad).coerceAtLeast(pad + 1), (height - pad).coerceAtLeast(pad + 1))
                if (lightLeakEnabled) drawLightLeakPreview(canvas, inner)
                if (stampText != null) {
                    val save = canvas.save()
                    canvas.translate(inner.left.toFloat(), inner.top.toFloat())
                    DateStampRenderer.drawLivePreviewOnCanvas(canvas, inner.width().coerceAtLeast(1), inner.height().coerceAtLeast(1), stampText)
                    canvas.restoreToCount(save)
                }
                drawCcdHudOverlay(canvas, inner, styleCode, styleName, isVideo = false, frameIndex = 0L, isoLabel = isoLabel)
            }
        }
    }

    private fun wrap35mmFilmFrame(source: Bitmap, styleCode: String, seed: Long, brandName: String): Bitmap {
        val portrait = source.height >= source.width
        val rail = (min(source.width, source.height) * 0.135f).roundToInt().coerceAtLeast(42)
        val gap = (rail * 0.24f).roundToInt().coerceAtLeast(10)
        val outW = if (portrait) source.width + rail * 2 else source.width + gap * 2
        val outH = if (portrait) source.height + gap * 2 else source.height + rail * 2
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(0xFF0A0A0B.toInt())

        if (portrait) {
            canvas.drawBitmap(source, rail.toFloat(), gap.toFloat(), null)
            // Subtle warm film gate border
            val gatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(2f, rail * 0.03f)
                color = 0x552A2622
            }
            canvas.drawRect(rail.toFloat(), gap.toFloat(), (rail + source.width).toFloat(), (gap + source.height).toFloat(), gatePaint)
            draw35mmSideRails(canvas, outW, outH, rail, styleCode, seed, brandName)
        } else {
            canvas.drawBitmap(source, gap.toFloat(), rail.toFloat(), null)
            draw35mmHorizontalRails(canvas, outW, outH, rail, styleCode, seed, brandName)
        }
        return out
    }

    private fun draw35mmSideRails(canvas: Canvas, outW: Int, outH: Int, rail: Int, styleCode: String, seed: Long, brandName: String) {
        val holeW = rail * 0.44f
        val holeH = holeW * 1.38f
        val pitch = holeH * 1.92f
        val corner = holeW * 0.22f
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF0EDE6.toInt() }
        val holeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, rail * 0.025f)
            color = 0x66403B34
        }
        val leftX = (rail - holeW) * 0.5f
        val rightX = outW - rail + (rail - holeW) * 0.5f
        var y = pitch * 0.35f
        while (y + holeH < outH - pitch * 0.15f) {
            val leftRect = RectF(leftX, y, leftX + holeW, y + holeH)
            val rightRect = RectF(rightX, y, rightX + holeW, y + holeH)
            canvas.drawRoundRect(leftRect, corner, corner, holePaint)
            canvas.drawRoundRect(leftRect, corner, corner, holeBorder)
            canvas.drawRoundRect(rightRect, corner, corner, holePaint)
            canvas.drawRoundRect(rightRect, corner, corner, holeBorder)
            y += pitch
        }

        // Amber-gold vertical film edge markings
        val frameNo = (abs((seed % 36L).toInt()) + 1)
        val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE6F5A623.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = (rail * 0.19f).coerceAtLeast(8f)
            textAlign = Paint.Align.CENTER
        }
        val leftMarkX = rail * 0.16f
        val rightMarkX = outW - rail * 0.16f

        val saveL = canvas.save()
        canvas.rotate(-90f, leftMarkX, outH * 0.5f)
        canvas.drawText("$brandName 400   $styleCode   SAFETY FILM", leftMarkX, outH * 0.5f + markPaint.textSize * 0.35f, markPaint)
        canvas.restoreToCount(saveL)

        val saveR = canvas.save()
        canvas.rotate(90f, rightMarkX, outH * 0.5f)
        canvas.drawText("▶ ${frameNo}A      ${frameNo + 1}      $brandName CAM", rightMarkX, outH * 0.5f + markPaint.textSize * 0.35f, markPaint)
        canvas.restoreToCount(saveR)
    }

    private fun draw35mmHorizontalRails(canvas: Canvas, outW: Int, outH: Int, rail: Int, styleCode: String, seed: Long, brandName: String) {
        val holeH = rail * 0.44f
        val holeW = holeH * 1.38f
        val pitch = holeW * 1.92f
        val corner = holeH * 0.22f
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF0EDE6.toInt() }
        val topY = (rail - holeH) * 0.5f
        val bottomY = outH - rail + (rail - holeH) * 0.5f
        var x = pitch * 0.35f
        while (x + holeW < outW - pitch * 0.15f) {
            canvas.drawRoundRect(RectF(x, topY, x + holeW, topY + holeH), corner, corner, holePaint)
            canvas.drawRoundRect(RectF(x, bottomY, x + holeW, bottomY + holeH), corner, corner, holePaint)
            x += pitch
        }
        val frameNo = (abs((seed % 36L).toInt()) + 1)
        val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE6F5A623.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = (rail * 0.19f).coerceAtLeast(8f)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("$brandName 400   $styleCode   SAFETY FILM", outW * 0.5f, rail * 0.22f, markPaint)
        canvas.drawText("▶ ${frameNo}A      ${frameNo + 1}      $brandName CAM", outW * 0.5f, outH - rail * 0.08f, markPaint)
    }

    private fun wrapPolaroidFrame(source: Bitmap, styleName: String, seed: Long, brandName: String): Bitmap {
        val side = (source.width * 0.068f).roundToInt().coerceAtLeast(24)
        val top = (source.width * 0.072f).roundToInt().coerceAtLeast(26)
        val chin = (source.height * 0.21f).roundToInt().coerceAtLeast((side * 3.1f).roundToInt())
        val outW = source.width + side * 2
        val outH = source.height + top + chin
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // Subtle warm instant-paper gradient
        val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, outW.toFloat(), outH.toFloat(),
                intArrayOf(0xFFF7F4EC.toInt(), 0xFFF0ECE1.toInt(), 0xFFE9E4D7.toInt()),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), paperPaint)
        val inner = Rect(side, top, side + source.width, top + source.height)
        canvas.drawBitmap(source, null, inner, null)
        drawPolaroidDecor(canvas, outW, outH, inner, styleName, brandName)
        return out
    }

    private fun drawPolaroidDecor(canvas: Canvas, outW: Int, outH: Int, inner: Rect, styleName: String, brandName: String) {
        // Delicate recessed inner border shadow around photo window
        val frameStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(2f, outW * 0.003f)
            color = 0x32000000
        }
        canvas.drawRect(inner, frameStroke)

        val chinTop = inner.bottom.toFloat()
        val chinHeight = (outH - inner.bottom).toFloat()
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF47443E.toInt()
            typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
            textSize = (chinHeight * 0.23f).coerceIn(12f, outW * 0.042f)
            textAlign = Paint.Align.LEFT
            letterSpacing = 0.05f
        }
        val captionY = chinTop + chinHeight * 0.56f
        canvas.drawText(styleName, inner.left.toFloat(), captionY, labelPaint)

        val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8C867B.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = (chinHeight * 0.16f).coerceIn(10f, outW * 0.028f)
            textAlign = Paint.Align.RIGHT
            letterSpacing = 0.08f
        }
        // Keep the instant-film chin brand imprint clean; quartz date stamps render once inside the photo frame.
        canvas.drawText("$brandName INSTANT", inner.right.toFloat(), captionY, rightPaint)
    }

    private fun wrapCcdViewfinderFrame(source: Bitmap, styleCode: String, styleName: String, isoLabel: String): Bitmap {
        val bezel = (min(source.width, source.height) * 0.036f).roundToInt().coerceAtLeast(16)
        val outW = source.width + bezel * 2
        val outH = source.height + bezel * 2
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(0xFF07080A.toInt())
        val inner = Rect(bezel, bezel, bezel + source.width, bezel + source.height)
        canvas.drawBitmap(source, null, inner, null)
        drawCcdHudOverlay(canvas, inner, styleCode, styleName, isVideo = false, frameIndex = 0L, isoLabel = isoLabel)
        return out
    }

    private fun drawCcdHudOverlay(
        canvas: Canvas,
        inner: Rect,
        styleCode: String,
        styleName: String,
        isVideo: Boolean,
        frameIndex: Long,
        isoLabel: String = "ISO 200",
    ) {
        val w = inner.width().toFloat()
        val h = inner.height().toFloat()
        val minDim = min(w, h)
        val pad = minDim * 0.048f
        val arm = minDim * 0.065f
        val stroke = max(2f, minDim * 0.0045f)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x80000000.toInt()
            style = Paint.Style.STROKE
            strokeWidth = stroke + 2f
            strokeCap = Paint.Cap.SQUARE
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xEBF2F7F4.toInt()
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.SQUARE
        }

        // 4 corner viewfinder brackets
        val l = inner.left + pad
        val t = inner.top + pad
        val r = inner.right - pad
        val b = inner.bottom - pad
        val brackets = Path().apply {
            moveTo(l, t + arm); lineTo(l, t); lineTo(l + arm, t)
            moveTo(r - arm, t); lineTo(r, t); lineTo(r, t + arm)
            moveTo(l, b - arm); lineTo(l, b); lineTo(l + arm, b)
            moveTo(r - arm, b); lineTo(r, b); lineTo(r, b - arm)
        }
        canvas.drawPath(brackets, shadowPaint)
        canvas.drawPath(brackets, linePaint)

        // Subtle center AF focus box
        val cx = inner.exactCenterX()
        val cy = inner.exactCenterY()
        val boxW = minDim * 0.14f
        val boxH = minDim * 0.10f
        val afCorner = minDim * 0.025f
        val afPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xB862F28B.toInt()
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, stroke * 0.8f)
        }
        val afPath = Path().apply {
            moveTo(cx - boxW / 2, cy - boxH / 2 + afCorner); lineTo(cx - boxW / 2, cy - boxH / 2); lineTo(cx - boxW / 2 + afCorner, cy - boxH / 2)
            moveTo(cx + boxW / 2 - afCorner, cy - boxH / 2); lineTo(cx + boxW / 2, cy - boxH / 2); lineTo(cx + boxW / 2, cy - boxH / 2 + afCorner)
            moveTo(cx - boxW / 2, cy + boxH / 2 - afCorner); lineTo(cx - boxW / 2, cy + boxH / 2); lineTo(cx - boxW / 2 + afCorner, cy + boxH / 2)
            moveTo(cx + boxW / 2 - afCorner, cy + boxH / 2); lineTo(cx + boxW / 2, cy + boxH / 2); lineTo(cx + boxW / 2, cy + boxH / 2 - afCorner)
        }
        canvas.drawPath(afPath, afPaint)

        // Top-left REC/AUTO telemetry + Top-right green LCD battery icon
        val textSize = (minDim * 0.036f).coerceAtLeast(11f)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xF0FFFFFF.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            this.textSize = textSize
            setShadowLayer(max(2f, textSize * 0.15f), 0f, 1f, 0xCC000000.toInt())
        }
        val hudTopY = t + pad * 0.35f + textSize
        if (isVideo) {
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if ((frameIndex / 6L) % 2L == 0L) 0xFFFF382E.toInt() else 0x77FF382E
            }
            val dotR = textSize * 0.34f
            canvas.drawCircle(l + pad * 0.55f + dotR, hudTopY - textSize * 0.34f, dotR, dotPaint)
            canvas.drawText("REC  8MM", l + pad * 0.55f + dotR * 3f, hudTopY, textPaint)
        } else {
            canvas.drawText("[P]  $styleCode", l + pad * 0.45f, hudTopY, textPaint)
        }

        // Green retro CCD battery icon top-right
        val batW = textSize * 1.85f
        val batH = textSize * 0.92f
        val batR = r - pad * 0.45f
        val batT = hudTopY - batH * 0.88f
        val batRect = RectF(batR - batW, batT, batR, batT + batH)
        val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF64E878.toInt()
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, stroke * 0.75f)
        }
        canvas.drawRect(batRect, greenPaint)
        greenPaint.style = Paint.Style.FILL
        canvas.drawRect(batR, batT + batH * 0.25f, batR + batW * 0.12f, batT + batH * 0.75f, greenPaint)
        val cellGap = max(1.5f, batW * 0.08f)
        val cellW = (batW - cellGap * 4) / 3f
        for (i in 0 until 3) {
            val cx0 = batRect.left + cellGap + i * (cellW + cellGap)
            canvas.drawRect(cx0, batRect.top + cellGap, cx0 + cellW, batRect.bottom - cellGap, greenPaint)
        }

        // Bottom-left camera readout (ellipsized so square/480x640 frames never collide with bottom-right date stamp)
        val bottomPaint = TextPaint(textPaint).apply {
            this.textSize = textSize * 0.84f
            color = 0xDDFFE082.toInt()
        }
        val maxReadoutWidth = ((r - l) - pad).coerceAtLeast(0f) * 0.56f
        val readout = TextUtils.ellipsize(
            "$styleName  $isoLabel",
            bottomPaint,
            maxReadoutWidth,
            TextUtils.TruncateAt.END,
        ).toString()
        canvas.drawText(readout, l + pad * 0.45f, b - pad * 0.38f, bottomPaint)
    }
}
