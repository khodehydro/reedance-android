package com.hydro.reedance.install

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import com.google.gson.JsonObject
import com.hydro.reedance.contract.PackVerifier
import com.hydro.reedance.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.math.abs

/**
 * Direct-link profile, no manifest: authority is the trusted catalog's size/hash/version (`packageSizeBytes`,
 * `packageSha256`, `packageVersion`; bundled `reetalk_catalog.json` today), checked against the pack's own
 * `dialogue.json` (`dialogueId`, `categoryId`, `targetLanguage`, `contentVersionCode`).
 */
internal data class ReeTalkPackSpec(val id: String, val categoryId: String, val language: String,
    val url: String, val bytes: Long, val sha256: String, val version: Int)
/**
 * [cover] is null for packs exported without one (Studio 1.0.24+); the UI then shows the catalog coverUrl.
 * [sha256] is the installed pack's hash when known (the version is `dialogue.contentVersionCode`).
 */
internal data class InstalledReeTalk(val dialogue: JsonObject, val audio: File, val cover: File?, val sha256: String? = null) {
    val version: Int get() = dialogue.get("contentVersionCode")?.asInt ?: 0
}

/**
 * What is installed for one dialogue id, persisted separately from the files (`reetalk/.state/<id>.json`):
 * the active [version]/[sha256] (folder `<id>-<sha256>`) and the [highestSeen] version, so an older pack is
 * never installed again (no rollback), even if the catalog lists it.
 */
internal data class ReeTalkInstallRecord(val version: Int, val sha256: String, val highestSeen: Int) {
    init { require(version in 1..Int.MAX_VALUE && highestSeen >= version && sha256.matches(PackVersions.SHA256)) }
    fun toJson() = JsonObject().apply {
        addProperty("version", version); addProperty("sha256", sha256); addProperty("highestSeenVersion", highestSeen)
    }
    companion object {
        fun parse(json: JsonObject) = ReeTalkInstallRecord(json.n("version").toInt(), json.s("sha256"), json.n("highestSeenVersion").toInt())
    }
}

/** Update state of [spec] (the catalog's pack) against what is installed. */
internal fun reeTalkUpdate(spec: ReeTalkPackSpec, installed: InstalledReeTalk?): Update =
    PackVersions.state(PackVersions.Announced(spec.version, spec.sha256),
        PackVersions.Installed(installed?.version?.takeIf { it > 0 }, installed?.sha256))

/**
 * The media files a ReeTalk folder must hold, exactly: dialogue.json, the audio, and the cover only when
 * `media.cover` is declared. A cover file without a `media.cover` entry, or a declared cover that is missing,
 * is rejected, so packs with and without a cover are both strict.
 */
internal fun reeTalkMediaFiles(dir: File, media: JsonObject): Pair<File, File?> {
    val audio = File(dir, media.obj("audio").s("path"))
    require(audio.name in setOf("audio.wav", "audio.mp3", "audio.m4a") && audio.parentFile == dir && audio.isFile)
    val cover = if(media.has("cover")) File(dir, media.getAsJsonObject("cover").s("path")).also { cover ->
        require(cover.name in setOf("cover.jpg", "cover.png", "cover.webp") && cover.parentFile == dir && cover.isFile)
    } else null
    require(dir.list()?.toSet() == setOf("dialogue.json", audio.name) + listOfNotNull(cover?.name))
    return audio to cover
}

