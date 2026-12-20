package com.hydro.reedance.install

import com.hydro.reedance.domain.TARGET_LANGUAGE_CODES
import android.content.Context
import android.media.MediaMetadataRetriever
import android.graphics.BitmapFactory
import androidx.room.withTransaction
import com.hydro.reedance.contract.PackVerifier
import com.hydro.reedance.data.*
import com.google.gson.JsonObject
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
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.bouncycastle.crypto.engines.AESEngine
import org.bouncycastle.crypto.modes.GCMBlockCipher
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Fail-closed private-storage installer. No key/URL is learned from untrusted pack content. */
class PackInstaller(private val context: Context) {
    companion object {
        private val lock = Mutex()
    }
    private val database = LearningDatabase.get(context)
    private val dao = database.learning()
    private val root = File(context.filesDir, "packages")
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(8, TimeUnit.MINUTES).build()
    private fun config(): JsonObject = try {
        context.assets.open("pack_distribution.json").use { PackVerifier.strictJson(it.readBytes(), 65536) }
    } catch(_: java.io.FileNotFoundException) {
        context.assets.open("pack_distribution_default.json").use { PackVerifier.strictJson(it.readBytes(), 65536) }
    }
    /**
     * The final response for [url] after at most four redirects, each one checked: https only (http only with [allowHttp]),
     * an allowed host, the same port, no credentials, query or fragment. [headOnly]: a HEAD request (only the headers).
     */
    private suspend fun <T> follow(url: String, hosts: Set<String>, allowHttp: Boolean, headOnly: Boolean,
        block: suspend (okhttp3.Response) -> T): T {
        val initial = url.toHttpUrl()
        var current = initial
        require((current.isHttps || allowHttp && current.scheme == "http") && current.username.isEmpty() && current.password.isEmpty() && current.fragment == null && current.query == null) {
            "لینک دانلود باید https و بدون پارامتر باشه / Download link must be plain https"
        }
        val port = current.port
        var secureRequired = current.isHttps
        require(current.host in hosts) { "این میزبان مجاز نیست / Host not allowed: ${current.host}" }
        repeat(4) {
            currentCoroutineContext().ensureActive()
            val request = Request.Builder().url(current).header("Cache-Control", "no-cache")
                // The stored bytes, never a compressed transfer: Content-Length is then the file's own size (RemoteStamp).
                .header("Accept-Encoding", "identity").apply { if(headOnly) this.head() }.build()
            client.newCall(request).execute().use { response ->
                if(response.code in 300..399) {
                    val next = current.resolve(response.header("Location") ?: error("Missing redirect")) ?: error("Invalid redirect")
                    val secure = next.isHttps || allowHttp && !secureRequired && next.scheme == "http"
                    val portAllowed = next.port == port || allowHttp && !initial.isHttps && next.isHttps && next.port == 443
                    require(secure && portAllowed && next.host in hosts && next.username.isEmpty() && next.password.isEmpty() && next.query == null && next.fragment == null)
                    current = next
                    if(current.isHttps) secureRequired = true
                } else {
                    require(response.isSuccessful) { "HTTP ${response.code}" }
                    return block(response)
                }
            }
        }
        error("Too many redirects")
    }
    /** The pack file's headers on the host: what it serves now, compared with the stamp of the installed pack. */
    private fun stampOf(response: okhttp3.Response) = RemoteStamp.of(response.header("Last-Modified"), response.header("ETag"),
        response.header("Content-Length")?.toLongOrNull())
    /** Downloads [url] into [file] (at most [limit] bytes) and returns the host's stamp of that file. */
    internal suspend fun download(url: String, file: File, limit: Long, hosts: Set<String>, allowHttp: Boolean = false,
        progress: suspend (Long, Long) -> Unit): RemoteStamp = follow(url, hosts, allowHttp, headOnly = false) { response ->
        val body = response.body ?: error("Empty response")
        val contentLength = body.contentLength()
        require(contentLength <= limit) { "حجم فایل بیش از حد مجازه / Download is larger than expected ($contentLength > $limit bytes)" }
        val total = contentLength.takeIf { it > 0 } ?: limit
        var count = 0L
        body.byteStream().use { input -> file.outputStream().use { output ->
            val buffer = ByteArray(65536); var last = 0L
            while(true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer); if(n < 0) break
                count += n; require(count <= limit) { "حجم فایل بیش از حد مجازه / Download is larger than expected" }; output.write(buffer, 0, n)
                if(count - last >= 262144) { progress(count, total); last = count }
            }
        } }
        progress(count, total)
        stampOf(response).let { if(it.length == null) it.copy(length = count) else it }
    }
    /** The host's stamp of [url] (a HEAD request, nothing downloaded); null when it cannot be asked (offline, refused). */
    internal suspend fun probe(url: String, hosts: Set<String>): RemoteStamp? = try {
        withContext(Dispatchers.IO) { follow(url, hosts, allowHttp = false, headOnly = true) { stampOf(it) } }
    } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
    /**
     * Whether the host now serves another pack for [song] than the installed one ([RemoteStamps.changed]); null when it
     * is not installed from a link, or the host cannot be asked.
     */
    suspend fun songHostChanged(song: String): Boolean? = withContext(Dispatchers.IO) {
        val row = dao.installed(song)?.takeIf { it.state in InstalledStates.USABLE } ?: return@withContext null
        val config = config()
        val url = config.obj("songs").obj(song).s("packageUrl")
        if(url.isBlank() || runCatching { DirectSongPack.parse(url) }.isFailure) return@withContext null
        RemoteStamps.changed(stamps.get(row.songId), probe(url, config.strings("allowedHosts").toSet()))
    }
    private val stamps by lazy { RemoteStampStore.get(context) }
    internal suspend fun hash(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val buffer = ByteArray(65536)
            while(true) { currentCoroutineContext().ensureActive(); val n = input.read(buffer); if(n < 0) break; hash.update(buffer, 0, n) }
        }
        return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    /** `RDPACK1` → the authenticated ZIP (CRYPTO.md): the header is the AAD and the GCM tag covers every byte. */
    internal suspend fun decrypt(pack: File, zip: File) {
        RandomAccessFile(pack, "r").use { input ->
            require(ByteArray(8).also { input.readFully(it) }.contentEquals("RDPACK1\u0000".toByteArray()))
            val length = input.readUnsignedByte(); require(length in 1..32)
            val header = ByteArray(29 + length); input.seek(0); input.readFully(header)
            val keyId = header.copyOfRange(9, 9 + length).toString(Charsets.US_ASCII)
            require(keyId == "enc-main") { "این بسته از معماری قدیمیه؛ با استودیوی جدید دوباره خروجی بگیر / Re-export legacy pack with the new Studio" }
            val key = PackDistributionKey.load(keyId)
            try {
                val plain = ByteBuffer.wrap(header, 21 + length, 8).long
                require(plain in 1..268435456L && pack.length() == header.size + plain + 16)
                val cipher = GCMBlockCipher.newInstance(AESEngine.newInstance())
                cipher.init(false, AEADParameters(KeyParameter(key), 128, header.copyOfRange(9 + length, 21 + length), header))
                zip.outputStream().use { out ->
                    val buffer = ByteArray(65536); val result = ByteArray(65568); var total = 0L
                    while(true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer); if(n < 0) break
                        val written = cipher.processBytes(buffer, 0, n, result, 0)
                        total += written; require(total <= plain); out.write(result, 0, written)
                    }
                    val written = try { cipher.doFinal(result, 0) } catch(_: org.bouncycastle.crypto.InvalidCipherTextException) {
                        error("رمزنگاری فایل معتبر نیست یا کلید این نسخه با برنامه هم‌خوانی نداره / Pack authentication failed or this app build uses a different distribution key")
                    } // No ZIP extraction before tag verification.
                    out.write(result, 0, written); require(total + written == plain)
                }
            } finally { key.fill(0) }
        }
    }
    private fun syncDirectory(directory: File) {
        // O_DIRECTORY is not exposed by Android's public OsConstants SDK.
        // Open read-only, then verify the opened descriptor (not just the path).
        val fd = android.system.Os.open(directory.path, android.system.OsConstants.O_RDONLY, 0)
        try {
            require(android.system.OsConstants.S_ISDIR(android.system.Os.fstat(fd).st_mode)) { "Expected directory for fsync" }
            android.system.Os.fsync(fd)
        } finally { android.system.Os.close(fd) }
    }
    private suspend fun recoverLocked() {
        File(root, ".staging").listFiles()?.forEach { it.deleteRecursively() }
        val active = dao.installedPackages().map { it.activePath }.toSet()
        root.listFiles()?.filter { it.isDirectory && it.name != ".staging" }?.forEach { song ->
            song.listFiles()?.filter { File(it, ".activation-pending").isFile }?.forEach { generation ->
                if(generation.path in active) File(generation, ".activation-pending").delete()
                else check(generation.deleteRecursively())
            }
        }
    }
    suspend fun recover() = lock.withLock { withContext(Dispatchers.IO) { recoverLocked(); reconcileMediaLocked() } }

    // ---- Media offload (MEDIA_OFFLOAD_ANDROID_FA.md): the audio of an installed song may go and come back. ----

    private val offload = MediaOffloadStore.get(context)
    private fun activeLesson(row: InstalledPackage): JsonObject {
        val file = File(row.activePath, "lesson.json")
        require(file.isFile && file.length() <= 4 * 1024 * 1024) { "Installed package is unavailable" }
        return PackVerifier.strictJson(file.readBytes(), 4 * 1024 * 1024)
    }

    /**
     * Deletes the files of [groups] from the installed song (§7.1, M4): the record is written first, then the files go,
     * all under the install lock and never cancelled halfway. Returns the bytes freed. The lesson, cover, progress,
     * Leitner and bookmarks stay; the caller stops playback of this song first.
     */
    suspend fun removeMedia(song: String, groups: Set<MediaGroup>): Long = lock.withLock { withContext(Dispatchers.IO + NonCancellable) {
        val row = dao.installed(song) ?: error("Package not installed")
        val dir = File(row.activePath)
        val files = PackMediaPlan.removable(PackKind.SONG, activeLesson(row)).filter { it.group in groups }
        if(files.isEmpty()) return@withContext 0L
        val previous = offload.record(song)?.takeIf { it.version == row.activeVersionCode }
        val freed = files.sumOf { File(dir, it.path).takeIf { file -> file.isFile }?.length() ?: 0L }
        val removed = MediaGroup.entries.filter { it in groups || it in previous?.removed.orEmpty() }
        offload.put(song, OffloadRecord(row.activeVersionCode, removed, System.currentTimeMillis(), (previous?.freedBytes ?: 0L) + freed))
        files.forEach { File(dir, it.path).delete() }
        syncDirectory(dir)
        freed
    } }

    /**
     * Brings the removed audio back from the same pack (§7.2): downloaded (or copied from the APK) exactly like an
     * install, then only the removed files are copied in, each checked against the installed lesson's sha256. The same
     * version is the same pack (Studio 1.0.72); a newer one is a normal update, an older one is refused ([MediaRestoreException]).
     */
    suspend fun restoreMedia(song: String, catalogAccess: String?, progress: suspend (String, Long, Long) -> Unit): JsonObject {
        val row = dao.installed(song) ?: error("Package not installed")
        val freed = offload.record(song)?.freedBytes ?: 0L
        val needed = freed + 32L * 1024 * 1024
        if(root.usableSpace <= needed) throw MediaRestoreException(MediaRestoreException.Reason.NO_SPACE, needed)
        return if(row.state == "BUNDLED") installBundled(song, catalogAccess, progress, restore = true)
        else install(song, catalogAccess, progress, restore = true)
    }

    private fun sha256Of(file: File): String = MessageDigest.getInstance("SHA-256").let { digest ->
        file.inputStream().use { input -> val buffer = ByteArray(65536); while(true) { val n = input.read(buffer); if(n < 0) break; digest.update(buffer, 0, n) } }
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    /** §4.3 at start-up, under the lock: the record of every installed song agrees with its folder again. */
    private suspend fun reconcileMediaLocked() {
        val rows = dao.installedPackages().filter { it.state in InstalledStates.USABLE }
        val ids = rows.map { it.songId }.toSet()
        offload.changes.value.items.keys.filter { !it.startsWith("reeview:") && it !in ids }.forEach(offload::clear) // step 1
        for(row in rows) try {
            val dir = File(row.activePath)
            dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() } // an unfinished restore copy
            val result = reconcileOffload(PackKind.SONG, activeLesson(row), row.activeVersionCode, offload.record(row.songId),
                exists = { File(dir, it).isFile }, hashOk = { sha256Of(File(dir, it.path)) == it.sha256 }, now = System.currentTimeMillis())
            if(result.record != null) offload.put(row.songId, result.record)
            result.delete.forEach { File(dir, it).delete() }
            if(result.record == null) offload.clear(row.songId)
        } catch(cancelled: CancellationException) { throw cancelled } catch(e: Exception) { android.util.Log.w("PackInstaller", "reconcile ${row.songId}: ${e.message}") }
    }

    /**
     * The restore half of [validateAndActivate]: [output] is the extracted, validated download. Returns the lesson when
     * done (or nothing was removed), null when the download is a newer version (a normal update follows).
     */
    private suspend fun restoreFromStage(output: File, version: Int, song: String): JsonObject? {
        val row = dao.installed(song) ?: return null
        val active = File(row.activePath)
        val record = offload.record(song)?.takeIf { it.version == row.activeVersionCode }
        val installed = activeLesson(row)
        val plan = PackMediaPlan.planMediaRestore(PackKind.SONG, installed, InstalledMedia(row.activeVersionCode, record?.removed.orEmpty()), version)
        when(plan) {
            RestorePlan.Update -> return null
            RestorePlan.NothingRemoved -> return installed
            is RestorePlan.Refuse -> {
                android.util.Log.w("PackInstaller", "$song: ${plan.reason}")
                throw MediaRestoreException(MediaRestoreException.Reason.MISMATCH)
            }
            is RestorePlan.RestoreMedia -> {
                // The same lesson, byte for byte (M6), then every file against the installed lesson's own sha256.
                if(hash(File(output, "lesson.json")) != hash(File(active, "lesson.json"))) throw MediaRestoreException(MediaRestoreException.Reason.MISMATCH)
                val needed = plan.files.sumOf { File(output, it.path).length() } + 32L * 1024 * 1024
                if(root.usableSpace <= needed) throw MediaRestoreException(MediaRestoreException.Reason.NO_SPACE, needed)
                val items = mediaTracks(installed).associateBy { it.second.s("path") }
                for(file in plan.files) {
                    val staged = File(output, file.path)
                    if(!staged.isFile || hash(staged) != file.sha256) throw MediaRestoreException(MediaRestoreException.Reason.MISMATCH)
                    val (kind, item) = items[file.path] ?: throw MediaRestoreException(MediaRestoreException.Reason.MISMATCH)
                    checkTrack(kind, staged, item)
                }
                withContext(NonCancellable) {
                    for(file in plan.files) {
                        val part = File(active, "${file.path}.part")
                        File(output, file.path).copyTo(part, overwrite = true)
                        java.io.FileOutputStream(part, true).use { it.fd.sync() }
                        check(part.renameTo(File(active, file.path)))
                    }
                    syncDirectory(active)
                    offload.clear(song) // files first, then the record (§4.2)
                }
                return installed
            }
        }
    }

    /**
     * The lesson's media files as (check kind, media item): the song audio, the cover and — for a lesson with teacher
     * voices — the one take `voices.audio` (Studio 1.0.76; there is no per-box file and no story audio).
     */
    private fun mediaTracks(lesson: JsonObject): List<Pair<String, JsonObject>> {
        val media = lesson.obj("media")
        return listOf("audio", "cover").filter { media.has(it) }.map { it to media.obj(it) } +
            lesson.obj("voices").takeIf { it.has("audio") }?.let { listOf("voice" to it.obj("audio")) }.orEmpty()
    }

    /** Mime by extension and magic, then the image bounds or the audio duration against the lesson. */
    private fun checkTrack(kind: String, file: File, item: JsonObject) {
        PackMedia.checkTypeAndMagic(kind, file, item.s("mimeType"))
        if(kind == "cover") {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(file.path, options)
            require(options.outWidth in 1..8192 && options.outHeight in 1..8192 && options.outWidth.toLong() * options.outHeight <= 32_000_000 && options.outMimeType == item.s("mimeType"))
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.path)
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: error("Invalid audio")
                require(kotlin.math.abs(duration - item.n("durationMs")) <= 1000) {
                    "مدت صوت ${file.name} ($duration ms) با درس (${item.n("durationMs")} ms) نمی‌خونه / Audio duration does not match the lesson"
                }
            } finally { retriever.release() }
        }
    }

    /**
     * A song pack straight from its catalog `packageUrl` (PACK_FILE_NAMES_FA.md, ANDROID_PACK_SPEC.md §5): the link is
     * checked before the download, then HTTPS from an allowed host (≤ 256 MiB), GCM decryption, validation and
     * activation. The version is the one inside the pack: higher than installed installs, the installed one again is
     * «already up to date» (nothing changes), a lower one is refused. Every error leaves the installed pack untouched. [catalogAccess]: the catalog record's raw `access` (null when it has none); it must equal
     * the pack's (§A-4). [restore]: put back the removed audio from the same version (MEDIA_OFFLOAD_ANDROID_FA.md §7.2).
     */
    suspend fun install(song: String, catalogAccess: String?, progress: suspend (String, Long, Long) -> Unit,
        restore: Boolean = false): JsonObject = lock.withLock { withContext(Dispatchers.IO) {
        require(song.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*")))
        recoverLocked()
        val config = config()
        val source = config.obj("songs").obj(song)
        val language = source.s("language"); require(language in TARGET_LANGUAGE_CODES)
        val hosts = config.strings("allowedHosts").toSet()
        val packageUrl = source.s("packageUrl")
        require(packageUrl.isNotBlank()) { "لینک پکیج این آهنگ هنوز تنظیم نشده / Package link not configured yet" }
        val name = DirectSongPack.parse(packageUrl)
        val stagingRoot = File(root, ".staging").apply { mkdirs() }
        // Protected by the process-wide install lock. Previous crashes never change active pointers.
        stagingRoot.listFiles()?.forEach { it.deleteRecursively() }
        val stage = File(stagingRoot, java.util.UUID.randomUUID().toString()).apply { check(mkdirs()) }
        try {
            require(root.usableSpace > 64L * 1024 * 1024) { "فضای خالی کافی نیست / Insufficient storage" }
            val pack = File(stage, "download.part")
            progress("download", 0, 0)
            val stamp = download(packageUrl, pack, DirectSongPack.MAX_BYTES, hosts) { bytes, total -> progress("download", bytes, total) }
            require(root.usableSpace > pack.length() * 2 + 32L * 1024 * 1024) { "فضای خالی کافی نیست / Insufficient storage" }
            progress("decrypt", pack.length(), pack.length())
            val zip = File(stage, "authenticated.zip")
            decrypt(pack, zip)
            validateAndActivate(stage, zip, song, language, name, "DIRECT", catalogAccess, progress, restore)
                .also { stamps.put(song, stamp) } // what the host served for the installed pack: the next update check compares with it
        } finally { withContext(NonCancellable) { stage.deleteRecursively() } }
    } }
    /** Bundled bytes are authenticated by the signed APK and use the same app key as network exports. */
    suspend fun installBundled(song: String, catalogAccess: String?, progress: suspend (String, Long, Long) -> Unit,
        restore: Boolean = false): JsonObject = lock.withLock { withContext(Dispatchers.IO) {
        require(song.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*")))
        recoverLocked()
        val index = context.assets.open("bundled_packs.json").use { PackVerifier.strictJson(it.readBytes(), 65536) }
        val entry = index.obj(song)
        require(entry.get("requiresReexport")?.asBoolean != true) { "Bundled song must be re-exported with the current distribution key" }
        val name = entry.s("fileName")
        require(name.isNotEmpty()) { "No bundled song is available" }
        val language = entry.s("language"); require(language in TARGET_LANGUAGE_CODES)
        importBundledPack(song, language, name, entry.n("sizeBytes").takeIf { it > 0 }, catalogAccess, progress, restore)
    } }
    /** A pack in the APK at `packs/<song>/v000001.rdpack`: there is no catalog, so the versioned name is the expected version. */
    private suspend fun importBundledPack(song: String, language: String, fileName: String, expectedSize: Long?,
        catalogAccess: String?, progress: suspend (String, Long, Long) -> Unit, restore: Boolean = false): JsonObject {
        val name = DirectSongPack.fileName(fileName)
        require(name.version != null) { "Invalid bundled download filename" }
        val parent = File(root, ".staging").apply { mkdirs() }
        val stage = File(parent, java.util.UUID.randomUUID().toString()).apply { check(mkdirs()) }
        try {
            val pack = File(stage, "bundled.part")
            progress("copy", 0, expectedSize ?: 0L)
            context.assets.open("packs/$song/$fileName").use { input -> pack.outputStream().use { output ->
                val buffer = ByteArray(65536); var count = 0L; var last = 0L
                while(true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer); if(n < 0) break
                    count += n; require(count <= 268435456L) { "Download is too large" }
                    require(root.usableSpace > count * 2 + 32L * 1024 * 1024) { "Insufficient storage" }
                    output.write(buffer, 0, n)
                    if(count - last >= 262144L) { progress("copy", count, expectedSize ?: 0L); last = count }
                }
            } }
            progress("copy", pack.length(), expectedSize ?: 0L)
            require(expectedSize == null || pack.length() == expectedSize) { "Bundled download size mismatch" }
            progress("decrypt", pack.length(), pack.length())
            val zip = File(stage, "authenticated.zip"); decrypt(pack, zip)
            return validateAndActivate(stage, zip, song, language, name, "BUNDLED", catalogAccess, progress, restore)
        } finally { withContext(NonCancellable) { stage.deleteRecursively() } }
    }
    /**
     * The authenticated ZIP of [song]: extracted, the version inside (`release.contentVersionCode`, mandatory) against a
     * versioned file [name], the identity against the catalog, schema and practice rules, every media file against its
     * sha256, then the atomic activation. The installed version again is «already up to date»: the installed lesson is
     * returned and nothing changes.
     */
    private suspend fun validateAndActivate(stage: File, zip: File, expectedSong: String, expectedLanguage: String,
        name: DirectSongPack.PackName, state: String, catalogAccess: String?,
        progress: suspend (String, Long, Long) -> Unit, restore: Boolean = false): JsonObject {
            val output = File(stage, "content"); StrictPackZip.extract(zip, output)
            progress("validate", 0, 0)
            require(File(output, "lesson.json").length() <= 4 * 1024 * 1024)
            val lesson = PackVerifier.strictJson(File(output, "lesson.json").readBytes(), 4 * 1024 * 1024)
            val song = lesson.s("songId"); val language = lesson.s("targetLanguage")
            require(song == expectedSong) {
                "شناسهٔ آهنگ داخل بسته ($song) با کاتالوگ ($expectedSong) یکی نیست / Pack songId does not match the catalog"
            }
            require(language == expectedLanguage) {
                "زبان بسته ($language) با کاتالوگ ($expectedLanguage) یکی نیست / Pack language does not match the catalog"
            }
            // The version is the one inside the authenticated pack; nothing is guessed.
            val version = DirectSongPack.version(lesson)
            DirectSongPack.check(version, name)
            val schema = context.assets.open("lesson.schema.json").use { PackVerifier.strictJson(it.readBytes(), 131072) }
            LessonValidation(schema).apply { validate(lesson); semantics(lesson); release(lesson, version.toLong()) }
            // Media offload: the same pack again puts back only the removed audio; a newer one installs as usual.
            if(restore) restoreFromStage(output, version, song)?.let { return it }
            // The host still serves the installed pack (one version is always the same bytes): nothing to install.
            if(!restore) dao.installed(song)?.takeIf { it.activeVersionCode == version && it.state in InstalledStates.USABLE }?.let { return activeLesson(it) }
            // Whole-pack access (PREMIUM_ACCESS_ANDROID_FA.md §4.1–4.2): the tier is the pack's own; the catalog record
            // must carry the same value, or nothing is installed. The schema already refused a pack without access.
            val tier = PackAccessReader.read(lesson)
            catalogAccessProblem(tier, catalogAccess)?.let { problem ->
                android.util.Log.w("PackInstaller", "$song: $problem")
                throw IllegalArgumentException(CATALOG_MISMATCH)
            }
            // Checked again under the install lock with the version inside the pack: it only grows.
            PackVersions.requireInstallable(version, dao.installed(song)?.activeVersionCode, dao.seen(song)?.highestVersionCode)
            val mappings = lesson.a("vocabulary").associate { it.s("lexemeId") to it.s("normalizedKey") }
            dao.installedPackages().filter { it.state in InstalledStates.USABLE }.forEach { previous ->
                val oldFile = File(previous.activePath, "lesson.json")
                require(oldFile.length() <= 4 * 1024 * 1024 && oldFile.isFile)
                val old = PackVerifier.strictJson(oldFile.readBytes(), 4 * 1024 * 1024)
                old.a("vocabulary").forEach { word ->
                    mappings[word.s("lexemeId")]?.let { require(it == word.s("normalizedKey") && old.s("targetLanguage") == language) { "Lexeme identity changed" } }
                }
            }
            val expected = mutableSetOf("lesson.json")
            // Teacher voices (SONG_VOICES_FA.md §10.2, Studio 1.0.76): one take `voice.<ext>` for every box, checked like
            // the song audio (mime by `audio.<ext>`, magic, hash, duration); V11 fixed its name.
            for((kind, item) in mediaTracks(lesson)) {
                val file = File(output, item.s("path")); require(file.name !in expected) { "Repeated pack file ${file.name}" }; expected += file.name
                require(file.isFile && hash(file) == item.s("sha256")) { "Media hash mismatch" }
                checkTrack(kind, file, item)
            }
            // Teaching languages (TEACHING_LANGUAGES_FA.md §6): lang-XX.json files are part of the pack but never decide
            // whether it installs; each one is checked when it is opened, and a broken one falls back to lesson.json.
            expected += output.listFiles()!!.map { it.name }.filter(TeachingLanguages::isEntry)
            // ANDROID_VOICES_FA.md §4 (Studio 1.0.78): a take without its `voices` block is a broken pack, and says so
            // by name — the file compare below would only report a mismatch.
            require(!PackMedia.voiceWithoutBlock(output.listFiles()!!.map { it.name },
                com.hydro.reedance.domain.SongVoices.hasVoice(lesson))) {
                "فایل صوت بدون بلوک ویس / A voice file without a voices block" }
            require(output.listFiles()!!.map { it.name }.toSet() == expected) { "فایل‌های بسته با درس نمی‌خوانند / Pack files do not match lesson media" }
            val parent = File(root, song).apply { mkdirs() }; syncDirectory(root)
            // Unique immutable generation: a crash can only leave an unreferenced directory.
            val target = File(parent, "$version-${stage.name}")
            withContext(NonCancellable) {
                File(output, ".activation-pending").writeText("pending")
                output.listFiles()!!.forEach { file -> java.io.FileOutputStream(file, true).use { it.fd.sync() } }
                syncDirectory(output)
                check(output.renameTo(target))
                syncDirectory(parent)
                try {
                    database.withTransaction {
                        dao.saveInstalled(InstalledPackage(song, version, target.path, state, System.currentTimeMillis()))
                        dao.saveSeen(SeenManifest(song, maxOf(version, dao.seen(song)?.highestVersionCode ?: 0)))
                    }
                } catch(e: Exception) { target.deleteRecursively(); throw e }
                // Recorded under the same install lock; a crash before this line is repaired at the next start (§4.1).
                ContentAccessStore.get(context).put(song, tier, version.toLong())
                offload.clear(song) // a new install is complete: no audio is removed from it (§7.3)
                File(target, ".activation-pending").delete(); syncDirectory(target)
            }
            progress("installed", 0, 0)
            return lesson
    }
}
