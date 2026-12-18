package com.hydro.reedance.install

import android.content.Context
import android.media.MediaMetadataRetriever
import com.google.gson.JsonObject
import com.hydro.reedance.contract.PackVerifier
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.CATALOG_MISMATCH
import com.hydro.reedance.domain.InstalledMedia
import com.hydro.reedance.domain.MediaGroup
import com.hydro.reedance.domain.OffloadRecord
import com.hydro.reedance.domain.PackKind
import com.hydro.reedance.domain.PackMediaPlan
import com.hydro.reedance.domain.RestorePlan
import com.hydro.reedance.domain.reconcileOffload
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
 * Film packs under `filesDir/reeview`: active folder `<movieId>-v000003` (the version, canonically padded), record
 * `.state/<movieId>.json` (`{version, highestSeenVersion}`, [ReeViewInstallRecord]), never a rollback, atomic switch.
 * Removing a film keeps the record (so no older pack can come back) and marks it removed. Packs are deterministic
 * (Studio 1.0.72): the version alone identifies one, so no hash is kept.
 */
/**
 * One installed pack's state file: the active [version] and the [highestSeen] version, so an older pack is never
 * installed again (no rollback), even if the catalog lists it.
 */
internal data class ReeViewInstallRecord(val version: Int, val highestSeen: Int) {
    init { require(version in 1..Int.MAX_VALUE && highestSeen >= version) }
    fun toJson() = JsonObject().apply { addProperty("version", version); addProperty("highestSeenVersion", highestSeen) }
    companion object {
        fun parse(json: JsonObject) = ReeViewInstallRecord(json.n("version").toInt(), json.n("highestSeenVersion").toInt())
        /** The active folder of [movieId] at [version]: `<movieId>-v000003`. */
        fun folder(movieId: String, version: Int) = "$movieId-v" + version.toString().padStart(6, '0')
    }
}

