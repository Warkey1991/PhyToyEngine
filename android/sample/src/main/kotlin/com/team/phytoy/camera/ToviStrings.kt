package com.team.phytoy.camera

import java.util.Locale

/** Gallery and focus helpers. Purchase and capture copy lives in localized Android resources. */
internal object ToviStrings {
    private enum class Lang { ZH, KO, JA, EN }

    private fun lang(): Lang = when (Locale.getDefault().language.lowercase(Locale.US)) {
        "zh" -> Lang.ZH
        "ko" -> Lang.KO
        "ja" -> Lang.JA
        else -> Lang.EN
    }

    fun pick(zh: String, ko: String, ja: String, en: String): String = when (lang()) {
        Lang.ZH -> zh
        Lang.KO -> ko
        Lang.JA -> ja
        Lang.EN -> en
    }

    fun focusModeHint(mode: CameraFocusMode): String = when (mode) {
        CameraFocusMode.AUTO -> pick(zh = "自动对焦 AF", ko = "자동 초점 AF", ja = "オートフォーカス AF", en = "Auto focus (AF)")
        CameraFocusMode.DISTANT -> pick(zh = "远景 1m–∞ · 经典玩具机泛焦模式", ko = "원거리 1m–∞ · 토이 카메라 팬포커스", ja = "遠景 1m–∞ · トイカメラのパンフォーカス", en = "1m–∞ · Fixed distant toy focus")
        CameraFocusMode.MACRO -> pick(zh = "微距 4cm · 贴近主体前后移动找焦", ko = "접사 4cm · 가까이 이동해 초점을 맞추세요", ja = "マクロ 4cm · 被写体に近づいてピント合わせ", en = "4cm Macro · Move closer to find focus")
    }

    fun openMoviesGalleryHint(): String = pick(
        zh = "请前往系统相册 Movies/PhyToy 查看",
        ko = "갤러리 앱의 Movies/PhyToy 폴더에서 확인하세요",
        ja = "ギャラリーの Movies/PhyToy を開いてください",
        en = "Open Movies/PhyToy in Gallery",
    )

    fun shareVideoTitle(): String = pick(
        zh = "分享 8mm 复古视频",
        ko = "8mm 빈티지 영상 공유",
        ja = "8mm レトロ動画を共有",
        en = "Share 8mm Video",
    )

    fun videoCellDescription(duration: String): String = pick(
        zh = "8mm 视频，$duration",
        ko = "8mm 영상, $duration",
        ja = "8mm 動画、$duration",
        en = "8mm video, $duration",
    )

    fun galleryPhotosTab(): String = pick(zh = "照片", ko = "사진", ja = "写真", en = "Photos")
    fun galleryVideosTab(): String = pick(zh = "8mm 视频", ko = "8mm 영상", ja = "8mm 動画", en = "8mm Video")
    fun galleryVideosEmpty(): String = pick(
        zh = "还没有 8mm 复古视频\n点击取景器左上角 8mm 录制，或导入相册视频转换",
        ko = "아직 8mm 빈티지 영상이 없습니다\n상단 8mm 버튼으로 녹화하거나 동영상을 변환해 보세요",
        ja = "8mm レトロ動画はまだありません\n左上の 8mm で撮影するか、動画をインポートして変換できます",
        en = "No 8mm clips yet\nTap 8mm to shoot live or Import to convert a gallery video",
    )
}
