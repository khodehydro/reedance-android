package com.hydro.reedance.data

import android.content.Context
import com.hydro.reedance.domain.EssentialLesson
import com.hydro.reedance.domain.EssentialWordsAsset
import com.hydro.reedance.domain.EssentialWordsBook
import com.hydro.reedance.domain.VocabBook
import com.hydro.reedance.domain.VocabCatalog
import com.hydro.reedance.domain.Words1100Index
import com.hydro.reedance.domain.catalog
import com.hydro.reedance.domain.parseEssentialWords
import com.hydro.reedance.domain.parseVocabLesson
import com.hydro.reedance.domain.parseWords1100Index
import com.hydro.reedance.domain.vocabBookOf
import com.hydro.reedance.domain.words1100Asset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The bundled 504 Essential Words lessons, parsed once per process (the app and the Leitner widget share it). */
internal object EssentialWordsStore {
    @Volatile private var book: EssentialWordsBook? = null
    private val lock = Mutex()

    suspend fun book(context: Context): EssentialWordsBook = book ?: lock.withLock {
        book ?: withContext(Dispatchers.IO) {
            val text = context.applicationContext.assets.open(EssentialWordsAsset).bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseEssentialWords(text)
        }.also { book = it }
    }
}

/**
 * Both word books. 504 is one asset parsed once; 1100 Words is an index (parsed once) and 184 lesson files read
 * when a lesson is opened or one of its Leitner cards is shown — a few recent lessons stay in memory.
 */
internal object VocabStore {
    @Volatile private var catalog504: VocabCatalog? = null
    @Volatile private var catalog1100: VocabCatalog? = null
    private val lock = Mutex()
    private val recent = object : LinkedHashMap<String, EssentialLesson>(8, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, EssentialLesson>?) = size > 6
    }

    private fun read(context: Context, asset: String): String =
        context.applicationContext.assets.open(asset).bufferedReader(Charsets.UTF_8).use { it.readText() }

    suspend fun catalog(context: Context, book: VocabBook): VocabCatalog = when(book) {
        VocabBook.E504 -> catalog504 ?: EssentialWordsStore.book(context).catalog().also { catalog504 = it }
        VocabBook.E1100 -> catalog1100 ?: lock.withLock {
            catalog1100 ?: withContext(Dispatchers.IO) { parseWords1100Index(read(context, Words1100Index)) }.also { catalog1100 = it }
        }
    }

    /** The lesson with this id from either book, or null (not a book lesson, or missing). */
    suspend fun lesson(context: Context, songId: String): EssentialLesson? = when(vocabBookOf(songId)) {
        VocabBook.E504 -> EssentialWordsStore.book(context).lesson(songId)
        VocabBook.E1100 -> {
            val asset = words1100Asset(songId)
            if(asset == null) null else lock.withLock {
                recent[songId] ?: withContext(Dispatchers.IO) {
                    runCatching { parseVocabLesson(read(context, asset)) }.getOrNull()?.takeIf { it.songId == songId }
                }?.also { recent[songId] = it }
            }
        }
        null -> null
    }
}
