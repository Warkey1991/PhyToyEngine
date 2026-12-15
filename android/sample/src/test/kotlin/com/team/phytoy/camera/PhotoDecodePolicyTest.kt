package com.team.phytoy.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoDecodePolicyTest {
    @Test fun landscapeReviewOnPortraitScreenDoesNotDecodeTheFullPhoto() {
        val sample = PhotoDecodePolicy.sampleSize(4_000, 3_000, 1_080, 2_400, cropToFill = false)
        assertEquals(2, sample)
        val decodedBytes = 4_000L / sample * (3_000 / sample) * 4
        assertEquals(12_000_000L, decodedBytes)
    }

    @Test fun portraitReviewOnLandscapeScreenAlsoUsesItsFittedDimension() {
        assertEquals(2, PhotoDecodePolicy.sampleSize(3_000, 4_000, 2_400, 1_080, cropToFill = false))
    }

    @Test fun galleryThumbnailRetainsEnoughPixelsToCropWithoutDecodingAFullQuarterSizePhoto() {
        val sample = PhotoDecodePolicy.sampleSize(4_000, 3_000, 192, 192, cropToFill = true)
        assertEquals(8, sample)
        assertTrue(4_000 / sample >= 192 && 3_000 / sample >= 192)
        assertTrue(3_000 / (sample * 2) < 192)
    }

    @Test fun fitAndCropHaveDifferentNeedsForWidePhotos() {
        assertEquals(4, PhotoDecodePolicy.sampleSize(1_280, 720, 192, 192, cropToFill = false))
        assertEquals(2, PhotoDecodePolicy.sampleSize(1_280, 720, 192, 192, cropToFill = true))
    }

    @Test fun smallOrInvalidBoundsDoNotUpscaleOrOverflowTheSampler() {
        assertEquals(1, PhotoDecodePolicy.sampleSize(160, 120, 192, 192, cropToFill = true))
        assertEquals(1, PhotoDecodePolicy.sampleSize(-1, -1, 192, 192, cropToFill = false))
        assertEquals(1 shl 30, PhotoDecodePolicy.sampleSize(Int.MAX_VALUE, Int.MAX_VALUE, 1, 1, cropToFill = false))
    }
}
