package com.hydro.reedance.comments

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** How many people like a song (or ReeTalk lesson) and whether this user is one of them. */
internal data class ContentLikes(val count: Int, val likedByMe: Boolean)

/**
 * Likes of whole content (a song's download page), keyed like comment threads (`song:<songId>`). The local
 * implementation keeps this user's like on the device; a server implementation (Supabase or an own API) replaces
 * it behind this interface without touching the UI.
 */
internal interface ContentLikeRepository {
    val isLocal: Boolean
    /** [publishedCount]: the total the catalog publishes for the content (likes by others), when it has one. */
    fun observe(thread: CommentThread, publishedCount: Int?): Flow<ContentLikes>
    suspend fun setLiked(thread: CommentThread, liked: Boolean)
}

/**
 * Test phase: this user's likes in private preferences. The count is the catalog's published total (or, in demo
 * builds without one, a stable sample so the page can be tried) plus this user's own like.
 */
internal class LocalContentLikeRepository(context: Context, private val demoCounts: Boolean) : ContentLikeRepository {
    private val prefs = context.applicationContext.getSharedPreferences("content_likes", Context.MODE_PRIVATE)
    private val liked = MutableStateFlow(prefs.getStringSet(KEY, emptySet()).orEmpty().toSet())

    override val isLocal: Boolean get() = true

    override fun observe(thread: CommentThread, publishedCount: Int?): Flow<ContentLikes> = liked.map { keys ->
        val mine = thread.key in keys
        val others = publishedCount?.coerceAtLeast(0) ?: if(demoCounts) sampleLikeCount(thread.key) else 0
        ContentLikes(others + if(mine) 1 else 0, mine)
    }.distinctUntilChanged()

    override suspend fun setLiked(thread: CommentThread, liked: Boolean) {
        synchronized(this) {
            val next = if(liked) this.liked.value + thread.key else this.liked.value - thread.key
            // A fresh set: the one SharedPreferences returned must not be modified.
            prefs.edit().putStringSet(KEY, HashSet(next)).apply()
            this.liked.value = next
        }
    }

    private companion object { const val KEY = "liked" }
}

/** Demo builds: a stable, plausible like count per content (12…~3,000, most in the low hundreds). */
internal fun sampleLikeCount(key: String): Int {
    val hash = key.fold(1125899906842597L) { acc, c -> 31 * acc + c.code }
    val unit = ((hash ushr 11) and 0xFFFF).toDouble() / 0xFFFF
    return 12 + (unit * unit * unit * 3000).toInt()
}

/**
 * Short counts like the App Store: 950, 1.2K, 12K, 1.2M; in Persian ۹۵۰، ۱٫۲ هزار، ۱۲ هزار، ۱٫۲ میلیون.
 */
internal fun compactCount(count: Int, fa: Boolean): String {
    val n = count.coerceAtLeast(0)
    fun scaled(unit: Int, en: String, persian: String): String {
        val tenths = (n.toLong() * 10 / unit).toInt()
        val number = if(tenths >= 100 || tenths % 10 == 0) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
        return if(fa) JalaliText.digits(number, true).replace('.', '٫') + " " + persian else number + en
    }
    return when {
        n < 1_000 -> JalaliText.digits(n, fa)
        n < 1_000_000 -> scaled(1_000, "K", "هزار")
        else -> scaled(1_000_000, "M", "میلیون")
    }
}
