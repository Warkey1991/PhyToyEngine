package com.team.phytoy.camera

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** A native settings page. The activity owns camera pause/resume and applying changes. */
internal class SettingsOverlay(
    private val activity: Activity,
    private val store: SettingsStore,
    var onDismiss: () -> Unit = {},
    var onChanged: (SettingsSnapshot) -> Unit = {},
    var onRestorePurchases: () -> Unit = {},
    var canUseStyle: (CameraStyle) -> Boolean = { true },
    var isAllCamerasUnlocked: () -> Boolean = { false },
    var onAllCamerasSelected: () -> Unit = {},
    var onLockedStyleSelected: (CameraStyle) -> Unit = {},
) : FrameLayout(activity) {
    private val body = LinearLayout(activity)
    private val scroll = ScrollView(activity)
    private val topBar = PageTopBar(activity)
    private val back = topBar.backButton
    private val hiddenAccessibility = linkedMapOf<View, Int>()
    private var previousFocus: View? = null
    private var moreShowing = false
    private var mainScrollY = 0
    private val choiceSheetScrim = FrameLayout(activity)
    private val choiceSheetTitle = TextView(activity)
    private val choiceSheetMessage = TextView(activity)
    private val choiceSheetList = LinearLayout(activity)
    private val choiceSheetScroll = ScrollView(activity)
    private val choiceSheetContent = LinearLayout(activity)
    private val choiceSheetCancel = TextView(activity)
    private val choiceSheetCard = object : LinearLayout(activity) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val mode = MeasureSpec.getMode(heightMeasureSpec)
            val available = MeasureSpec.getSize(heightMeasureSpec)
            if (mode != MeasureSpec.UNSPECIFIED && available > 0) {
                val maxHeight = (available - dp(60)).coerceAtLeast(dp(140))
                val childWidth = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
                val childWidthSpec = MeasureSpec.makeMeasureSpec(childWidth, MeasureSpec.EXACTLY)
                val unbounded = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
                choiceSheetTitle.measure(childWidthSpec, unbounded)
                var fixedHeight = paddingTop + paddingBottom + choiceSheetTitle.measuredHeight
                if (choiceSheetCancel.visibility != GONE) {
                    choiceSheetCancel.measure(childWidthSpec, unbounded)
                    val cancelLp = choiceSheetCancel.layoutParams as MarginLayoutParams
                    fixedHeight += choiceSheetCancel.measuredHeight + cancelLp.topMargin + cancelLp.bottomMargin
                }
                val scrollBudget = (maxHeight - fixedHeight).coerceAtLeast(dp(48))
                choiceSheetScroll.measure(childWidthSpec, MeasureSpec.makeMeasureSpec(scrollBudget, MeasureSpec.AT_MOST))
                val totalHeight = (fixedHeight + choiceSheetScroll.measuredHeight).coerceAtMost(maxHeight)
                setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), totalHeight)
            } else {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }
    }
    private var settings = store.load()
    private var purchaseResult: CharSequence? = null
    private var activeGroup: LinearLayout? = null
    private var allCamerasTitle: TextView? = null
    private var allCamerasControl: View? = null
    private var defaultStyleValue: TextView? = null
    private var defaultStyleControl: View? = null
    private val purchaseNotice = TextView(activity).apply {
        id = R.id.settings_purchase_result
        textSize = 11f
        setTextColor(FOREGROUND)
        setPadding(dp(12), dp(9), dp(12), dp(9))
        background = ToviTheme.card(activity, 12)
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = GONE
    }

    fun isShowing(): Boolean = visibility == VISIBLE

    fun showPurchaseResult(message: CharSequence) {
        purchaseResult = message
        purchaseNotice.text = message
        purchaseNotice.visibility = VISIBLE
    }

    private var lastProUnlocked = isAllCamerasUnlocked()

    /** Refresh entitlement text in place without rebuilding controls or moving input focus. */
    fun refreshStyleAccess() {
        val unlocked = isAllCamerasUnlocked()
        if (unlocked != lastProUnlocked) {
            lastProUnlocked = unlocked
            if (isShowing()) {
                rebuild()
                return
            }
        }
        val allTitle = if (unlocked) R.string.purchase_all_owned else R.string.purchase_all_title
        allCamerasTitle?.setText(allTitle)
        allCamerasControl?.contentDescription = rowDescription(allTitle, null, R.string.purchase_all_benefit)
        val value = styleLabel(settings.defaultStyle)
        defaultStyleValue?.text = value
        defaultStyleControl?.contentDescription = rowDescription(
            R.string.design_settings_default_camera, value, R.string.design_settings_default_hint,
        )
    }

    init {
        id = R.id.settings_page
        visibility = GONE
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        background = pageBackground()
        if (Build.VERSION.SDK_INT >= 28) accessibilityPaneTitle = activity.getString(R.string.settings_title)

        val page = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        back.apply {
            id = R.id.settings_back
            contentDescription = activity.getString(R.string.settings_back)
        }
        topBar.titleView.apply {
            text = activity.getString(R.string.settings_title)
        }
        topBar.subtitleView.visibility = GONE
        topBar.setOnBackClickListener { handleBack() }
        topBar.addView(ImageView(activity).apply {
            id = R.id.design_settings_help_header
            setImageDrawable(SettingsIconDrawable(activity, SettingsRowIcon.HELP, 20, false))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = activity.getString(R.string.design_settings_help_description)
            isClickable = true
            isFocusable = true
            background = touchBackground()
            accessibilityDelegate = actionAccessibilityDelegate()
            setOnClickListener { showSettingsHelp() }
        }, LayoutParams(dp(48), dp(48), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = dp(10)
        })
        page.addView(topBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ))
        scroll.apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(12), dp(4), dp(12), dp(24))
        }
        body.orientation = LinearLayout.VERTICAL
        scroll.addView(body, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        page.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setupChoiceSheet()
        setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val system = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(system.left, system.top, system.right, system.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        rebuild()
    }

    fun show() {
        if (isShowing()) return
        settings = store.load()
        moreShowing = false
        mainScrollY = 0
        rebuild()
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
        scroll.post { if (isShowing()) scroll.scrollTo(0, 0) }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        requestApplyInsets()
        back.requestFocus()
        announceForAccessibility(activity.getString(R.string.settings_title))
    }

    fun dismiss(): Boolean {
        if (!isShowing()) return false
        dismissChoiceSheet()
        ProductInfo.dismiss()
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        hiddenAccessibility.forEach { (view, previous) -> view.importantForAccessibility = previous }
        hiddenAccessibility.clear()
        previousFocus?.takeIf { it.isShown }?.requestFocus()
        previousFocus = null
        onDismiss()
        return true
    }

    /** Both the toolbar and system Back pop the secondary page first. */
    fun handleBack(): Boolean {
        if (!isShowing()) return false
        if (choiceSheetScrim.visibility == VISIBLE) {
            dismissChoiceSheet()
            return true
        }
        if (!moreShowing) return dismiss()
        moreShowing = false
        rebuild()
        scroll.post {
            body.findViewById<View>(R.id.settings_more)?.requestFocus()
            scroll.scrollTo(0, mainScrollY)
        }
        announceForAccessibility(activity.getString(R.string.settings_title))
        return true
    }

    private fun showMore() {
        mainScrollY = scroll.scrollY
        moreShowing = true
        rebuild()
        scroll.post { scroll.scrollTo(0, 0) }
        back.requestFocus()
        announceForAccessibility(activity.getString(R.string.design_settings_more))
    }

    private fun change(updated: SettingsSnapshot, refresh: Boolean = false) {
        settings = updated
        store.update(updated)
        if (refresh) rebuild()
        onChanged(updated)
    }

    private fun rebuild() {
        val focusedId = body.findFocus()?.id ?: View.NO_ID
        body.removeAllViews()
        activeGroup = null
        defaultStyleControl = null
        defaultStyleValue = null
        body.id = if (moreShowing) R.id.settings_more_page else R.id.settings_main_page
        topBar.titleView.setText(if (moreShowing) R.string.design_settings_more else R.string.settings_title)
        if (Build.VERSION.SDK_INT >= 28) accessibilityPaneTitle = topBar.titleView.text

        if (moreShowing) {
            section(R.string.design_settings_camera_preferences)
            choice(R.id.settings_default_style, R.string.design_settings_default_camera, styleLabel(settings.defaultStyle),
                R.string.design_settings_default_hint, SettingsRowIcon.CAMERA) { chooseDefaultStyle() }
            toggle(R.id.settings_remember_style, R.string.design_settings_remember_camera, R.string.design_settings_remember_hint,
                settings.rememberLastStyle, SettingsRowIcon.HISTORY) { change(settings.copy(rememberLastStyle = it)) }
            section(R.string.design_settings_app_preferences)
            action(R.id.settings_licenses, R.string.settings_licenses, R.string.design_settings_licenses_hint, SettingsRowIcon.LICENSE) {
                ProductInfo.showLicenses(activity)
            }
            action(R.id.settings_reset, R.string.settings_reset, R.string.design_settings_reset_hint,
                SettingsRowIcon.RESET) { confirmReset() }
            if (focusedId != View.NO_ID) body.findViewById<View>(focusedId)?.requestFocus()
            return
        }

        section(R.string.settings_section_shooting)
        choice(R.id.settings_quality, R.string.design_settings_save_resolution, qualityLabel(),
            R.string.design_settings_resolution_hint, SettingsRowIcon.PHOTO) { chooseQuality() }
        toggle(R.id.settings_grid, R.string.design_settings_grid, R.string.design_settings_grid_hint,
            settings.gridEnabled, SettingsRowIcon.GRID) { change(settings.copy(gridEnabled = it)) }
        val proLocked = BuildConfig.HAS_IN_APP_PURCHASES && !isAllCamerasUnlocked()
        customChoiceRow(
            id = ID_DATE_STAMP,
            title = ToviStrings.pick("复古日期戳", "쿼츠 날짜 스탬프", "クォーツ日付スタンプ", "Quartz date stamp"),
            value = dateStampLabel(settings.dateStampMode),
            hint = ToviStrings.pick(
                "在取景器、照片与 8mm 视频右下角印上发光复古日期",
                "뷰파인더·사진·8mm 영상 우하단에 발광 레트로 날짜 표시",
                "ファインダー・写真・8mm動画の右下に発光日付を印字",
                "Live viewfinder + glowing retro date on photos & 8mm video",
            ),
            icon = SettingsRowIcon.HISTORY,
        ) { chooseDateStamp() }
        customChoiceRow(
            id = ID_RETRO_FRAME,
            title = ToviStrings.pick("复古相框", "레트로 프레임", "レトロフレーム", "Retro frame border"),
            value = frameModeLabel(settings.retroFrameMode),
            hint = if (proLocked) ToviStrings.pick(
                "35mm 齿孔、拍立得白边或 CCD 框（预览免费 · PRO 无限保存）",
                "35mm 필름·즉석 화이트·CCD 프레임 (미리보기 무료 · PRO 무제한)",
                "35mm・ポラロイド白枠・CCD枠（プレビュー無料・PRO 無制限）",
                "35mm sprockets, instant border, or CCD HUD (Free preview · Pro unlimited)",
            ) else ToviStrings.pick(
                "为成片与 8mm 视频加上 35mm 齿孔、拍立得白边或 CCD 取景框",
                "사진과 8mm 영상에 35mm 필름·즉석 화이트·CCD 프레임 적용",
                "写真と8mm動画に35mm・白枠・CCDファインダー枠を適用",
                "Wrap photos & 8mm clips in 35mm sprockets, instant border, or CCD finder",
            ),
            icon = SettingsRowIcon.CAMERA,
        ) { chooseRetroFrame() }
        customToggleRow(
            id = ID_LIGHT_LEAK,
            title = ToviStrings.pick("随机漏光", "필름 빛샘", "フィルム光漏れ", "Film light leak"),
            hint = if (proLocked) ToviStrings.pick(
                "胶片红橙漏光晕染（实时预览免费 · PRO 无限保存）",
                "따뜻한 크림슨·앰버 필름 빛샘 (미리보기 무료 · PRO 무제한)",
                "フィルムの赤橙光漏れ（プレビュー無料・PRO 無制限保存）",
                "Warm crimson-amber film light leaks (Free preview · Pro unlimited)",
            ) else ToviStrings.pick(
                "为照片与 8mm 视频叠加胶片红橙漏光晕染",
                "사진과 8mm 영상에 아날로그 필름 빛샘 효과 추가",
                "写真と8mm動画に暖色のフィルム光漏れを演出",
                "Add warm crimson-amber film-door light leaks",
            ),
            checked = settings.lightLeakEnabled,
            icon = SettingsRowIcon.REVIEW,
        ) { change(settings.copy(lightLeakEnabled = it)) }
        customToggleRow(
            id = ID_LOFI_AUDIO,
            title = ToviStrings.pick("Lo-Fi 复古音频", "Lo-Fi 빈티지 오디오", "Lo-Fi レトロ音声", "Lo-Fi vintage audio"),
            hint = ToviStrings.pick(
                "导入视频转 8mm 时施加老式磁带与低保真收音滤镜",
                "동영상 8mm 변환 시 아날로그 테이프 Lo-Fi 사운드 적용",
                "動画の8mm変換時にレトロなテープ音声フィルターを適用",
                "Apply warm analog camcorder tape DSP when converting videos to 8mm",
            ),
            checked = settings.lofiAudioEnabled,
            icon = SettingsRowIcon.SOUND,
        ) { change(settings.copy(lofiAudioEnabled = it)) }
        customToggleRow(
            id = ID_KEEP_ORIGINAL,
            title = ToviStrings.pick("同时保留原图", "원본 사진 동시 저장", "元写真も同時保存", "Keep original photo") +
                if (proLocked) " · PRO" else "",
            hint = if (proLocked) ToviStrings.pick(
                "PRO 专属：拍照时同步保存一份未套用风格的原始照片",
                "PRO 전용: 촬영 시 필터 없는 원본 사진도 함께 저장",
                "PRO限定：撮影時に未加工の元写真もアルバムに同時保存",
                "Pro feature: also save an unprocessed original photo to gallery",
            ) else ToviStrings.pick(
                "拍照时同步在相册保存一份未套用风格的原始照片",
                "촬영 시 필터 없는 원본 사진도 갤러리에 함께 저장",
                "撮影時に未加工の元写真もアルバムに同時保存",
                "Also save an unprocessed original photo to gallery",
            ),
            checked = settings.keepOriginal && !proLocked,
            icon = SettingsRowIcon.PHOTO,
        ) { enabled ->
            if (proLocked && enabled) {
                rebuild()
                onAllCamerasSelected()
            } else {
                change(settings.copy(keepOriginal = enabled))
            }
        }

        section(R.string.settings_section_experience)
        toggle(R.id.settings_haptics, R.string.design_settings_haptics, R.string.design_settings_haptics_hint,
            settings.hapticsEnabled, SettingsRowIcon.HAPTICS) { change(settings.copy(hapticsEnabled = it)) }
        toggle(R.id.settings_sound, R.string.settings_sound, R.string.design_settings_sound_hint,
            settings.soundEnabled, SettingsRowIcon.SOUND) { change(settings.copy(soundEnabled = it)) }
        toggle(R.id.settings_review, R.string.settings_review, R.string.design_settings_review_hint,
            settings.reviewAfterCapture, SettingsRowIcon.REVIEW) { change(settings.copy(reviewAfterCapture = it)) }

        section(R.string.settings_section_information)
        if (BuildConfig.HAS_IN_APP_PURCHASES) {
            val allTitle = if (isAllCamerasUnlocked()) R.string.purchase_all_owned else R.string.purchase_all_title
            val allRow = actionRow(R.id.settings_all_cameras, allTitle,
                R.string.purchase_all_benefit, SettingsRowIcon.PURCHASES, null) { onAllCamerasSelected() }.first as LinearLayout
            allCamerasControl = allRow
            allCamerasTitle = (allRow.getChildAt(1) as LinearLayout).getChildAt(0) as TextView
            addControl(allRow)
            action(R.id.settings_restore_purchases, R.string.settings_restore_purchases,
                R.string.design_settings_restore_hint, SettingsRowIcon.PURCHASES) { onRestorePurchases() }
            (purchaseNotice.parent as? ViewGroup)?.removeView(purchaseNotice)
            purchaseNotice.text = purchaseResult ?: ""
            purchaseNotice.visibility = if (purchaseResult.isNullOrBlank()) GONE else VISIBLE
            activeGroup?.addView(purchaseNotice, LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(dp(6), 0, dp(6), dp(6)) })
        }
        action(R.id.settings_privacy, R.string.settings_privacy, R.string.design_settings_privacy_hint, SettingsRowIcon.PRIVACY) {
            ProductInfo.showPrivacy(activity)
        }
        if (SupportInfo.hasEmail) {
            action(R.id.settings_support, R.string.design_settings_help_feedback,
                R.string.design_settings_feedback_hint, SettingsRowIcon.HELP) { SupportInfo.email(activity) }
        } else {
            action(R.id.design_settings_help, R.string.design_settings_help,
                R.string.design_settings_help_hint, SettingsRowIcon.HELP) { showSettingsHelp() }
        }

        action(R.id.settings_about, R.string.settings_about, R.string.design_settings_about_hint, SettingsRowIcon.INFO) {
            ProductInfo.showAbout(activity)
        }
        action(R.id.settings_more, R.string.design_settings_more, R.string.design_settings_more_hint,
            SettingsRowIcon.MORE) { showMore() }
        body.addView(label(R.string.settings_local_only, 10.5f, MUTED).apply {
            setPadding(dp(6), dp(14), dp(6), 0)
        })
        if (focusedId != View.NO_ID) body.findViewById<View>(focusedId)?.requestFocus()
    }

    private fun showSettingsHelp() {
        showDarkMessageSheet(
            title = activity.getString(R.string.design_settings_help_description),
            message = activity.getString(R.string.settings_camera_help),
            actionLabel = activity.getString(R.string.product_info_close),
            actionTextColor = BACKGROUND,
            actionFillColor = ACCENT,
            actionStrokeColor = null,
            cancelLabel = null,
            onAction = {},
        )
    }

    private fun qualityLabel(): String = activity.getString(when (settings.photoQuality) {
        PhotoQuality.HIGH -> R.string.design_settings_quality_high
        PhotoQuality.BALANCED -> R.string.design_settings_quality_balanced
        PhotoQuality.COMPACT -> R.string.design_settings_quality_compact
    })

    private fun isZh(): Boolean = java.util.Locale.getDefault().language == "zh"

    private fun dateStampLabel(mode: DateStampMode): String = when (mode) {
        DateStampMode.OFF -> ToviStrings.pick("关闭", "끔", "オフ", "Off")
        DateStampMode.TODAY -> ToviStrings.pick("当前日期", "오늘 날짜", "今日の日付", "Today")
        DateStampMode.Y1998 -> "'98"
        DateStampMode.Y2006 -> "'06"
        DateStampMode.Y2009 -> "'09"
    }

    private fun frameModeLabel(mode: RetroFrameMode): String = when (mode) {
        RetroFrameMode.NONE -> ToviStrings.pick("无相框", "없음", "なし", "None")
        RetroFrameMode.FILM_35MM -> ToviStrings.pick("35mm 胶片齿孔", "35mm 필름", "35mm フィルム", "35mm Film")
        RetroFrameMode.POLAROID -> ToviStrings.pick("拍立得白边", "즉석 화이트", "ポラロイド白枠", "Instant Border")
        RetroFrameMode.CCD_VIEWFINDER -> ToviStrings.pick("CCD 取景框", "CCD 뷰파인더", "CCD ファインダー", "CCD Viewfinder")
    }

    private fun chooseRetroFrame() {
        val modes = RetroFrameMode.entries
        showDarkChoiceSheet(
            title = ToviStrings.pick("复古相框", "레트로 프레임", "レトロフレーム", "Retro frame border"),
            labels = modes.map(::frameModeLabel).toTypedArray(),
            selected = modes.indexOf(settings.retroFrameMode),
        ) { which ->
            change(settings.copy(retroFrameMode = modes[which]), refresh = true)
        }
    }

    private fun chooseDateStamp() {
        val modes = DateStampMode.entries
        showDarkChoiceSheet(
            title = ToviStrings.pick("复古日期戳", "쿼츠 날짜 스탬프", "クォーツ日付スタンプ", "Quartz date stamp"),
            labels = modes.map(::dateStampLabel).toTypedArray(),
            selected = modes.indexOf(settings.dateStampMode),
        ) { which ->
            change(settings.copy(dateStampMode = modes[which]), refresh = true)
        }
    }

    private fun customChoiceRow(id: Int, title: String, value: String, hint: String, icon: SettingsRowIcon, onClick: () -> Unit) {
        val row = LinearLayout(activity).apply {
            this.id = id
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(6), dp(7), dp(6), dp(7))
            isClickable = true
            isFocusable = true
            background = touchBackground()
            contentDescription = listOf(title, value, hint).joinToString(", ")
            accessibilityDelegate = actionAccessibilityDelegate()
            setOnClickListener { onClick() }
        }
        row.addView(ImageView(activity).apply {
            setImageDrawable(SettingsIconDrawable(activity, icon))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(10) })
        val copy = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        copy.addView(TextView(activity).apply {
            text = title
            textSize = 13f
            setTextColor(FOREGROUND)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
            setLineSpacing(dp(2).toFloat(), 1f)
        })
        copy.addView(TextView(activity).apply {
            text = hint
            textSize = 10.5f
            setTextColor(MUTED)
            includeFontPadding = false
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(3), 0, 0)
        })
        row.addView(copy, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val valueView = TextView(activity).apply {
            text = value
            textSize = 11.5f
            setTextColor(MUTED)
            includeFontPadding = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        if (resources.configuration.fontScale >= 1.3f || resources.configuration.screenWidthDp < 340) {
            copy.addView(valueView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(5)
            })
        } else {
            valueView.gravity = Gravity.END
            valueView.maxWidth = dp(116)
            row.addView(valueView, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            })
        }
        row.addView(ImageView(activity).apply {
            setImageDrawable(SettingsIconDrawable(activity, SettingsRowIcon.CHEVRON))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            scaleX = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1f else 1f
        }, LinearLayout.LayoutParams(dp(12), dp(20)).apply { marginStart = dp(6) })
        addControl(row)
    }

    private fun customToggleRow(id: Int, title: String, hint: String, checked: Boolean, icon: SettingsRowIcon, onChanged: (Boolean) -> Unit) {
        val labelText = SpannableStringBuilder(title).apply {
            setSpan(TypefaceSpan("sans-serif-medium"), 0, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            append('\n')
            val start = length
            append(hint)
            setSpan(RelativeSizeSpan(10.5f / 13f), start, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(MUTED), start, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val control = Switch(activity).apply {
            this.id = id
            text = labelText
            textSize = 13f
            minHeight = dp(56)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            includeFontPadding = false
            setSingleLine(false)
            setLineSpacing(dp(1).toFloat(), 1f)
            switchPadding = dp(10)
            setPadding(dp(6), dp(7), dp(6), dp(7))
            setTextColor(FOREGROUND)
            background = touchBackground()
            setCompoundDrawablesRelativeWithIntrinsicBounds(SettingsIconDrawable(activity, icon), null, null, null)
            compoundDrawablePadding = dp(10)
            showText = false
            splitTrack = false
            switchMinWidth = dp(42)
            thumbDrawable = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(FOREGROUND)
                setSize(dp(22), dp(22))
            }
            thumbTintList = ColorStateList.valueOf(FOREGROUND)
            trackDrawable = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_checked), switchTrack(ACCENT))
                addState(intArrayOf(), switchTrack(0xFF44464C.toInt()))
            }
            trackTintList = null
            isChecked = checked
            setOnCheckedChangeListener { _, value -> onChanged(value) }
        }
        addControl(control)
    }

    private fun section(title: Int) {
        body.addView(label(title, 13f, MUTED).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
            setPadding(dp(6), dp(if (activeGroup == null) 8 else 16), 0, dp(7))
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        })
        activeGroup = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = groupBackground()
            clipToOutline = true
        }.also { body.addView(it, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)) }
    }

    private fun choice(id: Int, title: Int, value: String, hint: Int, icon: SettingsRowIcon, click: () -> Unit) {
        val (control, valueView) = actionRow(id, title, hint, icon, value, click)
        if (id == R.id.settings_default_style) {
            defaultStyleControl = control
            defaultStyleValue = valueView
        }
        addControl(control)
    }

    private fun action(id: Int, title: Int, hint: Int, icon: SettingsRowIcon, click: () -> Unit) {
        addControl(actionRow(id, title, hint, icon, null, click).first)
    }

    /** One focusable action per row; decorative children cannot duplicate TalkBack announcements. */
    private fun actionRow(
        id: Int, title: Int, hint: Int, icon: SettingsRowIcon, value: String?, click: () -> Unit,
    ): Pair<View, TextView?> {
        val row = LinearLayout(activity).apply {
            this.id = id
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(6), dp(7), dp(6), dp(7))
            isClickable = true
            isFocusable = true
            background = touchBackground()
            contentDescription = rowDescription(title, value, hint)
            accessibilityDelegate = actionAccessibilityDelegate()
            setOnClickListener { click() }
        }
        row.addView(ImageView(activity).apply {
            setImageDrawable(SettingsIconDrawable(activity, icon))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(10) })

        val copy = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        copy.addView(label(title, 13f, FOREGROUND).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
        })
        copy.addView(label(hint, 10.5f, MUTED).apply {
            includeFontPadding = false
            setPadding(0, dp(3), 0, 0)
        })
        row.addView(copy, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val valueView = value?.let {
            TextView(activity).apply {
                text = it
                textSize = 11.5f
                setTextColor(MUTED)
                includeFontPadding = false
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }.also { text ->
                // Let the current value wrap below the label when scaled text needs more room.
                if (resources.configuration.fontScale >= 1.3f || resources.configuration.screenWidthDp < 340) {
                    copy.addView(text, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(5)
                    })
                } else {
                    text.gravity = Gravity.END
                    text.maxWidth = dp(116)
                    row.addView(text, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                        marginStart = dp(8)
                    })
                }
            }
        }
        row.addView(ImageView(activity).apply {
            setImageDrawable(SettingsIconDrawable(activity, SettingsRowIcon.CHEVRON))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            scaleX = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1f else 1f
        }, LinearLayout.LayoutParams(dp(12), dp(20)).apply { marginStart = dp(6) })
        return row to valueView
    }

    private fun toggle(
        id: Int, title: Int, hint: Int, checked: Boolean, icon: SettingsRowIcon, changed: (Boolean) -> Unit,
    ) {
        val control = Switch(activity).apply {
            this.id = id
            text = controlText(title, hint)
            textSize = 13f
            minHeight = dp(56)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            includeFontPadding = false
            setSingleLine(false)
            setLineSpacing(dp(1).toFloat(), 1f)
            switchPadding = dp(10)
            setPadding(dp(6), dp(7), dp(6), dp(7))
            setTextColor(FOREGROUND)
            background = touchBackground()
            setCompoundDrawablesRelativeWithIntrinsicBounds(SettingsIconDrawable(activity, icon), null, null, null)
            compoundDrawablePadding = dp(10)
            showText = false
            splitTrack = false
            switchMinWidth = dp(42)
            thumbDrawable = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(FOREGROUND)
                setSize(dp(22), dp(22))
            }
            thumbTintList = ColorStateList.valueOf(FOREGROUND)
            trackDrawable = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_checked), switchTrack(ACCENT))
                addState(intArrayOf(), switchTrack(0xFF44464C.toInt()))
            }
            trackTintList = null
            isChecked = checked
            setOnCheckedChangeListener { _, value -> changed(value) }
        }
        addControl(control)
    }

    private fun switchTrack(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(12).toFloat()
        setSize(dp(42), dp(24))
    }

    private fun addControl(control: View) {
        val group = activeGroup ?: return
        if (group.childCount > 0) group.addView(View(activity).apply {
            setBackgroundColor(0xFF292B2F.toInt())
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1).apply {
            marginStart = dp(6)
            marginEnd = dp(6)
        })
        group.addView(control, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun rowDescription(title: Int, value: String?, hint: Int): String = listOfNotNull(
        displayText(title), value, activity.getString(if (hint == R.string.design_settings_restore_hint)
            R.string.settings_restore_purchases_hint else hint),
    ).joinToString(", ")

    private fun controlText(title: Int, hint: Int): CharSequence {
        val text = SpannableStringBuilder(displayText(title))
        text.setSpan(TypefaceSpan("sans-serif-medium"), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.append('\n')
        val start = text.length
        text.append(displayText(hint))
        text.setSpan(RelativeSizeSpan(10.5f / 13f), start, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(ForegroundColorSpan(MUTED), start, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }

    private fun styleLabel(style: CameraStyle): String {
        val name = style.uiName(activity)
        return if (canUseStyle(style)) name else activity.getString(R.string.settings_style_locked, name)
    }

    private fun chooseDefaultStyle() {
        val styles = CameraStyle.entries
        showChoice(R.string.settings_default_style, styles.map(::styleLabel).toTypedArray(),
            styles.indexOf(settings.defaultStyle)) { index ->
            val selected = styles[index]
            if (canUseStyle(selected)) change(settings.copy(defaultStyle = selected), true)
            else onLockedStyleSelected(selected)
        }
    }

    private fun chooseQuality() {
        val qualities = PhotoQuality.entries
        showChoice(R.string.design_settings_save_resolution, qualities.map { activity.getString(it.titleRes) }.toTypedArray(),
            qualities.indexOf(settings.photoQuality)) { index -> change(settings.copy(photoQuality = qualities[index]), true) }
    }

    private fun showChoice(title: Int, labels: Array<String>, selected: Int, chosen: (Int) -> Unit) {
        showDarkChoiceSheet(activity.getString(title), labels, selected, chosen)
    }

    private fun setupChoiceSheet() {
        choiceSheetScrim.apply {
            visibility = GONE
            setBackgroundColor(0xB3000000.toInt())
            isClickable = true
            isFocusable = true
            setOnClickListener { dismissChoiceSheet() }
        }
        choiceSheetCard.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(0xFF15161B.toInt())
                cornerRadius = dp(20).toFloat()
                setStroke(1, 0x44FFC629)
            }
            isClickable = true
        }
        choiceSheetTitle.apply {
            textSize = 15f
            setTextColor(ACCENT)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            includeFontPadding = false
            setPadding(dp(6), 0, dp(6), dp(10))
        }
        choiceSheetCard.addView(choiceSheetTitle, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        choiceSheetContent.orientation = LinearLayout.VERTICAL
        choiceSheetMessage.apply {
            textSize = 13.5f
            setTextColor(FOREGROUND)
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(dp(6), 0, dp(6), dp(12))
            visibility = GONE
        }
        choiceSheetContent.addView(choiceSheetMessage, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        choiceSheetList.orientation = LinearLayout.VERTICAL
        choiceSheetContent.addView(choiceSheetList, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        choiceSheetScroll.apply {
            isVerticalScrollBarEnabled = false
            addView(choiceSheetContent, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        choiceSheetCard.addView(choiceSheetScroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        choiceSheetCancel.apply {
            text = ToviStrings.cancelLabel()
            textSize = 13.5f
            setTextColor(MUTED)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            background = touchBackground()
            isClickable = true
            isFocusable = true
            setOnClickListener { dismissChoiceSheet() }
        }
        choiceSheetCard.addView(choiceSheetCancel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        choiceSheetScrim.addView(choiceSheetCard, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(12), dp(24), dp(12), dp(12))
        })
        addView(choiceSheetScrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun showDarkChoiceSheet(title: String, labels: Array<String>, selected: Int, chosen: (Int) -> Unit) {
        choiceSheetTitle.text = title
        choiceSheetMessage.visibility = GONE
        choiceSheetCancel.text = ToviStrings.cancelLabel()
        choiceSheetCancel.visibility = VISIBLE
        choiceSheetList.removeAllViews()
        labels.forEachIndexed { index, text ->
            val isSel = index == selected
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = if (isSel) GradientDrawable().apply {
                    setColor(0x22FFC629)
                    cornerRadius = dp(12).toFloat()
                    setStroke(1, 0x66FFC629)
                } else touchBackground()
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dismissChoiceSheet()
                    chosen(index)
                }
            }
            row.addView(TextView(activity).apply {
                this.text = text
                textSize = 13.5f
                setTextColor(if (isSel) ACCENT else FOREGROUND)
                typeface = Typeface.create("sans-serif-medium", if (isSel) Typeface.BOLD else Typeface.NORMAL)
                includeFontPadding = false
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            if (isSel) {
                row.addView(TextView(activity).apply {
                    this.text = "✓"
                    textSize = 15f
                    setTextColor(ACCENT)
                    typeface = Typeface.DEFAULT_BOLD
                    includeFontPadding = false
                })
            }
            choiceSheetList.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = dp(4)
            })
        }
        revealChoiceSheet()
    }

    private fun showDarkMessageSheet(
        title: String,
        message: String,
        actionLabel: String,
        actionTextColor: Int,
        actionFillColor: Int,
        actionStrokeColor: Int?,
        cancelLabel: String?,
        onAction: () -> Unit,
    ) {
        choiceSheetTitle.text = title
        choiceSheetMessage.text = message
        choiceSheetMessage.visibility = VISIBLE
        choiceSheetList.removeAllViews()
        val actionFill = GradientDrawable().apply {
            setColor(actionFillColor)
            cornerRadius = dp(12).toFloat()
            if (actionStrokeColor != null) setStroke(1, actionStrokeColor)
        }
        val mask = GradientDrawable().apply {
            setColor(0xFFFFFFFF.toInt())
            cornerRadius = dp(12).toFloat()
        }
        val actionBtn = TextView(activity).apply {
            text = actionLabel
            textSize = 14f
            setTextColor(actionTextColor)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = RippleDrawable(ColorStateList.valueOf(0x28FFFFFF), actionFill, mask)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dismissChoiceSheet()
                onAction()
            }
        }
        choiceSheetList.addView(actionBtn, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (cancelLabel != null) {
            choiceSheetCancel.text = cancelLabel
            choiceSheetCancel.visibility = VISIBLE
        } else {
            choiceSheetCancel.visibility = GONE
        }
        revealChoiceSheet()
    }

    private fun revealChoiceSheet() {
        choiceSheetScroll.scrollTo(0, 0)
        choiceSheetScrim.animate().cancel()
        choiceSheetScrim.visibility = VISIBLE
        choiceSheetScrim.alpha = 0f
        choiceSheetScrim.animate().alpha(1f).setDuration(140L).start()
    }

    private fun dismissChoiceSheet() {
        choiceSheetScrim.animate().cancel()
        if (choiceSheetScrim.visibility != VISIBLE) return
        choiceSheetScrim.visibility = GONE
    }

    private fun confirmReset() {
        showDarkMessageSheet(
            title = activity.getString(R.string.settings_reset_confirm_title),
            message = activity.getString(R.string.settings_reset_confirm_body),
            actionLabel = activity.getString(R.string.settings_reset),
            actionTextColor = 0xFFFF6B63.toInt(),
            actionFillColor = 0x24FF6B63,
            actionStrokeColor = 0x55FF6B63,
            cancelLabel = activity.getString(R.string.settings_cancel),
            onAction = {
                settings = store.reset()
                rebuild()
                onChanged(settings)
                announceForAccessibility(activity.getString(R.string.settings_reset_done))
            },
        )
    }

    private fun label(text: Int, size: Float, color: Int) = TextView(activity).apply {
        setText(displayText(text))
        textSize = size
        setTextColor(color)
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    private fun displayText(resource: Int): String = if (resource == R.string.design_settings_restore_hint) {
        activity.getString(resource, activity.getString(R.string.billing_store_name))
    } else activity.getString(resource)

    private fun actionAccessibilityDelegate() = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = Button::class.java.name
        }
    }

    private fun groupBackground() = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xFF151618.toInt(), 0xFF101113.toInt(), 0xFF0C0D0F.toInt()),
    ).apply {
        cornerRadius = dp(17).toFloat()
        setStroke(1, 0xFF2D2E32.toInt())
    }

    private fun pageBackground(): LayerDrawable {
        fun glow(x: Float, y: Float) = GradientDrawable().apply {
            colors = intArrayOf(0x16C98C14, 0x00C98C14)
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = dp(190).toFloat()
            setGradientCenter(x, y)
        }
        return LayerDrawable(arrayOf(ColorDrawable(BACKGROUND), glow(1f, 0f), glow(0f, 0.9f)))
    }

    private fun touchBackground(): RippleDrawable {
        val mask = GradientDrawable().apply {
            setColor(0xFFFFFFFF.toInt())
            cornerRadius = dp(12).toFloat()
        }
        return RippleDrawable(ColorStateList.valueOf(0x24FFC629), null, mask)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private val BACKGROUND = ToviTheme.SURFACE
        private val FOREGROUND = ToviTheme.TEXT
        private val MUTED = ToviTheme.MUTED
        private val ACCENT = ToviTheme.PRIMARY
        private val ID_DATE_STAMP = View.generateViewId()
        private val ID_RETRO_FRAME = View.generateViewId()
        private val ID_LIGHT_LEAK = View.generateViewId()
        private val ID_LOFI_AUDIO = View.generateViewId()
        private val ID_KEEP_ORIGINAL = View.generateViewId()
    }
}
