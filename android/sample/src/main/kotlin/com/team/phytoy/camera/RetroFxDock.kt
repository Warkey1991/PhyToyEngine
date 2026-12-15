package com.team.phytoy.camera

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/**
 * Translucent dark-gold bottom control dock that replaces stock Android AlertDialogs
 * on the live camera screen so users can preview Retro Frames, Light Leaks, Date Stamps,
 * and Photo/Video Import choices without blocking the viewfinder.
 */
internal class RetroFxDock(context: Context) : LinearLayout(context) {
    private var hapticsEnabled = true
    private var mode = Mode.HIDDEN

    private enum class Mode { HIDDEN, FX, IMPORT }

    init {
        orientation = VERTICAL
        visibility = GONE
        isClickable = true
        isFocusable = true
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = GradientDrawable().apply {
            setColor(0xEE111215.toInt())
            cornerRadius = dp(18).toFloat()
            setStroke(maxOf(1, dp(1)), 0x44FFC629)
        }
    }

    fun isShowing(): Boolean = visibility == VISIBLE

    fun setHapticsEnabled(enabled: Boolean) {
        hapticsEnabled = enabled
    }

    fun dismiss(): Boolean {
        if (visibility != VISIBLE) return false
        mode = Mode.HIDDEN
        visibility = GONE
        removeAllViews()
        return true
    }

