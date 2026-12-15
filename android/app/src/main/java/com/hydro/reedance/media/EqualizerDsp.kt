package com.hydro.reedance.media

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * The song equalizer's settings: ten band gains in dB ([EqualizerBandsHz], ±[EqualizerMaxGainDb]), bass and depth
 * from 0 to 1. No presets: the learner sets the bands. Applies to songs only (PlaybackService's player).
 */
data class EqualizerState(
    val enabled: Boolean = false,
    val bands: List<Float> = List(EqualizerBandsHz.size) { 0f },
    val bass: Float = 0f,
    val depth: Float = 0f
) {
    val flat: Boolean get() = bands.all { it == 0f } && bass == 0f && depth == 0f

    /** Values clamped to their ranges, bands snapped to half a dB (stored and shown that way). */
    fun normalized(): EqualizerState = copy(
        bands = List(EqualizerBandsHz.size) { index ->
            val value = bands.getOrElse(index) { 0f }.takeIf { it.isFinite() } ?: 0f
            (Math.round(value.coerceIn(-EqualizerMaxGainDb, EqualizerMaxGainDb) * 2f) / 2f)
        },
        bass = (bass.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 1f),
        depth = (depth.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 1f)
    )
}

/** Octave-spaced centres of the ten bands, like a hardware graphic equalizer. */
val EqualizerBandsHz = intArrayOf(31, 62, 125, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000)
const val EqualizerMaxGainDb = 12f
/** The bass knob at full: a low shelf this many dB up. */
const val EqualizerBassMaxDb = 12f
private const val BassShelfHz = 105.0
/** One octave per band. */
private const val BandQ = 1.41

/**
 * The equalizer's signal path on interleaved float frames (−1…1): ten peaking filters, a bass low shelf, then depth
 * (mid/side widening of stereo), a headroom trim against the boosts and a soft limiter so loud boosts never clip
 * harshly. Coefficients change in place, so moving a band while a song plays keeps the filter memory (no clicks).
 * Pure Kotlin (no Android), unit-tested on the JVM.
 */
class EqualizerDsp(private val sampleRate: Int, private val channels: Int) {
    private val filterCount = EqualizerBandsHz.size + 1
    // Per filter: b0, b1, b2, a1, a2 (normalised by a0).
    private val coefficients = Array(filterCount) { doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0) }
    // Per channel and filter: the transposed direct form II memory.
    private val z1 = Array(channels) { DoubleArray(filterCount) }
    private val z2 = Array(channels) { DoubleArray(filterCount) }
    private var trim = 1.0
    private var side = 1.0
    private var mid = 1.0

    fun configure(state: EqualizerState) {
        val nyquistSafe = sampleRate * .45
        EqualizerBandsHz.forEachIndexed { index, hz ->
            peaking(coefficients[index], minOf(hz.toDouble(), nyquistSafe), state.bands.getOrElse(index) { 0f }.toDouble())
        }
        lowShelf(coefficients[filterCount - 1], BassShelfHz, state.bass * EqualizerBassMaxDb.toDouble())
        // Half the largest boost comes off before the filters; the limiter catches the rest.
        val boost = max(state.bands.maxOrNull()?.toDouble() ?: 0.0, 0.0) + state.bass * EqualizerBassMaxDb * .6
        trim = 10.0.pow(-boost * .5 / 20.0)
        side = 1.0 + state.depth * 1.4
        mid = 1.0 - state.depth * .12
    }

    fun reset() {
        z1.forEach { it.fill(0.0) }
        z2.forEach { it.fill(0.0) }
    }

    /** Processes [frames] interleaved frames of [samples] in place. */
    fun process(samples: FloatArray, frames: Int) {
        for(frame in 0 until frames) {
            val base = frame * channels
            for(channel in 0 until channels) {
                var x = samples[base + channel] * trim
                val m1 = z1[channel]
                val m2 = z2[channel]
                for(f in 0 until filterCount) {
                    val c = coefficients[f]
                    val y = c[0] * x + m1[f]
                    m1[f] = c[1] * x - c[3] * y + m2[f]
                    m2[f] = c[2] * x - c[4] * y
                    x = y
                }
                samples[base + channel] = x.toFloat()
            }
            if(channels == 2 && side != 1.0) {
                val left = samples[base].toDouble()
                val right = samples[base + 1].toDouble()
                val m = (left + right) * .5 * mid
                val s = (left - right) * .5 * side
                samples[base] = (m + s).toFloat()
                samples[base + 1] = (m - s).toFloat()
            }
            for(channel in 0 until channels) samples[base + channel] = softLimit(samples[base + channel])
        }
    }

    private fun peaking(c: DoubleArray, hz: Double, gainDb: Double) {
        if(abs(gainDb) < 1e-3) { identity(c); return }
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * hz / sampleRate
        val alpha = sin(w0) / (2.0 * BandQ)
        val cosW = cos(w0)
        val a0 = 1.0 + alpha / a
        c[0] = (1.0 + alpha * a) / a0
        c[1] = -2.0 * cosW / a0
        c[2] = (1.0 - alpha * a) / a0
        c[3] = -2.0 * cosW / a0
        c[4] = (1.0 - alpha / a) / a0
    }

    private fun lowShelf(c: DoubleArray, hz: Double, gainDb: Double) {
        if(abs(gainDb) < 1e-3) { identity(c); return }
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * hz / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / 2.0 * sqrt(2.0) // shelf slope 1
        val root = 2.0 * sqrt(a) * alpha
        val a0 = (a + 1) + (a - 1) * cosW + root
        c[0] = a * ((a + 1) - (a - 1) * cosW + root) / a0
        c[1] = 2.0 * a * ((a - 1) - (a + 1) * cosW) / a0
        c[2] = a * ((a + 1) - (a - 1) * cosW - root) / a0
        c[3] = -2.0 * ((a - 1) + (a + 1) * cosW) / a0
        c[4] = ((a + 1) + (a - 1) * cosW - root) / a0
    }

    private fun identity(c: DoubleArray) { c[0] = 1.0; c[1] = 0.0; c[2] = 0.0; c[3] = 0.0; c[4] = 0.0 }
}

/** Untouched below 0.9; above it, bends smoothly toward 1 instead of clipping. */
internal fun softLimit(value: Float): Float {
    val magnitude = abs(value)
    if(magnitude <= .9f) return value
    val bent = .9f + .1f * tanh((magnitude - .9f) / .1f)
    return if(value < 0) -bent else bent
}
