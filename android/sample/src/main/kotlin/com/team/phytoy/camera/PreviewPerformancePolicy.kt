package com.team.phytoy.camera

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Clear preview input limits; still capture sizes remain independent. */
internal enum class PreviewQualityTier(
    val maximumWidth: Int,
    val maximumHeight: Int,
    val maximumOutputShortEdge: Int,
) {
    // Samsung exposes 1440x1080 rather than 1280x960 for 4:3. Include its
    // native-size stream instead of excluding it and enlarging 960x720.
    HIGH(1920, 1080, 1080),
    MEDIUM(960, 720, 720),
    LOW(640, 480, 480);

    val maximumPixels: Long get() = maximumWidth.toLong() * maximumHeight

    fun nextLower(): PreviewQualityTier? = when (this) {
        HIGH -> MEDIUM
        MEDIUM -> LOW
        LOW -> null
    }
}

internal data class PreviewSize(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
    val aspect: Double get() = width.toDouble() / height
}

internal data class PreviewFpsRange(val lower: Int, val upper: Int)

/** Supply enough fresh camera frames for the worker's learned processing cadence. */
internal fun selectPreviewFpsRange(supported: List<PreviewFpsRange>, target: Int): PreviewFpsRange? {
    if (target <= 0) return null
    val fixed = supported.filter { it.lower == it.upper }
    fixed.filter { it.upper >= target }.minByOrNull { it.upper }?.let { return it }
    return supported.filter { target in it.lower..it.upper }
        .minByOrNull { it.upper - it.lower }
        ?: supported.minByOrNull { abs(it.upper - target) }
}

internal fun selectPreviewSize(
    supported: List<PreviewSize>,
    captureAspect: Double,
    tier: PreviewQualityTier,
): PreviewSize {
    require(supported.isNotEmpty()) { "Camera has no PRIVATE output sizes" }
    val bounded = supported.filter {
        it.width <= tier.maximumWidth && it.height <= tier.maximumHeight &&
            it.pixels <= tier.maximumPixels
    }
    // Prefer a clear stream over a tiny exact aspect match. Small-only cameras
    // retain their largest usable stream, and presentation crops to the frame.
    val floorCap = if (tier == PreviewQualityTier.HIGH) 960L * 540L else tier.maximumPixels / 2L
    val qualityFloor = minOf(floorCap, bounded.maxOfOrNull { it.pixels } ?: 0L)
    val clearStreams = bounded.filter { it.pixels >= qualityFloor }
    val aspectMatched = clearStreams.filter { abs(it.aspect - captureAspect) <= 0.015 }
    return aspectMatched.maxByOrNull { it.pixels }
        ?: clearStreams.minWithOrNull(
            compareBy<PreviewSize> { abs(it.aspect - captureAspect) }
                .thenByDescending { it.pixels },
        )
        ?: supported.minBy { it.pixels }
}

/** Limit the short edge in either orientation, avoiding a second landscape downscale. */
internal fun previewOutputSize(
    viewportWidth: Int,
    captureAspect: Float,
    maximumShortEdge: Int,
): PreviewSize {
    require(captureAspect.isFinite() && captureAspect > 0f)
    require(maximumShortEdge > 0)
    val maximumWidth = (maximumShortEdge * maxOf(1f, captureAspect)).roundToInt()
    val width = viewportWidth.coerceIn(1, maximumWidth)
    return PreviewSize(width, (width / captureAspect).roundToInt().coerceAtLeast(1))
}

/** Learns processing cadence and steps down preview resolution on sustained slow GPUs. */
internal class PreviewPerformancePolicy {
    var tier = PreviewQualityTier.HIGH
        private set
    var frameRateBudget = 30
        private set

    private val latencies = ArrayDeque<Long>()
    private var startedAt = 0L
    private var lastRenderedFrames = 0L
    private var baselineRenderedFrames = 0L
    private var lastEvaluationAt = 0L
    private var consecutiveSlowEvaluations = 0

    fun forceLowTier() {
        tier = PreviewQualityTier.LOW
        frameRateBudget = minOf(frameRateBudget, 15)
        consecutiveSlowEvaluations = 0
        latencies.clear()
    }

    fun startSession(now: Long) {
        startedAt = now
        lastRenderedFrames = 0L
        baselineRenderedFrames = 0L
        lastEvaluationAt = now
        consecutiveSlowEvaluations = 0
        latencies.clear()
    }

    /** Ignore capture, hidden preview and thermal-limit samples, including stale counters. */
    fun suspendSampling(now: Long, renderedFrames: Long) {
        startedAt = now
        lastRenderedFrames = renderedFrames
        baselineRenderedFrames = renderedFrames
        lastEvaluationAt = now
        consecutiveSlowEvaluations = 0
        latencies.clear()
    }

    /** Returns true if preview quality tier stepped down and requires a lighter stream. */
    fun observe(now: Long, renderedFrames: Long, latencyUs: Long, thermalStatus: Int): Boolean {
        if (thermalStatus >= 2) {
            suspendSampling(now, renderedFrames)
            return false
        }
        if (renderedFrames <= lastRenderedFrames || latencyUs <= 0L) return false
        lastRenderedFrames = renderedFrames
        latencies.addLast(latencyUs)
        if (latencies.size > 10) latencies.removeFirst()
        if (now - startedAt < 3_000L || renderedFrames - baselineRenderedFrames < 12L ||
            latencies.size < 6 || now - lastEvaluationAt < 1_000L
        ) return false
        lastEvaluationAt = now
        val sorted = latencies.sorted()
        val p50 = sorted[sorted.size / 2]
        val p95 = sorted[(ceil(sorted.size * 0.95).toInt() - 1).coerceAtLeast(0)]
        val capacity = (900_000L / p95).toInt().coerceIn(5, 30)
        frameRateBudget = listOf(30, 24, 20, 15, 12, 10, 8, 5).first { it <= capacity }
        if (p50 >= TIER_DOWNGRADE_P95_US && p95 >= TIER_DOWNGRADE_P95_US) {
            consecutiveSlowEvaluations += 1
            val lower = tier.nextLower()
            if (lower != null && consecutiveSlowEvaluations >= CONSECUTIVE_SLOW_FOR_DOWNGRADE) {
                tier = lower
                frameRateBudget = 30
                consecutiveSlowEvaluations = 0
                latencies.clear()
                return true
            }
        } else {
            consecutiveSlowEvaluations = 0
        }
        return false
    }

    companion object {
        private const val TIER_DOWNGRADE_P95_US = 110_000L
        private const val CONSECUTIVE_SLOW_FOR_DOWNGRADE = 3
    }
}

/** Keep one centered 4:3 Bayer grid across both readers, with even dimensions. */
internal fun PreviewSize.fitSensorGrid(preview: PreviewSize, still: PreviewSize): PreviewSize {
    require(width * 3 == height * 4)
    val units = minOf(width / 8, preview.width / 8, preview.height / 6,
        still.width / 8, still.height / 6)
    require(units > 0) { "Camera stream too small for a Bayer grid" }
    return PreviewSize(units * 8, units * 6)
}
