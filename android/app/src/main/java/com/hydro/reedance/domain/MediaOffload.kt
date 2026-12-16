package com.hydro.reedance.domain

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Removable media of an installed pack (MEDIA_OFFLOAD_ANDROID_FA.md §3, §7, §9), line for line the desktop's
 * `src/shared/packMedia.ts`. The learning content (lesson / film JSON, cover) always stays; the user may delete the
 * audio or the clips to free storage and get exactly the same files back by downloading the same pack again.
 * Nothing here touches the disk: `install/MediaOffloadStore.kt` keeps the state, the installers move the files.
 */
enum class MediaGroup(val id: String, val fa: String, val en: String) {
    SONG("song", "صوت آهنگ", "Song audio"),
    STORY("story", "صوت داستان", "Story narration"),
    CLASS("class", "صوت کلاس", "Class audio"),
    VOICES("voices", "ویس‌های مدرس", "Teacher voices"),
    DIALOGUE("dialogue", "صوت دیالوگ", "Dialogue audio"),
    CLIPS("clips", "ویدئوی کارت‌ها", "Card videos");
    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } }
}

enum class PackKind(val id: String, val contentEntry: String) {
    SONG("song", "lesson.json"), REETALK("reetalk", "dialogue.json"), REEVIEW("reeview", "reeview.json");
    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } }
}

/** One removable file: [path] is its ZIP entry name = its name in the install folder; [sha256] as the content JSON declares it. */
data class RemovableMedia(val group: MediaGroup, val path: String, val sha256: String)

/** What still works with some groups removed (§9); text never depends on media. */
data class OfflineFeatures(
    val songAudio: Boolean, val storyNarration: Boolean, val classLesson: Boolean, val voicesAudio: Boolean,
    val voicesListenChecks: Boolean, val dialogueAudio: Boolean, val clipVideo: Boolean,
) {
    val text: Boolean get() = true
    companion object { val ALL = OfflineFeatures(true, true, true, true, true, true, true) }
}

/** The installed pack as the restore plan needs it: version and whole-file sha256, and the groups removed. */
data class InstalledMedia(val version: Int, val sha256: String, val removed: List<MediaGroup>)

sealed interface RestorePlan {
    data class RestoreMedia(val files: List<RemovableMedia>) : RestorePlan
    data object Update : RestorePlan
    data object NothingRemoved : RestorePlan
    data class Refuse(val reason: String) : RestorePlan
}

data class PackStorage(val keptBytes: Long, val removableBytes: Long, val groups: List<Pair<MediaGroup, Long>>)

object PackMediaPlan {
    private fun obj(e: JsonElement?): JsonObject? = e?.takeIf { it.isJsonObject }?.asJsonObject
    private fun ref(e: JsonElement?): Pair<String, String>? {
        val o = obj(e) ?: return null
        val p = o.get("path")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString ?: return null
        val h = o.get("sha256")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString ?: return null
        return p to h
    }

    /** Every removable file of a validated content JSON, in the table's order (and the cards' order for ReeView). */
    fun removable(kind: PackKind, content: JsonObject?): List<RemovableMedia> {
        content ?: return emptyList()
        val out = ArrayList<RemovableMedia>()
        fun add(group: MediaGroup, r: Pair<String, String>?) { if(r != null) out += RemovableMedia(group, r.first, r.second) }
        when(kind) {
            PackKind.SONG -> {
                val media = obj(content.get("media"))
                add(MediaGroup.SONG, ref(media?.get("audio")))
                add(MediaGroup.STORY, ref(media?.get("storyAudio")))
                add(MediaGroup.CLASS, ref(media?.get("classTeacher")))
                add(MediaGroup.CLASS, ref(media?.get("classModel")))
                (obj(content.get("voices"))?.get("boxes") as? JsonArray)?.forEach { add(MediaGroup.VOICES, ref(obj(it)?.get("audio"))) }
            }
            PackKind.REETALK -> add(MediaGroup.DIALOGUE, ref(obj(content.get("media"))?.get("audio")))
            PackKind.REEVIEW -> (content.get("cards") as? JsonArray)?.forEach { add(MediaGroup.CLIPS, ref(obj(it)?.get("clip"))) }
        }
        return out
    }

    /** Groups present in this pack (the removal sheet lists only these). */
    fun groups(kind: PackKind, content: JsonObject?): List<MediaGroup> {
        val present = removable(kind, content).map { it.group }.toSet()
        return MediaGroup.entries.filter { it in present }
    }

    fun offlineFeatures(kind: PackKind, content: JsonObject?, removed: Collection<MediaGroup>): OfflineFeatures {
        val groups = groups(kind, content).toSet()
        fun has(group: MediaGroup) = group in groups && group !in removed
        return OfflineFeatures(
            songAudio = has(MediaGroup.SONG),
            storyNarration = has(MediaGroup.STORY),
            classLesson = has(MediaGroup.CLASS) && has(MediaGroup.SONG),
            voicesAudio = has(MediaGroup.VOICES),
            voicesListenChecks = MediaGroup.VOICES in groups && has(MediaGroup.SONG),
            dialogueAudio = has(MediaGroup.DIALOGUE),
            clipVideo = has(MediaGroup.CLIPS),
        )
    }

    /** After the download (sha256 computed, decrypted, validated): restore only the removed files, update, or refuse. [content] is the installed JSON. */
    fun planMediaRestore(kind: PackKind, content: JsonObject?, installed: InstalledMedia, downloadedVersion: Int, downloadedSha256: String): RestorePlan {
        if(downloadedVersion > installed.version) return RestorePlan.Update
        if(downloadedVersion < installed.version) return RestorePlan.Refuse("older than the installed version (no rollback)")
        if(downloadedSha256 != installed.sha256) return RestorePlan.Refuse("same version with a different sha256 (mismatch)")
        if(installed.removed.isEmpty()) return RestorePlan.NothingRemoved
        val gone = installed.removed.toSet()
        return RestorePlan.RestoreMedia(removable(kind, content).filter { it.group in gone })
    }

