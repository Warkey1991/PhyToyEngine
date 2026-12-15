package com.team.phytoy.camera

import android.content.Context

internal enum class CameraStyle(
    val titleRes: Int,
    val descriptionRes: Int,
    val shortCode: String,
    val displayVersion: String,
    val profileVersion: String,
    val toyProfileAsset: String,
    /** Saved and visible portrait width divided by height. */
    val portraitAspect: Float,
    /** Capture policy; independent of the host sensor ISO and resolution. */
    val maximumCapturePixels: Long = 12_500_000L,
    val preferredInputAspect: Float? = null,
    val sensorGrid: PreviewSize? = null,
    val iso800ProfileAsset: String? = null,
) {
    HARINEZUMI_2PP(
        titleRes = R.string.style_harinezumi_2pp,
        descriptionRes = R.string.style_harinezumi_2pp_description,
        shortCode = "DH2",
        displayVersion = "0.5",
        profileVersion = "0.5.0",
        toyProfileAsset = "toy_harinezumi_2pp_daylight_v0_5.ptp",
        portraitAspect = 3f / 4f,
        maximumCapturePixels = 3_200_000L,
        preferredInputAspect = 4f / 3f,
        sensorGrid = PreviewSize(960, 720),
        iso800ProfileAsset = "toy_harinezumi_2pp_iso800_v0_1.ptp",
    ),
    HARINEZUMI_2PP_MONO(
        titleRes = R.string.style_harinezumi_2pp_mono,
        descriptionRes = R.string.style_harinezumi_2pp_mono_description,
        shortCode = "DH/M",
        displayVersion = "0.3",
        profileVersion = "0.3.0",
        toyProfileAsset = "toy_harinezumi_2pp_mono_v0_3.ptp",
        portraitAspect = 3f / 4f,
        maximumCapturePixels = 3_200_000L,
        preferredInputAspect = 4f / 3f,
        sensorGrid = PreviewSize(960, 720),
        iso800ProfileAsset = "toy_harinezumi_2pp_mono_iso800_v0_1.ptp",
    ),
    AGFA_505(
        titleRes = R.string.style_agfa_505,
        descriptionRes = R.string.style_agfa_505_description,
        shortCode = "A505",
        displayVersion = "0.1",
        profileVersion = "0.1.0",
        toyProfileAsset = "toy_agfa_505_v0_1.ptp",
        portraitAspect = 3f / 4f,
        maximumCapturePixels = 3_200_000L,
        preferredInputAspect = 4f / 3f,
    ),
    PIENI_8(
        titleRes = R.string.style_pieni_8,
        descriptionRes = R.string.style_pieni_8_description,
        shortCode = "P8",
        displayVersion = "0.1",
        profileVersion = "0.1.0",
        toyProfileAsset = "toy_pieni_8_v0_1.ptp",
        portraitAspect = 3f / 4f,
        maximumCapturePixels = 1_220_000L,
        preferredInputAspect = 4f / 3f,
    ),
    CCD_2003(
        titleRes = R.string.style_ccd_2003,
        descriptionRes = R.string.style_ccd_2003_description,
        shortCode = "C03",
        displayVersion = "0.1",
        profileVersion = "0.1.0",
        toyProfileAsset = "toy_ccd_2003_v0_1.ptp",
        portraitAspect = 3f / 4f,
        maximumCapturePixels = 5_000_000L,
        preferredInputAspect = 4f / 3f,
    ),
    CLASSIC_NC(
        titleRes = R.string.style_classic_nc,
        descriptionRes = R.string.style_classic_nc_description,
        shortCode = "CNC",
        displayVersion = "0.1",
        profileVersion = "0.1.0",
        toyProfileAsset = "toy_classic_nc_v0_1.ptp",
        portraitAspect = 2f / 3f,
        maximumCapturePixels = 8_000_000L,
        preferredInputAspect = 3f / 2f,
    ),
    DIGITAL_01(
        titleRes = R.string.style_digital_01,
        descriptionRes = R.string.style_digital_01_description,
        shortCode = "D01",
        displayVersion = "1.2",
        profileVersion = "1.2.0",
        toyProfileAsset = "toy_phytoy_digital_01_v1_2.ptp",
        portraitAspect = 3f / 4f,
    ),
    PLASTIC_82(
        titleRes = R.string.style_plastic_82,
        descriptionRes = R.string.style_plastic_82_description,
        shortCode = "P82",
        displayVersion = "1.0",
        profileVersion = "1.0.0",
        toyProfileAsset = "toy_phytoy_plastic_82_v1.ptp",
        portraitAspect = 1f,
    ),
    STREET_84(
        titleRes = R.string.style_street_84,
        descriptionRes = R.string.style_street_84_description,
        shortCode = "S84",
        displayVersion = "1.0",
        profileVersion = "1.0.0",
        toyProfileAsset = "toy_phytoy_street_84_v1.ptp",
        portraitAspect = 2f / 3f,
    ),
    FISHEYE_05(
        titleRes = R.string.style_fisheye_05,
        descriptionRes = R.string.style_fisheye_05_description,
        shortCode = "F05",
        displayVersion = "1.0",
        profileVersion = "1.0.0",
        toyProfileAsset = "toy_phytoy_fisheye_05_v1.ptp",
        portraitAspect = 1f,
    );

    fun name(context: Context): String = context.getString(titleRes)
}

internal enum class CameraFocusMode {
    AUTO,
    DISTANT,
    MACRO;

    fun next(): CameraFocusMode = when (this) {
        AUTO -> DISTANT
        DISTANT -> MACRO
        MACRO -> AUTO
    }
}
