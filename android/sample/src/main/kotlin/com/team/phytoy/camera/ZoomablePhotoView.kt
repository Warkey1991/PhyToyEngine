package com.team.phytoy.camera

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import android.os.Bundle
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import kotlin.math.abs

/** A bounded photo transform with smooth double-tap zoom and tactile swipe follow. */
internal class ZoomablePhotoView(context: Context) : ImageView(context) {
    private val transform = Matrix()
    private var bitmapWidth = 0
    private var bitmapHeight = 0
    private var fitScale = 1f
    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f
    private val zoom get() = if (fitScale > 0) scale / fitScale else 1f
    var onZoomChanged: ((Boolean) -> Unit)? = null
    /** Navigation is available only at fit scale; enlarged photos keep one-finger panning. */
    var onNavigate: ((Int) -> Unit)? = null
    var canNavigate: ((Int) -> Boolean)? = null
    var onSingleTap: (() -> Unit)? = null
    var onCompare: ((Boolean) -> Unit)? = null
    var hapticsEnabled: Boolean = true
    private var holding = false
    private var swipeBlocked = false
    private var draggingSwipe = false
    private var touchStartX = 0f
    private var touchStartY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var zoomAnimator: ValueAnimator? = null

    private val scaling = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                cancelAnimations()
                swipeBlocked = true
                resetDragOffset(animate = false)
                return true
            }
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomTo(zoom * detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }
        },
    )
    private val gestures = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent): Boolean = true
            override fun onLongPress(event: MotionEvent) {
                if (event.pointerCount != 1 || scaling.isInProgress || draggingSwipe || onCompare == null) return
                holding = true
                swipeBlocked = true
                if (hapticsEnabled) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onCompare?.invoke(true)
            }
            override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
                performClick()
                onSingleTap?.invoke()
                return true
            }
            override fun onDoubleTap(event: MotionEvent): Boolean {
                swipeBlocked = true
                resetDragOffset(animate = false)
                val targetZoom = if (zoom > 1.05f) 1f else 2.5f
                animateZoomTo(targetZoom, event.x, event.y)
                return true
            }
            override fun onScroll(first: MotionEvent?, current: MotionEvent, dx: Float, dy: Float): Boolean {
                if (scaling.isInProgress || current.pointerCount > 1 || zoom <= 1f) return false
                offsetX -= dx
                offsetY -= dy
                applyTransform()
                return true
            }
        },
    )

    init {
        scaleType = ScaleType.MATRIX
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: android.view.View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (bitmapWidth <= 0) return
                if (zoom < MAX_ZOOM) info.addAction(
                    AccessibilityNodeInfo.AccessibilityAction(
                        R.id.review_zoom_in, context.getString(R.string.photo_zoom_in),
                    ),
                )
                if (zoom > 1f) {
                    info.addAction(
                        AccessibilityNodeInfo.AccessibilityAction(
                            R.id.review_zoom_out, context.getString(R.string.photo_zoom_out),
                        ),
                    )
                    info.addAction(
                        AccessibilityNodeInfo.AccessibilityAction(
                            R.id.review_zoom_reset, context.getString(R.string.photo_zoom_reset),
                        ),
                    )
                }
            }
            override fun performAccessibilityAction(host: android.view.View, action: Int, arguments: Bundle?): Boolean {
                if (bitmapWidth <= 0) return super.performAccessibilityAction(host, action, arguments)
                cancelAnimations()
                when (action) {
                    R.id.review_zoom_in -> zoomTo(zoom * 1.5f)
                    R.id.review_zoom_out -> zoomTo(zoom / 1.5f)
                    R.id.review_zoom_reset -> resetZoom()
                    else -> return super.performAccessibilityAction(host, action, arguments)
                }
                announceForAccessibility(context.getString(R.string.photo_zoom_state, zoom))
                return true
            }
        }
    }

    override fun setImageBitmap(bitmap: Bitmap?) {
        cancelAnimations()
        resetDragOffset(animate = false)
        holding = false
        bitmapWidth = bitmap?.width ?: 0
        bitmapHeight = bitmap?.height ?: 0
        super.setImageBitmap(bitmap)
        resetZoom()
    }

    /** Keep the same normalized focal point even when the finished frame has a border. */
    fun compareWith(bitmap: Bitmap) {
        cancelAnimations()
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || width <= 0 || height <= 0) return
        if (bitmap.width == bitmapWidth && bitmap.height == bitmapHeight) {
            // Avoid accumulating fractional translation on repeated press/release cycles.
            super.setImageBitmap(bitmap)
            applyTransform()
            return
        }
        val centerX = (width * .5f - offsetX) / (bitmapWidth * scale)
        val centerY = (height * .5f - offsetY) / (bitmapHeight * scale)
        val relative = zoom
        super.setImageBitmap(bitmap)
        bitmapWidth = bitmap.width
        bitmapHeight = bitmap.height
        fitScale = minOf(width.toFloat() / bitmapWidth, height.toFloat() / bitmapHeight)
        scale = fitScale * relative
        offsetX = width * .5f - centerX * bitmapWidth * scale
        offsetY = height * .5f - centerY * bitmapHeight * scale
        applyTransform()
    }

    fun resetZoom() {
        cancelAnimations()
        if (bitmapWidth > 0 && bitmapHeight > 0 && width > 0 && height > 0) {
            fitScale = minOf(width.toFloat() / bitmapWidth, height.toFloat() / bitmapHeight)
            scale = fitScale
            offsetX = (width - bitmapWidth * scale) / 2f
            offsetY = (height - bitmapHeight * scale) / 2f
        } else {
            fitScale = 1f
            scale = 1f
            offsetX = 0f
            offsetY = 0f
        }
        applyTransform()
    }

    var inspectPixels = false

    fun togglePixelZoom() {
        if (zoom > 1.05f) animateZoomTo(1f, width / 2f, height / 2f)
        else animateZoomTo(MAX_ZOOM, width / 2f, height / 2f)
    }

    private fun animateZoomTo(targetRelative: Float, focalX: Float, focalY: Float) {
        cancelAnimations()
        if (!ValueAnimator.areAnimatorsEnabled() || bitmapWidth <= 0 || width <= 0 || height <= 0) {
            if (targetRelative <= 1.01f) resetZoom() else zoomTo(targetRelative, focalX, focalY)
            return
        }
        val startRelative = zoom
        val clampedTarget = targetRelative.coerceIn(1f, MAX_ZOOM)
        zoomAnimator = ValueAnimator.ofFloat(startRelative, clampedTarget).apply {
            duration = 210L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val value = anim.animatedValue as Float
                if (value <= 1.001f && clampedTarget <= 1.001f) {
                    scale = fitScale
                    offsetX = (width - bitmapWidth * scale) / 2f
                    offsetY = (height - bitmapHeight * scale) / 2f
                    applyTransform()
                } else {
                    zoomTo(value, focalX, focalY)
                }
            }
            start()
        }
    }

    private fun cancelAnimations() {
        zoomAnimator?.cancel()
        zoomAnimator = null
        animate().cancel()
    }

    private fun resetDragOffset(animate: Boolean) {
        draggingSwipe = false
        if (translationX == 0f) return
        if (animate && ValueAnimator.areAnimatorsEnabled()) {
            animate().translationX(0f).setDuration(180L).setInterpolator(DecelerateInterpolator()).start()
        } else {
            animate().cancel()
            translationX = 0f
        }
    }

    private fun zoomTo(relative: Float, focalX: Float = width / 2f, focalY: Float = height / 2f) {
        if (bitmapWidth <= 0 || width <= 0 || height <= 0) return
        val target = fitScale * relative.coerceIn(1f, MAX_ZOOM)
        val factor = target / scale
        offsetX = focalX - (focalX - offsetX) * factor
        offsetY = focalY - (focalY - offsetY) * factor
        scale = target
        applyTransform()
    }

    private fun applyTransform() {
        val imageWidth = bitmapWidth * scale
        val imageHeight = bitmapHeight * scale
        offsetX = if (imageWidth <= width) (width - imageWidth) / 2f else offsetX.coerceIn(width - imageWidth, 0f)
        offsetY = if (imageHeight <= height) (height - imageHeight) / 2f else offsetY.coerceIn(height - imageHeight, 0f)
        transform.setScale(scale, scale)
        transform.postTranslate(offsetX, offsetY)
        imageMatrix = transform
        // Keep individual JPEG samples distinct when inspecting the virtual grid.
        (drawable as? android.graphics.drawable.BitmapDrawable)?.setFilterBitmap(
            !inspectPixels || zoom <= 1.05f || scale <= 1f,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            stateDescription = context.getString(R.string.photo_zoom_state, zoom)
        }
        onZoomChanged?.invoke(zoom > 1.05f)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        resetZoom()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (bitmapWidth <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animate().cancel()
                swipeBlocked = zoom > 1.05f
                draggingSwipe = false
                touchStartX = event.x
                touchStartY = event.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                swipeBlocked = true
                resetDragOffset(animate = false)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!swipeBlocked && !holding && !scaling.isInProgress && zoom <= 1.05f && event.pointerCount == 1) {
                    val dx = event.x - touchStartX
                    val dy = event.y - touchStartY
                    if (!draggingSwipe && abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.4f) {
                        draggingSwipe = true
                    }
                    if (draggingSwipe) {
                        val direction = if (dx < 0f) 1 else -1
                        val allowed = canNavigate?.invoke(direction) ?: true
                        translationX = if (allowed) dx * 0.72f else dx * 0.22f
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                swipeBlocked = true
                resetDragOffset(animate = true)
            }
        }
        if (holding && (event.actionMasked == MotionEvent.ACTION_CANCEL ||
                event.actionMasked == MotionEvent.ACTION_UP || event.pointerCount > 1)
        ) {
            holding = false
            onCompare?.invoke(false)
        }
        scaling.onTouchEvent(event)
        gestures.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val distance = event.x - touchStartX
            val vertical = event.y - touchStartY
            val threshold = 56f * resources.displayMetrics.density
            val navigated = !swipeBlocked && !scaling.isInProgress && zoom <= 1.05f &&
                abs(distance) >= threshold && abs(distance) >= abs(vertical) * 1.5f
            if (navigated) {
                val direction = if (distance < 0f) 1 else -1
                if (canNavigate?.invoke(direction) != false) {
                    resetDragOffset(animate = false)
                    onNavigate?.invoke(direction)
                } else {
                    resetDragOffset(animate = true)
                }
            } else {
                resetDragOffset(animate = true)
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        cancelAnimations()
        super.onDetachedFromWindow()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    companion object { private const val MAX_ZOOM = 4f }
}