internal class ReeTalkInstaller(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, "reetalk")
    private val transport by lazy { PackInstaller(app) }

    private val stateRoot = File(root, ".state")

    /**
     * The installed version of [spec]'s dialogue — the catalog's or an older/newer one (kept and usable offline
     * until an update succeeds). Compare with [reeTalkUpdate].
     */
    suspend fun installed(spec: ReeTalkPackSpec): InstalledReeTalk? = withContext(Dispatchers.IO) { activeLocked(spec) }

    /**
     * Active content from the record; installs from before the record existed are adopted once. Reads without
     * the install lock (a long download must not block opening other dialogues): the record changes atomically
     * and only after the new folder is complete.
     */
    private fun activeLocked(spec: ReeTalkPackSpec): InstalledReeTalk? {
        path(spec)
        val record = record(spec.id) ?: return adoptLegacy(spec)
        val dir = File(root, "${spec.id}-${record.sha256}")
        if(!dir.isDirectory) return null
        return readContent(dir, spec.copy(version = record.version, sha256 = record.sha256)).copy(sha256 = record.sha256)
    }

    /** Older builds kept only folders `<id>-<sha>`: the valid one with the highest version becomes the record. */
    private fun adoptLegacy(spec: ReeTalkPackSpec): InstalledReeTalk? {
        val pattern = Regex(Regex.escape(spec.id) + "-([a-f0-9]{64})")
        val best = root.listFiles()?.mapNotNull { dir ->
            val sha = pattern.matchEntire(dir.name)?.groupValues?.get(1) ?: return@mapNotNull null
            if(!dir.isDirectory) return@mapNotNull null
            try {
                val json = File(dir, "dialogue.json").takeIf { it.isFile && it.length() in 1..(4L * 1024 * 1024) } ?: return@mapNotNull null
                val version = PackVersions.announced(PackVerifier.strictJson(json.readBytes(), 4 * 1024 * 1024), "contentVersionCode").version
                    ?: return@mapNotNull null
                readContent(dir, spec.copy(version = version, sha256 = sha)).copy(sha256 = sha)
            } catch(_: Exception) { null }
        }?.maxByOrNull { it.version } ?: return null
        saveRecord(spec.id, ReeTalkInstallRecord(best.version, best.sha256!!, best.version))
        return best
    }

    private fun record(id: String): ReeTalkInstallRecord? {
        val file = File(stateRoot, "$id.json")
        if(!file.isFile) return null
        return try { ReeTalkInstallRecord.parse(PackVerifier.strictJson(file.readBytes(), 4096)) } catch(_: Exception) { null }
    }

    /** Atomic: a temp file renamed over the record, so an interruption leaves the old or the new record. */
    private fun saveRecord(id: String, record: ReeTalkInstallRecord) {
        check(stateRoot.isDirectory || stateRoot.mkdirs())
        val temp = File(stateRoot, ".$id.${java.util.UUID.randomUUID()}.tmp")
        try {
            java.io.FileOutputStream(temp).use { out -> out.write(record.toJson().toString().toByteArray()); out.fd.sync() }
            check(temp.renameTo(File(stateRoot, "$id.json"))) { "Could not save the dialogue version" }
        } finally { temp.delete() }
    }

    /** Folders of replaced versions (an id with a record, a different sha) are removed under the lock. */
    private fun removeReplaced() {
        root.listFiles()?.forEach { dir ->
            val match = FOLDER.matchEntire(dir.name) ?: return@forEach
            val record = record(match.groupValues[1]) ?: return@forEach
            if(record.sha256 != match.groupValues[2]) dir.deleteRecursively()
        }
    }

    suspend fun install(spec: ReeTalkPackSpec, allowed: () -> Boolean,
        progress: suspend (String, Long, Long) -> Unit): InstalledReeTalk = lock.withLock { withContext(Dispatchers.IO) {
        check(allowed()) { "Premium required" }
        val active = path(spec)
        check(root.isDirectory || root.mkdirs())
        val current = try { activeLocked(spec) } catch(_: Exception) { null }
        val record = record(spec.id)
        if(current != null && current.sha256 == spec.sha256 && current.version == spec.version) return@withContext current
        // Same version with other bytes, an older pack, or one below the highest ever installed: refused, the
        // installed version stays.
        // A damaged folder of exactly this pack may be downloaded again (repair).
        val repair = current == null && record != null && record.version == spec.version && record.sha256 == spec.sha256
        val installedNow = when {
            current != null -> PackVersions.Installed(current.version, current.sha256)
            record != null && !repair -> PackVersions.Installed(record.version, record.sha256)
            else -> PackVersions.Installed(null, null)
        }
        PackVersions.requireInstallable(spec.version, spec.sha256, installedNow, record?.highestSeen)
        removeReplaced()
        if(active.exists()) check(active.deleteRecursively()) { "Could not repair the incomplete installation" }
        require(root.usableSpace > spec.bytes * 3 + 32L * 1024 * 1024)
        // Any abandoned staging directory is private and can be removed under the installer lock.
        root.listFiles()?.filter { it.name.startsWith(".stage-") }?.forEach { it.deleteRecursively() }
        val stage = File(root, ".stage-${java.util.UUID.randomUUID()}").apply { check(mkdir()) }
        try {
            val pack = File(stage, "download.part")
            progress("download", 0, spec.bytes)
            transport.download(spec.url, pack, spec.bytes, setOf("github.com", "raw.githubusercontent.com", "dl.reedance.ir")) { received, _ ->
                check(allowed()); progress("download", received, spec.bytes)
            }
            require(pack.length() == spec.bytes && transport.hash(pack) == spec.sha256) { "Package hash/length mismatch" }
            val payload = JsonObject().apply { add("package", JsonObject().apply { addProperty("encryptionKeyId", "enc-main") }) }
            val zip = File(stage, "authenticated.zip")
            progress("decrypt", 0, 0)
            // Studio encrypts every pack with its one fixed key (StudioEmbeddedKeys), in every build type.
            transport.decrypt(pack, zip, payload)
            progress("validate", 0, 0)
            val output = File(stage, "content")
            StrictPackZip.extract(zip, output, reeTalk = true)
            val result = readContent(output, spec)
            verifyMedia(result)
            currentCoroutineContext().ensureActive()
            check(allowed()) { "Premium required" }
            withContext(NonCancellable) {
                check(output.renameTo(active)) { "Could not activate dialogue" }
                // The record switches only now; until then the previous version stays the active one.
                try {
                    saveRecord(spec.id, ReeTalkInstallRecord(spec.version, spec.sha256, maxOf(spec.version, record?.highestSeen ?: 0)))
                } catch(e: Exception) { active.deleteRecursively(); throw e }
            }
            InstalledReeTalk(result.dialogue, File(active, result.audio.name), result.cover?.let { File(active, it.name) }, spec.sha256)
        } finally { withContext(NonCancellable) { stage.deleteRecursively() } }
    } }

    private fun path(spec: ReeTalkPackSpec): File {
        require(spec.id.matches(Regex("[a-z]{2}-t[0-9]{2}-s[0-9]{2}")))
        require(spec.sha256.matches(Regex("[a-f0-9]{64}")) && spec.bytes in 1..268435456L && spec.version > 0)
        return File(root, "${spec.id}-${spec.sha256}")
    }

    private fun readContent(dir: File, spec: ReeTalkPackSpec): InstalledReeTalk {
        val json = File(dir, "dialogue.json")
        require(json.isFile && json.length() in 1..(4L * 1024 * 1024))
        val d = PackVerifier.strictJson(json.readBytes(), 4 * 1024 * 1024)
        validateReeTalk(d, spec)
        val (audio, cover) = reeTalkMediaFiles(dir, d.obj("media"))
        return InstalledReeTalk(d, audio, cover)
    }

    private suspend fun verifyMedia(installed: InstalledReeTalk) {
        val media = installed.dialogue.obj("media")
        for((kind, file) in listOfNotNull("audio" to installed.audio, installed.cover?.let { "cover" to it })) {
            val meta = media.obj(kind)
            val mime = mapOf("wav" to "audio/wav", "mp3" to "audio/mpeg", "m4a" to "audio/mp4",
                "jpg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp")
            require(meta.s("mimeType") == mime[file.extension] && transport.hash(file) == meta.s("sha256"))
        }
        installed.cover?.let { cover ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(cover.path, options)
            require(options.outWidth in 1..4096 && options.outHeight in 1..4096 && options.outMimeType == media.obj("cover").s("mimeType"))
        }
        val head = ByteArray(12).also { bytes ->
            java.io.DataInputStream(installed.audio.inputStream()).use { it.readFully(bytes) }
        }
        val magic = head.toString(Charsets.ISO_8859_1)
        require(when(installed.audio.extension) {
            "wav" -> magic.startsWith("RIFF") && magic.substring(8) == "WAVE"
            "m4a" -> magic.substring(4, 8) == "ftyp"
            "mp3" -> magic.startsWith("ID3") || ((head[0].toInt() and 255) == 255 && (head[1].toInt() and 224) == 224)
            else -> false
        })
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(installed.audio.path)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            require(duration != null && duration > 0 && abs(duration - media.obj("audio").n("durationMs")) <= 1000)
        } finally { retriever.release() }
    }

    companion object {
        private val lock = Mutex()
        private val FOLDER = Regex("([a-z]{2}-t[0-9]{2}-s[0-9]{2})-([a-f0-9]{64})")
    }
}

