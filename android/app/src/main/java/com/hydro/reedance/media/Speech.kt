package com.hydro.reedance.media

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Lazily created by AppModel. Voice lookup / binder work never blocks Compose. */
class Speech(context: Context) {
    private val initialized = CompletableDeferred<Boolean>()
    private val engine = TextToSpeech(context.applicationContext) { initialized.complete(it == TextToSpeech.SUCCESS) }
    private val mutex = Mutex()
    private val selectedVoices = mutableMapOf<String, Voice>()
    // Called once per utterance when it finishes, fails or is cut off by the next one (QUEUE_FLUSH).
    private val finished = ConcurrentHashMap<String, () -> Unit>()
    private val utterances = AtomicLong()
    init {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { end(utteranceId) }
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { end(utteranceId) }
            override fun onError(utteranceId: String?, errorCode: Int) { end(utteranceId) }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { end(utteranceId) }
        })
    }
    private fun end(id: String?) { id?.let { finished.remove(it)?.invoke() } }

    /** Speaks [text]; [onFinished] runs (on a binder thread) when this utterance ends, only if it started. */
    suspend fun say(text: String, locale: String, onFinished: () -> Unit = {}): Boolean {
        if(withTimeoutOrNull(3_000) { initialized.await() } != true) return false
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                ensureActive()
                val requested = Locale.forLanguageTag(locale)
                val voice = selectedVoices[locale] ?: engine.voices
                    ?.filter { it.locale.language == requested.language && !it.isNetworkConnectionRequired }
                    ?.let { available -> available.firstOrNull { it.locale.country == requested.country } ?: available.firstOrNull() }
                    ?.also { selectedVoices[locale] = it } ?: return@withContext false
                engine.voice = voice
                val id = "reedance-" + utterances.incrementAndGet()
                finished[id] = onFinished
                (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS).also { if(!it) finished.remove(id) }
            }
        }
    }
    fun close() { initialized.cancel(); finished.clear(); engine.stop(); engine.shutdown() }
}
