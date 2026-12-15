package com.team.phytoy.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class LoFiAudioProcessorTest {
    @Test
    fun stereoFoldDownProducesBoundedNonSilentMono() {
        val sr = 44_100
        val frames = 2_048
        val stereo = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 1_000.0 * i / sr) * 18_000.0).toInt().toShort()
            stereo[i * 2] = s
            stereo[i * 2 + 1] = s
        }
        val processor = LoFiAudioProcessor(sampleRate = sr, seed = 42L)
        val mono = processor.processToMono(stereo, stereo.size, channelCount = 2)
        assertEquals(frames, mono.size)
        val peak = mono.maxOf { abs(it.toInt()) }
        assertTrue("Expected audible 1kHz signal after bandpass, peak=$peak", peak in 4_000..32_767)
    }

    @Test
    fun bandpassAttenuatesVeryHighFrequencyDigitalAir() {
        val sr = 44_100
        val frames = 4_096
        val mid = ShortArray(frames) { i ->
            (sin(2.0 * PI * 900.0 * i / sr) * 16_000.0).toInt().toShort()
        }
        val high = ShortArray(frames) { i ->
            (sin(2.0 * PI * 14_000.0 * i / sr) * 16_000.0).toInt().toShort()
        }
        val midOut = LoFiAudioProcessor(sr, 7L).processToMono(mid, mid.size, 1)
        val highOut = LoFiAudioProcessor(sr, 7L).processToMono(high, high.size, 1)
        val midRms = rms(midOut, frames / 2)
        val highRms = rms(highOut, frames / 2)
        assertTrue("Expected 14kHz ($highRms) to be strongly attenuated vs 900Hz ($midRms)", highRms < midRms * 0.35)
    }

    @Test
    fun projectorAmbienceProducesSubtleGentleNoiseFloor() {
        val processor = LoFiAudioProcessor(sampleRate = 44_100, seed = 99L)
        val ambience = processor.synthesizeProjectorAmbience(4_410)
        assertEquals(4_410, ambience.size)
        val peak = ambience.maxOf { abs(it.toInt()) }
        assertTrue("Projector ambience should be subtle and non-zero, peak=$peak", peak in 30..2_500)
    }

    private fun rms(samples: ShortArray, startIndex: Int): Double {
        var sum = 0.0
        val count = samples.size - startIndex
        for (i in startIndex until samples.size) {
            val v = samples[i].toDouble()
            sum += v * v
        }
        return kotlin.math.sqrt(sum / count.coerceAtLeast(1))
    }
}