    fun showFx(
        initialFrame: RetroFrameMode,
        initialLeak: Boolean,
        initialStamp: DateStampMode,
        onChanged: (RetroFrameMode, Boolean, DateStampMode) -> Unit,
    ) {
        if (visibility == VISIBLE && mode == Mode.FX) {
            dismiss()
            return
        }
        mode = Mode.FX
        var frame = initialFrame
        var leak = initialLeak
        var stamp = initialStamp

        fun rebuild() {
            removeAllViews()
            val zh = Locale.getDefault().language == "zh"

            // Header row
            addView(buildHeader(
                title = if (zh) "复古暗房特效" else "RETRO FX",
                closeLabel = if (zh) "完成" else "Done",
            ))

            // Row 1: Retro Frame modes
            addView(sectionLabel(if (zh) "复古相框（实时取景预览）" else "RETRO FRAME"))
            val frameRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val frames = listOf(
                RetroFrameMode.NONE to (if (zh) "无" else "Off"),
                RetroFrameMode.FILM_35MM to "35mm",
                RetroFrameMode.POLAROID to (if (zh) "拍立得" else "Instant"),
                RetroFrameMode.CCD_VIEWFINDER to (if (zh) "CCD框" else "CCD"),
            )
            frames.forEachIndexed { idx, (value, label) ->
                val pill = optionPill(label, selected = frame == value) {
                    tick(it)
                    frame = value
                    onChanged(frame, leak, stamp)
                    rebuild()
                }
                frameRow.addView(pill, LayoutParams(0, dp(36), 1f).apply {
                    if (idx > 0) marginStart = dp(6)
                })
            }
            addView(frameRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            })

            // Row 2: Light Leak toggle + Quartz Date Stamp selector
            addView(sectionLabel(if (zh) "胶片漏光 & 发光日期戳" else "LIGHT LEAK & QUARTZ DATE"))
            val bottomRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val leakPill = optionPill(
                label = if (zh) (if (leak) "☀ 漏光 开" else "☀ 漏光") else (if (leak) "☀ Leak ON" else "☀ Leak"),
                selected = leak,
                accentColor = 0xFFFF7A2F.toInt(),
            ) {
                tick(it)
                leak = !leak
                onChanged(frame, leak, stamp)
                rebuild()
            }
            bottomRow.addView(leakPill, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)).apply {
                marginEnd = dp(8)
            })

            val stamps = listOf(
                DateStampMode.OFF to (if (zh) "无" else "Off"),
                DateStampMode.TODAY to (if (zh) "今日" else "Now"),
                DateStampMode.Y1998 to "'98",
                DateStampMode.Y2006 to "'06",
                DateStampMode.Y2009 to "'09",
            )
            stamps.forEachIndexed { idx, (value, label) ->
                val pill = optionPill(label, selected = stamp == value, compact = true) {
                    tick(it)
                    stamp = value
                    onChanged(frame, leak, stamp)
                    rebuild()
                }
                bottomRow.addView(pill, LayoutParams(0, dp(34), 1f).apply {
                    if (idx > 0) marginStart = dp(4)
                })
            }
            addView(bottomRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            })
        }

        rebuild()
        visibility = VISIBLE
        alpha = 0f
        translationY = dp(12).toFloat()
        animate().alpha(1f).translationY(0f).setDuration(150L).start()
    }

    fun showImport(
        styleName: String,
        onImportPhoto: () -> Unit,
        onImportVideo: () -> Unit,
    ) {
        if (visibility == VISIBLE && mode == Mode.IMPORT) {
            dismiss()
            return
        }
        mode = Mode.IMPORT
        removeAllViews()
        val zh = Locale.getDefault().language == "zh"

        addView(buildHeader(
            title = if (zh) "从相册导入 · $styleName" else "IMPORT · $styleName",
            closeLabel = if (zh) "取消" else "Cancel",
        ))

        val cards = LinearLayout(context).apply { orientation = HORIZONTAL }
        val photoCard = importCard(
            title = if (zh) "冲洗老照片" else "Develop Photo",
            subtitle = if (zh) "物理引擎 + 相框/日期戳" else "Physical ISP + Frame/Date",
            accent = ToviTheme.PRIMARY,
        ) {
            tick(it)
            dismiss()
            onImportPhoto()
        }
        val videoCard = importCard(
            title = if (zh) "视频转 8mm" else "Video to 8mm",
            subtitle = if (zh) "12fps + Lo-Fi 复古音频" else "12fps + Lo-Fi Tape Audio",
            accent = 0xFFFF7A2F.toInt(),
        ) {
            tick(it)
            dismiss()
            onImportVideo()
        }
        cards.addView(photoCard, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        cards.addView(videoCard, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(cards, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        visibility = VISIBLE
        alpha = 0f
        translationY = dp(12).toFloat()
        animate().alpha(1f).translationY(0f).setDuration(150L).start()
    }

    private fun buildHeader(title: String, closeLabel: String): LinearLayout {
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(context).apply {
            text = title
            textSize = 12f
            setTextColor(ToviTheme.PRIMARY)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.04f
            includeFontPadding = false
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(TextView(context).apply {
            text = closeLabel
            textSize = 11.5f
            setTextColor(ToviTheme.MUTED)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = pillBg(0x18FFFFFF, 0x33FFFFFF, 999)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                tick(it)
                dismiss()
            }
        })
        return header
    }

    private fun sectionLabel(label: String) = TextView(context).apply {
        text = label
        textSize = 10f
        setTextColor(ToviTheme.MUTED)
        includeFontPadding = false
        setPadding(0, dp(9), 0, 0)
    }

    private fun optionPill(
        label: String,
        selected: Boolean,
        accentColor: Int = ToviTheme.PRIMARY,
        compact: Boolean = false,
        onClick: (View) -> Unit,
    ) = TextView(context).apply {
        text = label
        textSize = if (compact) 11f else 11.5f
        gravity = Gravity.CENTER
        maxLines = 1
        includeFontPadding = false
        typeface = Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)
        setTextColor(if (selected) Color.BLACK else ToviTheme.TEXT)
        setPadding(dp(if (compact) 4 else 10), 0, dp(if (compact) 4 else 10), 0)
        background = pillBg(
            fill = if (selected) accentColor else 0x1AFFFFFF,
            stroke = if (selected) accentColor else 0x26FFFFFF,
            radiusDp = 12,
        )
        isClickable = true
        isFocusable = true
        setOnClickListener(onClick)
    }

    private fun importCard(
        title: String,
        subtitle: String,
        accent: Int,
        onClick: (View) -> Unit,
    ) = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = pillBg(0xFF1A1B20.toInt(), (accent and 0x00FFFFFF) or 0x55000000, 14)
        isClickable = true
        isFocusable = true
        setOnClickListener(onClick)
        addView(TextView(context).apply {
            text = title
            textSize = 13.5f
            setTextColor(accent)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            includeFontPadding = false
        })
        addView(TextView(context).apply {
            text = subtitle
            textSize = 10.5f
            setTextColor(ToviTheme.MUTED)
            includeFontPadding = false
            setPadding(0, dp(4), 0, 0)
        })
    }

    private fun pillBg(fill: Int, stroke: Int, radiusDp: Int): RippleDrawable {
        val r = dp(radiusDp).toFloat()
        val shape = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = r
            setStroke(maxOf(1, dp(1)), stroke)
        }
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = r
        }
        return RippleDrawable(ColorStateList.valueOf(0x30FFFFFF), shape, mask)
    }

    private fun tick(view: View) {
        if (hapticsEnabled) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
