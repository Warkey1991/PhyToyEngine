package com.team.phytoy.camera

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/**
 * Translucent dark-gold bottom control dock that replaces stock Android AlertDialogs
 * on the live camera screen so users can preview Retro Frames, Light Leaks, Date Stamps,
 * and Photo/Video Import choices without blocking the viewfinder.
 */
internal class RetroFxDock(context: Context) : LinearLayout(context) {
    private val headerHost = LinearLayout(context).apply { orientation = VERTICAL }
    private val contentScroll = ScrollView(context).apply {
        isVerticalScrollBarEnabled = true
        isFillViewport = false
        overScrollMode = OVER_SCROLL_NEVER
    }
    private val contentBody = LinearLayout(context).apply { orientation = VERTICAL }
    private var maxDockHeight = Int.MAX_VALUE
    private var compactMode = false
    private var hapticsEnabled = true
    private var mode = Mode.HIDDEN

    private enum class Mode { HIDDEN, FX, IMPORT }

    init {
        orientation = VERTICAL
        visibility = GONE
        isClickable = true
        isFocusable = true
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = GradientDrawable().apply {
            setColor(0xEE111215.toInt())
            cornerRadius = dp(18).toFloat()
            setStroke(maxOf(1, dp(1)), 0x44FFC629)
        }
        // Keep header pinned outside scroll so title & Done/Unlock always stay visible on 640x360 landscape.
        addView(headerHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        contentScroll.addView(contentBody, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(contentScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun setMaxDockHeight(height: Int, compact: Boolean = false) {
        val bounded = height.coerceAtLeast(dp(96))
        if (maxDockHeight == bounded && compactMode == compact) return
        maxDockHeight = bounded
        compactMode = compact
        setPadding(dp(14), dp(if (compact) 6 else 10), dp(14), dp(if (compact) 6 else 10))
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val parentMax = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            Int.MAX_VALUE
        } else {
            MeasureSpec.getSize(heightMeasureSpec)
        }
        val effectiveMax = minOf(parentMax, maxDockHeight)
        val spec = if (effectiveMax == Int.MAX_VALUE) {
            heightMeasureSpec
        } else {
            MeasureSpec.makeMeasureSpec(effectiveMax, MeasureSpec.AT_MOST)
        }
        super.onMeasure(widthMeasureSpec, spec)
    }

    fun isShowing(): Boolean = visibility == VISIBLE

    fun setHapticsEnabled(enabled: Boolean) {
        hapticsEnabled = enabled
    }

    fun dismiss(): Boolean {
        if (visibility != VISIBLE) return false
        mode = Mode.HIDDEN
        visibility = GONE
        headerHost.removeAllViews()
        contentBody.removeAllViews()
        return true
    }

    fun showFx(
        initialFrame: RetroFrameMode,
        initialLeak: Boolean,
        initialStamp: DateStampMode,
        isProUnlocked: Boolean = true,
        remainingDarkroomTrials: Int = 0,
        onUpgradeClick: () -> Unit = {},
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
            headerHost.removeAllViews()
            contentBody.removeAllViews()

            // Header row pinned at top with transparent Pro / Trial indicator (4-language zh/ko/ja/en)
            headerHost.addView(buildHeader(
                title = ToviStrings.fxDockTitle(isProUnlocked, remainingDarkroomTrials),
                closeLabel = if (!isProUnlocked && remainingDarkroomTrials == 0) ToviStrings.unlockProShort() else ToviStrings.doneLabel(),
                accentClose = !isProUnlocked && remainingDarkroomTrials == 0,
                onClose = if (!isProUnlocked && remainingDarkroomTrials == 0) ({
                    dismiss()
                    onUpgradeClick()
                }) else null,
            ))

            // Row 1: Retro Frame modes
            contentBody.addView(sectionLabel(ToviStrings.pick(
                zh = "复古相框（实时取景预览）",
                ko = "레트로 프레임 (실시간 미리보기)",
                ja = "レトロフレーム（リアルタイム表示）",
                en = "RETRO FRAME (LIVE PREVIEW)",
            )))
            val frameRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val frames = listOf(
                RetroFrameMode.NONE to ToviStrings.pick("无", "없음", "なし", "Off"),
                RetroFrameMode.FILM_35MM to "35mm",
                RetroFrameMode.POLAROID to ToviStrings.pick("拍立得", "즉석", "ポラ", "Instant"),
                RetroFrameMode.CCD_VIEWFINDER to ToviStrings.pick("CCD框", "CCD", "CCD枠", "CCD"),
            )
            frames.forEachIndexed { idx, (value, label) ->
                val pill = optionPill(label, selected = frame == value) {
                    tick(it)
                    frame = value
                    onChanged(frame, leak, stamp)
                    rebuild()
                }
                frameRow.addView(pill, LayoutParams(0, dp(48), 1f).apply {
                    if (idx > 0) marginStart = dp(4)
                })
            }
            contentBody.addView(frameRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
            })

            // Row 2: Light Leak toggle (dedicated full row so 360dp + fontScale=1.5 never clips)
            contentBody.addView(sectionLabel(ToviStrings.pick(
                zh = "胶片漏光 & 发光日期戳（实时预览）",
                ko = "필름 빛샘 & 발광 날짜 스탬프",
                ja = "光漏れ＆発光日付スタンプ（ライブ表示）",
                en = "LIGHT LEAK & LIVE QUARTZ DATE",
            )))
            val leakPill = optionPill(
                label = if (leak) ToviStrings.pick("☀ 胶片漏光 · 已开启", "☀ 필름 빛샘 · ON", "☀ 光漏れ · ON", "☀ Light Leak · ON")
                        else ToviStrings.pick("☀ 胶片漏光 · 关闭", "☀ 필름 빛샘 · OFF", "☀ 光漏れ · OFF", "☀ Light Leak · OFF"),
                selected = leak,
                accentColor = 0xFFFF7A2F.toInt(),
            ) {
                tick(it)
                leak = !leak
                onChanged(frame, leak, stamp)
                rebuild()
            }
            contentBody.addView(leakPill, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)).apply {
                topMargin = dp(2)
            })

            // Row 3: 5 Quartz Date Stamp pills evenly distributed on their own 48dp row
            val stampRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val stamps = listOf(
                DateStampMode.OFF to ToviStrings.pick("无", "끔", "なし", "Off"),
                DateStampMode.TODAY to ToviStrings.pick("今日", "오늘", "今日", "Now"),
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
                stampRow.addView(pill, LayoutParams(0, dp(48), 1f).apply {
                    if (idx > 0) marginStart = dp(4)
                })
            }
            contentBody.addView(stampRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        rebuild()
        visibility = VISIBLE
        alpha = 0f
        translationY = dp(12).toFloat()
        animate().alpha(1f).translationY(0f).setDuration(150L).start()
    }

    fun showImport(
        styleName: String,
        isProUnlocked: Boolean = true,
        remainingVideoTrials: Int = 0,
        quotaNotice: String? = null,
        onImportPhoto: () -> Unit,
        onImportVideo: () -> Unit,
    ) {
        if (visibility == VISIBLE && mode == Mode.IMPORT) {
            dismiss()
            return
        }
        mode = Mode.IMPORT
        headerHost.removeAllViews()
        contentBody.removeAllViews()
        headerHost.addView(buildHeader(
            title = ToviStrings.pick("从相册导入 · $styleName", "불러오기 · $styleName", "インポート · $styleName", "IMPORT · $styleName"),
            closeLabel = ToviStrings.cancelLabel(),
        ))

        val cards = LinearLayout(context).apply { orientation = HORIZONTAL }
        val photoCard = importCard(
            title = ToviStrings.pick("冲洗老照片", "사진 현상", "写真を現像", "Develop Photo"),
            subtitle = ToviStrings.pick("物理引擎 + 相框/日期戳", "물리 엔진 + 프레임/날짜", "物理エンジン＋枠/日付", "Physical ISP + Frame/Date"),
            accent = ToviTheme.PRIMARY,
        ) {
            tick(it)
            dismiss()
            onImportPhoto()
        }
        val videoBadge = when {
            isProUnlocked -> ""
            remainingVideoTrials > 0 -> ToviStrings.pick(" · 试用${remainingVideoTrials}次", " · ${remainingVideoTrials}회 무료", " · 無料${remainingVideoTrials}回", " · $remainingVideoTrials Free")
            else -> " · PRO"
        }
        val videoSubtitle = buildString {
            append(ToviStrings.pick("12fps + Lo-Fi 复古音频", "12fps + Lo-Fi 테이프 오디오", "12fps＋Lo-Fi レトロ音声", "12fps + Lo-Fi Tape Audio"))
            if (!quotaNotice.isNullOrBlank()) {
                append("\n")
                append(quotaNotice)
            }
        }
        val videoCard = importCard(
            title = ToviStrings.pick("视频转 8mm", "동영상 8mm 변환", "動画を 8mm 変換", "Video to 8mm") + videoBadge,
            subtitle = videoSubtitle,
            accent = 0xFFFF7A2F.toInt(),
        ) {
            tick(it)
            dismiss()
            onImportVideo()
        }
        cards.addView(photoCard, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        cards.addView(videoCard, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        contentBody.addView(cards, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        visibility = VISIBLE
        alpha = 0f
        translationY = dp(12).toFloat()
        animate().alpha(1f).translationY(0f).setDuration(150L).start()
    }

    private fun buildHeader(
        title: String,
        closeLabel: String,
        accentClose: Boolean = false,
        onClose: (() -> Unit)? = null,
    ): LinearLayout {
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
            setTextColor(if (accentClose) Color.BLACK else ToviTheme.MUTED)
            typeface = Typeface.create("sans-serif-medium", if (accentClose) Typeface.BOLD else Typeface.NORMAL)
            includeFontPadding = false
            setPadding(dp(12), 0, dp(12), 0)
            minWidth = dp(48)
            minHeight = dp(48)
            gravity = Gravity.CENTER
            background = InsetDrawable(
                pillBg(
                    fill = if (accentClose) ToviTheme.PRIMARY else 0x18FFFFFF,
                    stroke = if (accentClose) ToviTheme.PRIMARY else 0x33FFFFFF,
                    radiusDp = 999,
                ),
                0, dp(8), 0, dp(8),
            )
            isClickable = true
            isFocusable = true
            setOnClickListener {
                tick(it)
                if (onClose != null) onClose() else dismiss()
            }
        })
        return header
    }

    private fun sectionLabel(label: String) = TextView(context).apply {
        text = label
        textSize = 10f
        setTextColor(ToviTheme.MUTED)
        includeFontPadding = false
        setPadding(0, dp(if (compactMode) 4 else 8), 0, 0)
    }

    private fun optionPill(
        label: String,
        selected: Boolean,
        accentColor: Int = ToviTheme.PRIMARY,
        compact: Boolean = false,
        onClick: (View) -> Unit,
    ) = TextView(context).apply {
        text = label
        textSize = if (compact) 10.5f else 11.5f
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        minHeight = dp(48)
        includeFontPadding = false
        typeface = Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)
        setTextColor(if (selected) Color.BLACK else ToviTheme.TEXT)
        setPadding(dp(if (compact) 4 else 10), 0, dp(if (compact) 4 else 10), 0)
        // Inset visual pill inside the full 48dp touch target.
        background = InsetDrawable(
            pillBg(
                fill = if (selected) accentColor else 0x1AFFFFFF,
                stroke = if (selected) accentColor else 0x26FFFFFF,
                radiusDp = 12,
            ),
            0, dp(6), 0, dp(6),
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
