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

    // v1 had two overlapping counters. Keep the larger remaining allowance on
    // upgrade, never charge both counters for one photo, and retain video usage.
    private fun photoUsage(): Int {
        val used = storage.getInt(KEY_PHOTO_USED, -1)
        return if (used >= 0) used else minOf(
            storage.getInt(KEY_PRO_CAMERA_USED, 0),
            storage.getInt(KEY_PRO_DARKROOM_USED, 0),
        ).coerceAtLeast(0)
    }

    fun remainingPhotos(): Int = synchronized(LOCK) {
        (PHOTO_LIMIT - photoUsage()).coerceIn(0, PHOTO_LIMIT)
    }

    fun remainingVideos(): Int = synchronized(LOCK) {
        (VIDEO_LIMIT - storage.getInt(KEY_PRO_VIDEO_IMPORT_USED, 0)).coerceIn(0, VIDEO_LIMIT)
    }

    /** Called only after successful publication. A free operation never writes preferences. */
    fun consume(trial: Trial): Int = synchronized(LOCK) {
        when (trial) {
            Trial.NONE -> -1
            Trial.PHOTO -> {
                val left = (remainingPhotos() - 1).coerceAtLeast(0)
                storage.putInt(KEY_PHOTO_USED, PHOTO_LIMIT - left)
                left
            }
            Trial.VIDEO -> {
                val left = (remainingVideos() - 1).coerceAtLeast(0)
                storage.putInt(KEY_PRO_VIDEO_IMPORT_USED, VIDEO_LIMIT - left)
                left
            }
        }
    }

    private class SharedPrefsStorage(context: Context) : Storage {
        private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        override fun getInt(key: String, defaultValue: Int): Int = prefs.getInt(key, defaultValue)
        override fun putInt(key: String, value: Int) {
            prefs.edit().putInt(key, value).commit()
        }
    }

    companion object {
        const val PHOTO_LIMIT = 3
        const val VIDEO_LIMIT = 2
        private const val KEY_PHOTO_USED = "photo_used_v2"

        private val LOCK = Any()
        private const val PREFS_NAME = "phytoy_pro_trials_v1"
        private const val KEY_PRO_CAMERA_USED = "pro_camera_used"
        private const val KEY_PRO_DARKROOM_USED = "pro_darkroom_used"
        private const val KEY_PRO_VIDEO_IMPORT_USED = "pro_video_import_used"
    }
}

internal enum class Trial { NONE, PHOTO, VIDEO }

internal enum class PurchaseSource { CAMERA, OVERVIEW, DARKROOM, RECORDING, VIDEO, ORIGINAL, REVIEW }

/** A single decision for shutter, picker, recording and final export. */
internal data class ExportAccess(val trial: Trial, val remaining: Int, val blocker: PurchaseSource?) {
    companion object {
        fun resolve(
            pro: Boolean, unlocked: Boolean, effects: Boolean, video: Boolean,
            conversion: Boolean, photosLeft: Int, videosLeft: Int,
        ): ExportAccess {
            if (pro || (unlocked && !effects && !conversion)) return ExportAccess(Trial.NONE, -1, null)
            val isVideo = video || conversion
            val remaining = if (isVideo) videosLeft else photosLeft
            val blocker = when {
                remaining > 0 -> null
                conversion -> PurchaseSource.VIDEO
                !unlocked && isVideo -> PurchaseSource.RECORDING
                !unlocked -> PurchaseSource.CAMERA
                else -> PurchaseSource.DARKROOM
            }
            return ExportAccess(if (isVideo) Trial.VIDEO else Trial.PHOTO, remaining, blocker)
        }
    }
}
