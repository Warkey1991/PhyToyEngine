package com.team.phytoy.camera

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable

/** Shared presentation tokens. Camera and persistence policies do not depend on this theme. */
internal object ToviTheme {
    const val SURFACE = 0xFF0B0B0C.toInt()
    const val CARD = 0xFF101112.toInt()
    const val PRIMARY = 0xFFFFC629.toInt()
    const val TEXT = 0xFFF5F5F5.toInt()
    const val MUTED = 0xFFA5A5AC.toInt()
    const val BORDER = 0xFF303034.toInt()

    fun card(context: Context, radiusDp: Int = 20, color: Int = CARD): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR,
            if (color == CARD) intArrayOf(0xFF151617.toInt(), 0xFF0B0C0D.toInt())
            else if (color == PRIMARY) intArrayOf(0xFFFFD23C.toInt(), 0xFFFFBD24.toInt())
            else intArrayOf(color, color)).apply {
            cornerRadius = radiusDp * context.resources.displayMetrics.density
            setStroke(maxOf(1, context.resources.displayMetrics.density.toInt()), BORDER)
        }

    fun actionBackground(context: Context, primary: Boolean = false): Drawable {
        val shape = card(context, 28, if (primary) PRIMARY else CARD)
        if (primary) shape.setStroke(0, PRIMARY)
        return RippleDrawable(ColorStateList.valueOf(if (primary) 0x22000000 else 0x25FFFFFF), shape, null)
    }
}

/** Public labels are presentation only; stored camera/profile identifiers stay unchanged. */
internal fun CameraStyle.uiName(context: Context): String = when (this) {
    CameraStyle.HARINEZUMI_2PP -> context.getString(R.string.camera_style_color_ui)
    CameraStyle.HARINEZUMI_2PP_MONO -> context.getString(R.string.camera_style_mono_ui)
    else -> name(context)
}

internal fun CameraStyle.uiTagline(context: Context): String = when (this) {
    CameraStyle.HARINEZUMI_2PP -> ToviStrings.pick(
        "2009 数字刺猬神机 · 经典暖彩",
        "2009 디지털 고슴도치 · 클래식 웜 컬러",
        "2009 デジタルハリネズミ · 定番ウォームカラー",
        context.getString(R.string.design_trait_color),
    )
    CameraStyle.HARINEZUMI_2PP_MONO -> ToviStrings.pick(
        "数字刺猬硬核黑白 · 粗颗粒纪实",
        "하드 그레인 흑백 · 거친 입자 다큐멘터리",
        "ハードグレイン白黒 · 粗粒子の記録写真",
        context.getString(R.string.design_trait_mono),
    )
    CameraStyle.AGFA_505 -> context.getString(R.string.style_agfa_505_description)
    CameraStyle.PIENI_8 -> context.getString(R.string.style_pieni_8_description)
    CameraStyle.CCD_2003 -> context.getString(R.string.style_ccd_2003_description)
    CameraStyle.CLASSIC_NC -> context.getString(R.string.style_classic_nc_description)
    CameraStyle.DIGITAL_01 -> ToviStrings.pick(
        "千禧街拍王 · 2001 蓝银硬光 CCD",
        "2001 스트릿 CCD · 차가운 블루-실버 톤",
        "2001 ストリート CCD · 硬質なブルーシルバー",
        "2001 Street CCD · Crisp Blue-Silver",
    )
    CameraStyle.PLASTIC_82 -> ToviStrings.pick(
        "LOMO 暗角玩具王 · 暖金撞色",
        "1982 로모 토이 · 진한 비네팅과 따뜻한 대비",
        "1982 ロモトイ · 濃い周辺減光と暖かな発色",
        "1982 Lomo Toy · Rich Vignette & Warm Pop",
    )
    CameraStyle.STREET_84 -> ToviStrings.pick(
        "高反差黑白街拍 · 粗颗粒人文",
        "1984 고대비 흑백 · 거친 스트릿 입자",
        "1984 高コントラスト白黒 · 粗粒子スナップ",
        "1984 High-Contrast B&W · Gritty Street",
    )
    CameraStyle.FISHEYE_05 -> ToviStrings.pick(
        "180° 球面鱼眼 · 千禧潮流广角",
        "2005 180° 어안 · 와일드 Y2K 광각",
        "2005 180° 魚眼 · 大胆な Y2K 広角",
        "2005 180° Fisheye · Wild Y2K Wide",
    )
}

