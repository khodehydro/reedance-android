package com.hydro.reedance.comments

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * What the comment UI shows and allows. Read from `assets/comments_config.json` today; the server will send
 * the same JSON later, so any of these can be switched (e.g. hide dates) without an app update.
 * Unknown or missing keys keep the defaults below, so an older app accepts a newer config.
 */
internal data class CommentsConfig(
    val enabled: Boolean = true,
    val songs: Boolean = true,
    val reeView: Boolean = true,
    val showDates: Boolean = true,
    val dateStyle: CommentDateStyle = CommentDateStyle.RELATIVE,
    val allowLikes: Boolean = true,
    val showLikeCounts: Boolean = true,
    val allowReplies: Boolean = true,
    val allowReports: Boolean = true,
    val allowDelete: Boolean = true,
    val showAvatars: Boolean = true,
    /** Replies shown under a comment before "View N more replies". */
    val visibleReplies: Int = 2,
    val maxLength: Int = 500,
    val minLength: Int = 2,
    /** Name shown to others; asked once before the first comment. */
    val maxNameLength: Int = 24,
    /** "Test version: comments are stored on this device only" until the server is connected. */
    val showLocalNotice: Boolean = true,
    /** Demo builds only: start each thread with a sample discussion so the page can be tried. */
    val demoSamples: Boolean = true,
) {
    /**
     * Comments need the backend that is not paid for yet (domain/ServerFeatures.kt): off with [ServerFeatures.Comments]
     * whatever this file says, so the discussions stay built but hidden.
     */
    fun enabledFor(kind: CommentThreadKind) = com.hydro.reedance.domain.ServerFeatures.Comments && enabled && when(kind) {
        CommentThreadKind.SONG -> songs
        CommentThreadKind.REEVIEW -> reeView
    }

    companion object {
        fun parse(json: String): CommentsConfig = try {
            parse(JsonParser.parseString(json).asJsonObject)
        } catch(_: Exception) { CommentsConfig() }

        fun parse(json: JsonObject): CommentsConfig {
            val d = CommentsConfig()
            fun bool(key: String, fallback: Boolean) = json.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: fallback
            fun int(key: String, fallback: Int, range: IntRange) =
                json.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt?.takeIf { it in range } ?: fallback
            val sections = json.getAsJsonObject("sections") ?: JsonObject()
            fun section(key: String, fallback: Boolean) = sections.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: fallback
            return CommentsConfig(
                enabled = bool("enabled", d.enabled),
                songs = section("songs", d.songs),
                reeView = section("reeview", d.reeView),
                showDates = bool("showDates", d.showDates),
                dateStyle = json.get("dateStyle")?.takeIf { it.isJsonPrimitive }?.asString.let { CommentDateStyle.parse(it) },
                allowLikes = bool("allowLikes", d.allowLikes),
                showLikeCounts = bool("showLikeCounts", d.showLikeCounts),
                allowReplies = bool("allowReplies", d.allowReplies),
                allowReports = bool("allowReports", d.allowReports),
                allowDelete = bool("allowDelete", d.allowDelete),
                showAvatars = bool("showAvatars", d.showAvatars),
                visibleReplies = int("visibleReplies", d.visibleReplies, 0..50),
                maxLength = int("maxLength", d.maxLength, 20..5000),
                minLength = int("minLength", d.minLength, 1..20),
                maxNameLength = int("maxNameLength", d.maxNameLength, 3..60),
                showLocalNotice = bool("showLocalNotice", d.showLocalNotice),
                demoSamples = bool("demoSamples", d.demoSamples),
            )
        }
    }
}