internal class ReeViewInstaller(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, "reeview")
    private val stateRoot = File(root, ".state")
    private val transport by lazy { PackInstaller(app) }
    private val offload = MediaOffloadStore.get(app)
    private val stamps = RemoteStampStore.get(app)

    /**
     * Whether the host now serves another pack for [spec]'s film than the installed one ([RemoteStamps.changed]); null when
     * the film is not installed or the host cannot be asked. A HEAD request: nothing is downloaded.
     */
    suspend fun hostChanged(spec: ReeViewPackSpec): Boolean? {
        if(installed(spec.movieId) == null) return null
        return RemoteStamps.changed(stamps.get(reeViewAccessKey(spec.movieId)), transport.probe(spec.url, HOSTS))
    }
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
        val dir = activeDir(movieId, record.version)
        if(!dir.isDirectory) return null
        cache[dir.path]?.let { return it }
        val spec = ReeViewPackSpec(movieId, movieId.substringBefore('-'), "", 1)
        return readContent(dir, spec, clipsRemoved(movieId, record.version))
            .also { require(it.version == record.version) { ReeViewValidation.RV1 }; cache[dir.path] = it }
    }

    private fun activeDir(movieId: String, version: Int) = File(root, ReeViewInstallRecord.folder(movieId, version))

    /** Whether the installed film's clips were removed (media offload); the update button then offers them back. */
    fun clipsRemoved(movieId: String, version: Int) =
        offload.record(reeViewAccessKey(movieId))?.let { it.version == version && MediaGroup.CLIPS in it.removed } == true

    // ---- Media offload (MEDIA_OFFLOAD_ANDROID_FA.md): a film's clips may go and come back; its text always stays. ----

    /** «حذف ویدئوها» (§7.1): the record first, then the clips, under the lock. Returns the bytes freed. */
    suspend fun removeClips(movieId: String): Long = lock.withLock { withContext(Dispatchers.IO + NonCancellable) {
        val record = record(movieId)?.takeUnless { it.removed } ?: return@withContext 0L
        val dir = activeDir(movieId, record.version)
        if(!dir.isDirectory) return@withContext 0L
        val files = PackMediaPlan.removable(PackKind.REEVIEW, filmJson(dir))
        val key = reeViewAccessKey(movieId)
        val previous = offload.record(key)?.takeIf { it.version == record.version }
        val freed = files.sumOf { File(dir, it.path).takeIf { file -> file.isFile }?.length() ?: 0L }
        offload.put(key, OffloadRecord(record.version, listOf(MediaGroup.CLIPS), System.currentTimeMillis(), (previous?.freedBytes ?: 0L) + freed))
        files.forEach { File(dir, it.path).delete() }
        cache.remove(dir.path)
        freed
    } }

    /**
     * «دانلود ویدئوها» (§7.2): the same pack again (the installed version: one version is always the same bytes), its
     * reeview.json byte for byte the installed one and every clip checked against it, then only the clips are copied in;
     * the record is cleared last. A newer pack in the catalog is a normal [install] instead (the screens offer
     * «به‌روزرسانی»), so it never starts a download here.
     */
    suspend fun restoreClips(spec: ReeViewPackSpec, allowed: () -> Boolean,
        progress: suspend (String, Long, Long) -> Unit): InstalledReeView = lock.withLock { withContext(Dispatchers.IO) {
        check(allowed()) { "Premium required" }
        checkSpec(spec)
        val record = record(spec.movieId)?.takeUnless { it.removed } ?: error("Film not installed")
        val active = activeDir(spec.movieId, record.version)
        check(active.isDirectory) { "Film not installed" }
        val key = reeViewAccessKey(spec.movieId)
        val removed = offload.record(key)?.takeIf { it.version == record.version }
        val film = filmJson(active)
        fun plan(version: Int) = PackMediaPlan.planMediaRestore(PackKind.REEVIEW, film,
            InstalledMedia(record.version, removed?.removed.orEmpty()), version)
        // Only the installed version is restored; whether anything was removed is known before the download.
        when(plan(record.version)) {
            is RestorePlan.RestoreMedia -> Unit
            RestorePlan.NothingRemoved -> return@withContext activeLocked(spec.movieId) ?: error("Film not installed")
            else -> throw MediaRestoreException(MediaRestoreException.Reason.MISMATCH)
        }
        val expected = spec.bytes.takeIf { it > 0 } ?: (64L * 1024 * 1024)
        val needed = expected * 2 + (removed?.freedBytes ?: 0L) + 32L * 1024 * 1024
        if(root.usableSpace <= needed) throw MediaRestoreException(MediaRestoreException.Reason.NO_SPACE, needed)
        root.listFiles()?.filter { it.name.startsWith(".stage-") }?.forEach { it.deleteRecursively() }
        val stage = File(root, ".stage-restore-${java.util.UUID.randomUUID()}").apply { check(mkdir()) }
        try {
            val pack = File(stage, "download.part")
            progress("download", 0, expected)
            transport.download(spec.url, pack, ReeViewCatalog.MAX_BYTES, HOSTS) { received, total ->
                check(allowed()); progress("download", received, if(total in 1 until ReeViewCatalog.MAX_BYTES) total else expected)
            }
            val zip = File(stage, "authenticated.zip")
            progress("decrypt", 0, 0)
            transport.decrypt(pack, zip)
            pack.delete()
            progress("validate", 0, 0)
            val output = File(stage, "content")
            StrictPackZip.extract(zip, output, reeView = true)
            zip.delete()
            val result = readContent(output, spec)
            val files = when(val decided = plan(result.version)) {
                is RestorePlan.RestoreMedia -> decided.files
                RestorePlan.NothingRemoved -> return@withContext activeLocked(spec.movieId) ?: error("Film not installed")
                else -> throw MediaRestoreException(MediaRestoreException.Reason.MISMATCH)
            }
            if(transport.hash(File(output, "reeview.json")) != transport.hash(File(active, "reeview.json")))
                throw MediaRestoreException(MediaRestoreException.Reason.MISMATCH)
            verifyMedia(result)
            files.forEach { if(transport.hash(File(output, it.path)) != it.sha256) throw MediaRestoreException(MediaRestoreException.Reason.MISMATCH) }
            currentCoroutineContext().ensureActive()
            check(allowed()) { "Premium required" }
            withContext(NonCancellable) {
                for(file in files) {
                    val part = File(active, "${file.path}.part")
                    File(output, file.path).copyTo(part, overwrite = true)
                    java.io.FileOutputStream(part, true).use { it.fd.sync() }
                    check(part.renameTo(File(active, file.path)))
                }
                offload.clear(key) // files first, then the record (§4.2)
                cache.remove(active.path)
            }
            activeLocked(spec.movieId) ?: error("Film not installed")
        } finally { withContext(NonCancellable) { stage.deleteRecursively() } }
    } }

    private fun filmJson(dir: File): JsonObject {
        val json = File(dir, "reeview.json")
        require(json.isFile && json.length() in 1..ReeViewValidation.MAX_JSON.toLong())
        return PackVerifier.strictJson(json.readBytes(), ReeViewValidation.MAX_JSON)
    }

    /** §4.3 at start-up for every installed film (the song packs do it in [PackInstaller.recover]). */
    suspend fun reconcileMedia() = lock.withLock { withContext(Dispatchers.IO) {
        val active = mutableSetOf<String>()
        stateRoot.listFiles()?.filter { it.name.endsWith(".json") && !it.name.startsWith(".") }?.forEach { file ->
            val movieId = file.name.removeSuffix(".json")
            try {
                val record = record(movieId)?.takeUnless { it.removed } ?: return@forEach
                val dir = activeDir(movieId, record.version)
                if(!dir.isDirectory) return@forEach
                val key = reeViewAccessKey(movieId)
                active += key
                dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
                val result = reconcileOffload(PackKind.REEVIEW, filmJson(dir), record.version, offload.record(key),
                    exists = { File(dir, it).isFile }, hashOk = { sha256Of(File(dir, it.path)) == it.sha256 }, now = System.currentTimeMillis())
                if(result.record != null) offload.put(key, result.record)
                result.delete.forEach { File(dir, it).delete() }
                if(result.record == null) offload.clear(key)
                cache.remove(dir.path)
            } catch(cancelled: CancellationException) { throw cancelled } catch(e: Exception) { android.util.Log.w("ReeViewInstaller", "reconcile $movieId: ${e.message}") }
        }
        offload.changes.value.items.keys.filter { it.startsWith("reeview:") && it !in active }.forEach(offload::clear)
    } }

    private fun sha256Of(file: File): String = java.security.MessageDigest.getInstance("SHA-256").let { digest ->
        file.inputStream().use { input -> val buffer = ByteArray(65536); while(true) { val n = input.read(buffer); if(n < 0) break; digest.update(buffer, 0, n) } }
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    private data class Record(val version: Int, val highestSeen: Int, val removed: Boolean) {
        fun toJson() = ReeViewInstallRecord(version, highestSeen).toJson().apply { if(removed) addProperty("removed", true) }
    }

    private fun record(movieId: String): Record? {
        val file = File(stateRoot, "$movieId.json")
        if(!file.isFile) return null
        return try {
            val json = PackVerifier.strictJson(file.readBytes(), 4096)
            val base = ReeViewInstallRecord.parse(json)
            Record(base.version, base.highestSeen, json.get("removed")?.asBoolean == true)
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
            if(record.removed || record.version.toLong() != match.groupValues[2].toLong()) { cache.remove(dir.path); dir.deleteRecursively() }
        }
    }

    suspend fun install(spec: ReeViewPackSpec, allowed: () -> Boolean,
        progress: suspend (String, Long, Long) -> Unit): InstalledReeView = lock.withLock { withContext(Dispatchers.IO) {
        check(allowed()) { "Premium required" }
        checkSpec(spec)
        check(root.isDirectory || root.mkdirs())
        val current = try { activeLocked(spec.movieId) } catch(_: Exception) { null }
        val record = record(spec.movieId)
        removeReplaced()
        // The announced size is approximate or unknown (0): an unknown film is reckoned at 64 MiB for the space check.
        val expected = spec.bytes.takeIf { it > 0 } ?: (64L * 1024 * 1024)
        require(root.usableSpace > expected * 3 + 32L * 1024 * 1024) { "فضای کافی روی گوشی نیست / Not enough free space" }
        root.listFiles()?.filter { it.name.startsWith(".stage-") }?.forEach { it.deleteRecursively() }
        val stage = File(root, ".stage-${java.util.UUID.randomUUID()}").apply { check(mkdir()) }
        try {
            val pack = File(stage, "download.part")
            progress("download", 0, expected)
            // Capped at the contract's 256 MiB; the progress uses the server's length. AES-GCM authenticates every byte.
            val stamp = transport.download(spec.url, pack, ReeViewCatalog.MAX_BYTES, HOSTS) { received, total ->
                check(allowed()); progress("download", received, if(total in 1 until ReeViewCatalog.MAX_BYTES) total else expected)
            }
            val zip = File(stage, "authenticated.zip")
            progress("decrypt", 0, 0)
            try { transport.decrypt(pack, zip) }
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
            // The pack's own version: the installed one again is «already up to date» (the host still serves it); otherwise
            // never below what is installed or was seen. A removed film keeps its highest version, so an older pack is still
            // refused (no rollback) while the same version may come back (repair).
            val version = result.version
            if(current != null && version == current.version) { stamps.put(reeViewAccessKey(spec.movieId), stamp); return@withContext current }
            PackVersions.requireInstallable(version, current?.version, record?.highestSeen)
            verifyMedia(result)
            val active = activeDir(spec.movieId, version)
            if(active.exists()) check(active.deleteRecursively()) { "Could not repair the incomplete installation" }
            currentCoroutineContext().ensureActive()
            check(allowed()) { "Premium required" }
            withContext(NonCancellable) {
                check(output.renameTo(active)) { "Could not activate the film" }
                try {
                    saveRecord(spec.movieId, Record(version, maxOf(version, record?.highestSeen ?: 0), false))
                } catch(e: Exception) { active.deleteRecursively(); throw e }
                ContentAccessStore.get(app).put(reeViewAccessKey(spec.movieId), tier, version.toLong())
                offload.clear(reeViewAccessKey(spec.movieId)) // a new install is complete (§7.3)
                stamps.put(reeViewAccessKey(spec.movieId), stamp) // what the host served: the next update check compares with it
                removeReplaced()
            }
            InstalledReeView(result.film, active, result.clips.mapValues { File(active, it.value.name) })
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
        offload.clear(reeViewAccessKey(movieId))
        stamps.remove(reeViewAccessKey(movieId))
        removeReplaced()
    } }

    private fun checkSpec(spec: ReeViewPackSpec) {
        require(ReeViewValidation.validMovieId(spec.movieId) && spec.language == spec.movieId.substringBefore('-'))
        require(spec.bytes in 0..268435456L)
    }

    /** §5.1: strict JSON, schema, RV1..RV11, then the exact file set (RV12). */
    private fun readContent(dir: File, spec: ReeViewPackSpec, clipsRemoved: Boolean = false): InstalledReeView {
        val json = File(dir, "reeview.json")
        require(json.isFile && json.length() in 1..ReeViewValidation.MAX_JSON.toLong())
        val film = PackVerifier.strictJson(json.readBytes(), ReeViewValidation.MAX_JSON)
        ReeViewValidation.schema(validator, film)
        ReeViewValidation.semantics(film, spec)
        return InstalledReeView(film, dir, ReeViewValidation.mediaFiles(dir, film, clipsRemoved))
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
        /** Where film packs may come from (downloads and update checks). */
        private val HOSTS = setOf("github.com", "raw.githubusercontent.com", "dl.reedance.ir")
        /** `<movieId>-v000003`: an active or replaced version folder. */
        private val FOLDER = Regex("((?:en|es|ko|tr|de|fr|ru)-[a-z0-9]+(?:-[a-z0-9]+)*)-v([0-9]{6,10})")
        /** Parsed films by folder (a folder's content never changes: a new version is a new folder). */
        private val cache = ConcurrentHashMap<String, InstalledReeView>()
    }
}
