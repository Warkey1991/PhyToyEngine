package com.team.phytoy.camera

/** Conservative ceilings for native still-processing buffers plus Java/photo conversion. */
internal object StillCaptureBudget {
    private const val MIB = 1_048_576L
    private const val BYTES_PER_PIXEL = 64L
    private const val PREVIEW_AND_TRANSIENT_RESERVE = 96L * MIB

    fun maximumPixels(
        memoryClassMb: Int,
        lowRamDevice: Boolean,
        availableMemoryBytes: Long?,
        lowMemory: Boolean,
        configuredMaximum: Long,
    ): Long {
        require(configuredMaximum > 0)
        val classCeiling = when {
            lowMemory -> 1_600_000L
            lowRamDevice || memoryClassMb <= 128 -> 3_200_000L
            memoryClassMb <= 192 -> 5_000_000L
            else -> configuredMaximum
        }
        // A large Java heap does not imply that native/Vulkan allocations are
        // available. Leave most currently available RAM to Android and other apps.
        val availableCeiling = availableMemoryBytes?.takeIf { it > 0L }?.let {
            ((it / 4L - PREVIEW_AND_TRANSIENT_RESERVE) / BYTES_PER_PIXEL).coerceAtLeast(1L)
        } ?: configuredMaximum
        return minOf(configuredMaximum, classCeiling, availableCeiling)
    }

    /** A compatibility fallback may exceed a soft quality limit, never the device memory ceiling. */
    fun <T> supportedSizes(
        supported: List<T>,
        deviceMaximumPixels: Long,
        requestedMaximumPixels: Long,
        pixels: (T) -> Long,
    ): List<T> {
        require(deviceMaximumPixels > 0 && requestedMaximumPixels > 0)
        val withinDeviceBudget = supported.filter { pixels(it) in 1L..deviceMaximumPixels }
        return withinDeviceBudget.filter { pixels(it) <= requestedMaximumPixels }
            .ifEmpty { withinDeviceBudget.minByOrNull(pixels)?.let(::listOf).orEmpty() }
            .sortedByDescending(pixels)
    }
}
