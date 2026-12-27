package com.team.phytoy.camera

import android.content.Context

/** Output ceilings; an individual style or camera may impose a smaller limit. */
internal enum class PhotoQuality(val maxPixels: Long, val titleRes: Int) {
    HIGH(12_500_000L, R.string.settings_quality_high),
    BALANCED(5_000_000L, R.string.settings_quality_balanced),
    COMPACT(3_200_000L, R.string.settings_quality_compact),
}

internal enum class DateStampMode(val yearOverride: Int?) {
    OFF(null),
    TODAY(null),
    Y1998(1998),
    Y2006(2006),
    Y2009(2009);

    fun next(): DateStampMode = entries[(ordinal + 1) % entries.size]
}

internal enum class RetroFrameMode {
    NONE,
    FILM_35MM,
    POLAROID,
    CCD_VIEWFINDER;

    fun next(): RetroFrameMode = entries[(ordinal + 1) % entries.size]
}

internal data class SettingsSnapshot(
    val defaultStyle: CameraStyle = CameraStyle.HARINEZUMI_2PP,
    val rememberLastStyle: Boolean = true,
    val photoQuality: PhotoQuality = PhotoQuality.BALANCED,
    val doubleTapFlip: Boolean = true,
    val gridEnabled: Boolean = false,
    val soundEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val reviewAfterCapture: Boolean = false,
    val dateStampMode: DateStampMode = DateStampMode.TODAY,
    val keepOriginal: Boolean = false,
    val retroFrameMode: RetroFrameMode = RetroFrameMode.NONE,
    val lightLeakEnabled: Boolean = false,
    val lofiAudioEnabled: Boolean = true,
    val showRetroDisplay: Boolean = false,
)

/** User-controlled preferences only. Existing capture/gallery state is kept separately. */
internal class SettingsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "phytoy_settings_v1", Context.MODE_PRIVATE,
    )

    fun load(): SettingsSnapshot = SettingsSnapshot(
        defaultStyle = CameraStyle.entries.firstOrNull {
            it.name == preferences.getString("default_style", null)
        } ?: CameraStyle.HARINEZUMI_2PP,
        rememberLastStyle = preferences.getBoolean("remember_last_style", true),
        photoQuality = PhotoQuality.entries.firstOrNull {
            it.name == preferences.getString("photo_quality", null)
        } ?: PhotoQuality.BALANCED,
        doubleTapFlip = preferences.getBoolean("double_tap_flip", true),
        gridEnabled = preferences.getBoolean("grid_enabled", false),
        soundEnabled = preferences.getBoolean("sound_enabled", true),
        hapticsEnabled = preferences.getBoolean("haptics_enabled", true),
        reviewAfterCapture = preferences.getBoolean("review_after_capture", false),
        dateStampMode = DateStampMode.entries.firstOrNull {
            it.name == preferences.getString("date_stamp_mode", null)
        } ?: DateStampMode.TODAY,
        keepOriginal = preferences.getBoolean("keep_original", false),
        retroFrameMode = RetroFrameMode.entries.firstOrNull {
            it.name == preferences.getString("retro_frame_mode", null)
        } ?: RetroFrameMode.NONE,
        lightLeakEnabled = preferences.getBoolean("light_leak_enabled", false),
        lofiAudioEnabled = preferences.getBoolean("lofi_audio_enabled", true),
        showRetroDisplay = preferences.getBoolean("show_retro_display", false),
    )

    fun update(settings: SettingsSnapshot) {
        preferences.edit()
            .putString("default_style", settings.defaultStyle.name)
            .putBoolean("remember_last_style", settings.rememberLastStyle)
            .putString("photo_quality", settings.photoQuality.name)
            .putBoolean("double_tap_flip", settings.doubleTapFlip)
            .putBoolean("grid_enabled", settings.gridEnabled)
            .putBoolean("sound_enabled", settings.soundEnabled)
            .putBoolean("haptics_enabled", settings.hapticsEnabled)
            .putBoolean("review_after_capture", settings.reviewAfterCapture)
            .putString("date_stamp_mode", settings.dateStampMode.name)
            .putBoolean("keep_original", settings.keepOriginal)
            .putString("retro_frame_mode", settings.retroFrameMode.name)
            .putBoolean("light_leak_enabled", settings.lightLeakEnabled)
            .putBoolean("lofi_audio_enabled", settings.lofiAudioEnabled)
            .putBoolean("show_retro_display", settings.showRetroDisplay)
            .apply()
    }

    fun reset(): SettingsSnapshot = SettingsSnapshot().also(::update)

    fun resolveStartupStyle(lastStyle: CameraStyle?): CameraStyle {
        val settings = load()
        return if (settings.rememberLastStyle) lastStyle ?: settings.defaultStyle else settings.defaultStyle
    }
}
