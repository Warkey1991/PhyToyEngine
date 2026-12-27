package com.team.phytoy.camera

import android.content.Context
import android.graphics.*
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

internal object RetroGeometry {
    fun span(size: Int, zoom: Float) = (size / zoom.coerceIn(1f, 4f)).roundToInt().coerceIn(1, size)
    fun sensorPoint(value: Float, zoom: Float) = 0.5f + (value - 0.5f) / zoom
    fun remaining(bytes: Long, pixels: Long): String {
        if (bytes < 0 || pixels <= 0) return "----"
        // Allow for metadata and storage headroom. JPEG size depends on scene noise.
        val count = (bytes - 64L * 1024 * 1024).coerceAtLeast(0) / (pixels / 2 + 32768)
        return if (count > 9999) "9999+" else "~" + count.toString().padStart(4, '0')
    }
}

internal fun Rect.digitalCrop(zoom: Float): Rect {
    val w = RetroGeometry.span(width(), zoom)
    val h = RetroGeometry.span(height(), zoom)
    val x = left + (width() - w) / 2
    val y = top + (height() - h) / 2
    return Rect(x, y, x + w, y + h)
}

/** Live viewfinder LCD grid sharing the exact same renderer & proportion baked into saved photos/videos. */
internal class LcdMask(context: Context) : View(context) {
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(canvas: Canvas) = RetroFinishingRenderer.drawLcdGrid(canvas, width, height)
}

internal class RetroDisplay(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("monospace", Typeface.BOLD)
    }
    private var battery = -1
    private var free = -1L
    private var pixels = 0L
    private var quality = "STD"
    private var date = ""
    private var dateStampMode = DateStampMode.OFF
    private var count = "----"
    private var phase = ""
    private var zoom = ""
    private val refresh = Runnable { sample() }

    fun sample() {
        removeCallbacks(refresh)
        if (!isAttachedToWindow || windowVisibility != VISIBLE) return
        samplerExecutor.execute {
            val level = runCatching {
                context.getSystemService(BatteryManager::class.java)
                    .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }.getOrDefault(-1)
            val bytes = runCatching {
                StatFs(Environment.getExternalStorageDirectory().absolutePath).availableBytes
            }.getOrDefault(-1L)
            val stamp = formatDisplayDate(dateStampMode)
            post {
                if (!isAttachedToWindow) return@post
                battery = level
                free = bytes
                date = stamp
                update()
            }
        }
        postDelayed(refresh, 30000L)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) sample() else removeCallbacks(refresh)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(refresh)
        super.onDetachedFromWindow()
    }

    fun setQuality(value: PhotoQuality) {
        quality = when (value) {
            PhotoQuality.HIGH -> "FINE"
            PhotoQuality.BALANCED -> "STD"
            PhotoQuality.COMPACT -> "ECO"
        }
        update()
    }

    fun setSize(w: Int, h: Int) {
        pixels = w.toLong() * h
        update()
    }

    fun setZoom(ratio: Float) {
        zoom = if (ratio > 1f) String.format(Locale.US, "D %.1fx", ratio) else ""
        update()
    }

    fun setPhase(code: String) {
        phase = code
        update()
    }

    fun setDateStampMode(mode: DateStampMode) {
        if (dateStampMode == mode) return
        dateStampMode = mode
        date = formatDisplayDate(mode)
        update()
    }

    private fun formatDisplayDate(mode: DateStampMode): String {
        val tail = SimpleDateFormat("MM.dd", Locale.US).format(Date())
        return when (mode) {
            DateStampMode.Y1998 -> "98.$tail"
            DateStampMode.Y2006 -> "06.$tail"
            DateStampMode.Y2009 -> "09.$tail"
            else -> SimpleDateFormat("yy.MM.dd", Locale.US).format(Date())
        }
    }

    private fun update() {
        count = RetroGeometry.remaining(free, pixels)
        contentDescription = listOf(if (battery in 0..100) "$battery%" else "--", count, quality, date, zoom, phase).joinToString(" ")
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val unit = minOf(d, w / 300f, h / 16f)
        val middle = h / 2
        val green = 0xffc8f4d4.toInt()
        val amber = 0xffffcb51.toInt()
        canvas.drawColor(0xf20b1514.toInt())
        ink.textSize = 10f * unit
        ink.color = if (battery in 0..15) 0xffff7557.toInt() else green
        val x = 9 * unit
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = unit
        canvas.drawRect(x, middle - 4*unit, x + 17*unit, middle + 4*unit, ink)
        ink.style = Paint.Style.FILL
        canvas.drawRect(x + 18*unit, middle - 2*unit, x + 20*unit, middle + 2*unit, ink)
        if (battery in 1..100) canvas.drawRect(x + unit, middle - 3*unit,
            x + (1 + 15 * battery / 100f)*unit, middle + 3*unit, ink)
        val base = middle - (ink.ascent() + ink.descent()) / 2
        ink.textAlign = Paint.Align.LEFT
        canvas.drawText(if (battery in 0..100) "$battery%" else "--", 33*unit, base, ink)
        ink.color = green
        canvas.drawText("[$count]", w * .24f, base, ink)
        canvas.drawText(quality, w * .43f, base, ink)
        ink.color = amber
        canvas.drawText(phase.ifEmpty { zoom.ifEmpty { "STBY" } }, w * .56f, base, ink)
        ink.textAlign = Paint.Align.RIGHT
        canvas.drawText(date, w - x, base, ink)
    }

    companion object {
        private val samplerExecutor = Executors.newSingleThreadExecutor { task ->
            Thread(task, "PhyToyDisplay").apply { isDaemon = true }
        }
    }
}