internal fun validateReeTalk(d: JsonObject, spec: ReeTalkPackSpec) {
    require(d.s("contentType") == "reetalk" && d.n("schemaVersion") == 1L && d.n("contentVersionCode") == spec.version.toLong())
    require(d.s("dialogueId") == spec.id && d.s("categoryId") == spec.categoryId && d.s("targetLanguage") == spec.language)
    require(d.s("locale").startsWith("${spec.language}-") && d.s("level") in setOf("A1", "A2", "B1", "B2", "C1", "C2"))
    fun localized(v: JsonObject) { require(v.s("fa").isNotBlank() && v.s("en").isNotBlank()) }
    localized(d.obj("title")); localized(d.obj("objective"))
    val speakers = d.a("speakers")
    val speakerIds = speakers.map { it.s("id") }.toSet()
    require(speakers.size == 2 && speakerIds.size == 2 && speakerIds.none { it.isBlank() })
    require(speakers.all { it.s("name").isNotBlank() && it.s("gender") in setOf("woman", "man") })
    val duration = d.obj("media").obj("audio").n("durationMs")
    require(duration in 1..86400000)
    val turns = d.a("turns")
    val ids = turns.map { it.s("id") }.toSet()
    require(turns.size in 8..120 && ids.size == turns.size && ids.none { it.isBlank() })
    require(speakerIds.all { id -> turns.count { it.s("speakerId") == id } >= 4 })
    var end = 0L
    for(t in turns) {
        val start = t.n("startMs", -1)
        require(t.s("speakerId") in speakerIds && start in end until duration)
        end = t.n("endMs"); require(end in (start + 1)..duration)
        localized(t.obj("translation"))
        val tokens = t.a("tokens"); require(tokens.size in 1..200 && tokens.all { it.s("surface").isNotBlank() })
        require(tokens.joinToString(" ") { it.s("surface") } == t.s("text"))
        tokens.forEach { localized(it.obj("gloss")) }
    }
    val learning = d.obj("learning")
    for(section in listOf("words", "grammar", "phrases", "questions")) {
        val items = learning.a(section)
        require(items.size in 1..500 && items.map { it.s("id") }.toSet().size == items.size && items.none { it.s("id").isBlank() })
        for(item in items) {
            if(section != "questions") validateReeTalkEvidence(item, ids)
            when(section) {
                "questions" -> {
                    localized(item.obj("prompt")); localized(item.obj("explanation"))
                    val options = item.a("options"); val optionIds = options.map { it.s("id") }.toSet()
                    require(item.s("type") == "multiple_choice" && item.s("stage") in setOf("gist", "detail", "review"))
                    require(options.size in 2..6 && optionIds.size == options.size && optionIds.none { it.isBlank() } && item.s("correctOptionId") in optionIds)
                    options.forEach { localized(it.obj("text")) }
                    val evidence = item.getAsJsonArray("evidenceTurnIds")
                    require(evidence.size() > 0 && evidence.all { it.asString in ids })
                }
                else -> {
                    val example = item.obj("example"); require(example.s("text").isNotBlank()); localized(example.obj("translation"))
                    if(section == "grammar") {
                        for(key in listOf("title", "explanation", "takeaway")) localized(item.obj(key))
                        val tables = item.a("tables"); require(tables.isNotEmpty())
                        tables.forEach { table ->
                            localized(table.obj("title"))
                            val columns = table.a("columns"); columns.forEach(::localized)
                            val rows = table.getAsJsonArray("rows")
                            require(columns.size in 1..12 && rows.size() in 1..200)
                            rows.forEach { row ->
                                require(row.asJsonArray.size() == columns.size)
                                row.asJsonArray.forEach { cell ->
                                    val obj = cell.asJsonObject
                                    if(obj.has("text")) require(obj.s("text").isNotBlank()) else localized(obj)
                                }
                            }
                        }
                    } else {
                        require(item.s("text").isNotBlank()); localized(item.obj("meaning"))
                        val pronunciation = item.obj("pronunciation")
                        require(pronunciation.s("ipa").isNotBlank() && pronunciation.s("faReading").isNotBlank())
                        if(section == "phrases") localized(item.obj("context"))
                    }
                }
            }
        }
    }
}

internal fun validateReeTalkEvidence(item: JsonObject, turnIds: Set<String>) {
    if(!item.has("evidenceTurnIds")) return
    val evidence = item.get("evidenceTurnIds")
    require(evidence != null && evidence.isJsonArray)
    val ids = evidence.asJsonArray.map {
        require(it.isJsonPrimitive && it.asJsonPrimitive.isString)
        it.asString
    }
    require(ids.isNotEmpty() && ids.distinct().size == ids.size && ids.all { it in turnIds })
}
