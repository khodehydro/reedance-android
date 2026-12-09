package com.hydro.reedance.comments

import kotlinx.coroutines.flow.Flow

internal enum class CommentThreadKind(val key: String) { SONG("song"), REETALK("reetalk") }

/** One discussion: a song (`song:<songId>`) or a ReeTalk lesson (`reetalk:<scenarioId>`). */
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