internal fun CameraStyle.positioningBadge(): String = when (this) {
    CameraStyle.HARINEZUMI_2PP -> ToviStrings.pick("✨ 安卓独一份 · 刺猬神机", "★ 희귀 2009 토이 아이콘", "★ 希少 2009 トイ名機", "★ Rare 2009 Toy Icon")
    CameraStyle.HARINEZUMI_2PP_MONO -> ToviStrings.pick("🎞 刺猬硬核 · 银盐黑白", "★ 하드 그레인 흑백", "★ ハードグレイン白黒", "★ Hard-Grain Mono")
    CameraStyle.AGFA_505 -> ToviStrings.pick("📷 2009 卡片 · 轻柔淡彩", "★ 2009 파스텔 디카", "★ 2009 パステルコンデジ", "★ 2009 Pastel Digicam")
    CameraStyle.PIENI_8 -> ToviStrings.pick("🎬 钥匙扣 · 8mm 迷你玩具", "★ 120만 화소 키체인 토이", "★ 120万画素ミニトイ", "★ 1.2MP Keychain Toy")
    CameraStyle.CCD_2003 -> ToviStrings.pick("⚡ 人气爆款 · 千禧 CCD", "★ 인기 Y2K CCD", "★ 人気定番 Y2K CCD", "★ Fan Favorite Y2K CCD")
    CameraStyle.CLASSIC_NC -> ToviStrings.pick("🍃 必拍经典 · 日系负片", "★ 일본 감성 네거티브", "★ 定番クラシックネガ", "★ Japanese Negative")
    CameraStyle.DIGITAL_01 -> ToviStrings.pick("🔥 旗舰推荐 · 蓝调 CCD", "★ 2001 블루-실버 CCD", "★ 2001 ブルーシルバー CCD", "★ 2001 Blue-Silver CCD")
    CameraStyle.PLASTIC_82 -> ToviStrings.pick("🎞 LOMO 经典 · 暗角撞色", "★ 로모 토이 비네팅", "★ ロモトイ周辺減光", "★ Lomo Toy Vignette")
    CameraStyle.STREET_84 -> ToviStrings.pick("🖤 纪实之王 · 高反差黑白", "★ 고대비 스트릿 흑백", "★ 高コントラスト白黒", "★ High-Contrast B&W")
    CameraStyle.FISHEYE_05 -> ToviStrings.pick("🌐 潮流爆拍 · 180° 鱼眼", "★ 180° 구면 어안", "★ 180° 球面魚眼", "★ 180° Spherical Fisheye")
}

internal fun CameraStyle.bestForChips(): List<String> = when (this) {
    CameraStyle.HARINEZUMI_2PP -> ToviStrings.pick("日落暖调|8mm|4cm微距", "노을|8mm|접사", "夕暮れ|8mm|マクロ", "Sunset|8mm|Macro").split("|")
    CameraStyle.HARINEZUMI_2PP_MONO -> ToviStrings.pick("纪实|强光影|粗颗粒", "스트릿|명암|입자", "スナップ|陰影|粗粒子", "Street|Shadows|Grain").split("|")
    CameraStyle.AGFA_505 -> ToviStrings.pick("随拍|淡彩|阴天", "일상|파스텔|부드러움", "日常|パステル|曇天", "Daily|Pastel|Soft").split("|")
    CameraStyle.PIENI_8 -> ToviStrings.pick("玩具感|8mm|低像素", "토이|8mm|로파이", "トイ感|8mm|低画素", "Toy|8mm|Lo-Fi").split("|")
    CameraStyle.CCD_2003 -> ToviStrings.pick("冷白皮|直闪|夜拍", "피부톤|플래시|야간", "透明感|フラッシュ|夜撮", "Skin|Flash|Night").split("|")
    CameraStyle.CLASSIC_NC -> ToviStrings.pick("青绿调|探店|胶片", "청록|카페|필름", "青緑|カフェ|フィルム", "Teal|Cafe|Film").split("|")
    CameraStyle.DIGITAL_01 -> ToviStrings.pick("街拍|夜景|蓝银", "스트릿|야간|블루", "街撮り|夜景|青銀", "Street|Night|Blue").split("|")
    CameraStyle.PLASTIC_82 -> ToviStrings.pick("晴天|撞色|暗角", "맑음|대비|로모", "晴天|発色|ロモ", "Sunny|Pop|Lomo").split("|")
    CameraStyle.STREET_84 -> ToviStrings.pick("人文|雨夜|银盐", "스트릿|비 오는 밤|흑백", "街撮り|雨夜|白黒", "Street|Rain|B&W").split("|")
    CameraStyle.FISHEYE_05 -> ToviStrings.pick("自拍|宠物|潮拍", "셀피|반려동물|광각", "自撮り|ペット|広角", "Selfie|Pets|Wide").split("|")
}
