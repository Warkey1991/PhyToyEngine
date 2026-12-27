package com.team.phytoy.camera

import android.content.Context
import android.os.Build

/**
 * Protects diverse Android SoCs/GPUs against broken Vulkan drivers (crash loops or runtime AHB errors).
 *
 * 1. Persisted crash breadcrumb keyed by (Build.FINGERPRINT, versionCode): if the process dies twice
 *    in a row while opening Vulkan before the first frame presents, subsequent launches start directly
 *    on the safe CPU YUV_420_888 pipeline until an app or OS update resets the fingerprint.
 * 2. In-process runtime latch: if Vulkan initializes but fails to import/render live Camera2 frames,
 *    the app immediately falls back to CPU YUV_420_888 for the remainder of the session instead of
 *    looping on a black/recovery screen.
 */
internal class VulkanCompatibilityGuard(
    private val store: Store,
    private val buildKey: String,
) {
    interface Store {
        fun getString(key: String): String?
        fun getInt(key: String, defaultValue: Int): Int
        fun getBoolean(key: String, defaultValue: Boolean): Boolean
        fun writeSync(key: String, attempts: Int, verified: Boolean)
    }

    @Volatile private var runtimeFallbackTripped = false

    fun shouldPreferCpuFallback(): Boolean {
        if (runtimeFallbackTripped) return true
        if (store.getString(KEY_BUILD) != buildKey) return false
        if (store.getBoolean(KEY_VERIFIED, false)) return false
        return store.getInt(KEY_INFLIGHT_ATTEMPTS, 0) >= CRASH_THRESHOLD
    }

    /** Call synchronously right before attempting a Vulkan Camera2 session open. */
    fun beginVulkanAttempt() {
        val sameBuild = store.getString(KEY_BUILD) == buildKey
        if (sameBuild && store.getBoolean(KEY_VERIFIED, false)) return
        val next = if (sameBuild) store.getInt(KEY_INFLIGHT_ATTEMPTS, 0) + 1 else 1
        store.writeSync(buildKey, attempts = next, verified = false)
    }

    /** Call once the first Vulkan frame has rendered and presented with zero errors. */
    fun markVulkanHealthy() {
        val sameBuild = store.getString(KEY_BUILD) == buildKey
        if (sameBuild && store.getBoolean(KEY_VERIFIED, false) &&
            store.getInt(KEY_INFLIGHT_ATTEMPTS, 0) == 0
        ) return
        store.writeSync(buildKey, attempts = 0, verified = true)
    }

    /** Call when Vulkan fails at runtime after open (AHB import/YCbCr/submit/stall). */
    fun tripRuntimeFallback(persist: Boolean = true) {
        runtimeFallbackTripped = true
        if (persist) {
            store.writeSync(buildKey, attempts = CRASH_THRESHOLD, verified = false)
        }
    }

    /** Call when a clean open failed before native GPU execution (e.g. camera disconnected). */
    fun clearInflightAttemptIfUnverified() {
        if (store.getString(KEY_BUILD) != buildKey) return
        if (store.getBoolean(KEY_VERIFIED, false)) return
        val current = store.getInt(KEY_INFLIGHT_ATTEMPTS, 0)
        if (current in 1 until CRASH_THRESHOLD) {
            store.writeSync(buildKey, attempts = (current - 1).coerceAtLeast(0), verified = false)
        }
    }

    companion object {
        internal const val CRASH_THRESHOLD = 2
        private const val PREFS_NAME = "phytoy_vulkan_compat"
        private const val KEY_BUILD = "build_key"
        private const val KEY_INFLIGHT_ATTEMPTS = "inflight_attempts"
        private const val KEY_VERIFIED = "verified"

        fun create(context: Context): VulkanCompatibilityGuard {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val key = "${Build.FINGERPRINT}|${BuildConfig.VERSION_CODE}"
            return VulkanCompatibilityGuard(
                store = object : Store {
                    override fun getString(key: String): String? = prefs.getString(key, null)
                    override fun getInt(key: String, defaultValue: Int): Int = prefs.getInt(key, defaultValue)
                    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = prefs.getBoolean(key, defaultValue)
                    override fun writeSync(key: String, attempts: Int, verified: Boolean) {
                        prefs.edit()
                            .putString(KEY_BUILD, key)
                            .putInt(KEY_INFLIGHT_ATTEMPTS, attempts)
                            .putBoolean(KEY_VERIFIED, verified)
                            .commit()
                    }
                },
                buildKey = key,
            )
        }
    }
}
