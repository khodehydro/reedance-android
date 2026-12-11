package com.hydro.reedance.data

import android.content.Context
import com.hydro.reedance.domain.EssentialLesson
import com.hydro.reedance.domain.EssentialWordsAsset
import com.hydro.reedance.domain.EssentialWordsBook
import com.hydro.reedance.domain.VocabBook
import com.hydro.reedance.domain.VocabCatalog
import com.hydro.reedance.domain.Words1100Index
import com.hydro.reedance.domain.Words4000Book1Index
import com.hydro.reedance.domain.Words4000Book2Index
import com.hydro.reedance.domain.Words4000Book3Index
import com.hydro.reedance.domain.Words4000Book4Index
import com.hydro.reedance.domain.Words4000Book5Index
import com.hydro.reedance.domain.Words4000Book6Index
import com.hydro.reedance.domain.catalog
import com.hydro.reedance.domain.parseEssentialWords
import com.hydro.reedance.domain.parseVocabLesson
import com.hydro.reedance.domain.parseWords1100Index
import com.hydro.reedance.domain.parseWords4000Index
import com.hydro.reedance.domain.vocabBookOf
import com.hydro.reedance.domain.vocabLessonAsset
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
 * The word books. 504 is one asset parsed once; 1100 Words and 4000 Words (Books 1 and 2) are an index (parsed once) and
 * one file per lesson read when a lesson is opened or one of its Leitner cards is shown — a few recent lessons stay
 * in memory.
 */
internal object VocabStore {
    @Volatile private var catalog504: VocabCatalog? = null
    @Volatile private var catalog1100: VocabCatalog? = null
    @Volatile private var catalog4000b1: VocabCatalog? = null
    @Volatile private var catalog4000b2: VocabCatalog? = null
    @Volatile private var catalog4000b3: VocabCatalog? = null
    @Volatile private var catalog4000b4: VocabCatalog? = null
    @Volatile private var catalog4000b5: VocabCatalog? = null
    @Volatile private var catalog4000b6: VocabCatalog? = null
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
        VocabBook.E4000B1 -> catalog4000b1 ?: lock.withLock {
            catalog4000b1 ?: withContext(Dispatchers.IO) { parseWords4000Index(read(context, Words4000Book1Index), book) }.also { catalog4000b1 = it }
        }
        VocabBook.E4000B2 -> catalog4000b2 ?: lock.withLock {
            catalog4000b2 ?: withContext(Dispatchers.IO) { parseWords4000Index(read(context, Words4000Book2Index), book) }.also { catalog4000b2 = it }
        }
        VocabBook.E4000B3 -> catalog4000b3 ?: lock.withLock {
            catalog4000b3 ?: withContext(Dispatchers.IO) { parseWords4000Index(read(context, Words4000Book3Index), book) }.also { catalog4000b3 = it }
        }
        VocabBook.E4000B4 -> catalog4000b4 ?: lock.withLock {
            catalog4000b4 ?: withContext(Dispatchers.IO) { parseWords4000Index(read(context, Words4000Book4Index), book) }.also { catalog4000b4 = it }
        }
        VocabBook.E4000B5 -> catalog4000b5 ?: lock.withLock {
            catalog4000b5 ?: withContext(Dispatchers.IO) { parseWords4000Index(read(context, Words4000Book5Index), book) }.also { catalog4000b5 = it }
        }
        VocabBook.E4000B6 -> catalog4000b6 ?: lock.withLock {
            catalog4000b6 ?: withContext(Dispatchers.IO) { parseWords4000Index(read(context, Words4000Book6Index), book) }.also { catalog4000b6 = it }
        }
    }

    /** The lesson with this id from any book, or null (not a book lesson, or missing). */
    suspend fun lesson(context: Context, songId: String): EssentialLesson? = when(vocabBookOf(songId)) {
        VocabBook.E504 -> EssentialWordsStore.book(context).lesson(songId)
        VocabBook.E1100, VocabBook.E4000B1, VocabBook.E4000B2, VocabBook.E4000B3, VocabBook.E4000B4, VocabBook.E4000B5, VocabBook.E4000B6 -> {
            val asset = vocabLessonAsset(songId)
            if(asset == null) null else lock.withLock {
                recent[songId] ?: withContext(Dispatchers.IO) {
                    runCatching { parseVocabLesson(read(context, asset)) }.getOrNull()?.takeIf { it.songId == songId }
                }?.also { recent[songId] = it }
            }
        }
        null -> null
    }
}
