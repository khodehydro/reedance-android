package com.hydro.reedance.comments

import kotlinx.coroutines.flow.Flow

internal enum class CommentThreadKind(val key: String) { SONG("song"), REETALK("reetalk"), REEVIEW("reeview") }

/** One discussion: a song (`song:<songId>`), a ReeTalk lesson (`reetalk:<scenarioId>`) or a ReeView film (`reeview:<movieId>`). */
internal data class CommentThread(val kind: CommentThreadKind, val id: String) {
    val key: String get() = "${kind.key}:$id"
}

/**
 * A comment as the UI sees it. Replies are one level deep: [parentId] is always a top-level comment, and
 * [replyToName] names the person answered (the parent's author, or another reply's author in that thread).
 */
internal data class Comment(
    val id: String,
    val thread: String,
    val parentId: String?,
    val authorId: String,
    val authorName: String,
    val text: String,
    val createdAtMs: Long,
    val likeCount: Int,
    val likedByMe: Boolean = false,
    val reportedByMe: Boolean = false,
    val mine: Boolean = false,
    val replyToName: String? = null,
)

internal enum class CommentReportReason(val key: String, val fa: String, val en: String) {
    SPAM("spam", "هرزنامه یا تبلیغ", "Spam or advertising"),
    ABUSE("abuse", "توهین یا آزار", "Insulting or harassment"),
    INAPPROPRIATE("inappropriate", "محتوای نامناسب", "Inappropriate content"),
    MISLEADING("misleading", "اطلاعات نادرست آموزشی", "Wrong learning information"),
    OTHER("other", "دلیل دیگر", "Something else"),
}

internal enum class CommentSort { NEWEST, TOP }

/** A top-level comment and its replies, in display order. */
internal data class CommentGroup(val root: Comment, val replies: List<Comment>)

/**
 * Where comments live. [LocalCommentRepository] keeps them on this device for testing; a server implementation
 * (Supabase or an own API) replaces it behind this interface without touching the UI.
 */
internal interface CommentRepository {
    /** True while comments are only on this device (shown as a notice). */
    val isLocal: Boolean
    fun observe(thread: CommentThread): Flow<List<Comment>>
    suspend fun post(thread: CommentThread, author: CommentAuthor, text: String, replyTo: Comment? = null): Comment
    suspend fun setLiked(thread: CommentThread, commentId: String, liked: Boolean)
    suspend fun report(thread: CommentThread, commentId: String, reason: CommentReportReason)
    suspend fun delete(thread: CommentThread, commentId: String)
}

internal data class CommentAuthor(val id: String, val name: String)

/** Trim, collapse runs of blank lines and spaces; `null` when the text can't be posted. */
internal fun normalizeCommentText(text: String, config: CommentsConfig = CommentsConfig()): String? {
    val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        .lines().joinToString("\n") { it.trim().replace(Regex("[ \\t\\u00A0]{2,}"), " ") }
        .replace(Regex("\n{3,}"), "\n\n").trim()
    val length = normalized.codePointCount(0, normalized.length)
    return normalized.takeIf { length in config.minLength..config.maxLength }
}

/** A display name: trimmed, single-spaced, 2..[CommentsConfig.maxNameLength] characters; `null` otherwise. */
internal fun normalizeCommentName(name: String, config: CommentsConfig = CommentsConfig()): String? {
    val normalized = name.trim().replace(Regex("\\s+"), " ")
    return normalized.takeIf { it.codePointCount(0, it.length) in 2..config.maxNameLength }
}

/**
 * Groups a thread for display. Top-level comments: newest first, or most liked (ties: newest) for [CommentSort.TOP].
 * Replies are always oldest first so a discussion reads top to bottom. A reply whose parent is gone is dropped.
 */
internal fun arrangeComments(comments: List<Comment>, sort: CommentSort): List<CommentGroup> {
    val replies = comments.filter { it.parentId != null }.groupBy { it.parentId }
    val roots = comments.filter { it.parentId == null }
    val ordered = when(sort) {
        CommentSort.NEWEST -> roots.sortedWith(compareByDescending<Comment> { it.createdAtMs }.thenBy { it.id })
        CommentSort.TOP -> roots.sortedWith(compareByDescending<Comment> { it.likeCount }.thenByDescending { it.createdAtMs }.thenBy { it.id })
    }
    return ordered.map { root ->
        CommentGroup(root, replies[root.id].orEmpty().sortedWith(compareBy<Comment> { it.createdAtMs }.thenBy { it.id }))
    }
}

/** Initials for the avatar: first letters of up to two words, upper-cased ("Sara Ahmadi" → "SA", "نگار" → "ن"). */
internal fun commentInitials(name: String): String =
    name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
        .joinToString("") { word -> String(Character.toChars(word.codePointAt(0))).uppercase() }
        .ifEmpty { "?" }

/**
 * A lyric line quoted at the start of a comment ("reply to this line"). Stored as plain text — `> line`, a
 * newline, then the comment — so the local store and any server (panel API: just `text`) keep it unchanged,
 * and an app without this feature still shows a readable quote.
 */
internal data class QuotedComment(val quote: String?, val body: String)

/** Longest quote kept (code points); longer lines end with "…". */
internal const val MAX_COMMENT_QUOTE = 200

/** One line, single spaces, at most [MAX_COMMENT_QUOTE] code points; `null` when nothing is left. */
internal fun cleanCommentQuote(line: String): String? {
    val single = line.replace(Regex("\\s+"), " ").trim().removePrefix(">").trim()
    if(single.isEmpty()) return null
    val count = single.codePointCount(0, single.length)
    if(count <= MAX_COMMENT_QUOTE) return single
    return single.substring(0, single.offsetByCodePoints(0, MAX_COMMENT_QUOTE - 1)).trimEnd() + "…"
}

/** The text to post: the quote (if any) on its own `> ` line above the already normalized [body]. */
internal fun quoteCommentText(quote: String?, body: String): String =
    cleanCommentQuote(quote.orEmpty())?.let { "> $it\n$body" } ?: body

/** Splits a posted text back into quote and comment; text without a leading `> ` line has no quote. */
internal fun splitCommentQuote(text: String): QuotedComment {
    if(!text.startsWith("> ")) return QuotedComment(null, text)
    val end = text.indexOf('\n').let { if(it < 0) text.length else it }
    val quote = text.substring(2, end).trim()
    if(quote.isEmpty()) return QuotedComment(null, text)
    return QuotedComment(quote, text.substring(end).trim())
}
