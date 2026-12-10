package com.hydro.reedance.data

import android.content.Context
import com.hydro.reedance.domain.EssentialWordsAsset
import com.hydro.reedance.domain.EssentialWordsBook
import com.hydro.reedance.domain.parseEssentialWords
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
