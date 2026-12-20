package com.hydro.reedance.data

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

/** The cards the learner typed in themselves: no song, no film, no word book (their own corner of the Leitner box). */
const val ManualSongId = "manual"
fun isManualSongId(songId: String): Boolean = songId == ManualSongId

/** Free words the learner may add by hand; a subscription lifts the limit («۱۰ واژهٔ دستی رایگان»). */
const val FreeManualWords = 10

/** A word the learner adds by hand: the word, its meaning and an optional example sentence. */
data class ManualWord(
    val id: String,
    val word: String,
    val meaning: String,
    val example: String = "",
    val createdAt: Long = System.currentTimeMillis(),
) {
    /** The card's key in Room (the lesson's `lexemeId`), so the schedule, the deck and the widget are unchanged. */
    val lexemeId: String get() = "manual:$id"
}

/**
 * The learner's own words, in `filesDir/manual_words.json` (written to a temp file and renamed over it: atomic, like the
 * other small stores). Their Leitner card lives in Room like every other card (`songId = ManualSongId`); this file keeps
 * the text, which no pack holds — the app itself never deletes a row here except at the learner's tap.
 */
/**
 * The learner's own words as one lesson (`songId = ManualSongId`): one `vocabulary` entry each, no lyrics, lines, notes
 * or tables. The deck, the card and the widget then read a typed word exactly like a word of a pack — nothing about
 * them knows this lesson never came from a Studio.
 */
fun manualWordsLesson(words: List<ManualWord>, language: String): JsonObject = JsonObject().apply {
    addProperty("songId", ManualSongId)
    addProperty("title", "واژه‌های من / My words")
    addProperty("artist", "")
    addProperty("targetLanguage", language)
    // TTS reads the word in the language being learned (a lesson's own `locale`, «en-US» for English).
    addProperty("locale", if(language == "en") "en-US" else language)
    add("lyrics", JsonArray()); add("sentences", JsonArray()); add("notes", JsonArray())
    add("vocabularyTables", JsonArray())
    add("vocabulary", JsonArray().apply {
        for(word in words) add(JsonObject().apply {
            addProperty("lexemeId", word.lexemeId)
            addProperty("lemma", word.word)
            addProperty("translationFa", word.meaning)
            addProperty("translationEn", word.meaning)
            if(word.example.isNotBlank()) add("example", JsonObject().apply {
                addProperty("text", word.example)
                addProperty("translationFa", "")
                addProperty("translationEn", "")
            })
        })
    })
}

class ManualWordsStore internal constructor(private val file: File) {
    private val mutableWords = MutableStateFlow(read())
    /** The learner's words, oldest first. */
    val words: StateFlow<List<ManualWord>> = mutableWords.asStateFlow()

    @Synchronized fun add(word: String, meaning: String, example: String, now: Long = System.currentTimeMillis()): ManualWord {
        val entry = ManualWord(UUID.randomUUID().toString().take(8), word.trim(), meaning.trim(), example.trim(), now)
        save(mutableWords.value + entry)
        return entry
    }

    @Synchronized fun remove(id: String) {
        if(mutableWords.value.none { it.id == id }) return
        save(mutableWords.value.filterNot { it.id == id })
    }

    fun find(id: String): ManualWord? = mutableWords.value.firstOrNull { it.id == id }

    private fun read(): List<ManualWord> = try {
        if(!file.isFile) emptyList()
        else JsonParser.parseString(file.readText()).asJsonArray.mapNotNull { row -> row.asJsonObject.let { item ->
            ManualWord(item.s("id"), item.s("word"), item.s("meaning"), item.s("example"), item.n("createdAt", 0L))
                .takeIf { it.id.isNotBlank() && it.word.isNotBlank() && it.meaning.isNotBlank() }
        } }
    } catch(_: Exception) { emptyList() }

    private fun save(next: List<ManualWord>) {
        val temp = File(file.parentFile, ".${file.name}.${UUID.randomUUID()}.tmp")
        try {
            val json = JsonArray().apply { next.forEach { word -> add(JsonObject().apply {
                addProperty("id", word.id); addProperty("word", word.word); addProperty("meaning", word.meaning)
                addProperty("example", word.example); addProperty("createdAt", word.createdAt)
            }) } }
            java.io.FileOutputStream(temp).use { out -> out.write(json.toString().toByteArray()); out.fd.sync() }
            check(temp.renameTo(file)) { "Could not save the manual words" }
        } finally { temp.delete() }
        mutableWords.value = next
    }

    companion object {
        @Volatile private var instance: ManualWordsStore? = null
        fun get(context: Context): ManualWordsStore = instance ?: synchronized(this) {
            instance ?: ManualWordsStore(File(context.applicationContext.filesDir, "manual_words.json")).also { instance = it }
        }
    }
}
