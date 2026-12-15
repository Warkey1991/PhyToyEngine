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

internal fun CameraStyle.uiTagline(context: Context): String {
    val zh = java.util.Locale.getDefault().language == "zh"
    return when (this) {
        CameraStyle.HARINEZUMI_2PP -> if (zh) "2009 数字刺猬神机 · 经典暖彩" else context.getString(R.string.design_trait_color)
        CameraStyle.HARINEZUMI_2PP_MONO -> if (zh) "数字刺猬硬核黑白 · 粗颗粒纪实" else context.getString(R.string.design_trait_mono)
        CameraStyle.AGFA_505 -> if (zh) "2009 复古卡片 · 柔和淡雅日杂" else context.getString(R.string.style_agfa_505_description)
        CameraStyle.PIENI_8 -> if (zh) "122万像素 · 8mm 迷你玩具" else context.getString(R.string.style_pieni_8_description)
        CameraStyle.CCD_2003 -> if (zh) "千禧闪光卡片 · 冷白清透 CCD" else context.getString(R.string.style_ccd_2003_description)
        CameraStyle.CLASSIC_NC -> if (zh) "日系经典负片 · 胶片青绿暖肤" else context.getString(R.string.style_classic_nc_description)
        CameraStyle.DIGITAL_01 -> if (zh) "千禧街拍王 · 2001 蓝银硬光 CCD" else "2001 Street CCD · Crisp Blue-Silver"
        CameraStyle.PLASTIC_82 -> if (zh) "LOMO 暗角玩具王 · 暖金撞色" else "1982 Lomo Toy · Rich Vignette & Warm Pop"
        CameraStyle.STREET_84 -> if (zh) "高反差黑白街拍 · 粗颗粒人文" else "1984 High-Contrast B&W · Gritty Street"
        CameraStyle.FISHEYE_05 -> if (zh) "180° 球面鱼眼 · 千禧潮流广角" else "2005 180° Fisheye · Wild Y2K Wide"
    }
}

internal fun CameraStyle.positioningBadge(): String {
    val zh = java.util.Locale.getDefault().language == "zh"
    return when (this) {
        CameraStyle.HARINEZUMI_2PP -> if (zh) "✨ 安卓独一份 · 刺猬神机" else "★ Rare 2009 Toy Icon"
        CameraStyle.HARINEZUMI_2PP_MONO -> if (zh) "🎞 刺猬硬核 · 银盐黑白" else "★ Hard-Grain Mono"
        CameraStyle.AGFA_505 -> if (zh) "📷 2009 卡片 · 轻柔淡彩" else "★ 2009 Pastel Digicam"
        CameraStyle.PIENI_8 -> if (zh) "🎬 钥匙扣 · 8mm 迷你玩具" else "★ 1.2MP Keychain Toy"
        CameraStyle.CCD_2003 -> if (zh) "⚡ 人气爆款 · 千禧 CCD" else "★ Fan Favorite Y2K CCD"
        CameraStyle.CLASSIC_NC -> if (zh) "🍃 必拍经典 · 日系负片" else "★ Japanese Negative"
        CameraStyle.DIGITAL_01 -> if (zh) "🔥 旗舰推荐 · 蓝调 CCD" else "★ 2001 Blue-Silver CCD"
        CameraStyle.PLASTIC_82 -> if (zh) "🎞 LOMO 经典 · 暗角撞色" else "★ Lomo Toy Vignette"
        CameraStyle.STREET_84 -> if (zh) "🖤 纪实之王 · 高反差黑白" else "★ High-Contrast B&W"
        CameraStyle.FISHEYE_05 -> if (zh) "🌐 潮流爆拍 · 180° 鱼眼" else "★ 180° Spherical Fisheye"
    }
}

internal fun CameraStyle.bestForChips(): List<String> {
    val zh = java.util.Locale.getDefault().language == "zh"
    return when (this) {
        CameraStyle.HARINEZUMI_2PP -> if (zh) listOf("日落暖调", "8mm", "4cm微距") else listOf("Sunset", "8mm", "Macro")
        CameraStyle.HARINEZUMI_2PP_MONO -> if (zh) listOf("纪实", "强光影", "粗颗粒") else listOf("Street", "Shadows", "Grain")
        CameraStyle.AGFA_505 -> if (zh) listOf("随拍", "淡彩", "阴天") else listOf("Daily", "Pastel", "Soft")
        CameraStyle.PIENI_8 -> if (zh) listOf("玩具感", "8mm", "低像素") else listOf("Toy", "8mm", "Lo-Fi")
        CameraStyle.CCD_2003 -> if (zh) listOf("冷白皮", "直闪", "夜拍") else listOf("Skin", "Flash", "Night")
        CameraStyle.CLASSIC_NC -> if (zh) listOf("青绿调", "探店", "胶片") else listOf("Teal", "Cafe", "Film")
        CameraStyle.DIGITAL_01 -> if (zh) listOf("街拍", "夜景", "蓝银") else listOf("Street", "Night", "Blue")
        CameraStyle.PLASTIC_82 -> if (zh) listOf("晴天", "撞色", "暗角") else listOf("Sunny", "Pop", "Lomo")
        CameraStyle.STREET_84 -> if (zh) listOf("人文", "雨夜", "银盐") else listOf("Street", "Rain", "B&W")
        CameraStyle.FISHEYE_05 -> if (zh) listOf("自拍", "宠物", "潮拍") else listOf("Selfie", "Pets", "Wide")
    }
}
