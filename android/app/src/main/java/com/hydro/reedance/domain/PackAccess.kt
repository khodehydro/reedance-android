package com.hydro.reedance.domain

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Whole-pack access (PREMIUM_ACCESS_ANDROID_FA.md §3, ANDROID_PACKS_HANDOFF_FA.md part A): every song, ReeView film
 * (and, on the desktop, ReeTalk dialogue) pack carries `"access": { "tier": "free" | "premium" }`. A pack is all free or
 * all Premium; after the install only the tier recorded from the pack ([ContentAccessRecords]) decides the lock.
 */
enum class AccessTier { FREE, PREMIUM;
    /** The panel catalog's word for this tier (`premium` → `paid`). */
    val catalogValue: String get() = if(this == PREMIUM) "paid" else "free"
    val packValue: String get() = name.lowercase()
    companion object {
        fun parse(value: String?): AccessTier? = when(value) { "free" -> FREE; "premium" -> PREMIUM; else -> null }
    }
}

/** src/shared/access.ts ACCESS_MISSING (same text, for the log). */
const val ACCESS_MISSING = "access is missing: every pack carries access.tier (free or premium)"

/** What a learner sees when the pack and the catalog disagree (§4.2); the technical reason goes to the log. */
const val CATALOG_MISMATCH = "این بسته با فهرست برنامه نمی‌خونه. بعداً دوباره امتحان کن. / This pack does not match the catalog. Try again later."

object PackAccessReader {
    /** Throws IllegalArgumentException with the exact reason; the installer turns it into a refusal. */
    fun read(content: JsonObject): AccessTier {
        val raw = requireNotNull(content.get("access")) { ACCESS_MISSING }
        require(raw.isJsonObject) { "access must be an object" }
        val obj = raw.asJsonObject
        require(obj.size() == 1 && obj.has("tier")) { "access must have exactly one key, \"tier\"" }
        val tierJson = obj.get("tier")
        val tier = if(tierJson.isJsonPrimitive && tierJson.asJsonPrimitive.isString) AccessTier.parse(tierJson.asString) else null
        return requireNotNull(tier) { "access.tier must be \"free\" or \"premium\"" }
    }

    /** The tier of an already installed pack, or null when the stored lesson cannot be read: never throws. */
    fun readOrNull(content: JsonObject): AccessTier? = try { read(content) } catch(_: IllegalArgumentException) { null }
}

/** P4 (desktop src/main/packCheck.ts checkAgainstCatalog): the catalog record must carry access and equal the pack. */
fun catalogAccessProblem(tier: AccessTier, catalogAccess: String?): String? = when(catalogAccess) {
    null -> "the catalog record has no access; the pack says ${tier.catalogValue}"
    tier.catalogValue -> null
    else -> "access in the pack is ${tier.packValue} (${tier.catalogValue}) but the catalog says $catalogAccess"
}

/** A catalog record's raw `access` string (null when missing or not a string). Catalog records only, never a pack. */
fun catalogAccessOf(record: JsonObject): String? =
    record.get("access")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

/** The ReeView key in the access file: the one its Leitner rows and bookmarks already use ([reeViewFilmId]). */
internal fun reeViewAccessKey(movieId: String): String = reeViewFilmId(movieId)

/** One installed pack's recorded access (§4.3). */
data class ContentAccessRecord(val tier: AccessTier, val version: Long, val sha256: String)

/**
 * The content of `filesDir/content_access.json` (§4.3): `{ "v": 1, "items": { "<contentKey>": { tier, version, sha256 } } }`.
 * Pure (no files), so the rules are unit-tested; [com.hydro.reedance.install.ContentAccessStore] keeps it on disk.
 */
class ContentAccessRecords(val items: Map<String, ContentAccessRecord> = emptyMap()) {
    /**
     * The tier of [contentKey]. Without a record: an essential in-app song or content that is not installed is free;
     * installed content with no record yet (the app stopped between activation and recording, before [repaired]) is
     * Premium, the safe side.
     */
    fun tierOf(contentKey: String, installed: Boolean): AccessTier = items[contentKey]?.tier ?: when {
        isEssentialSongId(contentKey) -> AccessTier.FREE
        installed -> AccessTier.PREMIUM
        else -> AccessTier.FREE
    }

    fun with(contentKey: String, record: ContentAccessRecord) = ContentAccessRecords(items + (contentKey to record))
    fun without(contentKey: String) = ContentAccessRecords(items - contentKey)

    /**
     * §4.1: a record for every installed pack that has none, from the pack's own `access` ([installed]: key → the pack's
     * content JSON, version and sha256). A pack whose access cannot be read stays without a record (so it stays locked).
     */
    fun repaired(installed: List<Triple<String, JsonObject, Pair<Long, String>>>): ContentAccessRecords {
        var result = this
        installed.forEach { (key, content, versionAndSha) ->
            if(key in result.items) return@forEach
            val tier = PackAccessReader.readOrNull(content) ?: return@forEach
            result = result.with(key, ContentAccessRecord(tier, versionAndSha.first, versionAndSha.second))
        }
        return result
    }

    fun toJson(): String = JsonObject().apply {
        addProperty("v", 1)
        add("items", JsonObject().apply {
            items.toSortedMap().forEach { (key, record) ->
                add(key, JsonObject().apply {
                    addProperty("tier", record.tier.packValue); addProperty("version", record.version); addProperty("sha256", record.sha256)
                })
            }
        })
    }.toString()

    companion object {
        /** A damaged or unknown file reads as empty: installed packs then count as Premium until [repaired]. */
        fun parse(text: String): ContentAccessRecords = try {
            val root = JsonParser.parseString(text).asJsonObject
            require(root.get("v")?.asInt == 1)
            ContentAccessRecords(root.getAsJsonObject("items").entrySet().mapNotNull { (key, value) ->
                val item = value.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val tier = AccessTier.parse(item.get("tier")?.takeIf { it.isJsonPrimitive }?.asString) ?: return@mapNotNull null
                key to ContentAccessRecord(tier, item.get("version")?.asLong ?: 0, item.get("sha256")?.asString.orEmpty())
            }.toMap())
        } catch(_: Exception) { ContentAccessRecords() }
    }
}
