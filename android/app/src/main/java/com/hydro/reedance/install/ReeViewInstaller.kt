package com.hydro.reedance.install

import android.content.Context
import android.media.MediaMetadataRetriever
import com.google.gson.JsonObject
import com.hydro.reedance.contract.PackVerifier
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.CATALOG_MISMATCH
import com.hydro.reedance.domain.PackAccessReader
import com.hydro.reedance.domain.catalogAccessProblem
import com.hydro.reedance.domain.reeViewAccessKey
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The bundled `assets/reeview_catalog.json` (REEVIEW_ANDROID_FA.md §8.1): empty in release; a debug build may ship
 * `src/debug/assets/reeview_catalog.json` for testing on a device. Read once per process.
 */
internal object ReeViewCatalogAsset {
    @Volatile private var cached: List<ReeViewFilm>? = null
    fun films(context: Context): List<ReeViewFilm> = cached ?: try {
        val json = context.applicationContext.assets.open("reeview_catalog.json").bufferedReader().use { com.google.gson.JsonParser.parseReader(it).asJsonObject }
        if(json.n("schemaVersion") == 1L) json.a("films").mapNotNull { ReeViewCatalog.film(it) } else emptyList()
    } catch(_: Exception) { emptyList() }.also { cached = it }
}

/**
 * Film packs under `filesDir/reeview`: active folder `<movieId>-<sha256>`, record `.state/<movieId>.json`
 * (`{version, sha256, highestSeenVersion}`, [ReeViewInstallRecord]), never a rollback, atomic switch. Removing a film keeps
 * the record (so no older pack can come back) and marks it removed.
 */
/**
 * One installed pack's state file: the active [version]/[sha256] (folder `<id>-<sha256>`) and the [highestSeen]
 * version, so an older pack is never installed again (no rollback), even if the catalog lists it.
 */
internal data class ReeViewInstallRecord(val version: Int, val sha256: String, val highestSeen: Int) {
    init { require(version in 1..Int.MAX_VALUE && highestSeen >= version && sha256.matches(PackVersions.SHA256)) }
    fun toJson() = JsonObject().apply {
        addProperty("version", version); addProperty("sha256", sha256); addProperty("highestSeenVersion", highestSeen)
    }
    companion object {
        fun parse(json: JsonObject) = ReeViewInstallRecord(json.n("version").toInt(), json.s("sha256"), json.n("highestSeenVersion").toInt())
    }
}

