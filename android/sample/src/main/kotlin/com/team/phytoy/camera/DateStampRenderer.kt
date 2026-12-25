package com.team.phytoy.camera

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import java.util.Calendar
import java.util.Locale

/**
 * Draws an authentic 1990s/Y2K glowing quartz-date timestamp (e.g. `'98 12 15`)
 * onto rendered still photos and 8mm video frames.
 */
internal object DateStampRenderer {
    fun formatStamp(mode: DateStampMode, timestampMillis: Long = System.currentTimeMillis()): String? {
        if (mode == DateStampMode.OFF) return null
        val cal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
        val year = (mode.yearOverride ?: cal.get(Calendar.YEAR)) % 100
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "'%02d %02d %02d", year, month, day)
    }

    fun applyToBitmap(bitmap: Bitmap, mode: DateStampMode, timestampMillis: Long = System.currentTimeMillis()): Bitmap {
        val text = formatStamp(mode, timestampMillis) ?: return bitmap
        val target = if (bitmap.isMutable) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(target)
        drawOnCanvas(canvas, target.width, target.height, text)
        return target
    }

    fun drawOnCanvas(canvas: Canvas, width: Int, height: Int, text: String) {
        val shortEdge = minOf(width, height).toFloat().coerceAtLeast(120f)
        val textSize = shortEdge * 0.044f
        val marginX = shortEdge * 0.055f
        val marginY = shortEdge * 0.052f

        val typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        // Outer warm LED halation glow
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textSize = textSize
            letterSpacing = 0.08f
            textAlign = Paint.Align.RIGHT
            color = 0xCCFF5A14.toInt()
            maskFilter = BlurMaskFilter((textSize * 0.24f).coerceAtLeast(1.5f), BlurMaskFilter.Blur.NORMAL)
        }
        // Inner bright amber-orange quartz core
        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textSize = textSize
            letterSpacing = 0.08f
            textAlign = Paint.Align.RIGHT
            color = 0xFFFF9E3D.toInt()
            setShadowLayer(textSize * 0.14f, 0f, 0f, 0xE6FF4800.toInt())
        }
        val x = width - marginX
        val y = height - marginY
        canvas.drawText(text, x, y, glowPaint)
        canvas.drawText(text, x, y, corePaint)
    }

    /** Hardware-accelerated live viewfinder quartz stamp (no BlurMaskFilter software fallback). */
    fun drawLivePreviewOnCanvas(canvas: Canvas, width: Int, height: Int, text: String) {
        if (width <= 0 || height <= 0) return
        val shortEdge = minOf(width, height).toFloat().coerceAtLeast(120f)
        val textSize = shortEdge * 0.044f
        val marginX = shortEdge * 0.055f
        val marginY = shortEdge * 0.052f
        val typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        val x = width - marginX
        val y = height - marginY

        val outerHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textSize = textSize
            letterSpacing = 0.08f
            textAlign = Paint.Align.RIGHT
            style = Paint.Style.STROKE
            strokeWidth = (textSize * 0.24f).coerceAtLeast(2f)
            strokeJoin = Paint.Join.ROUND
            color = 0x55FF4500
        }
        val midHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textSize = textSize
            letterSpacing = 0.08f
            textAlign = Paint.Align.RIGHT
            style = Paint.Style.STROKE
            strokeWidth = (textSize * 0.11f).coerceAtLeast(1.2f)
            strokeJoin = Paint.Join.ROUND
            color = 0x99FF6A1A.toInt()
        }
        val core = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textSize = textSize
            letterSpacing = 0.08f
            textAlign = Paint.Align.RIGHT
            color = 0xFFFFA844.toInt()
        }
        canvas.drawText(text, x, y, outerHalo)
        canvas.drawText(text, x, y, midHalo)
        canvas.drawText(text, x, y, core)
    }
}
