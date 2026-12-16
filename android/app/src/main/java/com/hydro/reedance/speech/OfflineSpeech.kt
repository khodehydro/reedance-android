package com.hydro.reedance.speech

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.callbackFlow

/**
 * Offline speech recognition for speaking practice (docs/interop/PRACTICE_GAMES_FA.md §2).
 *
 * Android 12+ with an on-device recogniser for the language: [SpeechRecognizer.createOnDeviceSpeechRecognizer] — the
 * audio never leaves the phone. Older phones (or no on-device model): the system recogniser with
 * [RecognizerIntent.EXTRA_PREFER_OFFLINE], which uses the offline language pack when it is installed (Google's
 * "offline speech recognition" / Speech Services). Reedance never records or uploads audio itself; it only reads the
 * recogniser's text. Everything runs on the main thread, as SpeechRecognizer requires.
 */
object OfflineSpeech {
    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Any recogniser at all on this phone (none on some de-Googled phones). */
    fun available(context: Context): Boolean = SpeechRecognizer.isRecognitionAvailable(context) || onDeviceAvailable(context)

    /** A fully on-device recogniser (Android 12+). */
    fun onDeviceAvailable(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    fun intent(languageTag: String, partial: Boolean = true, held: Boolean = false): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, partial)
        // A short sentence: stop soon after the learner stops talking.
        // Held to talk: the learner's release ends the turn, so a breath in the middle of a line mustn't.
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if(held) 4_000L else 1_500L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, if(held) 3_000L else 1_200L)
    }

    private fun create(context: Context): SpeechRecognizer =
        if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        else SpeechRecognizer.createSpeechRecognizer(context)

    /**
     * One listening turn: [SpeechEvent.Ready], [SpeechEvent.Level] while the learner speaks, [SpeechEvent.Partial] text,
     * then one [SpeechEvent.Result] (best hypothesis first) or [SpeechEvent.Failed]; the flow then ends. Cancelling the
     * collection stops listening and frees the recogniser. Collect on the main thread.
     *
     * Hold to talk: with [release], the turn ends when it turns true (the learner let go of the microphone) — the
     * recogniser stops listening and still gives its [SpeechEvent.Result] for what was said, unlike cancelling.
     */
    fun listen(context: Context, languageTag: String, release: StateFlow<Boolean>? = null): Flow<SpeechEvent> = callbackFlow {
        val recognizer = create(context.applicationContext)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { trySend(SpeechEvent.Ready) }
            override fun onBeginningOfSpeech() { trySend(SpeechEvent.Speaking) }
            override fun onRmsChanged(rmsdB: Float) { trySend(SpeechEvent.Level(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))) }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { trySend(SpeechEvent.Thinking) }
            override fun onError(error: Int) { trySend(SpeechEvent.Failed(failureOf(error))); close() }
            override fun onResults(results: Bundle?) {
                val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }
                trySend(if(texts.isEmpty()) SpeechEvent.Failed(SpeechFailure.NothingHeard) else SpeechEvent.Result(texts)); close()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?.let { trySend(SpeechEvent.Partial(it)) }
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        recognizer.startListening(intent(languageTag, held = release != null))
        if(release != null) launch { release.first { it }; runCatching { recognizer.stopListening() } }
        awaitClose {
            runCatching { recognizer.cancel() }
            recognizer.destroy()
        }
    }

    private fun failureOf(error: Int): SpeechFailure = when(error) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SpeechFailure.NothingHeard
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechFailure.Permission
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> SpeechFailure.Busy
        // Online-only recogniser with no network, or no offline pack for the language.
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER,
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> SpeechFailure.NoOfflineLanguage
        else -> SpeechFailure.Other
    }
}

sealed interface SpeechEvent {
    data object Ready : SpeechEvent
    data object Speaking : SpeechEvent
    data object Thinking : SpeechEvent
    /** Input loudness 0–1, for the microphone's ring. */
    data class Level(val value: Float) : SpeechEvent
    data class Partial(val text: String) : SpeechEvent
    /** Hypotheses, best first. */
    data class Result(val texts: List<String>) : SpeechEvent
    data class Failed(val reason: SpeechFailure) : SpeechEvent
}

enum class SpeechFailure { NothingHeard, Permission, Busy, NoOfflineLanguage, Other }
