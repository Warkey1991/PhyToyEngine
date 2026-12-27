package com.team.phytoy.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ReviewAspectRatioTest {
    @Test
    fun standardRatiosFormatExactly() {
        assertEquals("1:1", PhotoReviewOverlay.formatAspectRatio(1080, 1080))
        assertEquals("3:4", PhotoReviewOverlay.formatAspectRatio(1500, 2000))
        assertEquals("2:3", PhotoReviewOverlay.formatAspectRatio(1200, 1800))
        assertEquals("4:3", PhotoReviewOverlay.formatAspectRatio(2000, 1500))
    }

    @Test
    fun polaroidAndFramedDimensionsNeverEmitThreeDigitCoprimeRatios() {
        // Real Polaroid framed output from PLASTIC 82 previously produced "312:353".
        val polaroidRatio = PhotoReviewOverlay.formatAspectRatio(624, 706)
        assertFalse("Must not output raw coprime ratio: $polaroidRatio", polaroidRatio.contains("312"))
        assertEquals("7:8", polaroidRatio)

        // Odd 35mm framed aspect falls back to clean decimal ratio instead of huge GCD integers.
        val oddRatio = PhotoReviewOverlay.formatAspectRatio(1001, 1403)
        assertEquals("1:1.40", oddRatio)
    }

    @Test
    fun lcdGridAppliesOnlyToSensorGridCamerasWithProportionalPitch() {
        org.junit.Assert.assertTrue(RetroFinishingRenderer.hasLcdGrid("DH2"))
        org.junit.Assert.assertTrue(RetroFinishingRenderer.hasLcdGrid("DH/M"))
        assertFalse(RetroFinishingRenderer.hasLcdGrid("C03"))
        assertFalse(RetroFinishingRenderer.hasLcdGrid("CNC"))
        assertEquals(5, RetroFinishingRenderer.lcdGridPitch(720, 960))
        assertEquals(4, RetroFinishingRenderer.lcdGridPitch(480, 640))
        assertEquals(8, RetroFinishingRenderer.lcdGridPitch(1080, 1440))
    }
}
