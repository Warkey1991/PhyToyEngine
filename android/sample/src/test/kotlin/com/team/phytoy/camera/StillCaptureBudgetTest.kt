package com.team.phytoy.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StillCaptureBudgetTest {
    private data class Stream(val width: Int, val height: Int) {
        val pixels: Long get() = width.toLong() * height
    }
    private val mib = 1_048_576L
    private fun budget(memoryClass: Int = 256, lowRam: Boolean = false, available: Long? = null,
                       lowMemory: Boolean = false): Long = StillCaptureBudget.maximumPixels(
        memoryClass, lowRam, available, lowMemory, 12_500_000L,
    )

    @Test fun highMemoryDeviceKeepsHighQualityCeiling() {
        assertEquals(12_500_000L, budget(available = 4_096 * mib))
    }

    @Test fun largeJavaHeapDoesNotAllowTwelveMegapixelsWhenNativeRamIsLimited() {
        val pixels = budget(memoryClass = 512, available = 1_024 * mib)
        assertTrue(pixels < 3_200_000L)
        assertTrue(pixels * 64 + 96 * mib <= 1_024 * mib / 4)
    }

    @Test fun existingLowRamAndHeapCeilingsStillApply() {
        assertEquals(3_200_000L, budget(lowRam = true, available = 4_096 * mib))
        assertEquals(3_200_000L, budget(memoryClass = 128, available = 4_096 * mib))
        assertEquals(5_000_000L, budget(memoryClass = 192, available = 4_096 * mib))
    }

    @Test fun systemLowMemoryStateTakesPriorityOverLargeHeap() {
        assertEquals(1_600_000L, budget(memoryClass = 512, available = 4_096 * mib, lowMemory = true))
    }

    @Test fun missingMemoryInfoPreservesExistingCeilingAndTinyValuesStayPositive() {
        assertEquals(5_000_000L, budget(memoryClass = 192))
        assertEquals(5_000_000L, budget(memoryClass = 192, available = 0))
        assertEquals(5_000_000L, budget(memoryClass = 192, available = -1))
        assertEquals(1L, budget(available = 1))
    }

    @Test fun noSupportedSizeWithinHardBudgetDoesNotConfigureTheSmallestOversizedStream() {
        val streams = listOf(Stream(4_000, 3_000), Stream(640, 480))
        val pixels = budget(available = 256 * mib)
        assertEquals(1L, pixels)
        assertTrue(StillCaptureBudget.supportedSizes(streams, pixels, 5_000_000L) { it.pixels }.isEmpty())
    }

    @Test fun minimumSizeCompatibilityFallbackStaysWithinTheHardBudget() {
        val smallest = Stream(1_280, 720)
        val streams = listOf(Stream(4_000, 3_000), Stream(1_920, 1_080), smallest)
        // The camera cannot meet a soft requested limit, but has a memory-safe stream.
        assertEquals(listOf(smallest), StillCaptureBudget.supportedSizes(
            streams, 1_000_000L, 800_000L,
        ) { it.pixels })
    }

    @Test fun supportedCandidatesAreSortedAndRespectBothLimitsIncludingAnExactBoundary() {
        val exact = Stream(1_600, 1_000)
        val small = Stream(640, 480)
        val streams = listOf(small, Stream(4_000, 3_000), exact)
        assertEquals(listOf(exact, small), StillCaptureBudget.supportedSizes(
            streams, exact.pixels, 5_000_000L,
        ) { it.pixels })
    }

    @Test fun emptySupportedListIsRecoverableWithoutSelectingAnInvalidSize() {
        assertTrue(StillCaptureBudget.supportedSizes(emptyList<Stream>(), 3_200_000L, 5_000_000L) { it.pixels }.isEmpty())
    }
}