    /** On-phone size split by what the user can free; [sizes]: extracted size of every file by name. */
    fun packStorage(kind: PackKind, content: JsonObject?, sizes: Map<String, Long>): PackStorage {
        val removable = removable(kind, content)
        val paths = removable.map { it.path }.toSet()
        val byGroup = LinkedHashMap<MediaGroup, Long>()
        for(item in removable) byGroup[item.group] = (byGroup[item.group] ?: 0L) + (sizes[item.path] ?: 0L)
        val kept = sizes.filterKeys { it !in paths }.values.sum()
        val groups = MediaGroup.entries.filter { it in byGroup }.map { it to byGroup.getValue(it) }
        return PackStorage(kept, groups.sumOf { it.second }, groups)
    }
}

/** One pack's removed media (§4.1): the installed pack it belongs to, the groups gone, when, and how much was freed. */
data class OffloadRecord(val version: Int, val sha256: String, val removed: List<MediaGroup>, val removedAt: Long, val freedBytes: Long)

/** `filesDir/media_offload.json` as data (§4.1); a key with no record is complete. Unknown groups and broken items are dropped. */
data class OffloadRecords(val items: Map<String, OffloadRecord> = emptyMap()) {
    fun with(key: String, record: OffloadRecord) = OffloadRecords(items + (key to record))
    fun without(key: String) = OffloadRecords(items - key)

    fun toJson(): String = JsonObject().apply {
        addProperty("v", 1)
        add("items", JsonObject().apply {
            items.toSortedMap().forEach { (key, r) ->
                add(key, JsonObject().apply {
                    addProperty("version", r.version); addProperty("sha256", r.sha256)
                    add("removed", JsonArray().apply { MediaGroup.entries.filter { it in r.removed }.forEach { add(it.id) } })
                    addProperty("removedAt", r.removedAt); addProperty("freedBytes", r.freedBytes)
                })
            }
        })
    }.toString()

    companion object {
        fun parse(text: String): OffloadRecords = runCatching {
            val root = JsonParser.parseString(text).asJsonObject
            if(root.get("v")?.asInt != 1) return OffloadRecords()
            OffloadRecords(root.getAsJsonObject("items").entrySet().mapNotNull { (key, value) ->
                runCatching {
                    val o = value.asJsonObject
                    val removed = o.getAsJsonArray("removed").mapNotNull { MediaGroup.of(it.asString) }
                    key to OffloadRecord(o.get("version").asInt, o.get("sha256").asString,
                        MediaGroup.entries.filter { it in removed }, o.get("removedAt").asLong, o.get("freedBytes").asLong)
                }.getOrNull()
            }.toMap())
        }.getOrDefault(OffloadRecords())
    }
}

/**
 * §4.3 for one installed pack, from what is on the disk: [exists] tells whether a file of the install folder is there,
 * [hashOk] (only asked in the rare case of step 5) whether its sha256 matches. Returns the record to keep (null: none),
 * and the files to delete (an unfinished removal or a broken restored file; `.part` leftovers are the caller's).
 */
data class ReconcileResult(val record: OffloadRecord?, val delete: List<String>)

fun reconcileOffload(kind: PackKind, content: JsonObject, installedVersion: Int, installedSha256: String, record: OffloadRecord?,
    exists: (String) -> Boolean, hashOk: (RemovableMedia) -> Boolean, now: Long): ReconcileResult {
    // Step 2: another pack was installed since: the record no longer applies.
    val current = record?.takeIf { it.version == installedVersion && it.sha256 == installedSha256 }
    val removable = removable(kind, content)
    val removed = current?.removed.orEmpty().toMutableSet()
    val delete = mutableListOf<String>()
    for(group in MediaGroup.entries) {
        val files = removable.filter { it.group == group }
        if(files.isEmpty()) continue
        if(group in removed) {
            val present = files.filter { exists(it.path) }
            if(present.size == files.size && present.all(hashOk)) removed -= group // step 5: a restore finished before the record was cleared
            else delete += present.map { it.path } // step 3 (an unfinished removal), and step 5 with a bad file
        } else if(files.any { !exists(it.path) }) {
            removed += group // step 4: a missing file is "without this audio", never a broken install
            delete += files.filter { exists(it.path) }.map { it.path }
        }
    }
    if(removed.isEmpty()) return ReconcileResult(null, delete) // step 6
    val ordered = MediaGroup.entries.filter { it in removed }
    return ReconcileResult(OffloadRecord(installedVersion, installedSha256, ordered, current?.removedAt ?: now, current?.freedBytes ?: 0L), delete)
}

private fun removable(kind: PackKind, content: JsonObject) = PackMediaPlan.removable(kind, content)

/** "6.4 MB" / "۶٫۴ مگابایت" style sizes for the removal sheet and the storage page. */
fun formatBytes(bytes: Long, fa: Boolean): String {
    val mb = bytes / 1_048_576.0
    val text = when {
        bytes < 1_048_576L -> "${(bytes + 1023) / 1024}" + if(fa) " کیلوبایت" else " KB"
        mb < 10 -> String.format(java.util.Locale.US, "%.1f", mb) + if(fa) " مگابایت" else " MB"
        else -> "${mb.toLong()}" + if(fa) " مگابایت" else " MB"
    }
    return if(fa) PersianDigits.localize(text).replace('.', '٫') else text
}
