package com.hydro.reedance.media

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer

/**
 * The song equalizer's settings, shared by Settings (the Equalizer page) and PlaybackService's player in the same
 * process. Moving a band updates [state] at once (the processor picks it up on its next buffer); the value is saved
 * when the finger lifts ([save]). Only the song player has the processor: ReeView clips, word sounds, voices and
 * practice audio use their own players and are never equalized.
 */
object SongEqualizer {
    private const val Prefs = "song_equalizer"
    private val mutable = MutableStateFlow(EqualizerState())
    val state: StateFlow<EqualizerState> = mutable.asStateFlow()
    @Volatile private var loaded = false

    /** Reads the saved settings once per process. */
    fun ensureLoaded(context: Context) {
        if(loaded) return
        synchronized(this) {
            if(loaded) return
            val prefs = context.applicationContext.getSharedPreferences(Prefs, Context.MODE_PRIVATE)
            mutable.value = EqualizerState(
                enabled = prefs.getBoolean("enabled", false),
                bands = EqualizerBandsHz.indices.map { prefs.getFloat("band$it", 0f) },
                bass = prefs.getFloat("bass", 0f),
                depth = prefs.getFloat("depth", 0f)
            ).normalized()
            loaded = true
        }
    }

    /** Changes the live settings (while dragging); call [save] when done. */
    fun update(transform: (EqualizerState) -> EqualizerState) {
        while(true) {
            val before = mutable.value
            val after = transform(before).normalized()
            if(mutable.compareAndSet(before, after)) return
        }
    }

    fun save(context: Context) {
        val value = mutable.value
        context.applicationContext.getSharedPreferences(Prefs, Context.MODE_PRIVATE).edit().apply {
            putBoolean("enabled", value.enabled)
            value.bands.forEachIndexed { index, gain -> putFloat("band$index", gain) }
            putFloat("bass", value.bass)
            putFloat("depth", value.depth)
        }.apply()
    }
}

/**
 * The equalizer in the song player's audio sink (16-bit PCM, mono or stereo). Off, it passes audio through
 * untouched; settings changes are applied on the next buffer without reconfiguring the player.
 */
@UnstableApi
class SongEqualizerProcessor : BaseAudioProcessor() {
    private var dsp: EqualizerDsp? = null
    private var dspFormat = 0 to 0
    private var applied: EqualizerState? = null
    private var scratch = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if(inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount !in 1..2) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if(bytes == 0) return
        val output = replaceOutputBuffer(bytes)
        val state = SongEqualizer.state.value
        val format = inputAudioFormat
        if(!state.enabled || state.flat || format.channelCount !in 1..2) {
            // Off or flat: the filters forget their memory so turning it on starts clean.
            if(applied != null) { dsp?.reset(); applied = null }
            output.put(inputBuffer)
            output.flip()
            return
        }
        val engine = dsp?.takeIf { dspFormat == format.sampleRate to format.channelCount }
            ?: EqualizerDsp(format.sampleRate, format.channelCount).also { dsp = it; dspFormat = format.sampleRate to format.channelCount; applied = null }
        if(state != applied) { engine.configure(state); applied = state }
        val samples = bytes / 2
        if(scratch.size < samples) scratch = FloatArray(samples)
        for(i in 0 until samples) scratch[i] = inputBuffer.getShort() / 32768f
        engine.process(scratch, samples / format.channelCount)
        for(i in 0 until samples) {
            val value = (scratch[i] * 32767f).toInt().coerceIn(-32768, 32767)
            output.putShort(value.toShort())
        }
        // An odd trailing byte (never in practice) is passed on as is.
        while(inputBuffer.hasRemaining()) output.put(inputBuffer.get())
        output.flip()
    }

    override fun onFlush() {
        // A new stream (or a seek): clean filter memory; a different rate or channel count builds new filters.
        if(dspFormat != inputAudioFormat.sampleRate to inputAudioFormat.channelCount) dsp = null else dsp?.reset()
        applied = null
    }

    override fun onReset() {
        dsp = null
        applied = null
        scratch = FloatArray(0)
    }
}
