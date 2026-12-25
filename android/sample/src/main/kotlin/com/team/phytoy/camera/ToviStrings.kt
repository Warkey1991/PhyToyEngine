package com.team.phytoy.camera

import java.util.Locale

/**
 * Lightweight 4-language UI strings (Chinese, Korean, Japanese, English) for fast-evolving
 * Pro/Trial, Darkroom FX, Timer, and 8mm Video Gallery controls, keeping Samsung's core
 * Asian markets (KR/JP/CN) and global English users completely native without breaking
 * the strict 11-locale XML resource key-set contract.
 */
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

    fun proUpgradeDesc(): String = pick(
        zh = "升级永久 PRO",
        ko = "평생 PRO 업그레이드",
        ja = "永久 PRO にアップグレード",
        en = "Upgrade to Lifetime Pro",
    )

    fun trialChip(remaining: Int, total: Int): String = if (remaining > 0) {
        pick(
            zh = "免费试拍 $remaining/$total · 解锁 PRO",
            ko = "무료 체험 $remaining/$total · PRO",
            ja = "無料試写 $remaining/$total · PRO",
            en = "Free Trial $remaining/$total · Pro",
        )
    } else {
        pick(
            zh = "试用已用完 · 解锁 PRO",
            ko = "체험 종료 · PRO 잠금 해제",
            ja = "試写終了 · PRO 解除",
            en = "Trials Used · Unlock Pro",
        )
    }

    fun proTrustBanner(): String = pick(
        zh = "✓ 无广告   ✓ 无自动续费订阅   ✓ 一次买断永久含未来新机",
        ko = "✓ 광고 없음   ✓ 정기 구독 없음   ✓ 평생 1회 구매·향후 기종 포함",
        ja = "✓ 広告なし   ✓ 定期課金なし   ✓ 買い切り永久・今後の新機種含む",
        en = "✓ Zero Ads   ✓ No Subscriptions   ✓ One-Time Lifetime Unlock",
    )

    fun proBenefitsHeading(
        hasInAppPurchases: Boolean = BuildConfig.HAS_IN_APP_PURCHASES,
        softwareName: String = BuildConfig.PHOTO_SOFTWARE_NAME,
    ): String {
        val brand = RetroFinishingRenderer.resolveBrandWordmark(softwareName)
        return if (hasInAppPurchases) {
            pick(
                zh = "$brand PRO 永久买断包含",
                ko = "$brand PRO 평생 소장 혜택",
                ja = "$brand PRO 買い切り特典",
                en = "INCLUDED IN $brand LIFETIME PRO",
            )
        } else {
            pick(
                zh = "$brand 完整版包含",
                ko = "$brand 전체 버전 포함",
                ja = "$brand フル版に含まれる機能",
                en = "INCLUDED IN $brand FULL EDITION",
            )
        }
    }

    fun proBenefitsBullets(
        hasInAppPurchases: Boolean = BuildConfig.HAS_IN_APP_PURCHASES,
    ): List<String> = if (hasInAppPurchases) {
        when (lang()) {
            Lang.ZH -> listOf(
                "• 全部 10 款物理 CCD / 富士经典负片 / 玩具机 + 未来新机",
                "• 暗房相框与漏光无限保存（35mm 齿孔、拍立得白边、CCD 框）",
                "• 无限次相册视频转 8mm 复古电影 + Lo-Fi 老式磁带音频",
                "• 拍照同步保留未修原图 · 永久无水印、无广告、无自动续费",
            )
            Lang.KO -> listOf(
                "• CCD 2003·클래식 네거티브 등 물리 카메라 10종 + 향후 신기종",
                "• 35mm 필름·즉석 화이트·CCD 프레임 및 빛샘 무제한 저장",
                "• 갤러리 동영상 8mm 변환 + Lo-Fi 빈티지 테이프 오디오 무제한",
                "• 원본 사진 동시 저장 · 워터마크·광고·정기 구독 영구 없음",
            )
            Lang.JA -> listOf(
                "• CCD 2003・クラシックネガ含む物理カメラ全10機種＋今後の新機種",
                "• 35mm フィルム・ポラロイド白枠・CCD 枠＆光漏れを無制限保存",
                "• 動画の 8mm 変換＋Lo-Fi レトロテープ音声フィルター無制限",
                "• 元写真も同時保存 · 透かし・広告・サブスク一切なし",
            )
            Lang.EN -> listOf(
                "• All 10 physical CCD 2003, Classic NC & toy cameras + future models",
                "• Unlimited Darkroom saves: 35mm sprockets, Instant, CCD HUD & leaks",
                "• Unlimited Video-to-8mm converter with Lo-Fi vintage tape audio",
                "• Keep Original unprocessed copy · Zero watermarks, ads, or subs",
            )
        }
    } else {
        when (lang()) {
            Lang.ZH -> listOf(
                "• 已解锁全部 10 款物理 CCD / 富士经典负片 / 玩具机",
                "• 暗房相框与漏光无限保存（35mm 齿孔、拍立得白边、CCD 框）",
                "• 无限次相册视频转 8mm 复古电影 + Lo-Fi 老式磁带音频",
                "• 拍照同步保留未修原图 · 100% 离线、无广告、无水印",
            )
            Lang.KO -> listOf(
                "• CCD 2003·클래식 네거티브 등 물리 카메라 10종 전체 포함",
                "• 35mm 필름·즉석 화이트·CCD 프레임 및 빛샘 무제한 저장",
                "• 갤러리 동영상 8mm 변환 + Lo-Fi 빈티지 테이프 오디오 무제한",
                "• 원본 사진 동시 저장 · 100% 오프라인·광고·워터마크 없음",
            )
            Lang.JA -> listOf(
                "• CCD 2003・クラシックネガ含む物理カメラ全10機種を収録",
                "• 35mm フィルム・ポラロイド白枠・CCD 枠＆光漏れを無制限保存",
                "• 動画の 8mm 変換＋Lo-Fi レトロテープ音声フィルター無制限",
                "• 元写真も同時保存 · 完全オフライン・広告・透かしなし",
            )
            Lang.EN -> listOf(
                "• All 10 physical CCD 2003, Classic NC & toy cameras included",
                "• Unlimited Darkroom saves: 35mm sprockets, Instant, CCD HUD & leaks",
                "• Unlimited Video-to-8mm converter with Lo-Fi vintage tape audio",
                "• Keep Original unprocessed copy · 100% offline, zero ads or watermarks",
            )
        }
    }

    fun bestValueBadge(savingsPercent: Int? = null): String {
        val valid = savingsPercent?.takeIf { it in 1..95 }
        return if (valid != null) {
            pick(
                zh = "最划算 · 实省 $valid%",
                ko = "BEST · $valid% 절약",
                ja = "一番お得 · $valid% 節約",
                en = "BEST VALUE · SAVE $valid%",
            )
        } else {
            pick(
                zh = "最划算 · 含未来新机",
                ko = "베스트 · 신기종 포함",
                ja = "一番お得 · 新機種含む",
                en = "BEST VALUE · FUTURE MODELS",
            )
        }
    }

    fun trialOtherCamerasHint(remainingCamera: Int): String = if (remainingCamera > 0) {
        pick(
            zh = "当前相机可直接使用 · 其他未解锁 PRO 相机与暗房仍剩 $remainingCamera/${ProTrialStore.PRO_CAMERA_TRIAL_LIMIT} 次免费试拍",
            ko = "현재 카메라는 사용 가능 · 다른 PRO 카메라는 무료 체험 ${remainingCamera}/${ProTrialStore.PRO_CAMERA_TRIAL_LIMIT}회 남음",
            ja = "このカメラは利用可能 · 他の PRO カメラは無料試写が残り $remainingCamera/${ProTrialStore.PRO_CAMERA_TRIAL_LIMIT} 回あります",
            en = "This camera is unlocked · You still have $remainingCamera/${ProTrialStore.PRO_CAMERA_TRIAL_LIMIT} free trials for other Pro cameras",
        )
    } else {
        pick(
            zh = "当前相机可直接使用 · 升级永久 PRO 解锁其余相机、暗房与无限 8mm 视频",
            ko = "현재 카메라는 사용 가능 · 평생 PRO로 나머지 카메라와 다크룸·8mm 영상을 해제하세요",
            ja = "このカメラは利用可能 · 永久 PRO で残りのカメラ・暗室・8mm 動画を無制限解除",
            en = "This camera is unlocked · Upgrade to Lifetime Pro for the remaining cameras, Darkroom & 8mm video",
        )
    }

    fun allBundleExclusiveNote(): String = pick(
        zh = "此机型为 PRO 全包专享",
        ko = "이 기종은 PRO 전체 패키지 전용",
        ja = "この機種は PRO フルパック限定",
        en = "Exclusive to All-Cameras Lifetime Pro",
    )

    fun upgradeRemainingSummary(remainingCameras: Int): String = pick(
        zh = "升级全包还可解锁其余 $remainingCameras 款相机 + 无限暗房/8mm/原图",
        ko = "전체 업그레이드로 나머지 ${remainingCameras}종 + 무제한 다크룸·8mm·원본 해제",
        ja = "フルパックで残り $remainingCameras 機種＋暗室・8mm・元写真保存を無制限解除",
        en = "Upgrade unlocks $remainingCameras more cameras + unlimited Darkroom, 8mm & originals",
    )

    fun fxButtonDescription(): String = pick(
        zh = "复古相框与漏光特效",
        ko = "레트로 프레임 및 빛샘 효과",
        ja = "レトロフレームと光漏れ効果",
        en = "Retro frame and light leak effects",
    )

    fun fxInstantPlus(): String = pick(zh = "拍立得+", ko = "즉석+", ja = "ポラ+", en = "INST+")
    fun fxInstantShort(): String = pick(zh = "拍立得", ko = "즉석", ja = "ポラ", en = "INST")
    fun fxCcdShort(): String = pick(zh = "CCD框", ko = "CCD", ja = "CCD枠", en = "CCD")
    fun fxLeakShort(): String = pick(zh = "漏光", ko = "빛샘", ja = "光漏れ", en = "LEAK")
    fun fxDateShort(): String = pick(zh = "日期", ko = "날짜", ja = "日付", en = "DATE")

    fun focusModeHint(mode: CameraFocusMode): String = when (mode) {
        CameraFocusMode.AUTO -> pick(zh = "自动对焦 AF", ko = "자동 초점 AF", ja = "オートフォーカス AF", en = "Auto focus (AF)")
        CameraFocusMode.DISTANT -> pick(zh = "远景 1m–∞ · 经典玩具机泛焦模式", ko = "원거리 1m–∞ · 토이 카메라 팬포커스", ja = "遠景 1m–∞ · トイカメラのパンフォーカス", en = "1m–∞ · Fixed distant toy focus")
        CameraFocusMode.MACRO -> pick(zh = "微距 4cm · 贴近主体前后移动找焦", ko = "접사 4cm · 가까이 이동해 초점을 맞추세요", ja = "マクロ 4cm · 被写体に近づいてピント合わせ", en = "4cm Macro · Move closer to find focus")
    }

    fun darkroomTrialsExhausted(): String = pick(
        zh = "暗房相框/漏光免费试用已用完 · 升级 PRO 永久无限用",
        ko = "무료 다크룸 체험 완료 · 평생 PRO로 무제한 저장",
        ja = "暗室エフェクトの無料試用終了 · PRO で無制限保存",
        en = "Free Darkroom FX trials used · Unlock Pro for unlimited saves",
    )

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

    fun convertingVideoMessage(): String = pick(
        zh = "正在转换 8mm 复古视频…",
        ko = "8mm 빈티지 영상으로 변환 중…",
        ja = "8mm レトロ動画に変換中…",
        en = "Converting video to 8mm…",
    )

    fun developingVideoProgress(pct: Int): String = pick(
        zh = "正在冲洗 8mm + Lo-Fi 音频 $pct%…",
        ko = "8mm + Lo-Fi 오디오 현상 중 $pct%…",
        ja = "8mm + Lo-Fi 音声を現像中 $pct%…",
        en = "Developing 8mm + Lo-Fi audio $pct%…",
    )

    fun videoConversionFailed(): String = pick(
        zh = "视频转换失败，请换一段 MP4/MOV 视频重试",
        ko = "영상 변환에 실패했습니다. 다른 MP4/MOV 영상으로 시도하세요",
        ja = "動画変換に失敗しました。別の MP4/MOV 動画をお試しください",
        en = "Video conversion failed; try another clip",
    )

    fun developingPhotoMessage(): String = pick(
        zh = "正在冲洗导入照片…",
        ko = "가져온 사진 현상 중…",
        ja = "インポートした写真を現像中…",
        en = "Developing imported photo…",
    )

    fun videoCellDescription(duration: String): String = pick(
        zh = "8mm 视频，$duration",
        ko = "8mm 영상, $duration",
        ja = "8mm 動画、$duration",
        en = "8mm video, $duration",
    )

    fun closeLabel(): String = pick(zh = "关闭", ko = "닫기", ja = "閉じる", en = "Close")

    fun importVideoQuotaNotice(usesCameraTrial: Boolean, usesDarkroomTrial: Boolean): String? {
        if (!usesCameraTrial && !usesDarkroomTrial) return null
        val parts = buildList {
            add(pick("1次视频", "영상 1회", "動画1回", "1 video"))
            if (usesCameraTrial) add(pick("1次试拍", "체험 1회", "試写1回", "1 shot"))
            if (usesDarkroomTrial) add(pick("1次暗房", "다크룸 1회", "暗室1回", "1 FX"))
        }
        return pick(
            zh = "本次将消耗：${parts.joinToString(" + ")}",
            ko = "사용 차감: ${parts.joinToString(" + ")}",
            ja = "消費: ${parts.joinToString(" + ")}",
            en = "Uses: ${parts.joinToString(" + ")}",
        )
    }

    fun sampleWallHeader(): String = pick(
        zh = "物理引擎实拍样片墙 · 点击放大长按对比原图",
        ko = "물리 엔진 실사 샘플 · 탭하여 확대 및 원본 비교",
        ja = "物理エンジン作例 · タップで拡大・長押しで元画像比較",
        en = "Real Engine Samples · Tap to zoom & compare",
    )

    fun sceneTags(): List<String> = when (lang()) {
        Lang.ZH -> listOf("日光咖啡", "街头光影", "复古人像")
        Lang.KO -> listOf("카페", "스트릿", "인물")
        Lang.JA -> listOf("カフェ", "ストリート", "ポートレート")
        Lang.EN -> listOf("Cafe", "Street", "Portrait")
    }

    fun lightboxOriginalBadge(): String = pick(
        zh = "未处理原图 · ORIGINAL",
        ko = "원본 사진 · ORIGINAL",
        ja = "未処理オリジナル · ORIGINAL",
        en = "RAW ORIGINAL",
    )

    fun lightboxHint(): String = pick(
        zh = "长按画面对比原图 · 松手恢复物理成片",
        ko = "길게 눌러 원본과 비교 · 손을 떼면 복원",
        ja = "長押しで元画像と比較 · 離すと現像表示",
        en = "Press & hold photo to compare original",
    )

    fun trialStatusLine(remainingCamera: Int): String = if (remainingCamera > 0) {
        pick(
            zh = "当前还剩 $remainingCamera/${ProTrialStore.PRO_CAMERA_TRIAL_LIMIT} 次 PRO 无水印免费试拍，可先回取景器实拍体验。",
            ko = "무료 워터마크 없는 PRO 체험 촬영이 $remainingCamera/${ProTrialStore.PRO_CAMERA_TRIAL_LIMIT}회 남았습니다.",
            ja = "透かしなし PRO 無料試写があと $remainingCamera/${ProTrialStore.PRO_CAMERA_TRIAL_LIMIT} 回残っています。",
            en = "You still have $remainingCamera/${ProTrialStore.PRO_CAMERA_TRIAL_LIMIT} free no-watermark Pro trial shots left.",
        )
    } else {
        pick(
            zh = "免费 PRO 试拍已用完 · 一次买断即可永久解锁全部 10 款相机与暗房特效。",
            ko = "무료 PRO 체험이 완료되었습니다 · 평생 1회 구매로 모든 카메라와 다크룸을 잠금 해제하세요.",
            ja = "無料 PRO 試写を使い切りました · 買い切りで全10機種と暗室エフェクトを永久解除。",
            en = "Free Pro trials complete · Unlock all 10 cameras & Darkroom FX forever in one purchase.",
        )
    }

    fun reviewTrialBanner(styleName: String, remaining: Int): String = if (remaining > 0) {
        pick(
            zh = "$styleName 试用成片（剩 $remaining 次）· 喜欢这色调？永久解锁全部 →",
            ko = "$styleName 체험 사진 (${remaining}회 남음) · 평생 PRO 잠금 해제 →",
            ja = "$styleName 試写（残り $remaining 回）· この色味が気に入ったら永久解除 →",
            en = "$styleName trial ($remaining left) · Love this look? Unlock Lifetime Pro →",
        )
    } else {
        pick(
            zh = "PRO 免费试用已拍完 · 喜欢这张成片？一次买断永久拥有全部相机 →",
            ko = "무료 PRO 체험 완료 · 이 색감이 마음에 드시나요? 평생 PRO 소장 →",
            ja = "PRO 無料試写完了 · この仕上がりを永久に · 全10機種＋暗室を解除 →",
            en = "Free Pro trials complete · Love this shot? Unlock Lifetime Pro →",
        )
    }

    fun galleryPhotosTab(): String = pick(zh = "照片", ko = "사진", ja = "写真", en = "Photos")
    fun galleryVideosTab(): String = pick(zh = "8mm 视频", ko = "8mm 영상", ja = "8mm 動画", en = "8mm Video")
    fun galleryVideosEmpty(): String = pick(
        zh = "还没有 8mm 复古视频\n点击取景器左上角 8mm 录制，或导入相册视频转换",
        ko = "아직 8mm 빈티지 영상이 없습니다\n상단 8mm 버튼으로 녹화하거나 동영상을 변환해 보세요",
        ja = "8mm レトロ動画はまだありません\n左上の 8mm で撮影するか、動画をインポートして変換できます",
        en = "No 8mm clips yet\nTap 8mm to shoot live or Import to convert a gallery video",
    )

    fun timerOff(): String = pick(zh = "倒计时关", ko = "타이머 끔", ja = "タイマー オフ", en = "Timer Off")
    fun timerArmed(seconds: Int): String = pick(
        zh = "定时自拍 ${seconds} 秒",
        ko = "셀프 타이머 ${seconds}초",
        ja = "セルフタイマー ${seconds}秒",
        en = "${seconds}s self-timer",
    )
    fun timerCancelled(): String = pick(
        zh = "已取消倒计时",
        ko = "타이머가 취소되었습니다",
        ja = "タイマーをキャンセルしました",
        en = "Timer cancelled",
    )

    fun importLabel(): String = pick(zh = "导入", ko = "가져오기", ja = "取込", en = "IMP")
    fun fxLabel(): String = pick(zh = "暗房", ko = "FX", ja = "FX", en = "FX")

    fun fxDockTitle(isPro: Boolean, remaining: Int): String = when {
        isPro -> pick(zh = "复古暗房特效", ko = "레트로 다크룸 FX", ja = "レトロ暗室 FX", en = "RETRO FX")
        remaining > 0 -> pick(
            zh = "复古暗房 · 免费试用 $remaining/${ProTrialStore.PRO_DARKROOM_TRIAL_LIMIT}",
            ko = "다크룸 FX · 무료 체험 $remaining/${ProTrialStore.PRO_DARKROOM_TRIAL_LIMIT}",
            ja = "暗室 FX · 無料試用 $remaining/${ProTrialStore.PRO_DARKROOM_TRIAL_LIMIT}",
            en = "RETRO FX · $remaining/${ProTrialStore.PRO_DARKROOM_TRIAL_LIMIT} Free",
        )
        else -> pick(
            zh = "复古暗房 · 实时预览（PRO 无限保存）",
            ko = "다크룸 FX · 미리보기 (PRO 무제한)",
            ja = "暗室 FX · プレビュー（PRO 無制限）",
            en = "RETRO FX · Live Preview (PRO)",
        )
    }

    fun doneLabel(): String = pick(zh = "完成", ko = "완료", ja = "完了", en = "Done")
    fun cancelLabel(): String = pick(zh = "取消", ko = "취소", ja = "キャンセル", en = "Cancel")
    fun unlockProShort(): String = pick(zh = "解锁 PRO", ko = "PRO 해제", ja = "PRO 解除", en = "Unlock")
    fun viewShort(): String = pick(zh = "查看", ko = "보기", ja = "見る", en = "View")
    fun shareShort(): String = pick(zh = "分享", ko = "공유", ja = "共有", en = "Share")
    fun playShort(): String = pick(zh = "▶ 播放", ko = "▶ 재생", ja = "▶ 再生", en = "▶ Play")
}
