package com.hydro.reedance.data

import com.hydro.reedance.domain.LAUNCHED_LANGUAGE_CODES
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.*
private val Context.settingsStore by preferencesDataStore("settings")
data class Settings(val language: String = "fa", val theme: String = "light", val textSize: Int = 1, val reduceMotion: Boolean = false, val rating: Int = 0, val targetLanguage: String = "en", val onboardingComplete: Boolean = false, val lyricsOverlay: Boolean = false, val lyricsOverlayMode: Int = 0)
/** A saved song language is kept if the app knows it (de/fr/ru included); otherwise English. */
// A saved song language that is no longer offered (Turkish, chosen in an older version) falls back to English.
internal fun storedTargetLanguage(code: String?): String = code?.takeIf { it in LAUNCHED_LANGUAGE_CODES } ?: "en"
class SettingsRepository(private val context: Context) {
    private val lyricsOverlay = booleanPreferencesKey("lyrics_overlay")
    private val lyricsOverlayMode = intPreferencesKey("lyrics_overlay_mode")
    private val setup = booleanPreferencesKey("permissions_setup")
    private val language = stringPreferencesKey("language")
    private val targetLanguage = stringPreferencesKey("target_language")
    private val theme = stringPreferencesKey("theme")
    private val size = intPreferencesKey("text_size")
    private val motion = booleanPreferencesKey("reduce_motion")
    private val rating = intPreferencesKey("rating")
    val flow = context.settingsStore.data.map { Settings(it[language]?.takeIf { code -> code in listOf("en", "fa") } ?: "fa", it[theme]?.takeIf { mode -> mode in listOf("system", "light", "dark") } ?: "light", it[size] ?: 1, false, it[rating] ?: 0, storedTargetLanguage(it[targetLanguage]), it[setup] ?: false, it[lyricsOverlay] ?: false, (it[lyricsOverlayMode] ?: 0).coerceIn(0, 2)) }
    suspend fun lyricsOverlay(value: Boolean) { context.settingsStore.edit { it[lyricsOverlay] = value } }
    suspend fun lyricsOverlayMode(value: Int) { context.settingsStore.edit { it[lyricsOverlayMode] = value.coerceIn(0, 2) } }
    suspend fun completeOnboarding() { context.settingsStore.edit { it[setup] = true } }
    suspend fun language(value: String) { require(value in listOf("en", "fa")); context.settingsStore.edit { it[language] = value } }
    suspend fun targetLanguage(value: String) { require(value in LAUNCHED_LANGUAGE_CODES); context.settingsStore.edit { it[targetLanguage] = value } }
    suspend fun theme(value: String) { require(value in listOf("system", "light", "dark")); context.settingsStore.edit { it[theme] = value } }
    suspend fun size(value: Int) { context.settingsStore.edit { it[size] = value.coerceIn(0, 2) } }
    suspend fun motion(value: Boolean) { context.settingsStore.edit { it[motion] = value } }
    suspend fun rating(value: Int) { context.settingsStore.edit { it[rating] = value.coerceIn(0, 5) } }
}
