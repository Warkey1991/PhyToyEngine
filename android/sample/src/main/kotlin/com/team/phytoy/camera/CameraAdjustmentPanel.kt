package com.team.phytoy.camera

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Unified, sleek dark-gold frosted adjustment card for precision Zoom and Exposure (EV).
 * Replaces detached stacked pills with a single cohesive Leica-style camera dial card.
 */
internal class CameraAdjustmentPanel(context: Context) : FrameLayout(context) {
    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(2), dp(12), dp(4))
        background = GradientDrawable().apply {
            setColor(0xE8121317.toInt())
            cornerRadius = dp(18).toFloat()
            setStroke(maxOf(1, dp(1)), 0x40FFC629)
        }
        elevation = dp(8f)
        isClickable = true
    }
    private val headerRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val title = TextView(context).apply {
        setTextColor(ACCENT)
        textSize = 15.5f
        typeface = Typeface.create("monospace", Typeface.BOLD)
        gravity = Gravity.CENTER
        includeFontPadding = false
        maxLines = 1
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val slider = DirectionalSeekBar(context).apply {
        id = R.id.adjustment_slider
        splitTrack = false
        thumb = LayerDrawable(arrayOf(
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ACCENT)
                setSize(dp(16), dp(16))
            },
            InsetDrawable(
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                    setSize(dp(12), dp(12))
                },
                dp(2),
            ),
        ))
        val track = GradientDrawable().apply {
            setColor(0x4DFFFFFF)
            setSize(dp(3), dp(3))
            cornerRadius = dp(2).toFloat()
        }
        val fill = ClipDrawable(
            GradientDrawable().apply {
                setColor(ACCENT)
                cornerRadius = dp(2).toFloat()
            },
            Gravity.START,
            ClipDrawable.HORIZONTAL,
        )
        progressDrawable = LayerDrawable(arrayOf(track, fill)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
            setLayerHeight(0, dp(3))
            setLayerHeight(1, dp(3))
            setLayerGravity(0, Gravity.CENTER_VERTICAL)
            setLayerGravity(1, Gravity.CENTER_VERTICAL)
        }
    }
    private val exposureSun = object : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ACCENT
            strokeWidth = dp(1.6f)
            strokeCap = Paint.Cap.ROUND
        }
        override fun onDraw(canvas: Canvas) {
            val x = width / 2f
            val y = height / 2f
            paint.style = Paint.Style.FILL
            canvas.drawCircle(x, y, dp(4f), paint)
            paint.style = Paint.Style.STROKE
            for (i in 0..7) {
                val angle = Math.PI * i / 4.0
                canvas.drawLine(
                    x + (kotlin.math.cos(angle) * dp(6.5f)).toFloat(),
                    y + (kotlin.math.sin(angle) * dp(6.5f)).toFloat(),
                    x + (kotlin.math.cos(angle) * dp(9f)).toFloat(),
                    y + (kotlin.math.sin(angle) * dp(9f)).toFloat(),
                    paint,
                )
            }
        }
    }.apply { visibility = GONE; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    private val resetButton = buildActionButton(R.id.adjustment_reset, isPrimary = false)
    private val doneButton = buildActionButton(R.id.adjustment_done, isPrimary = true)
    private val verticalActions = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        visibility = GONE
    }
    private val bodyScroll = ScrollView(context).apply {
        isFillViewport = false
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
    }
    private enum class Mode { NONE, EXPOSURE, ZOOM }
    private var mode = Mode.NONE
    private var maximumPanelHeight = Int.MAX_VALUE
    private var onValue: ((Int) -> Unit)? = null
    val isVerticalExposure: Boolean get() = slider.vertical
    val isShowingExposure: Boolean get() = visibility == VISIBLE && mode == Mode.EXPOSURE
    val isShowingZoom: Boolean get() = visibility == VISIBLE && mode == Mode.ZOOM

    init {
        id = R.id.adjustment_panel
        visibility = GONE
        resetButton.setText(R.string.camera_adjust_reset)
        doneButton.setText(R.string.camera_adjust_done)
        doneButton.setOnClickListener { dismiss() }

        val scrollContent = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(headerRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(exposureSun, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(22)))
            addView(slider, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
            addView(verticalActions, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        bodyScroll.addView(scrollContent, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        card.addView(bodyScroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) onValue?.invoke(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })
        slider.onVerticalProgress = { progress -> onValue?.invoke(progress) }
        arrangeHorizontalLayout()
    }

    fun showExposure(index: Int, minimum: Int, maximum: Int, step: Float, onSelected: (Int) -> Unit) {
        if (minimum >= maximum || step <= 0f) return
        mode = Mode.EXPOSURE
        setSliderDirection(resources.configuration.fontScale < 1.5f && maximumPanelHeight >= dp(260))
        val update = { value: Int ->
            title.text = context.getString(R.string.camera_adjust_exposure_readout, value * step)
            slider.contentDescription = title.text
        }
        onValue = null
        slider.max = maximum - minimum
        slider.progress = index.coerceIn(minimum, maximum) - minimum
        update(index)
        onValue = { progress ->
            val value = minimum + progress
            update(value)
            onSelected(value)
        }
        resetButton.setOnClickListener {
            val reset = 0.coerceIn(minimum, maximum)
            slider.progress = reset - minimum
            update(reset)
            onSelected(reset)
        }
        present()
    }

    fun showZoom(ratio: Float, minimum: Float, maximum: Float, onSelected: (Float) -> Unit) {
        if (minimum <= 0f || minimum >= maximum) return
        mode = Mode.ZOOM
        setSliderDirection(false)
        val span = ln(maximum / minimum)
        fun fromProgress(progress: Int): Float = (minimum * exp(span * progress / 1000f)).coerceIn(minimum, maximum)
        fun toProgress(value: Float): Int = (ln(value.coerceIn(minimum, maximum) / minimum) / span * 1000f).roundToInt()
        val update = { value: Float ->
            title.text = context.getString(R.string.camera_adjust_zoom_readout, value)
            slider.contentDescription = title.text
        }
        onValue = null
        slider.max = 1000
        slider.progress = toProgress(ratio)
        update(ratio)
        onValue = { progress ->
            val value = fromProgress(progress)
            update(value)
            onSelected(value)
        }
        resetButton.setOnClickListener {
            val reset = 1f.coerceIn(minimum, maximum)
            slider.progress = toProgress(reset)
            update(reset)
            onSelected(reset)
        }
        present()
    }

    fun dismiss(): Boolean {
        if (visibility != VISIBLE) return false
        animate().cancel()
        visibility = GONE
        mode = Mode.NONE
        onValue = null
        return true
    }

    private fun present() {
        val wasVisible = visibility == VISIBLE
        visibility = VISIBLE
        if (!wasVisible && ValueAnimator.areAnimatorsEnabled()) {
            alpha = 0f
            translationY = dp(10).toFloat()
            animate().alpha(1f).translationY(0f).setDuration(160L).setInterpolator(DecelerateInterpolator()).start()
        } else {
            alpha = 1f
            translationY = 0f
        }
    }

    private fun detach(view: View) {
        (view.parent as? android.view.ViewGroup)?.removeView(view)
    }

    private fun arrangeHorizontalLayout() {
        headerRow.removeAllViews()
        verticalActions.removeAllViews()
        detach(resetButton)
        detach(title)
        detach(doneButton)
        card.setPadding(dp(12), dp(2), dp(12), dp(4))
        title.textSize = if (resources.configuration.fontScale >= 1.5f) 14f else 16f
        val compactStacked = resources.configuration.fontScale >= 1.5f
        if (compactStacked) {
            headerRow.addView(title, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(36)))
            verticalActions.orientation = LinearLayout.HORIZONTAL
            verticalActions.visibility = VISIBLE
            verticalActions.addView(resetButton, LinearLayout.LayoutParams(0, dp(48), 1f))
            verticalActions.addView(doneButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(6) })
        } else {
            // Sleek single header row: [Reset]   2.0×   [Done]
            headerRow.addView(resetButton, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)))
            headerRow.addView(title, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            headerRow.addView(doneButton, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)))
            verticalActions.visibility = GONE
        }
    }

    private fun arrangeVerticalLayout() {
        headerRow.removeAllViews()
        verticalActions.removeAllViews()
        detach(resetButton)
        detach(title)
        detach(doneButton)
        card.setPadding(dp(8), dp(8), dp(8), dp(4))
        title.textSize = 12f
        headerRow.addView(title, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        verticalActions.orientation = LinearLayout.VERTICAL
        verticalActions.visibility = VISIBLE
        verticalActions.addView(resetButton, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
        verticalActions.addView(doneButton, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
    }

    private fun setSliderDirection(vertical: Boolean) {
        slider.vertical = vertical
        exposureSun.visibility = if (vertical) VISIBLE else GONE
        slider.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(if (vertical) 128 else 48))
        if (vertical) arrangeVerticalLayout() else arrangeHorizontalLayout()
        requestLayout()
    }

    private fun buildActionButton(viewId: Int, isPrimary: Boolean): TextView = TextView(context).apply {
        id = viewId
        textSize = 12f
        typeface = Typeface.create("sans-serif-medium", if (isPrimary) Typeface.BOLD else Typeface.NORMAL)
        setTextColor(if (isPrimary) ACCENT else ToviTheme.MUTED)
        gravity = Gravity.CENTER
        includeFontPadding = false
        minWidth = dp(48)
        minimumHeight = dp(48)
        setPadding(dp(10), 0, dp(10), 0)
        val fill = GradientDrawable().apply {
            setColor(if (isPrimary) 0x22FFC629 else Color.TRANSPARENT)
            cornerRadius = dp(14).toFloat()
            if (isPrimary) setStroke(maxOf(1, dp(1)), 0x55FFC629)
        }
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(14).toFloat()
        }
        background = InsetDrawable(
            RippleDrawable(ColorStateList.valueOf(0x28FFFFFF), fill, mask),
            0, dp(9), 0, dp(9),
        )
        isClickable = true
        isFocusable = true
    }

    fun setMaximumPanelHeight(height: Int) {
        if (maximumPanelHeight == height) return
        maximumPanelHeight = height.coerceAtLeast(0)
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val parentLimit = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
        else MeasureSpec.getSize(heightMeasureSpec)
        val limit = minOf(parentLimit, maximumPanelHeight)
        val limitedHeight = if (limit == Int.MAX_VALUE) heightMeasureSpec
        else MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST)
        super.onMeasure(widthMeasureSpec, limitedHeight)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun dp(value: Float) = value * resources.displayMetrics.density

    /** Keep the native SeekBar range/keyboard accessibility while drawing refined camera dial ticks. */
    private class DirectionalSeekBar(context: Context) : SeekBar(context) {
        var vertical = false
        var onVerticalProgress: ((Int) -> Unit)? = null
        private val minorTick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55FFFFFF
            strokeWidth = resources.displayMetrics.density
            strokeCap = Paint.Cap.ROUND
        }
        private val majorTick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xAAFFFFFF.toInt()
            strokeWidth = resources.displayMetrics.density * 1.2f
            strokeCap = Paint.Cap.ROUND
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (!vertical) super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            else {
                super.onMeasure(heightMeasureSpec, widthMeasureSpec)
                setMeasuredDimension(measuredHeight, measuredWidth)
            }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            if (vertical) super.onSizeChanged(h, w, oldh, oldw)
            else super.onSizeChanged(w, h, oldw, oldh)
        }

        override fun onDraw(canvas: Canvas) {
            if (!vertical) {
                super.onDraw(canvas)
                val unit = resources.displayMetrics.density
                val left = paddingLeft + unit * 6
                val right = width - paddingRight - unit * 6
                val count = 20
                for (i in 0..count) {
                    val x = left + (right - left) * i / count.toFloat()
                    val major = i % 5 == 0
                    val top = height / 2f + unit * 9f
                    val bottom = top + unit * if (major) 5.5f else 3f
                    canvas.drawLine(x, top, x, bottom, if (major) majorTick else minorTick)
                }
            } else {
                val save = canvas.save()
                canvas.rotate(-90f)
                canvas.translate(-height.toFloat(), 0f)
                super.onDraw(canvas)
                canvas.restoreToCount(save)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!vertical) return super.onTouchEvent(event)
            if (!isEnabled) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    parent?.requestDisallowInterceptTouchEvent(event.actionMasked != MotionEvent.ACTION_UP)
                    isPressed = event.actionMasked != MotionEvent.ACTION_UP
                    progress = (((height - event.y) / height.coerceAtLeast(1)) * max).roundToInt().coerceIn(0, max)
                    onSizeChanged(width, height, width, height)
                    onVerticalProgress?.invoke(progress)
                    if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    isPressed = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
            return true
        }

        override fun performClick(): Boolean { super.performClick(); return true }
    }

    companion object { private const val ACCENT = ToviTheme.PRIMARY }
}
