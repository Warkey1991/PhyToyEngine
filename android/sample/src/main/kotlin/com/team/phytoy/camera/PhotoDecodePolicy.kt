package com.team.phytoy.camera

/** Bounds bitmap decoding before allocation; saved photos and their resolution are unchanged. */
internal object PhotoDecodePolicy {
    fun sampleSize(
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
        cropToFill: Boolean,
    ): Int {
        if (sourceWidth <= 0 || sourceHeight <= 0) return 1
        val width = targetWidth.coerceAtLeast(1)
        val height = targetHeight.coerceAtLeast(1)
        var sample = 1
        while (sample <= Int.MAX_VALUE / 2) {
            val next = sample * 2
            val wideEnough = sourceWidth / next >= width
            val tallEnough = sourceHeight / next >= height
            // FIT_CENTER only needs enough pixels along the dimension that fills
            // the view. A cropped thumbnail must retain enough along both axes.
            if (if (cropToFill) wideEnough && tallEnough else wideEnough || tallEnough) {
                sample = next
            } else break
        }
        return sample
    }
}
