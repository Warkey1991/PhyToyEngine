package com.team.phytoy.camera

import android.animation.ValueAnimator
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
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Compact dark-gold bottom control dock that keeps ~70% of the live viewfinder clear
 * so users can inspect Retro Frames, Light Leaks, Date Stamps, and Import choices in real time.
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

    private enum class Mode { HIDDEN, FX, IMPORT, CHOICE }

    init {
        orientation = VERTICAL
        visibility = GONE
        isClickable = true
        isFocusable = true
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = GradientDrawable().apply {
            setColor(0xE8111215.toInt())
            cornerRadius = dp(18).toFloat()
            setStroke(maxOf(1, dp(1)), 0x44FFC629)
        }
        // Keep header pinned outside scroll so title, Light Leak chip, and Done stay visible on 640x360 landscape.
        addView(headerHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        contentScroll.addView(contentBody, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(contentScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun setMaxDockHeight(height: Int, compact: Boolean = false) {
        val bounded = height.coerceAtLeast(dp(96))
        if (maxDockHeight == bounded && compactMode == compact) return
        maxDockHeight = bounded
        compactMode = compact
        setPadding(dp(12), dp(if (compact) 5 else 8), dp(12), dp(if (compact) 5 else 8))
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
        animate().cancel()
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

        headerHost.removeAllViews()
        contentBody.removeAllViews()

        val leakChip = TextView(context).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(48)
            includeFontPadding = false
            setPadding(dp(10), 0, dp(10), 0)
            isClickable = true
            isFocusable = true
        }
        val framePills = linkedMapOf<RetroFrameMode, TextView>()
        val stampPills = linkedMapOf<DateStampMode, TextView>()

        fun refreshStates() {
            // Update styles in place without removing views so ripples & TalkBack focus never flicker.
            leakChip.apply {
                text = "☀ " + context.getString(R.string.fx_leak)
                typeface = Typeface.create("sans-serif-medium", if (leak) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (leak) Color.BLACK else ToviTheme.TEXT)
                background = InsetDrawable(
                    pillBg(
                        fill = if (leak) LEAK_ACCENT else 0x1AFFFFFF,
                        stroke = if (leak) LEAK_ACCENT else 0x33FFFFFF,
                        radiusDp = 999,
                    ),
                    0, dp(8), 0, dp(8),
                )
                contentDescription = context.getString(R.string.fx_leak) + " · " +
                    context.getString(if (leak) R.string.fx_on else R.string.fx_off)
                isSelected = leak
            }
            framePills.forEach { (value, pill) ->
                applyPillStyle(pill, selected = frame == value, accentColor = ToviTheme.PRIMARY, compact = false)
            }
            stampPills.forEach { (value, pill) ->
                applyPillStyle(pill, selected = stamp == value, accentColor = ToviTheme.PRIMARY, compact = true)
            }
        }

        leakChip.setOnClickListener {
            tick(it)
            leak = !leak
            refreshStates()
            onChanged(frame, leak, stamp)
        }

        val headerTitle = context.getString(R.string.darkroom) + if (isProUnlocked) "" else
            " · " + context.getString(R.string.photos_left, remainingDarkroomTrials)
        headerHost.addView(buildHeader(
            title = headerTitle,
            closeLabel = context.getString(R.string.design_gallery_done),
            accessory = leakChip,
        ))

        if (!isProUnlocked && remainingDarkroomTrials == 0) {
            contentBody.addView(optionPill(context.getString(R.string.purchase_all_title), false) {
                dismiss()
                onUpgradeClick()
            })
        }

        // Compact Row 1: Retro Frame modes
        contentBody.addView(sectionLabel(context.getString(R.string.fx_frame)))
        val frameRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val frames = listOf(
            RetroFrameMode.NONE to context.getString(R.string.fx_off),
            RetroFrameMode.FILM_35MM to "35mm",
            RetroFrameMode.POLAROID to context.getString(R.string.fx_instant),
            RetroFrameMode.CCD_VIEWFINDER to "CCD",
        )
        frames.forEachIndexed { idx, (value, label) ->
            val pill = optionPill(label, selected = frame == value) {
                tick(it)
                frame = value
                refreshStates()
                onChanged(frame, leak, stamp)
            }
            framePills[value] = pill
            frameRow.addView(pill, LayoutParams(0, dp(48), 1f).apply {
                if (idx > 0) marginStart = dp(4)
            })
        }
        contentBody.addView(frameRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Compact Row 2: Quartz Date Stamp
        contentBody.addView(sectionLabel(context.getString(R.string.fx_date)))
        val stampRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val stamps = listOf(
            DateStampMode.OFF to context.getString(R.string.fx_off),
            DateStampMode.TODAY to context.getString(R.string.fx_today),
            DateStampMode.Y1998 to "'98",
            DateStampMode.Y2006 to "'06",
            DateStampMode.Y2009 to "'09",
        )
        stamps.forEachIndexed { idx, (value, label) ->
            val pill = optionPill(label, selected = stamp == value, compact = true) {
                tick(it)
                stamp = value
                refreshStates()
                onChanged(frame, leak, stamp)
            }
            stampPills[value] = pill
            stampRow.addView(pill, LayoutParams(0, dp(48), 1f).apply {
                if (idx > 0) marginStart = dp(4)
            })
        }
        contentBody.addView(stampRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        refreshStates()
        showDock()
    }

    fun showChoice(title: String, primary: String, action: () -> Unit, secondary: String, other: () -> Unit) {
        dismiss()
        mode = Mode.CHOICE
        headerHost.addView(buildHeader(title, context.getString(R.string.product_info_close)))
        contentBody.addView(optionPill(primary, true) { tick(it); dismiss(); action() })
        contentBody.addView(optionPill(secondary, false) { tick(it); dismiss(); other() })
        showDock()
    }

    fun showImport(
        styleName: String,
        photoNotice: String,
        videoNotice: String,
        onImportPhoto: () -> Unit,
        onImportVideo: () -> Unit,
    ) {
        if (mode == Mode.IMPORT && dismiss()) return
        dismiss()
        mode = Mode.IMPORT
        headerHost.addView(buildHeader(styleName, context.getString(R.string.settings_cancel)))
        val cards = LinearLayout(context).apply { orientation = HORIZONTAL }
        val photo = importCard(
            context.getString(R.string.import_photo),
            photoNotice.ifEmpty { context.getString(R.string.fx_options) },
            ToviTheme.PRIMARY,
        ) { tick(it); dismiss(); onImportPhoto() }
        val video = importCard(
            context.getString(R.string.import_video),
            listOf(context.getString(R.string.import_limit), videoNotice).filter(String::isNotEmpty).joinToString("\n"),
            LEAK_ACCENT,
        ) { tick(it); dismiss(); onImportVideo() }
        cards.addView(photo, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(8) })
        cards.addView(video, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        contentBody.addView(cards)
        showDock()
    }

    private fun showDock() {
        contentScroll.scrollTo(0, 0)
        animate().cancel()
        visibility = VISIBLE
        if (ValueAnimator.areAnimatorsEnabled()) {
            alpha = 0f
            translationY = dp(16).toFloat()
            animate().alpha(1f).translationY(0f).setDuration(170L).setInterpolator(DecelerateInterpolator()).start()
        } else {
            alpha = 1f
            translationY = 0f
        }
    }

    private fun buildHeader(
        title: String,
        closeLabel: String,
        accessory: View? = null,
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
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.03f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (accessory != null) {
            header.addView(accessory, LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            })
        }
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
        setPadding(dp(2), dp(if (compactMode) 1 else 2), 0, 0)
    }

    private fun applyPillStyle(view: TextView, selected: Boolean, accentColor: Int, compact: Boolean) {
        view.isSelected = selected
        view.typeface = Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)
        view.setTextColor(if (selected) Color.BLACK else ToviTheme.TEXT)
        view.background = InsetDrawable(
            pillBg(
                fill = if (selected) accentColor else 0x18FFFFFF,
                stroke = if (selected) accentColor else 0x26FFFFFF,
                radiusDp = 11,
            ),
            0, dp(7), 0, dp(7),
        )
        view.setPadding(dp(if (compact) 4 else 8), 0, dp(if (compact) 4 else 8), 0)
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
        maxLines = if (mode == Mode.CHOICE) 3 else 1
        ellipsize = TextUtils.TruncateAt.END
        minHeight = dp(48)
        includeFontPadding = false
        isClickable = true
        isFocusable = true
        applyPillStyle(this, selected, accentColor, compact)
        setOnClickListener(onClick)
    }

    private fun importCard(
        title: String,
        subtitle: String,
        accent: Int,
        onClick: (View) -> Unit,
    ) = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(12), dp(11), dp(12), dp(11))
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

    companion object {
        private const val LEAK_ACCENT = 0xFFFF7A2F.toInt()
    }
}
