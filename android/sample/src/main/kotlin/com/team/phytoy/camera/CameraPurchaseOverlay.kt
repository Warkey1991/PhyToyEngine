package com.team.phytoy.camera

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import com.phytoy.engine.PhyToyCameraSession
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/** Values shown to the customer; a price is supplied only by the active store. */
internal data class CameraPurchaseUi(
    val billing: BillingSnapshot = BillingSnapshot(),
    val status: String? = null,
)

/** Native controls over decorative design artwork; billing remains with the host. */
internal class CameraPurchaseOverlay(
    private val activity: Activity,
    private val onDismiss: () -> Unit,
    private val onPreview: (CameraStyle) -> Unit,
    private val onPurchase: (String) -> Unit,
    private val onRestore: () -> Unit,
    private val onRetry: () -> Unit,
    private val isStyleUnlocked: (CameraStyle) -> Boolean = {
        it == CameraStyle.HARINEZUMI_2PP || it == CameraStyle.HARINEZUMI_2PP_MONO
    },
    private val onSelectStyle: ((CameraStyle) -> Unit)? = null,
) : FrameLayout(activity) {
    private val page = FrameLayout(activity)
    private val topBar = PageTopBar(activity)
    private val content = LinearLayout(activity)
    private val scroll = ScrollView(activity)
    private val body = LinearLayout(activity)
    private val hero = FrameLayout(activity)
    private val cameraArt = CameraArtworkView(activity)
    private val heroShade = View(activity)
    private val heroCopy = LinearLayout(activity)
    private val name = label(30f, ToviTheme.TEXT)
    private val positioningBadge = TextView(activity)
    private val bestForScroll = HorizontalScrollView(activity)
    private val bestForRow = LinearLayout(activity)
    private val series = label(10f, ToviTheme.MUTED)
    private val features = label(12f, ToviTheme.TEXT)
    private val description = label(13f, ToviTheme.MUTED)
    private val sampleWallContainer = LinearLayout(activity)
    private val sampleWallHeader = label(12f, ToviTheme.PRIMARY)
    private val sampleWallRow = LinearLayout(activity)
    private val sampleWallImages = List(3) { ImageView(activity) }
    private val trialStatusPill = TextView(activity)
    private val sampleWallExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "PhyToySampleWall").apply { isDaemon = true }
    }
    @Volatile private var released = false
    private val sampleWallLock = Any()
    private val sampleWallCache = linkedMapOf<CameraStyle, List<Bitmap>>()
    private var sampleWallOriginals: List<Bitmap>? = null
    private var sampleWallRequestId = 0L
    private val sampleLightbox = FrameLayout(activity)
    private val sampleLightboxImage = ImageView(activity)
    private val sampleLightboxBadge = TextView(activity)
    private val sampleLightboxHint = TextView(activity)
    private var lightboxDeveloped: Bitmap? = null
    private var lightboxOriginal: Bitmap? = null
    private var lightboxStyleLabel: String = ""
    private val trustBanner = TextView(activity)
    private val proBenefitsCard = LinearLayout(activity)
    private val styleRail = HorizontalScrollView(activity)
    private val styleCards = linkedMapOf<CameraStyle, StyleCard>()
    private val sourceSample = ImageView(activity)
    private val styleSample = ImageView(activity)
    private val styleSampleLabel = label(12f, ToviTheme.PRIMARY)
    private val sourceCard = sampleCard(sourceSample, label(12f, ToviTheme.MUTED).apply {
        setText(R.string.purchase_sample_original_label)
    })
    private val styleCard = sampleCard(styleSample, styleSampleLabel)
    private val comparisonCaption = label(11f, ToviTheme.MUTED)
    private val comparison = LinearLayout(activity)
    private val samples = LinearLayout(activity)
    private val plans = LinearLayout(activity)
    private val allPlan = PurchasePlanCard(R.id.purchase_plan_all)
    private val singlePlan = PurchasePlanCard(R.id.purchase_plan_single)
    private val upgradeNotice = label(12f, ToviTheme.MUTED)
    private var selectedProductId = StyleProducts.ALL_CAMERAS_PRODUCT_ID
    private val price = label(15f, ToviTheme.TEXT)
    private val status = label(13f, ToviTheme.MUTED)
    private val loading = ProgressBar(activity)
    private val previewHint = label(12f, ToviTheme.MUTED)
    private val details = label(12f, ToviTheme.MUTED)
    private val buy = action(R.id.purchase_buy, true)
    private val preview = action(R.id.purchase_preview, false)
    private val restore = action(R.id.purchase_restore, false)
    private val retry = action(R.id.purchase_retry, false)
    private val compare = action(R.id.purchase_compare, false)
    private val auxiliaryActions = LinearLayout(activity)
    private val dockScroll = DecisionScrollView(activity)
    private val purchaseActions = LinearLayout(activity)
    private val oneTime = label(11f, ToviTheme.MUTED)
    private val hiddenAccessibility = linkedMapOf<View, Int>()
    private var previousFocus: View? = null
    private var lastUi = CameraPurchaseUi()
    private var comparisonExpanded = false
    private var bodyWidth = 0
    var currentStyle: CameraStyle? = null
        private set

    init {
        id = R.id.purchase_page
        status.id = R.id.purchase_status
        price.id = R.id.purchase_price
        visibility = GONE
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setBackgroundColor(ToviTheme.SURFACE)
        if (Build.VERSION.SDK_INT >= 28) accessibilityPaneTitle = activity.getString(R.string.purchase_title)
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        topBar.titleView.apply { setText(R.string.purchase_title); textSize = 16f }
        topBar.backButton.id = R.id.purchase_back
        topBar.backButton.contentDescription = activity.getString(R.string.purchase_back)
        topBar.setOnBackClickListener { dismiss() }
        content.orientation = LinearLayout.VERTICAL
        page.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            topMargin = dp(56)
        })
        page.addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP))
        topBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateContentInset() }
        configureScroll(scroll)
        scroll.setPadding(dp(12), dp(4), dp(12), dp(20))
        body.orientation = LinearLayout.VERTICAL
        scroll.addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        content.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        hero.apply { background = ToviTheme.card(activity, 20, 0xFF09090A.toInt()); clipToOutline = true }
        cameraArt.id = R.id.purchase_hero_artwork
        cameraArt.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        hero.addView(cameraArt)
        heroShade.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        hero.addView(heroShade, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        heroCopy.orientation = LinearLayout.VERTICAL
        heroCopy.id = R.id.purchase_hero_copy
        name.apply {
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }
        series.apply { setText(R.string.design_purchase_series); letterSpacing = .16f }
        positioningBadge.apply {
            textSize = 10.5f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(ToviTheme.PRIMARY)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply {
                setColor(0x26FFC629)
                cornerRadius = dp(999).toFloat()
                setStroke(1, 0x66FFC629)
            }
        }
        bestForRow.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bestForScroll.apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(bestForRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        heroCopy.addView(name, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        heroCopy.addView(positioningBadge, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        heroCopy.addView(series, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5) })
        heroCopy.addView(features, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        heroCopy.addView(bestForScroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        heroCopy.addView(description, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        hero.addView(heroCopy)
        add(hero, 0)
        // Live physical-engine 3-scene Sample Wall right under the hero (replaces redundant static film box)
        sampleWallContainer.orientation = LinearLayout.VERTICAL
        sampleWallHeader.apply {
            text = ToviStrings.sampleWallHeader()
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.03f
        }
        sampleWallContainer.addView(sampleWallHeader, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        sampleWallRow.orientation = LinearLayout.HORIZONTAL
        val sceneTags = ToviStrings.sceneTags()
        sampleWallImages.forEachIndexed { index, imageView ->
            val card = FrameLayout(activity).apply {
                background = ToviTheme.card(activity, 12, 0xFF0A0A0C.toInt())
                clipToOutline = true
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    openSampleLightbox(index, sceneTags[index])
                }
            }
            imageView.apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(0xFF121316.toInt())
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
                contentDescription = sceneTags[index]
            }
            card.addView(imageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            val tagView = TextView(activity).apply {
                text = sceneTags[index]
                textSize = 9.5f
                setTextColor(0xF2FFFFFF.toInt())
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                includeFontPadding = false
                setPadding(dp(6), dp(3), dp(6), dp(3))
                background = GradientDrawable().apply {
                    setColor(0xB309090B.toInt())
                    cornerRadius = dp(6).toFloat()
                }
            }
            card.addView(tagView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                setMargins(dp(6), 0, dp(6), dp(6))
            })
            val zoomIcon = TextView(activity).apply {
                text = "⤢"
                textSize = 10f
                setTextColor(0xE6FFC629.toInt())
                gravity = Gravity.CENTER
                includeFontPadding = false
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xB309090B.toInt())
                }
            }
            card.addView(zoomIcon, LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END).apply {
                setMargins(0, dp(5), dp(5), 0)
            })
            sampleWallRow.addView(card, LinearLayout.LayoutParams(0, dp(112), 1f).apply {
                if (index > 0) marginStart = dp(8)
            })
        }
        sampleWallContainer.addView(sampleWallRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
        add(sampleWallContainer, 10)
        // Above-the-fold conversion stack: Trust Banner + Pro Benefits + Pricing Plans BEFORE style rail!
        val priceRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        price.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        priceRow.addView(price, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        loading.apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(ToviTheme.PRIMARY)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        priceRow.addView(loading, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginStart = dp(8) })
        plans.orientation = LinearLayout.VERTICAL
        trustBanner.apply {
            text = ToviStrings.proTrustBanner()
            textSize = 11f
            setTextColor(ToviTheme.PRIMARY)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = GradientDrawable().apply {
                setColor(0x18FFC629)
                cornerRadius = dp(10).toFloat()
                setStroke(1, 0x44FFC629)
            }
        }
        add(trustBanner, 10)
        trialStatusPill.apply {
            textSize = 11f
            setTextColor(0xFFE8EAEE.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(0x14FFFFFF)
                cornerRadius = dp(8).toFloat()
            }
            visibility = GONE
        }
        add(trialStatusPill, 6)
        plans.addView(allPlan, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        plans.addView(singlePlan, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        allPlan.setOnClickListener { selectProduct(StyleProducts.ALL_CAMERAS_PRODUCT_ID) }
        singlePlan.setOnClickListener { currentStyle?.let { StyleProducts.productIds[it] }?.let(::selectProduct) }
        add(plans, 8)
        upgradeNotice.setText(R.string.purchase_upgrade_no_credit)
        add(upgradeNotice, 6)
        proBenefitsCard.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(11))
            background = GradientDrawable().apply {
                setColor(0xFF141519.toInt())
                cornerRadius = dp(14).toFloat()
                setStroke(1, 0x38FFC629)
            }
            addView(TextView(activity).apply {
                text = ToviStrings.proBenefitsHeading()
                textSize = 11f
                letterSpacing = 0.08f
                setTextColor(ToviTheme.PRIMARY)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                includeFontPadding = false
            })
            ToviStrings.proBenefitsBullets().forEach { line ->
                addView(TextView(activity).apply {
                    text = line
                    textSize = 11.5f
                    setTextColor(0xE6F2F4F8.toInt())
                    setLineSpacing(dp(2).toFloat(), 1f)
                    includeFontPadding = false
                }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(5)
                })
            }
        }
        add(proBenefitsCard, 10)
        add(priceRow, 10)
        status.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        add(status, 6)
        // Secondary camera exploration rail below plans
        styleRail.apply { isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; clipToPadding = false }
        val cards = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        CameraStyle.entries.forEach { style ->
            val card = StyleCard(activity, style)
            card.setOnClickListener {
                if (currentStyle == style || lastUi.billing.busy) return@setOnClickListener
                if (onSelectStyle != null) onSelectStyle.invoke(style)
                else { dismiss(); onPreview(style) }
            }
            styleCards[style] = card
            cards.addView(card, LinearLayout.LayoutParams(dp(70), LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
        styleRail.addView(cards, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        add(styleRail, 12)
        previewHint.setText(R.string.purchase_preview_hint)
        add(previewHint, 10)
        auxiliaryActions.orientation = LinearLayout.HORIZONTAL
        auxiliaryActions.addView(preview)
        restore.apply {
            setText(R.string.design_purchase_restore_short)
            contentDescription = activity.getString(R.string.purchase_restore)
            setOnClickListener { onRestore() }
        }
        auxiliaryActions.addView(restore)
        add(auxiliaryActions, 12)
        retry.apply { setText(R.string.purchase_retry); setOnClickListener { onRetry() } }
        add(retry, 8)
        compare.setOnClickListener { setComparisonExpanded(!comparisonExpanded) }
        add(compare, 16)
        comparison.orientation = LinearLayout.VERTICAL
        samples.orientation = LinearLayout.HORIZONTAL
        samples.addView(sourceCard)
        samples.addView(styleCard)
        comparison.addView(samples, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        comparison.addView(comparisonCaption, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        add(comparison, 10)
        sourceSample.contentDescription = activity.getString(R.string.purchase_sample_source)
        setComparisonExpanded(false)
        details.setText(R.string.purchase_details)
        add(details, 16)
        add(label(11f, ToviTheme.MUTED).apply { setText(R.string.purchase_scope) }, 12)
        add(label(11f, ToviTheme.MUTED).apply { setText(R.string.purchase_payment_provider) }, 8)
        // Only one primary decision occupies the fixed dock. Native auxiliary
        // actions and complete store state remain reachable in the body scroll.
        configureScroll(dockScroll)
        dockScroll.isFillViewport = true
        dockScroll.setBackgroundColor(ToviTheme.SURFACE)
        purchaseActions.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(dp(16), dp(10), dp(16), dp(12))
        }
        purchaseActions.addView(buy, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        buy.compoundDrawablePadding = dp(8)
        buy.setCompoundDrawablesRelative(
            PurchaseGlyph(false).apply { setBounds(0, 0, dp(18), dp(22)) }, null,
            PurchaseGlyph(true).apply { setBounds(0, 0, dp(10), dp(22)) }, null,
        )
        oneTime.apply { setText(R.string.design_purchase_lifetime); gravity = Gravity.CENTER }
        purchaseActions.addView(oneTime, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        dockScroll.addView(purchaseActions, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        content.addView(dockScroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        buy.setOnClickListener {
            if (lastUi.billing.canPurchase(selectedProductId)) onPurchase(selectedProductId)
        }
        preview.setOnClickListener {
            val style = currentStyle ?: return@setOnClickListener
            dismiss()
            onPreview(style)
        }
        setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val system = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(system.left, system.top, system.right, system.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setupSampleLightbox()
        updateLayout(dp(resources.configuration.screenWidthDp), dp(resources.configuration.screenHeightDp))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateLayout(w - paddingLeft - paddingRight, h - paddingTop - paddingBottom)
    }

    private fun updateLayout(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val largeFont = resources.configuration.fontScale >= 1.5f
        val sideActions = width > height && width >= dp(600)
        val dockWidth = dp(if (largeFont) 280 else 232)
        content.orientation = if (sideActions) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        scroll.layoutParams = if (sideActions) LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            else LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        dockScroll.layoutParams = if (sideActions) LinearLayout.LayoutParams(dockWidth, LayoutParams.MATCH_PARENT)
            else LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        dockScroll.reserveBodyHeight = if (sideActions) 0 else dp(if (largeFont) 136 else 96)
        bodyWidth = maxOf(dp(96), width - (if (sideActions) dockWidth else 0) - scroll.paddingLeft - scroll.paddingRight)
        val street = currentStyle == CameraStyle.STREET_84
        topBar.titleView.visibility = if (street) GONE else VISIBLE
        topBar.setBackgroundColor(if (street) android.graphics.Color.TRANSPARENT else ToviTheme.SURFACE)
        updateContentInset()
        scroll.setPadding(dp(if (street) 0 else 12), dp(if (street) 0 else 4), dp(if (street) 0 else 12), dp(20))
        bodyWidth = maxOf(dp(96), width - (if (sideActions) dockWidth else 0) - scroll.paddingLeft - scroll.paddingRight)
        for (index in 0 until body.childCount) {
            val child = body.getChildAt(index)
            (child.layoutParams as LinearLayout.LayoutParams).apply {
                marginStart = dp(if (street && child !== hero) 12 else 0)
                marginEnd = marginStart
            }.also { child.layoutParams = it }
        }
        hero.background = if (street) GradientDrawable().apply { setColor(ToviTheme.SURFACE) }
            else ToviTheme.card(activity, 20, 0xFF09090A.toInt())
        val stackedHero = largeFont || resources.configuration.fontScale >= 1.3f || bodyWidth < dp(340)
        val artHeight = if (street) (bodyWidth * .58f).toInt().coerceIn(dp(140), dp(220)) else dp(148)
        val contentWidth = (bodyWidth - dp(40)).coerceAtLeast(0)
        val copyWidth = (contentWidth * .56f).toInt()
        val artWidth = contentWidth - copyWidth
        hero.minimumHeight = if (stackedHero || street) 0 else dp(142)
        cameraArt.layoutParams = when {
            stackedHero || street -> LayoutParams(LayoutParams.MATCH_PARENT, artHeight, Gravity.TOP)
            // An explicit height avoids FrameLayout's single MATCH_PARENT
            // child measuring to zero inside the scrolling WRAP_CONTENT hero.
            else -> LayoutParams(artWidth, artHeight, Gravity.END or Gravity.CENTER_VERTICAL)
                .apply { marginEnd = dp(12) }
        }
        heroCopy.layoutParams = when {
            stackedHero -> LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP)
                .apply { setMargins(dp(16), artHeight + dp(12), dp(16), dp(16)) }
            street -> LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP)
                .apply { setMargins(dp(16), artHeight + dp(4), dp(16), dp(16)) }
            else -> LayoutParams(copyWidth, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL)
                .apply { setMargins(dp(16), dp(16), dp(8), dp(16)) }
        }
        heroCopy.gravity = if (street) Gravity.CENTER_HORIZONTAL else Gravity.START
        name.gravity = if (street) Gravity.CENTER else Gravity.START
        features.gravity = if (street) Gravity.CENTER else Gravity.START
        name.textSize = if (street && !largeFont) 36f else 30f
        heroShade.visibility = if (street) VISIBLE else GONE
        heroShade.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x0009090A, 0x0009090A, 0xEF09090A.toInt()))
        val stackedActions = largeFont || bodyWidth < dp(300)
        auxiliaryActions.orientation = if (stackedActions) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        listOf(preview, restore).filter { it.parent === auxiliaryActions }.forEachIndexed { index, button ->
            button.layoutParams = if (stackedActions) LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { if (index > 0) topMargin = dp(8) }
                else LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { if (index > 0) marginStart = dp(8) }
        }
        buy.textSize = if (largeFont) 16f else 18f
        preview.textSize = if (lastUi.billing.allCamerasUnlocked) 16f else 13f
        val stackedSamples = largeFont || bodyWidth < dp(300)
        samples.orientation = if (stackedSamples) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        sourceCard.layoutParams = if (stackedSamples) LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            else LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
        styleCard.layoutParams = if (stackedSamples) LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
            else LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) }
        listOf(sourceSample, styleSample).forEach {
            it.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(if (stackedSamples) 208 else 144))
        }
        val cardWidth = if (largeFont) dp(94) else maxOf(dp(48), (bodyWidth - dp(32)) / 5)
        styleCards.values.forEach {
            it.layoutParams = LinearLayout.LayoutParams(cardWidth, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
            it.setArtworkHeight(if (largeFont) dp(68) else cardWidth)
        }
    }

    private fun updateContentInset() {
        val inset = if (currentStyle == CameraStyle.STREET_84) 0 else maxOf(dp(56), topBar.height)
        val params = content.layoutParams as LayoutParams
        if (params.topMargin != inset) {
            params.topMargin = inset
            content.layoutParams = params
        }
    }

    fun isShowing() = visibility == VISIBLE

    fun show(style: CameraStyle, ui: CameraPurchaseUi) {
        val changedStyle = currentStyle != style
        if (changedStyle) selectedProductId = StyleProducts.ALL_CAMERAS_PRODUCT_ID
        currentStyle = style
        val styledName = SpannableString(style.uiName(activity))
        Regex("\\d+[+]*").find(styledName)?.let {
            styledName.setSpan(ForegroundColorSpan(ToviTheme.PRIMARY), it.range.first, it.range.last + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        name.text = styledName
        positioningBadge.text = style.positioningBadge()
        bestForRow.removeAllViews()
        style.bestForChips().forEachIndexed { idx, chipText ->
            val chip = TextView(activity).apply {
                text = chipText
                textSize = 9.5f
                maxLines = 1
                setTextColor(ToviTheme.TEXT)
                includeFontPadding = false
                setPadding(dp(7), dp(3), dp(7), dp(3))
                background = GradientDrawable().apply {
                    setColor(0x20FFFFFF)
                    cornerRadius = dp(6).toFloat()
                }
            }
            bestForRow.addView(chip, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                if (idx > 0) marginStart = dp(5)
            })
        }
        description.setText(style.descriptionRes)
        features.text = style.uiTagline(activity)
        val street = style == CameraStyle.STREET_84
        series.visibility = GONE
        description.visibility = GONE
        sampleWallContainer.visibility = VISIBLE
        loadSampleWall(style)
        styleRail.visibility = VISIBLE
        cameraArt.showHero(style)
        sourceSample.setImageResource(when (style) {
            CameraStyle.HARINEZUMI_2PP -> R.drawable.style_source_dh_color
            CameraStyle.HARINEZUMI_2PP_MONO -> R.drawable.style_source_dh_mono
            CameraStyle.AGFA_505 -> R.drawable.style_source_digital
            CameraStyle.PIENI_8 -> R.drawable.style_source_dh_color
            CameraStyle.CCD_2003 -> R.drawable.style_source_digital
            CameraStyle.CLASSIC_NC -> R.drawable.style_source_street
            CameraStyle.DIGITAL_01 -> R.drawable.style_source_digital
            CameraStyle.PLASTIC_82 -> R.drawable.style_source_plastic
            CameraStyle.STREET_84 -> R.drawable.style_source_street
            CameraStyle.FISHEYE_05 -> R.drawable.style_source_fisheye
        })
        styleSample.setImageResource(when (style) {
            CameraStyle.HARINEZUMI_2PP -> R.drawable.style_sample_dh_color
            CameraStyle.HARINEZUMI_2PP_MONO -> R.drawable.style_sample_dh_mono
            CameraStyle.AGFA_505 -> R.drawable.style_sample_digital
            CameraStyle.PIENI_8 -> R.drawable.style_sample_dh_color
            CameraStyle.CCD_2003 -> R.drawable.style_sample_digital
            CameraStyle.CLASSIC_NC -> R.drawable.style_sample_street
            CameraStyle.DIGITAL_01 -> R.drawable.style_sample_digital
            CameraStyle.PLASTIC_82 -> R.drawable.style_sample_plastic
            CameraStyle.STREET_84 -> R.drawable.style_sample_street
            CameraStyle.FISHEYE_05 -> R.drawable.style_sample_fisheye
        })
        styleSample.contentDescription = activity.getString(R.string.purchase_sample_style, style.name(activity))
        styleSampleLabel.text = style.uiName(activity)
        comparisonCaption.text = activity.getString(R.string.purchase_sample_caption, style.name(activity))
        if (changedStyle) setComparisonExpanded(false)
        update(ui)
        updateLayout(if (width > 0) width - paddingLeft - paddingRight else dp(resources.configuration.screenWidthDp),
            if (height > 0) height - paddingTop - paddingBottom else dp(resources.configuration.screenHeightDp))
        if (isShowing()) {
            if (changedStyle) scroll.post { if (isShowing()) scroll.scrollTo(0, 0) }
            revealSelectedCard(style)
            return
        }
        previousFocus = activity.currentFocus
        (parent as? ViewGroup)?.let { group ->
            for (index in 0 until group.childCount) {
                val sibling = group.getChildAt(index)
                if (sibling !== this) {
                    hiddenAccessibility[sibling] = sibling.importantForAccessibility
                    sibling.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
            }
        }
        visibility = VISIBLE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        requestApplyInsets()
        scroll.post { if (isShowing()) scroll.scrollTo(0, 0) }
        dockScroll.post { if (isShowing()) dockScroll.scrollTo(0, 0) }
        revealSelectedCard(style)
        topBar.backButton.requestFocus()
        if (Build.VERSION.SDK_INT < 28) {
            val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            event.text.add(activity.getString(R.string.purchase_title))
            sendAccessibilityEventUnchecked(event)
        }
    }

    private fun selectProduct(id: String) {
        if (lastUi.billing.busy || id !in StyleProducts.allProductIds) return
        selectedProductId = id
        update(lastUi)
    }

    fun update(ui: CameraPurchaseUi) {
        val ownedChanged = lastUi.billing.allCamerasUnlocked != ui.billing.allCamerasUnlocked
        lastUi = ui
        val state = ui.billing
        val style = currentStyle
        val singleId = style?.let { StyleProducts.productIds[it] }
        if (singleId == null || state.ownsProduct(selectedProductId)) selectedProductId = StyleProducts.ALL_CAMERAS_PRODUCT_ID
        val allOwned = state.allCamerasUnlocked
        val currentOwned = style?.let(state::isUnlocked) == true
        val pending = state.hasPendingOverlap(selectedProductId)
        val connecting = state.connection == BillingConnection.CONNECTING
        val product = state.products[selectedProductId]
        val localPrice = product?.formattedPrice
        val canBuy = state.canPurchase(selectedProductId) && !localPrice.isNullOrBlank()
        val selectionName = if (selectedProductId == StyleProducts.ALL_CAMERAS_PRODUCT_ID)
            activity.getString(R.string.purchase_all_title) else style?.uiName(activity).orEmpty()
        val allBenefit = if (singleId == null && !allOwned && !currentOwned) {
            activity.getString(R.string.purchase_all_benefit) + "\n" + ToviStrings.allBundleExclusiveNote()
        } else {
            activity.getString(R.string.purchase_all_benefit)
        }
        val savingsPercent = computeBundleSavingsPercent(state)
        allPlan.update(activity.getString(R.string.purchase_all_title),
            allBenefit, state.products[StyleProducts.ALL_CAMERAS_PRODUCT_ID],
            selectedProductId == StyleProducts.ALL_CAMERAS_PRODUCT_ID, allOwned,
            state.hasPendingOverlap(StyleProducts.ALL_CAMERAS_PRODUCT_ID), !state.busy,
            badgeText = if (!allOwned) ToviStrings.bestValueBadge(savingsPercent) else null)
        singlePlan.visibility = if (singleId == null || allOwned) GONE else VISIBLE
        singlePlan.update(activity.getString(R.string.purchase_single_title, style?.uiName(activity).orEmpty()),
            activity.getString(R.string.purchase_single_benefit), singleId?.let { state.products[it] },
            selectedProductId == singleId, currentOwned, singleId?.let(state::hasPendingOverlap) == true,
            !state.busy && !currentOwned)
        plans.visibility = if (allOwned) GONE else VISIBLE
        trustBanner.visibility = if (allOwned) GONE else VISIBLE
        proBenefitsCard.visibility = if (allOwned) GONE else VISIBLE
        if (BuildConfig.HAS_IN_APP_PURCHASES && !allOwned) {
            val remainingCameraTrials = ProTrialStore(activity.applicationContext).remainingCameraShots()
            trialStatusPill.text = if (currentOwned) {
                ToviStrings.trialOtherCamerasHint(remainingCameraTrials)
            } else {
                ToviStrings.trialStatusLine(remainingCameraTrials)
            }
            trialStatusPill.visibility = VISIBLE
        } else {
            trialStatusPill.visibility = GONE
        }
        val ownedSingleCount = state.ownedProductIds.count { it in StyleProducts.productIds.values }
        val remainingLockedCameras = (CameraStyle.entries.size - state.unlockedStyles.size).coerceAtLeast(0)
        upgradeNotice.text = if (!allOwned && ownedSingleCount > 0) {
            activity.getString(R.string.purchase_upgrade_no_credit) + "\n" +
                ToviStrings.upgradeRemainingSummary(remainingLockedCameras)
        } else {
            activity.getString(R.string.purchase_upgrade_no_credit)
        }
        upgradeNotice.visibility = if (!allOwned && ownedSingleCount > 0) VISIBLE else GONE
        price.text = when {
            allOwned -> activity.getString(R.string.purchase_all_owned)
            !localPrice.isNullOrBlank() -> activity.getString(R.string.purchase_selected_price, selectionName, localPrice)
            connecting -> activity.getString(R.string.purchase_price_loading)
            else -> activity.getString(R.string.purchase_price_unavailable)
        }
        val message = ui.status?.takeIf { it.isNotBlank() } ?: when {
            pending -> activity.getString(R.string.billing_pending)
            state.busy -> activity.getString(R.string.billing_processing)
            !allOwned && !canBuy -> activity.getString(R.string.billing_unavailable)
            else -> null
        }
        status.text = message.orEmpty()
        status.visibility = if (message.isNullOrBlank()) GONE else VISIBLE
        loading.visibility = if (state.busy && !allOwned && !pending) VISIBLE else GONE
        buy.text = when {
            pending -> activity.getString(R.string.purchase_pending_action)
            state.busy -> activity.getString(R.string.purchase_busy_action)
            connecting -> activity.getString(R.string.purchase_price_loading)
            canBuy && selectedProductId == StyleProducts.ALL_CAMERAS_PRODUCT_ID -> activity.getString(R.string.purchase_buy_all, localPrice)
            canBuy -> activity.getString(R.string.purchase_buy_single, selectionName, localPrice)
            else -> activity.getString(R.string.purchase_buy_unavailable)
        }
        buy.visibility = if (allOwned) GONE else VISIBLE
        buy.isEnabled = canBuy
        buy.alpha = if (canBuy) 1f else 0.5f
        preview.setText(if (currentOwned) R.string.purchase_use_camera else R.string.purchase_preview)
        preview.background = ToviTheme.actionBackground(activity, primary = allOwned)
        preview.setTextColor(if (allOwned) ToviTheme.SURFACE else ToviTheme.TEXT)
        positionPreview(allOwned)
        oneTime.visibility = if (allOwned) GONE else VISIBLE
        previewHint.visibility = if (currentOwned) GONE else VISIBLE
        details.visibility = if (allOwned) GONE else VISIBLE
        restore.isEnabled = !state.busy
        restore.alpha = if (restore.isEnabled) 1f else 0.5f
        retry.visibility = if (!allOwned && !canBuy && !pending) VISIBLE else GONE
        retry.isEnabled = !state.busy
        retry.alpha = if (retry.isEnabled) 1f else 0.5f
        styleCards.forEach { (camera, card) ->
            card.update(selected = camera == style, unlocked = state.isUnlocked(camera), enabled = !state.busy)
        }
        if (ownedChanged && width > 0) updateLayout(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom)
    }

    /** A whole card is one radio choice, with wrapping copy and a 48dp minimum target. */
    private inner class PurchasePlanCard(id: Int) : LinearLayout(activity) {
        private val headerRow = LinearLayout(activity)
        private val title = label(15.5f, ToviTheme.TEXT)
        private val badge = TextView(activity)
        private val benefit = label(11.5f, ToviTheme.MUTED)
        private val amount = label(15f, ToviTheme.PRIMARY)
        init {
            this.id = id
            orientation = VERTICAL
            minimumHeight = dp(68)
            isClickable = true
            isFocusable = true
            setPadding(dp(14), dp(11), dp(14), dp(11))
            headerRow.orientation = HORIZONTAL
            headerRow.gravity = Gravity.CENTER_VERTICAL
            headerRow.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            title.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            badge.apply {
                textSize = 9.5f
                setTextColor(android.graphics.Color.BLACK)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                includeFontPadding = false
                setPadding(dp(7), dp(3), dp(7), dp(3))
                background = GradientDrawable().apply {
                    setColor(ToviTheme.PRIMARY)
                    cornerRadius = dp(999).toFloat()
                }
                visibility = GONE
            }
            headerRow.addView(title, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            headerRow.addView(badge, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            })
            addView(headerRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            listOf(benefit, amount).forEach { text ->
                text.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                addView(text, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(4) })
            }
            accessibilityDelegate = object : AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.RadioButton"
                    info.isCheckable = true
                    info.isChecked = isSelected
                }
            }
        }
        fun update(
            name: String,
            hint: String,
            product: BillingProduct?,
            selected: Boolean,
            owned: Boolean,
            pending: Boolean,
            enabled: Boolean,
            badgeText: String? = null,
        ) {
            title.text = name
            badge.text = badgeText.orEmpty()
            badge.visibility = if (badgeText.isNullOrBlank()) GONE else VISIBLE
            // Put badge on its own row above title under large fonts, narrow widths, or long titles so title is never squeezed.
            val stackBadge = badge.visibility == VISIBLE &&
                (resources.configuration.fontScale >= 1.3f || resources.configuration.screenWidthDp < 380 || name.length > 22)
            (badge.parent as? ViewGroup)?.removeView(badge)
            (title.parent as? ViewGroup)?.removeView(title)
            if (stackBadge) {
                headerRow.orientation = VERTICAL
                headerRow.gravity = Gravity.START
                headerRow.addView(badge, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(4)
                })
                headerRow.addView(title, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            } else {
                headerRow.orientation = HORIZONTAL
                headerRow.gravity = Gravity.CENTER_VERTICAL
                headerRow.addView(title, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                headerRow.addView(badge, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(8)
                })
            }
            benefit.text = hint
            amount.text = when {
                owned -> activity.getString(R.string.purchase_owned)
                pending -> activity.getString(R.string.purchase_pending_action)
                !product?.formattedPrice.isNullOrBlank() -> product?.formattedPrice
                else -> activity.getString(R.string.purchase_price_unavailable)
            }
            isSelected = selected
            isEnabled = enabled
            background = ToviTheme.card(activity, 14).apply { setStroke(dp(if (selected) 2 else 1), if (selected) ToviTheme.PRIMARY else ToviTheme.MUTED) }
            alpha = if (enabled || owned) 1f else .6f
            contentDescription = listOf(name, hint, amount.text).joinToString(". ")
        }
    }

    private fun positionPreview(owned: Boolean) {
        val destination = if (owned) purchaseActions else auxiliaryActions
        if (preview.parent === destination) return
        (preview.parent as? ViewGroup)?.removeView(preview)
        destination.addView(preview, 0, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun revealSelectedCard(style: CameraStyle) {
        styleRail.post {
            if (!isShowing() || currentStyle != style) return@post
            val card = styleCards[style] ?: return@post
            if (card.left < styleRail.scrollX) styleRail.scrollTo(card.left, 0)
            else if (card.right > styleRail.scrollX + styleRail.width) styleRail.scrollTo(card.right - styleRail.width, 0)
        }
    }

    private fun setComparisonExpanded(expanded: Boolean) {
        comparisonExpanded = expanded
        comparison.visibility = if (expanded) VISIBLE else GONE
        compare.setText(if (expanded) R.string.design_purchase_compare_hide else R.string.design_purchase_compare)
        if (Build.VERSION.SDK_INT >= 30) compare.stateDescription = activity.getString(
            if (expanded) R.string.design_purchase_expanded else R.string.design_purchase_collapsed)
    }

    fun dismiss(): Boolean {
        if (sampleLightbox.visibility == VISIBLE) {
            closeSampleLightbox()
            return true
        }
        if (!isShowing()) return false
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        hiddenAccessibility.forEach { (view, previous) -> view.importantForAccessibility = previous }
        hiddenAccessibility.clear()
        previousFocus?.takeIf { it.isAttachedToWindow && it.isShown && it.isEnabled && it.isFocusable }?.requestFocus()
        previousFocus = null
        currentStyle = null
        onDismiss()
        return true
    }

    private fun configureScroll(view: ScrollView) {
        view.isFillViewport = false
        view.isVerticalScrollBarEnabled = false
        view.isHorizontalScrollBarEnabled = false
        view.overScrollMode = OVER_SCROLL_NEVER
        view.clipToPadding = false
    }

    private fun sampleCard(image: ImageView, caption: TextView) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = ToviTheme.card(activity, 16)
        clipToOutline = true
        image.scaleType = ImageView.ScaleType.FIT_CENTER
        image.setBackgroundColor(ToviTheme.SURFACE)
        addView(image, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(176)))
        caption.setPadding(dp(12), dp(10), dp(12), dp(10))
        addView(caption, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun label(size: Float, color: Int) = TextView(activity).apply {
        textSize = size
        setTextColor(color)
        includeFontPadding = false
    }

    private fun add(view: View, top: Int) = body.addView(view,
        LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })

    private fun action(id: Int, primary: Boolean) = Button(activity).apply {
        this.id = id
        isAllCaps = false
        textSize = if (primary) 18f else 13f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        includeFontPadding = false
        minHeight = dp(if (primary) 52 else 48)
        minimumHeight = minHeight
        minWidth = 0
        minimumWidth = 0
        elevation = 0f
        stateListAnimator = null
        setPadding(dp(12), dp(10), dp(12), dp(10))
        setTextColor(if (primary) ToviTheme.SURFACE else ToviTheme.TEXT)
        background = ToviTheme.actionBackground(activity, primary)
    }

    private fun computeBundleSavingsPercent(state: BillingSnapshot): Int? {
        val allProduct = state.products[StyleProducts.ALL_CAMERAS_PRODUCT_ID] ?: return null
        val allMicros = allProduct.priceAmountMicros?.takeIf { it > 0L } ?: return null
        val currency = allProduct.currencyCode?.takeIf { it.isNotBlank() } ?: return null
        val singles = StyleProducts.productIds.values.map { id ->
            val p = state.products[id] ?: return null
            if (p.currencyCode != currency) return null
            p.priceAmountMicros?.takeIf { it > 0L } ?: return null
        }
        val singleTotal = singles.sum()
        if (singleTotal <= allMicros) return null
        return (((singleTotal - allMicros) * 100L) / singleTotal).toInt().takeIf { it in 1..95 }
    }

    fun release() {
        if (released) return
        released = true
        sampleWallRequestId += 1L
        closeSampleLightbox()
        sampleWallImages.forEach { it.setImageDrawable(null) }
        sampleLightboxImage.setImageDrawable(null)
        sampleWallExecutor.shutdownNow()
        runCatching { sampleWallExecutor.awaitTermination(300L, TimeUnit.MILLISECONDS) }
        // Only recycle under sampleWallLock, which also guards getPixels() and released checks.
        synchronized(sampleWallLock) { recycleSampleBitmapsLocked() }
    }

    private fun recycleSampleBitmapsLocked() {
        sampleWallCache.values.flatten().forEach { if (!it.isRecycled) it.recycle() }
        sampleWallCache.clear()
        sampleWallOriginals?.forEach { if (!it.isRecycled) it.recycle() }
        sampleWallOriginals = null
    }

    private fun setupSampleLightbox() {
        sampleLightbox.apply {
            visibility = GONE
            isClickable = true
            isFocusable = true
            setBackgroundColor(0xFF08080A.toInt())
        }
        sampleLightboxImage.apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            isClickable = true
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        lightboxOriginal?.let { orig ->
                            if (!orig.isRecycled) {
                                setImageBitmap(orig)
                                sampleLightboxBadge.text = ToviStrings.lightboxOriginalBadge()
                                sampleLightboxBadge.setTextColor(ToviTheme.TEXT)
                                v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                            }
                        }
                        true
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        lightboxDeveloped?.let { dev ->
                            if (!dev.isRecycled) {
                                setImageBitmap(dev)
                                sampleLightboxBadge.text = lightboxStyleLabel
                                sampleLightboxBadge.setTextColor(ToviTheme.PRIMARY)
                            }
                        }
                        true
                    }
                    else -> false
                }
            }
        }
        sampleLightbox.addView(sampleLightboxImage, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            setMargins(dp(16), dp(72), dp(16), dp(96))
        })

        sampleLightboxBadge.apply {
            textSize = 13f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(ToviTheme.PRIMARY)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(0xCC16171A.toInt())
                cornerRadius = dp(999).toFloat()
                setStroke(1, 0x55FFC629)
            }
        }
        sampleLightbox.addView(sampleLightboxBadge, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
            setMargins(dp(16), dp(18), dp(72), 0)
        })

        val closeBtn = TextView(activity).apply {
            text = "✕"
            contentDescription = ToviStrings.closeLabel()
            textSize = 16f
            setTextColor(ToviTheme.TEXT)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xCC1E2025.toInt())
                setStroke(1, 0x44FFFFFF)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { closeSampleLightbox() }
        }
        sampleLightbox.addView(closeBtn, LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(10), dp(12), 0)
        })

        sampleLightboxHint.apply {
            text = ToviStrings.lightboxHint()
            textSize = 12f
            setTextColor(ToviTheme.TEXT)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply {
                setColor(0xCC16171A.toInt())
                cornerRadius = dp(999).toFloat()
                setStroke(1, 0x33FFFFFF)
            }
        }
        sampleLightbox.addView(sampleLightboxHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            setMargins(dp(16), 0, dp(16), dp(28))
        })
        addView(sampleLightbox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun openSampleLightbox(index: Int, sceneName: String) {
        val style = currentStyle ?: return
        val (dev, orig) = synchronized(sampleWallLock) {
            val developedList = sampleWallCache[style] ?: return
            val devBmp = developedList.getOrNull(index)?.takeUnless { it.isRecycled } ?: return
            val origBmp = sampleWallOriginals?.getOrNull(index)?.takeUnless { it.isRecycled }
            devBmp to origBmp
        }
        lightboxDeveloped = dev
        lightboxOriginal = orig
        lightboxStyleLabel = "${style.uiName(activity)} · $sceneName"
        sampleLightboxBadge.text = lightboxStyleLabel
        sampleLightboxBadge.setTextColor(ToviTheme.PRIMARY)
        sampleLightboxImage.setImageBitmap(dev)
        sampleLightbox.visibility = VISIBLE
        sampleLightbox.alpha = 0f
        sampleLightbox.animate().alpha(1f).setDuration(150L).start()
    }

    private fun closeSampleLightbox() {
        sampleLightbox.visibility = GONE
        lightboxDeveloped = null
        lightboxOriginal = null
    }

    private fun loadSampleWall(style: CameraStyle) {
        if (released) return
        val requestId = ++sampleWallRequestId
        val cached = synchronized(sampleWallLock) { sampleWallCache[style] }
        if (cached != null && cached.size == sampleWallImages.size && cached.none { it.isRecycled }) {
            sampleWallImages.forEachIndexed { idx, view -> view.setImageBitmap(cached[idx]) }
            return
        }
        val appContext = activity.applicationContext
        val profileAsset = style.toyProfileAsset
        runCatching {
            sampleWallExecutor.execute {
                if (released) return@execute
                val originals = synchronized(sampleWallLock) {
                    sampleWallOriginals?.takeIf {
                        !released && it.size == sampleWallImages.size && it.none { bmp -> bmp.isRecycled }
                    }
                } ?: listOf(
                    decodeSceneSource(appContext, R.drawable.style_source_dh_color, null),
                    decodeSceneSource(appContext, R.drawable.design_street_reference, Rect(36, 920, 312, 1276)),
                    decodeSceneSource(appContext, R.drawable.design_street_reference, Rect(335, 920, 607, 1276)),
                ).mapNotNull { raw ->
                    if (raw == null) return@mapNotNull null
                    val maxEdge = 480
                    val scale = minOf(maxEdge.toFloat() / raw.width, maxEdge.toFloat() / raw.height, 1f)
                    val tw = (raw.width * scale).toInt().coerceAtLeast(32)
                    val th = (raw.height * scale).toInt().coerceAtLeast(32)
                    if (tw != raw.width || th != raw.height) {
                        Bitmap.createScaledBitmap(raw, tw, th, true).also { if (it !== raw) raw.recycle() }
                    } else raw
                }.also { list ->
                    if (list.size == sampleWallImages.size) {
                        synchronized(sampleWallLock) {
                            if (released) list.forEach { if (!it.isRecycled) it.recycle() }
                            else sampleWallOriginals = list
                        }
                    }
                }
                if (released || originals.size != sampleWallImages.size) return@execute
                val rendered = originals.mapNotNull { source ->
                    // Snapshot pixels under sampleWallLock so release() can never recycle mid-getPixels().
                    val snapshot = synchronized(sampleWallLock) {
                        if (released || source.isRecycled) null
                        else {
                            val sw = source.width
                            val sh = source.height
                            val pixels = IntArray(sw * sh)
                            source.getPixels(pixels, 0, sw, 0, 0, sw, sh)
                            Triple(sw, sh, pixels)
                        }
                    } ?: return@mapNotNull null
                    runCatching {
                        val (sw, sh, pixels) = snapshot
                        val developed = PhyToyCameraSession.renderArgb(appContext, pixels, sw, sh, profileAsset)
                        Bitmap.createBitmap(developed, sw, sh, Bitmap.Config.ARGB_8888)
                    }.getOrNull()
                }
                if (released || rendered.size != sampleWallImages.size) {
                    rendered.forEach { if (!it.isRecycled) it.recycle() }
                    return@execute
                }
                val stored = synchronized(sampleWallLock) {
                    if (released) {
                        rendered.forEach { if (!it.isRecycled) it.recycle() }
                        false
                    } else {
                        sampleWallCache[style] = rendered
                        true
                    }
                }
                if (!stored) return@execute
                post {
                    if (!released && requestId == sampleWallRequestId && currentStyle == style && isShowing()) {
                        sampleWallImages.forEachIndexed { idx, view -> view.setImageBitmap(rendered[idx]) }
                    }
                }
            }
        }
    }

    private fun decodeSceneSource(context: Context, resId: Int, region: Rect?): Bitmap? = runCatching {
        if (region == null) {
            BitmapFactory.decodeResource(
                context.resources, resId,
                BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 },
            )
        } else {
            context.resources.openRawResource(resId).use { stream ->
                val decoder = BitmapRegionDecoder.newInstance(stream, false) ?: return@use null
                try {
                    val safe = Rect(region).apply { intersect(0, 0, decoder.width, decoder.height) }
                    decoder.decodeRegion(safe, BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    })
                } finally {
                    decoder.recycle()
                }
            }
        }
    }.getOrNull()

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    /** Decorative lock/arrow inside the native, store-state-controlled CTA. */
    private class PurchaseGlyph(private val chevron: Boolean) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ToviTheme.SURFACE
            strokeWidth = 2.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()
        override fun draw(canvas: Canvas) {
            val save = canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.scale(bounds.width() / 18f, bounds.height() / 22f)
            paint.style = Paint.Style.STROKE
            if (chevron) {
                path.reset(); path.moveTo(4f, 5f); path.lineTo(13f, 11f); path.lineTo(4f, 17f)
                canvas.drawPath(path, paint)
            } else {
                canvas.drawRoundRect(5f, 2.5f, 13f, 13f, 4f, 4f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(2f, 10f, 16f, 21f, 2f, 2f, paint)
                paint.color = ToviTheme.PRIMARY
                canvas.drawCircle(9f, 14f, 1.4f, paint)
                canvas.drawRect(8.4f, 14f, 9.6f, 17f, paint)
                paint.color = ToviTheme.SURFACE
            }
            canvas.restoreToCount(save)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class StyleCard(context: Context, private val style: CameraStyle) : LinearLayout(context) {
        private val unit = resources.displayMetrics.density
        private val artFrame = FrameLayout(context)
        private val art = CameraArtworkView(context).apply { setStyle(style) }
        private val lock = LockBadge(context)
        private val caption = TextView(context).apply {
            text = style.uiName(context).replace(" COLOR", "\nCOLOR").replace(" MONO", "\nMONO").let {
                if (style == CameraStyle.HARINEZUMI_2PP || style == CameraStyle.HARINEZUMI_2PP_MONO) it
                else it.replace(" ", "\n")
            }
            textSize = 10.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
            gravity = Gravity.CENTER
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        init {
            id = when (style) {
                CameraStyle.HARINEZUMI_2PP -> R.id.purchase_style_dh_color
                CameraStyle.HARINEZUMI_2PP_MONO -> R.id.purchase_style_dh_mono
                CameraStyle.AGFA_505 -> R.id.purchase_style_agfa_505
                CameraStyle.PIENI_8 -> R.id.purchase_style_pieni_8
                CameraStyle.CCD_2003 -> R.id.purchase_style_ccd_2003
                CameraStyle.CLASSIC_NC -> R.id.purchase_style_classic_nc
                CameraStyle.DIGITAL_01 -> R.id.purchase_style_digital
                CameraStyle.PLASTIC_82 -> R.id.purchase_style_plastic
                CameraStyle.STREET_84 -> R.id.purchase_style_street
                CameraStyle.FISHEYE_05 -> R.id.purchase_style_fisheye
            }
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
            minimumWidth = (48 * unit).toInt()
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            artFrame.clipToOutline = true
            artFrame.addView(art, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            artFrame.addView(lock, FrameLayout.LayoutParams((20 * unit).toInt(), (20 * unit).toInt(), Gravity.BOTTOM or Gravity.END)
                .apply { setMargins(0, 0, (4 * unit).toInt(), (4 * unit).toInt()) })
            addView(artFrame, LayoutParams(LayoutParams.MATCH_PARENT, (68 * unit).toInt()))
            addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = (6 * unit).toInt() })
        }

        fun update(selected: Boolean, unlocked: Boolean, enabled: Boolean) {
            isSelected = selected
            isEnabled = enabled
            alpha = if (enabled) 1f else .5f
            artFrame.background = ToviTheme.card(context, 12).apply {
                setStroke((if (selected) 3 * unit else unit).toInt().coerceAtLeast(1),
                    if (selected) ToviTheme.PRIMARY else ToviTheme.BORDER)
            }
            val inset = (if (selected) 3 * unit else unit).toInt().coerceAtLeast(1)
            artFrame.setPadding(inset, inset, inset, inset)
            lock.visibility = if (unlocked) GONE else VISIBLE
            caption.setTextColor(if (selected) ToviTheme.PRIMARY else ToviTheme.TEXT)
            contentDescription = context.getString(if (unlocked) R.string.design_purchase_camera_unlocked
                else R.string.design_purchase_camera_locked, style.uiName(context))
        }

        fun setArtworkHeight(height: Int) {
            artFrame.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, height)
        }
    }

    private class LockBadge(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(canvas: Canvas) {
            val scale = width / 20f
            val save = canvas.save()
            canvas.scale(scale, scale)
            paint.style = Paint.Style.FILL
            paint.color = 0xE609090A.toInt()
            canvas.drawCircle(10f, 10f, 10f, paint)
            paint.color = ToviTheme.TEXT
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.7f
            canvas.drawRoundRect(5.5f, 9f, 14.5f, 16f, 1f, 1f, paint)
            path.reset(); path.moveTo(7f, 9f); path.lineTo(7f, 6.5f)
            path.cubicTo(7f, 2.5f, 13f, 2.5f, 13f, 6.5f); path.lineTo(13f, 9f)
            canvas.drawPath(path, paint)
            canvas.drawLine(10f, 11f, 10f, 13f, paint)
            canvas.restoreToCount(save)
        }
    }

    /** The decision must never consume the examples/status/restore viewport. */
    private class DecisionScrollView(context: Context) : ScrollView(context) {
        var reserveBodyHeight = 0
            set(value) {
                if (field == value) return
                field = value
                requestLayout()
            }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val mode = MeasureSpec.getMode(heightMeasureSpec)
            val available = MeasureSpec.getSize(heightMeasureSpec)
            val limitedHeightSpec = if (reserveBodyHeight > 0 && mode != MeasureSpec.UNSPECIFIED) {
                // Keep 96dp for details whenever the remaining page is at least
                // 192dp tall. In still smaller windows both scroll panes get room.
                val reserved = minOf(reserveBodyHeight, available / 2)
                MeasureSpec.makeMeasureSpec(available - reserved, MeasureSpec.AT_MOST)
            } else heightMeasureSpec
            super.onMeasure(widthMeasureSpec, limitedHeightSpec)
        }
    }
}
