package com.hydro.reedance

import com.hydro.reedance.media.EqualizerDsp
import com.hydro.reedance.media.EqualizerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class EqualizerDspTest {
    /** The steady-state gain (dB) of a quiet sine at [hz] through the equalizer. */
    private fun gainDb(state: EqualizerState, hz: Double, rate: Int = 44_100): Double {
        val dsp = EqualizerDsp(rate, 2).apply { configure(state) }
        val samples = FloatArray(rate * 2)
        for(i in 0 until rate) { val v = (.05 * sin(2 * PI * hz * i / rate)).toFloat(); samples[2 * i] = v; samples[2 * i + 1] = v }
        dsp.process(samples, rate)
        var sum = 0.0
        for(i in rate / 2 until rate) sum += samples[2 * i].toDouble().pow(2)
        return 20 * log10(sqrt(sum / (rate / 2)) / (.05 / sqrt(2.0)))
    }

    @Test fun flatIsTransparent() = assertEquals(0.0, gainDb(EqualizerState(enabled = true), 1_000.0), .05)

    @Test fun aBandMovesItsOwnFrequency() {
        val cut = EqualizerState(enabled = true, bands = List(10) { if(it == 9) -12f else 0f })
        assertEquals(-12.0, gainDb(cut, 16_000.0), .3)
        assertEquals(0.0, gainDb(cut, 1_000.0), .3)
        // A boost is heard against its neighbours (half of it is taken back as headroom).
        val boost = EqualizerState(enabled = true, bands = List(10) { if(it == 5) 12f else 0f })
        assertTrue(gainDb(boost, 1_000.0) - gainDb(boost, 8_000.0) > 10)
    }

    @Test fun bassRaisesLowsOverHighs() {
        val bass = EqualizerState(enabled = true, bass = 1f)
        assertTrue(gainDb(bass, 50.0) - gainDb(bass, 5_000.0) > 10)
    }

    @Test fun fullBoostNeverClips() {
        val dsp = EqualizerDsp(48_000, 2).apply { configure(EqualizerState(true, List(10) { 12f }, 1f, 1f)) }
        val samples = FloatArray(96_000) { (if(it % 2 == 0) 1 else -1) * sin(it * .01).toFloat() }
        dsp.process(samples, 48_000)
        assertTrue(samples.all { it.isFinite() && abs(it) <= 1f })
    }

    @Test fun normalizedClampsAndSnaps() {
        val state = EqualizerState(true, listOf(13f, -.74f, Float.NaN), 2f, -1f).normalized()
        assertEquals(10, state.bands.size)
        assertEquals(listOf(12f, -.5f, 0f), state.bands.take(3))
        assertEquals(1f, state.bass)
        assertEquals(0f, state.depth)
    }
}