internal class ReeViewInstaller(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, "reeview")
    private val stateRoot = File(root, ".state")
    private val transport by lazy { PackInstaller(app) }
    private val validator by lazy {
        ReeViewValidation.validator(app.assets.open("reeview.schema.json").bufferedReader().use { it.readText() })
    }

    /** The active film for [movieId], or null when none is installed (or its folder is gone). Reads without the lock. */
    suspend fun installed(movieId: String): InstalledReeView? = withContext(Dispatchers.IO) {
        if(!ReeViewValidation.validMovieId(movieId)) return@withContext null
        try { activeLocked(movieId) } catch(_: Exception) { null }
    }

    private fun activeLocked(movieId: String): InstalledReeView? {
        val record = record(movieId)?.takeUnless { it.removed } ?: return null
        val dir = File(root, "$movieId-${record.sha256}")
        if(!dir.isDirectory) return null
        cache[dir.path]?.let { return it }
        val spec = ReeViewPackSpec(movieId, movieId.substringBefore('-'), "", 1, record.sha256, record.version)
        return readContent(dir, spec).copy(sha256 = record.sha256).also { cache[dir.path] = it }
    }

    private data class Record(val version: Int, val sha256: String, val highestSeen: Int, val removed: Boolean) {
        fun toJson() = ReeViewInstallRecord(version, sha256, highestSeen).toJson().apply { if(removed) addProperty("removed", true) }
    }

    private fun record(movieId: String): Record? {
        val file = File(stateRoot, "$movieId.json")
        if(!file.isFile) return null
        return try {
            val json = PackVerifier.strictJson(file.readBytes(), 4096)
            val base = ReeViewInstallRecord.parse(json)
            Record(base.version, base.sha256, base.highestSeen, json.get("removed")?.asBoolean == true)
        } catch(_: Exception) { null }
    }

    /** Atomic: a temp file renamed over the record. */
    private fun saveRecord(movieId: String, record: Record) {
        check(stateRoot.isDirectory || stateRoot.mkdirs())
        val temp = File(stateRoot, ".$movieId.${java.util.UUID.randomUUID()}.tmp")
        try {
            java.io.FileOutputStream(temp).use { out -> out.write(record.toJson().toString().toByteArray()); out.fd.sync() }
            check(temp.renameTo(File(stateRoot, "$movieId.json"))) { "Could not save the film version" }
        } finally { temp.delete() }
    }

    /** Folders of replaced or removed versions are deleted under the lock. */
    private fun removeReplaced() {
        root.listFiles()?.forEach { dir ->
            val match = FOLDER.matchEntire(dir.name) ?: return@forEach
            val record = record(match.groupValues[1]) ?: return@forEach
            if(record.removed || record.sha256 != match.groupValues[2]) { cache.remove(dir.path); dir.deleteRecursively() }
        }
    }

    suspend fun install(spec: ReeViewPackSpec, allowed: () -> Boolean,
        progress: suspend (String, Long, Long) -> Unit): InstalledReeView = lock.withLock { withContext(Dispatchers.IO) {
        check(allowed()) { "Premium required" }
        checkSpec(spec)
        check(root.isDirectory || root.mkdirs())
        val current = try { activeLocked(spec.movieId) } catch(_: Exception) { null }
        val record = record(spec.movieId)
        if(current != null && spec.sha256 != null && current.sha256 == spec.sha256 && current.version == spec.version) return@withContext current
        // What is on the device for [version]/[sha]. Downloading the same pack again is allowed when its folder is gone
        // or the film was removed (repair).
        fun installedNow(version: Int, sha: String?): PackVersions.Installed {
            val repair = current == null && record != null && record.version == version && record.sha256 == sha
            return when {
                current != null -> PackVersions.Installed(current.version, current.sha256)
                record != null && !repair && !record.removed -> PackVersions.Installed(record.version, record.sha256)
                else -> PackVersions.Installed(null, null)
            }
        }
        // A pinned version is checked before the download too (no wasted download); a removed film keeps its highest
        // version, so an older pack is still refused (no rollback).
        spec.version?.let { PackVersions.requireInstallable(it, spec.sha256, installedNow(it, spec.sha256), record?.highestSeen) }
        removeReplaced()
        // The announced size is approximate or unknown (0): an unknown film is reckoned at 64 MiB for the space check.
        val expected = spec.bytes.takeIf { it > 0 } ?: (64L * 1024 * 1024)
        require(root.usableSpace > expected * 3 + 32L * 1024 * 1024) { "فضای کافی روی گوشی نیست / Not enough free space" }
        root.listFiles()?.filter { it.name.startsWith(".stage-") }?.forEach { it.deleteRecursively() }
        val stage = File(root, ".stage-${java.util.UUID.randomUUID()}").apply { check(mkdir()) }
        try {
            val pack = File(stage, "download.part")
            progress("download", 0, expected)
            // Capped at the contract's 256 MiB; the progress uses the server's length. The SHA-256 pins the file.
            transport.download(spec.url, pack, ReeViewCatalog.MAX_BYTES, setOf("github.com", "raw.githubusercontent.com", "dl.reedance.ir")) { received, total ->
                check(allowed()); progress("download", received, if(total in 1 until ReeViewCatalog.MAX_BYTES) total else expected)
            }
            val sha = transport.hash(pack)
            require(spec.sha256 == null || sha == spec.sha256) {
                "فایل روی سرور با هش کاتالوگ یکی نیست؛ بسته عوض شده / The file on the server does not match the catalog hash"
            }
            // The same file is already installed: nothing to do.
            if(current != null && current.sha256 == sha) return@withContext current
            val payload = JsonObject().apply { add("package", JsonObject().apply { addProperty("encryptionKeyId", "enc-main") }) }
            val zip = File(stage, "authenticated.zip")
            progress("decrypt", 0, 0)
            try { transport.decrypt(pack, zip, payload) }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(e: Exception) {
                throw IllegalArgumentException("فایل دانلودشده بستهٔ سالم ری‌دنس نیست؛ فایل روی سرور رو بررسی کن / " +
                    "The downloaded file is not a valid Reedance pack; check the file on the server", e)
            }
            pack.delete()
            progress("validate", 0, 0)
            val output = File(stage, "content")
            StrictPackZip.extract(zip, output, reeView = true)
            zip.delete()
            val result = readContent(output, spec)
            // Whole-pack access (PREMIUM_ACCESS_ANDROID_FA.md §4.1–4.2): the pack's own tier, equal to the catalog's.
            val tier = PackAccessReader.read(result.film)
            catalogAccessProblem(tier, spec.catalogAccess)?.let { problem ->
                android.util.Log.w("ReeViewInstaller", "${spec.movieId}: $problem")
                throw IllegalArgumentException(CATALOG_MISMATCH)
            }
            // The pack's own version (RV1 already matched a pinned one): never below what is installed or was seen.
            val version = result.version
            PackVersions.requireInstallable(version, sha, installedNow(version, sha), record?.highestSeen)
            verifyMedia(result)
            val active = File(root, "${spec.movieId}-$sha")
            if(active.exists()) check(active.deleteRecursively()) { "Could not repair the incomplete installation" }
            currentCoroutineContext().ensureActive()
            check(allowed()) { "Premium required" }
            withContext(NonCancellable) {
                check(output.renameTo(active)) { "Could not activate the film" }
                try {
                    saveRecord(spec.movieId, Record(version, sha, maxOf(version, record?.highestSeen ?: 0), false))
                } catch(e: Exception) { active.deleteRecursively(); throw e }
                ContentAccessStore.get(app).put(reeViewAccessKey(spec.movieId), tier, version.toLong(), sha)
                removeReplaced()
            }
            InstalledReeView(result.film, active, result.clips.mapValues { File(active, it.value.name) }, sha)
                .also { cache[active.path] = it }
        } finally { withContext(NonCancellable) { stage.deleteRecursively() } }
    } }

    /**
     * «حذف بسته»: deletes the active folder, keeps the record (marked removed) so the no-rollback rule still holds.
     * Progress, Leitner cards and bookmarks are not touched.
     */
    suspend fun remove(movieId: String) = lock.withLock { withContext(Dispatchers.IO + NonCancellable) {
        val record = record(movieId) ?: return@withContext
        saveRecord(movieId, record.copy(removed = true))
        ContentAccessStore.get(app).remove(reeViewAccessKey(movieId))
        removeReplaced()
    } }

    private fun checkSpec(spec: ReeViewPackSpec) {
        require(ReeViewValidation.validMovieId(spec.movieId) && spec.language == spec.movieId.substringBefore('-'))
        require((spec.sha256 == null || spec.sha256.matches(PackVersions.SHA256)) && spec.bytes in 0..268435456L &&
            (spec.version == null || spec.version > 0))
    }

    /** §5.1: strict JSON, schema, RV1..RV11, then the exact file set (RV12). */
    private fun readContent(dir: File, spec: ReeViewPackSpec): InstalledReeView {
        val json = File(dir, "reeview.json")
        require(json.isFile && json.length() in 1..ReeViewValidation.MAX_JSON.toLong())
        val film = PackVerifier.strictJson(json.readBytes(), ReeViewValidation.MAX_JSON)
        ReeViewValidation.schema(validator, film)
        ReeViewValidation.semantics(film, spec)
        return InstalledReeView(film, dir, ReeViewValidation.mediaFiles(dir, film))
    }

    /** §6.2 for every clip: mime, magic and sha256 first (cheap), then tracks, size and duration. */
    private suspend fun verifyMedia(installed: InstalledReeView) {
        for(card in installed.film.a("cards")) {
            currentCoroutineContext().ensureActive()
            val id = card.s("id")
            val clip = card.obj("clip")
            val file = installed.clips.getValue(id)
            ReeViewValidation.checkClipFile(id, clip, file, transport.hash(file))
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.path)
                ReeViewValidation.checkClipMetadata(id, clip,
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO),
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO),
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION))
            } catch(e: IllegalArgumentException) { throw e
            } catch(e: Exception) { throw IllegalArgumentException(ReeViewValidation.damaged(id), e)
            } finally { retriever.release() }
        }
    }

    companion object {
        private val lock = Mutex()
        private val FOLDER = Regex("((?:en|es|ko|tr|de|fr|ru)-[a-z0-9]+(?:-[a-z0-9]+)*)-([a-f0-9]{64})")
        /** Parsed films by folder (a folder's content never changes: a new version is a new folder). */
        private val cache = ConcurrentHashMap<String, InstalledReeView>()
    }
}
