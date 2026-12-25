package com.team.phytoy.camera

import android.content.Context

/**
 * Local, privacy-friendly "taste of Pro" trial counter for freemium builds.
 * Gives every new user genuine full-quality trial shots with Pro cameras, Pro darkroom FX,
 * and Video-to-8mm Lo-Fi conversion before prompting for the one-time Lifetime Pro unlock.
 * Ignored completely when the user owns Lifetime Pro or runs the paid full edition.
 */
internal class ProTrialStore(private val storage: Storage) {
    interface Storage {
        fun getInt(key: String, defaultValue: Int): Int
        fun putInt(key: String, value: Int)
    }

    constructor(context: Context) : this(SharedPrefsStorage(context.applicationContext))

    fun remainingCameraShots(): Int = synchronized(LOCK) {
        (PRO_CAMERA_TRIAL_LIMIT - storage.getInt(KEY_PRO_CAMERA_USED, 0)).coerceAtLeast(0)
    }

    fun remainingDarkroomShots(): Int = synchronized(LOCK) {
        (PRO_DARKROOM_TRIAL_LIMIT - storage.getInt(KEY_PRO_DARKROOM_USED, 0)).coerceAtLeast(0)
    }

    fun remainingVideoImports(): Int = synchronized(LOCK) {
        (PRO_VIDEO_IMPORT_TRIAL_LIMIT - storage.getInt(KEY_PRO_VIDEO_IMPORT_USED, 0)).coerceAtLeast(0)
    }

    fun consumeCameraShot(): Int = synchronized(LOCK) {
        val next = (storage.getInt(KEY_PRO_CAMERA_USED, 0) + 1).coerceAtMost(PRO_CAMERA_TRIAL_LIMIT)
        storage.putInt(KEY_PRO_CAMERA_USED, next)
        (PRO_CAMERA_TRIAL_LIMIT - next).coerceAtLeast(0)
    }

    fun consumeDarkroomShot(): Int = synchronized(LOCK) {
        val next = (storage.getInt(KEY_PRO_DARKROOM_USED, 0) + 1).coerceAtMost(PRO_DARKROOM_TRIAL_LIMIT)
        storage.putInt(KEY_PRO_DARKROOM_USED, next)
        (PRO_DARKROOM_TRIAL_LIMIT - next).coerceAtLeast(0)
    }

    fun consumeVideoImport(): Int = synchronized(LOCK) {
        val next = (storage.getInt(KEY_PRO_VIDEO_IMPORT_USED, 0) + 1).coerceAtMost(PRO_VIDEO_IMPORT_TRIAL_LIMIT)
        storage.putInt(KEY_PRO_VIDEO_IMPORT_USED, next)
        (PRO_VIDEO_IMPORT_TRIAL_LIMIT - next).coerceAtLeast(0)
    }

    private class SharedPrefsStorage(context: Context) : Storage {
        private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        override fun getInt(key: String, defaultValue: Int): Int = prefs.getInt(key, defaultValue)
        override fun putInt(key: String, value: Int) {
            prefs.edit().putInt(key, value).commit()
        }
    }

    companion object {
        const val PRO_CAMERA_TRIAL_LIMIT = 3
        const val PRO_DARKROOM_TRIAL_LIMIT = 3
        const val PRO_VIDEO_IMPORT_TRIAL_LIMIT = 2

        private val LOCK = Any()
        private const val PREFS_NAME = "phytoy_pro_trials_v1"
        private const val KEY_PRO_CAMERA_USED = "pro_camera_used"
        private const val KEY_PRO_DARKROOM_USED = "pro_darkroom_used"
        private const val KEY_PRO_VIDEO_IMPORT_USED = "pro_video_import_used"
    }
}
