package com.team.phytoy.camera

import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Real-time / offline DSP filter that gives modern smartphone audio the warm, narrow-band,
 * subtly saturated magnetic-stripe character of 8mm / VHS / early-2000s camcorders.
 *
 * Processing chain (16-bit signed mono/interleaved PCM):
 * 1. Mono fold-down (vintage camcorders recorded single-mic mono)
 * 2. High-pass filter (~240 Hz) to remove modern sub-bass boom
 * 3. Cascaded 2-pole low-pass filter (~3.4 kHz) to soften crisp digital highs
 * 4. Soft analog tape saturation (tanh warmth)
 * 5. Subtle slow wow-and-flutter pitch drift via fractional delay ring buffer
 * 6. Gentle filtered magnetic tape hiss + faint 12 fps 8mm transport pulse
 */
internal class LoFiAudioProcessor(
    private val sampleRate: Int = 44_100,
    private val seed: Long = 0x544F5649L,
) {
    private val hpfAlpha: Float
    private val lpfAlpha: Float

    private var hpfPrevIn = 0f
    private var hpfPrevOut = 0f
    private var lpfState1 = 0f
    private var lpfState2 = 0f
    private var hissState = 0f

    private val delaySize = 512
    private val delayMask = delaySize - 1
    private val delayRing = FloatArray(delaySize)
    private var writePos = 0
    private var sampleCursor = 0L
    private var rngState = if (seed == 0L) 0x9E3779B97F4A7C15uL else seed.toULong()

    init {
        val sr = sampleRate.coerceAtLeast(8_000).toFloat()
        val rcHigh = 1f / (2f * PI.toFloat() * 240f)
        val dt = 1f / sr
        hpfAlpha = rcHigh / (rcHigh + dt)

        val rcLow = 1f / (2f * PI.toFloat() * 3_400f)
        lpfAlpha = dt / (rcLow + dt)
    }

    /**
     * Processes interleaved 16-bit PCM samples in-place or from [input] into mono 16-bit PCM.
     * Returns an array of [frameCount] mono samples.
     */
    fun processToMono(input: ShortArray, sampleCount: Int, channelCount: Int): ShortArray {
        val channels = channelCount.coerceAtLeast(1)
        val frames = (sampleCount / channels).coerceAtLeast(0)
        val output = ShortArray(frames)
        val sr = sampleRate.coerceAtLeast(8_000).toFloat()

        for (i in 0 until frames) {
            var mono = 0f
            val base = i * channels
            for (c in 0 until channels) {
                mono += input[base + c] / 32768f
            }
            mono /= channels

            // 1. High-pass filter (~240 Hz)
            val hp = hpfAlpha * (hpfPrevOut + mono - hpfPrevIn)
            hpfPrevIn = mono
            hpfPrevOut = hp

            // 2. 2-pole low-pass filter (~3.4 kHz)
            lpfState1 += lpfAlpha * (hp - lpfState1)
            lpfState2 += lpfAlpha * (lpfState1 - lpfState2)

            // 3. Write into ring buffer and read with subtle tape wow/flutter
            delayRing[writePos] = lpfState2
            val t = sampleCursor / sr
            val wow = sin(2.0 * PI * 0.75 * t).toFloat() * 14f +
                sin(2.0 * PI * 4.3 * t).toFloat() * 2.5f
            val delaySamples = (32f + wow).coerceIn(2f, (delaySize - 4).toFloat())
            val readExact = writePos - delaySamples
            val idx0 = (kotlin.math.floor(readExact.toDouble()).toInt() and delayMask)
            val idx1 = (idx0 + 1) and delayMask
            val frac = readExact - kotlin.math.floor(readExact.toDouble()).toFloat()
            val delayed = delayRing[idx0] * (1f - frac) + delayRing[idx1] * frac
            writePos = (writePos + 1) and delayMask

            // 4. Warm magnetic tape saturation + gentle makeup
            val saturated = tanh((delayed * 1.45f).toDouble()).toFloat() * 0.88f

            // 5. Filtered warm tape hiss (~-44 dBFS)
            val white = nextNoise()
            hissState = hissState * 0.72f + white * 0.28f
            val hiss = hissState * 0.0075f

            val finalSample = (saturated + hiss).coerceIn(-0.98f, 0.98f)
            output[i] = (finalSample * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            sampleCursor += 1L
        }
        return output
    }

    /**
     * Synthesizes a subtle, cozy 8mm Super-8 projector motor hum + soft magnetic tape hiss
     * for clips that have no original audio track.
     */
    fun synthesizeProjectorAmbience(frameCount: Int): ShortArray {
        val output = ShortArray(frameCount.coerceAtLeast(0))
        val sr = sampleRate.coerceAtLeast(8_000).toFloat()
        for (i in 0 until output.size) {
            val t = sampleCursor / sr
            val white = nextNoise()
            hissState = hissState * 0.78f + white * 0.22f
            // Soft 12 fps mechanical transport pulse + warm motor hum
            val pulseEnv = 0.5f + 0.5f * sin(2.0 * PI * 12.0 * t).toFloat()
            val hum = sin(2.0 * PI * 112.0 * t).toFloat() * 0.006f * (0.65f + 0.35f * pulseEnv)
            val click = if (pulseEnv > 0.985f) hissState * 0.018f else 0f
            val sample = (hissState * 0.011f + hum + click).coerceIn(-0.95f, 0.95f)
            output[i] = (sample * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            sampleCursor += 1L
        }
        return output
    }

    private fun nextNoise(): Float {
        // xorshift64*
        var x = rngState
        x = x xor (x shr 12)
        x = x xor (x shl 25)
        x = x xor (x shr 27)
        rngState = x
        val bits = ((x * 2685821657736338717uL) shr 40).toInt()
        return (bits / 8388608f) - 1f
    }
}
