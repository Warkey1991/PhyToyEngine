package com.team.phytoy.camera

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Shared dark-gold bottom sheet used across Settings, Gallery, Review, and Product Info
 * so every modal surface shares the exact same geometry, slide-up motion, and touch targets.
 */
internal class ToviBottomSheet(context: Context) : FrameLayout(context) {
    data class ChoiceItem(
        val label: String,
        val selected: Boolean,
        val onClick: () -> Unit,
    )

    data class ActionItem(
        val id: Int = View.NO_ID,
        val label: CharSequence,
        val textColor: Int = ToviTheme.TEXT,
        val fillColor: Int = 0x18FFFFFF,
        val strokeColor: Int? = null,
        val bold: Boolean = false,
        val enabled: Boolean = true,
        val onClick: () -> Unit,
    )

    private val handle = View(context)
    private val titleView = TextView(context)
    private val messageView = TextView(context)
    private val contentList = LinearLayout(context)
    private val contentWrapper = LinearLayout(context)
    private val scrollView = ScrollView(context)
    private val cancelView = TextView(context)
    private var dismissListener: (() -> Unit)? = null
    private var hapticsEnabled = true

    private val card = object : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val mode = MeasureSpec.getMode(heightMeasureSpec)
            val available = MeasureSpec.getSize(heightMeasureSpec)
            if (mode != MeasureSpec.UNSPECIFIED && available > 0) {
                val maxHeight = (available - dp(56)).coerceAtLeast(dp(148))
                val innerWidth = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
                val innerSpec = MeasureSpec.makeMeasureSpec(innerWidth, MeasureSpec.EXACTLY)
                val unbounded = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
                handle.measure(MeasureSpec.makeMeasureSpec(dp(36), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(4), MeasureSpec.EXACTLY))
                titleView.measure(innerSpec, unbounded)
                val handleLp = handle.layoutParams as MarginLayoutParams
                var fixedHeight = paddingTop + paddingBottom + handle.measuredHeight + handleLp.topMargin + handleLp.bottomMargin + titleView.measuredHeight
                if (cancelView.visibility != GONE) {
                    cancelView.measure(innerSpec, unbounded)
                    val cancelLp = cancelView.layoutParams as MarginLayoutParams
                    fixedHeight += cancelView.measuredHeight + cancelLp.topMargin + cancelLp.bottomMargin
                }
                val scrollBudget = (maxHeight - fixedHeight).coerceAtLeast(dp(48))
                scrollView.measure(innerSpec, MeasureSpec.makeMeasureSpec(scrollBudget, MeasureSpec.AT_MOST))
                val totalHeight = (fixedHeight + scrollView.measuredHeight).coerceAtMost(maxHeight)
                setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), totalHeight)
            } else {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }
    }

    init {
        visibility = GONE
        setBackgroundColor(0xB8000000.toInt())
        isClickable = true
        isFocusable = true
        setOnClickListener { dismiss() }

        card.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(0xFF15161B.toInt())
                cornerRadius = dp(22).toFloat()
                setStroke(maxOf(1, dp(1)), 0x44FFC629)
            }
            isClickable = true
        }

        handle.apply {
            background = GradientDrawable().apply {
                setColor(0x40FFFFFF)
                cornerRadius = dp(2).toFloat()
            }
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        card.addView(handle, LinearLayout.LayoutParams(dp(36), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(10)
        })

        titleView.apply {
            textSize = 15.5f
            setTextColor(ToviTheme.PRIMARY)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            includeFontPadding = false
            setPadding(dp(6), 0, dp(6), dp(10))
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        card.addView(titleView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        contentWrapper.orientation = LinearLayout.VERTICAL
        messageView.apply {
            textSize = 13.5f
            setTextColor(ToviTheme.TEXT)
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(dp(6), dp(2), dp(6), dp(12))
            visibility = GONE
        }
        contentWrapper.addView(messageView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        contentList.orientation = LinearLayout.VERTICAL
        contentWrapper.addView(contentList, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        scrollView.apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(contentWrapper, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        card.addView(scrollView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        cancelView.apply {
            text = context.getString(R.string.settings_cancel)
            textSize = 14f
            setTextColor(ToviTheme.MUTED)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            background = touchRipple(Color.TRANSPARENT, 12)
            isClickable = true
            isFocusable = true
            accessibilityDelegate = buttonDelegate()
            setOnClickListener {
                tick(it)
                dismiss()
            }
        }
        card.addView(cancelView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(12), dp(24), dp(12), dp(12))
        })
    }

    fun setHapticsEnabled(enabled: Boolean) {
        hapticsEnabled = enabled
    }

    fun setOnDismissListener(listener: (() -> Unit)?) {
        dismissListener = listener
    }

    fun isShowing(): Boolean = visibility == VISIBLE

    fun dismiss(): Boolean {
        if (visibility != VISIBLE) return false
        animate().cancel()
        card.animate().cancel()
        visibility = GONE
        contentList.removeAllViews()
        messageView.visibility = GONE
        messageView.setTextIsSelectable(false)
        dismissListener?.invoke()
        return true
    }

    fun showChoices(
        title: CharSequence,
        items: List<ChoiceItem>,
        cancelLabel: CharSequence? = context.getString(R.string.settings_cancel),
    ) {
        titleView.text = title
        messageView.visibility = GONE
        contentList.removeAllViews()
        items.forEachIndexed { index, item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = if (item.selected) {
                    touchRipple(0x22FFC629, 12, 0x66FFC629)
                } else {
                    touchRipple(Color.TRANSPARENT, 12)
                }
                isClickable = true
                isFocusable = true
                accessibilityDelegate = buttonDelegate()
                setOnClickListener {
                    tick(it)
                    dismiss()
                    item.onClick()
                }
            }
            // Keep label TextView text exact (without checkmark prefix) so tests & screen readers match reliably.
            row.addView(TextView(context).apply {
                text = item.label
                textSize = 14f
                setTextColor(if (item.selected) ToviTheme.PRIMARY else ToviTheme.TEXT)
                typeface = Typeface.create("sans-serif-medium", if (item.selected) Typeface.BOLD else Typeface.NORMAL)
                includeFontPadding = false
                isClickable = true
                setOnClickListener { row.performClick() }
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            if (item.selected) {
                row.addView(TextView(context).apply {
                    text = "✓"
                    textSize = 15f
                    setTextColor(ToviTheme.PRIMARY)
                    typeface = Typeface.DEFAULT_BOLD
                    includeFontPadding = false
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                })
            }
            contentList.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = dp(4)
            })
        }
        configureCancel(cancelLabel)
        present()
    }

    fun showActions(
        title: CharSequence,
        message: CharSequence? = null,
        actions: List<ActionItem>,
        cancelLabel: CharSequence? = null,
    ) {
        titleView.text = title
        if (message.isNullOrBlank()) {
            messageView.visibility = GONE
        } else {
            messageView.text = message
            messageView.textSize = 13.5f
            messageView.setTextIsSelectable(false)
            messageView.visibility = VISIBLE
        }
        contentList.removeAllViews()
        actions.forEachIndexed { index, item ->
            val btn = TextView(context).apply {
                id = item.id
                text = item.label
                textSize = 14f
                setTextColor(item.textColor)
                typeface = Typeface.create("sans-serif-medium", if (item.bold) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = touchRipple(item.fillColor, 12, item.strokeColor)
                isEnabled = item.enabled
                alpha = if (item.enabled) 1f else 0.4f
                isClickable = item.enabled
                isFocusable = item.enabled
                accessibilityDelegate = buttonDelegate()
                setOnClickListener {
                    if (!isEnabled) return@setOnClickListener
                    tick(it)
                    item.onClick()
                }
            }
            contentList.addView(btn, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = dp(6)
            })
        }
        configureCancel(cancelLabel)
        present()
    }

    fun showInfo(
        title: CharSequence,
        body: CharSequence,
        selectable: Boolean = false,
        textSizeSp: Float = 13.5f,
        primaryLabel: CharSequence,
        onPrimary: () -> Unit = { dismiss() },
        secondaryLabel: CharSequence? = null,
        onSecondary: (() -> Unit)? = null,
    ): TextView {
        titleView.text = title
        messageView.text = body
        messageView.textSize = textSizeSp
        messageView.setTextIsSelectable(selectable)
        messageView.visibility = VISIBLE
        contentList.removeAllViews()
        val items = buildList {
            if (!secondaryLabel.isNullOrBlank() && onSecondary != null) {
                add(ActionItem(
                    label = secondaryLabel,
                    textColor = ToviTheme.TEXT,
                    fillColor = 0x1AFFFFFF,
                    strokeColor = 0x33FFFFFF,
                    bold = false,
                    onClick = { onSecondary() },
                ))
            }
            add(ActionItem(
                label = primaryLabel,
                textColor = ToviTheme.SURFACE,
                fillColor = ToviTheme.PRIMARY,
                bold = true,
                onClick = { onPrimary() },
            ))
        }
        items.forEachIndexed { index, item ->
            contentList.addView(TextView(context).apply {
                text = item.label
                textSize = 14f
                setTextColor(item.textColor)
                typeface = Typeface.create("sans-serif-medium", if (item.bold) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = touchRipple(item.fillColor, 12, item.strokeColor)
                isClickable = true
                isFocusable = true
                accessibilityDelegate = buttonDelegate()
                setOnClickListener {
                    tick(it)
                    item.onClick()
                }
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = dp(8)
            })
        }
        configureCancel(null)
        present()
        return messageView
    }

    private fun configureCancel(label: CharSequence?) {
        if (label.isNullOrBlank()) {
            cancelView.visibility = GONE
        } else {
            cancelView.text = label
            cancelView.visibility = VISIBLE
        }
    }

    private fun present() {
        scrollView.scrollTo(0, 0)
        animate().cancel()
        card.animate().cancel()
        visibility = VISIBLE
        if (ValueAnimator.areAnimatorsEnabled()) {
            alpha = 0f
            card.translationY = dp(32).toFloat()
            animate().alpha(1f).setDuration(170L).setInterpolator(DecelerateInterpolator()).start()
            card.animate().translationY(0f).setDuration(200L).setInterpolator(DecelerateInterpolator()).start()
        } else {
            alpha = 1f
            card.translationY = 0f
        }
    }

    private fun tick(view: View) {
        if (hapticsEnabled) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun touchRipple(fill: Int, radiusDp: Int, stroke: Int? = null): RippleDrawable {
        val r = dp(radiusDp).toFloat()
        val content = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = r
            if (stroke != null) setStroke(maxOf(1, dp(1)), stroke)
        }
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = r
        }
        return RippleDrawable(ColorStateList.valueOf(0x28FFFFFF), content, mask)
    }

    private fun buttonDelegate() = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = Button::class.java.name
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        /** Hosts a [ToviBottomSheet] inside a transparent full-screen Dialog (replaces stock AlertDialog). */
        fun showDialog(
            activity: Activity,
            configure: (ToviBottomSheet, Dialog) -> Unit,
        ): Dialog {
            val sheet = ToviBottomSheet(activity)
            val dialog = Dialog(activity).apply {
                window?.requestFeature(Window.FEATURE_NO_TITLE)
                window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setContentView(sheet)
                window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            sheet.setOnDismissListener { if (dialog.isShowing) dialog.dismiss() }
            configure(sheet, dialog)
            dialog.show()
            return dialog
        }
    }
}
