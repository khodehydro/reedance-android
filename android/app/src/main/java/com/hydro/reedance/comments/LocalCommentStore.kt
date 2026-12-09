package com.hydro.reedance.comments

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** One stored comment. [likeCount] already includes this device's like when [liked]. */
internal data class StoredComment(
    val id: String,
    val thread: String,
    val parentId: String?,
    val authorId: String,
    val authorName: String,
    val text: String,
    val createdAtMs: Long,
    val likeCount: Int,
    val liked: Boolean = false,
    val reportReason: String? = null,
    val replyToName: String? = null,
) {
    fun toComment(myId: String) = Comment(id, thread, parentId, authorId, authorName, text, createdAtMs, likeCount,
        likedByMe = liked, reportedByMe = reportReason != null, mine = authorId == myId, replyToName = replyToName)
}

/**
 * The device-only comment state, as pure operations (no IO), so it is testable and the repository just
 * persists what this returns. Serialized by hand: release builds shrink class names, so no Gson reflection.
 */
internal data class LocalCommentState(val comments: List<StoredComment> = emptyList(), val seeded: Set<String> = emptySet()) {
    fun thread(key: String) = comments.filter { it.thread == key }

    fun add(comment: StoredComment) = copy(comments = comments + comment)

    fun setLiked(id: String, liked: Boolean) = copy(comments = comments.map {
        if(it.id != id || it.liked == liked) it
        else it.copy(liked = liked, likeCount = (it.likeCount + if(liked) 1 else -1).coerceAtLeast(0))
    })

    fun report(id: String, reason: CommentReportReason) = copy(comments = comments.map {
        if(it.id == id) it.copy(reportReason = reason.key) else it
    })

    /** Removes a comment; a top-level comment takes its replies with it. */
    fun delete(id: String) = copy(comments = comments.filterNot { it.id == id || it.parentId == id })

    /** Adds [samples] once per thread (non-release builds), even if the user later deletes them. */
    fun seed(thread: String, samples: List<StoredComment>) =
        if(thread in seeded) this else copy(comments = comments + samples, seeded = seeded + thread)

    fun toJson(): String = JsonObject().apply {
        addProperty("version", 1)
        add("seeded", JsonArray().apply { seeded.sorted().forEach { add(it) } })
        add("comments", JsonArray().apply {
            comments.forEach { c ->
                add(JsonObject().apply {
                    addProperty("id", c.id); addProperty("thread", c.thread)
                    c.parentId?.let { addProperty("parentId", it) }
                    addProperty("authorId", c.authorId); addProperty("authorName", c.authorName)
                    addProperty("text", c.text); addProperty("createdAtMs", c.createdAtMs)
                    addProperty("likeCount", c.likeCount); addProperty("liked", c.liked)
                    c.reportReason?.let { addProperty("reportReason", it) }
                    c.replyToName?.let { addProperty("replyToName", it) }
                })
            }
        })
    }.toString()

    companion object {
        /** A damaged or unknown file starts empty instead of crashing the comments page. */
        fun parse(json: String): LocalCommentState = try {
            val root = JsonParser.parseString(json).asJsonObject
            fun JsonObject.str(key: String) = get(key)?.takeUnless { it.isJsonNull }?.asString
            LocalCommentState(
                comments = root.getAsJsonArray("comments")?.mapNotNull { element ->
                    runCatching {
                        val o = element.asJsonObject
                        StoredComment(o.str("id")!!, o.str("thread")!!, o.str("parentId"), o.str("authorId")!!, o.str("authorName")!!,
                            o.str("text")!!, o.get("createdAtMs").asLong, o.get("likeCount")?.asInt ?: 0, o.get("liked")?.asBoolean ?: false,
                            o.str("reportReason"), o.str("replyToName"))
                    }.getOrNull()
                }.orEmpty(),
                seeded = root.getAsJsonArray("seeded")?.map { it.asString }?.toSet().orEmpty(),
            )
        } catch(_: Exception) { LocalCommentState() }
    }
}

/**
 * Sample discussion for a thread so the UI can be tried before the server exists. Only used outside release
 * builds; deterministic per thread (same names and texts every time), times relative to [nowMs].
 */
internal fun sampleComments(thread: String, nowMs: Long): List<StoredComment> {
    val minute = 60_000L
    val base = (thread.hashCode() and 0x7fffffff)
    val people = listOf("سارا" to 31, "Mehdi R." to 12, "نگار" to 7, "آرمان" to 3, "Parisa" to 18, "رضا" to 0)
    val texts = listOf(
        "عالی بود! بالاخره معنی خط دوم رو فهمیدم 😍",
        "کسی می‌دونه این اصطلاح توی مکالمهٔ روزمره هم استفاده می‌شه یا فقط توی شعره؟",
        "I listened three times and now I can sing along. The word-by-word mode is great.",
        "تلفظ بعضی کلمه‌ها برام سخته، مخصوصاً وقتی سریع می‌خونه.",
        "ممنون از تیم ری‌دنس، بخش گرامرش خیلی کمکم کرد.",
    )
    val answers = listOf(
        "آره، توی مکالمه هم زیاد می‌شنوی 👌",
        "حالت تک‌خطی رو امتحان کن، با سرعت آهنگ جلو می‌ره.",
        "Same here! Repeat mode helps a lot.",
    )
    fun person(offset: Int) = people[(base + offset) % people.size]
    fun id(n: Int) = "sample-${base.toString(36)}-$n"
    val ages = listOf(4 * minute, 3 * 60 * minute, 26 * 60 * minute, 9 * 24 * 60 * minute, 45 * 24 * 60 * minute)
    val roots = (0 until 4).map { n ->
        val (name, likes) = person(n)
        StoredComment(id(n), thread, null, "sample:$name", name, texts[(base + n) % texts.size], nowMs - ages[n + 1], likes + n)
    }
    val firstAnswerer = person(4)
    val secondAnswerer = person(5)
    val replies = listOf(
        StoredComment(id(10), thread, roots[1].id, "sample:${firstAnswerer.first}", firstAnswerer.first, answers[base % answers.size],
            roots[1].createdAtMs + 40 * minute, 4, replyToName = roots[1].authorName),
        StoredComment(id(11), thread, roots[1].id, "sample:${secondAnswerer.first}", secondAnswerer.first, answers[(base + 1) % answers.size],
            roots[1].createdAtMs + 3 * 60 * minute, 1, replyToName = firstAnswerer.first),
        StoredComment(id(12), thread, roots[1].id, "sample:${roots[1].authorName}", roots[1].authorName, "مرسی، امتحانش می‌کنم 🙏",
            nowMs - ages[0], 0, replyToName = secondAnswerer.first),
        StoredComment(id(13), thread, roots[2].id, "sample:${firstAnswerer.first}", firstAnswerer.first, answers[(base + 2) % answers.size],
            roots[2].createdAtMs + 90 * minute, 2, replyToName = roots[2].authorName),
    )
    return roots + replies
}
