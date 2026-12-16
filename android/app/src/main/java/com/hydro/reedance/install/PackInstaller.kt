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
    internal suspend fun download(url: String, file: File, limit: Long, hosts: Set<String>, allowHttp: Boolean = false,
        progress: suspend (Long, Long) -> Unit) {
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
            client.newCall(Request.Builder().url(current).build()).execute().use { response ->
                if(response.code in 300..399) {
                    val next = current.resolve(response.header("Location") ?: error("Missing redirect")) ?: error("Invalid redirect")
                    val secure = next.isHttps || allowHttp && !secureRequired && next.scheme == "http"
                    val portAllowed = next.port == port || allowHttp && !initial.isHttps && next.isHttps && next.port == 443
                    require(secure && portAllowed && next.host in hosts && next.username.isEmpty() && next.password.isEmpty() && next.query == null && next.fragment == null)
                    current = next
                    if(current.isHttps) secureRequired = true
                } else {
                    require(response.isSuccessful) { "HTTP ${response.code}" }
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
                    return
                }
            }
        }
        error("Too many redirects")
    }
    internal suspend fun hash(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val buffer = ByteArray(65536)
            while(true) { currentCoroutineContext().ensureActive(); val n = input.read(buffer); if(n < 0) break; hash.update(buffer, 0, n) }
        }
        return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    internal suspend fun decrypt(pack: File, zip: File, payload: JsonObject) {
        RandomAccessFile(pack, "r").use { input ->
            require(ByteArray(8).also { input.readFully(it) }.contentEquals("RDPACK1\u0000".toByteArray()))
            val length = input.readUnsignedByte(); require(length in 1..32)
            val header = ByteArray(29 + length); input.seek(0); input.readFully(header)
            val keyId = header.copyOfRange(9, 9 + length).toString(Charsets.US_ASCII)
            require(keyId == "enc-main") { "این بسته از معماری قدیمیه؛ با استودیوی جدید دوباره خروجی بگیر / Re-export legacy pack with the new Studio" }
            require(keyId == payload.obj("package").s("encryptionKeyId"))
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
    suspend fun recover() = lock.withLock { withContext(Dispatchers.IO) { recoverLocked() } }
    /** [catalogAccess]: the catalog record's raw `access` (null when it has none); it must equal the pack's (§A-4). */
    suspend fun install(song: String, catalogAccess: String?, progress: suspend (String, Long, Long) -> Unit): JsonObject = lock.withLock { withContext(Dispatchers.IO) {
        require(song.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*")))
        recoverLocked()
        val config = config()
        val source = config.obj("songs").obj(song)
        // A signed latest.json may ship inside the APK (assets/packs/<song>/latest.json); the
        // package then comes from the configured packageUrl and is checked against that manifest.
        val manifestAsset = source.s("manifestAsset")
        // Studio 1.0.28+: a song published as a bare .rdpack (no latest.json). A signed manifest still wins.
        if(DirectSongPack.isDirect(source)) {
            val language = source.s("language"); require(language in TARGET_LANGUAGE_CODES)
            return@withContext installDirect(song, source, language, config.strings("allowedHosts").toSet(), catalogAccess, progress)
        }
        require(source.has("manifestUrl") || manifestAsset.isNotEmpty()) { "آدرس latest.json این آهنگ تنظیم نشده / Signed manifest URL missing" }
        require(manifestAsset.isEmpty() || manifestAsset == "packs/$song/latest.json") { "Invalid bundled manifest path" }
        val language = source.s("language"); require(language in TARGET_LANGUAGE_CODES)
        val hosts = config.strings("allowedHosts").toSet()
        // Studio signs every manifest with its one fixed key, in every build type.
        val publicKeys = StudioEmbeddedKeys.publicKeys()
        val stagingRoot = File(root, ".staging").apply { mkdirs() }
        // Protected by the process-wide install lock. Previous crashes never change active pointers.
        stagingRoot.listFiles()?.forEach { it.deleteRecursively() }
        val stage = File(stagingRoot, java.util.UUID.randomUUID().toString()).apply { check(mkdirs()) }
        try {
            val manifest = File(stage, "latest.json")
            progress("manifest", 0, 0)
            if(manifestAsset.isNotEmpty()) {
                val bytes = context.assets.open(manifestAsset).use { it.readBytes() }
                require(bytes.size <= 32768) { "Manifest is too large" }
                manifest.writeBytes(bytes)
            } else download(source.s("manifestUrl"), manifest, 32768, hosts) { _, _ -> }
            val seen = dao.seen(song)
            val envelope = manifest.readBytes()
            val payload = PackVerifier.manifest(envelope, publicKeys, song, language, seen?.highestVersionCode?.toLong() ?: 0, seen?.packageSha256 ?: "")
            val spec = payload.obj("package")
            // Persist highest authenticated observation even if the subsequent transfer fails.
            dao.saveSeen(SeenManifest(song, payload.n("contentVersionCode").toInt(), spec.s("sha256")))
            require(spec.s("encryptionKeyId") == "enc-main") { "Re-export legacy pack with the new Studio" }
            val url = if(manifestAsset.isNotEmpty()) {
                source.s("packageUrl").takeIf { it.isNotBlank() }?.toHttpUrl()
                    ?: error("لینک پکیج این آهنگ هنوز تنظیم نشده / Package link not configured yet")
            } else source.s("manifestUrl").toHttpUrl().resolve(spec.s("fileName")) ?: error("Invalid package URL")
            val pack = File(stage, "download.part")
            require(root.usableSpace > spec.n("sizeBytes") * 3 + 32L * 1024 * 1024) { "فضای خالی کافی نیست / Insufficient storage" }
            progress("download", 0, spec.n("sizeBytes"))
            download(url.toString(), pack, spec.n("sizeBytes"), hosts) { bytes, total -> progress("download", bytes, total) }
            require(pack.length() == spec.n("sizeBytes") && hash(pack) == spec.s("sha256")) { "Package hash/length mismatch" }
            progress("decrypt", pack.length(), pack.length())
            val zip = File(stage, "authenticated.zip")
            decrypt(pack, zip, payload)
            validateAndActivate(stage, zip, payload, song, language, manifest, catalogAccess, progress)
        } finally { withContext(NonCancellable) { stage.deleteRecursively() } }
    } }
    /**
     * A song pack straight from its `packageUrl` (DirectSongPack): name and version checked before the download,
     * then HTTPS from an allowed host (≤ 256 MiB), sha256 = name, GCM decryption, validation, activation. The version
     * is recorded in SeenManifest only after the pack is active, so an older pack can never replace it.
     */
    private suspend fun installDirect(song: String, source: JsonObject, language: String, hosts: Set<String>,
        catalogAccess: String?, progress: suspend (String, Long, Long) -> Unit): JsonObject {
        val packageUrl = source.s("packageUrl")
        val name = DirectSongPack.parse(packageUrl)
        // Version/hash from a versioned name or the catalog (packageVersion/packageSha256) are checked before
        // anything is downloaded; otherwise (fixed NN.rdpack, no catalog data) after decryption.
        val announced = DirectSongPack.announced(source, name)
        announced.version?.let { version ->
            val installed = dao.installed(song)
            DirectSongPack.check(version, installed?.activeVersionCode, dao.seen(song)?.highestVersionCode, announced.sha256,
                installed?.let { PackVersions.installedSha256(it.activePath, it.signedPayloadSha256) })
        }
        val stagingRoot = File(root, ".staging").apply { mkdirs() }
        stagingRoot.listFiles()?.forEach { it.deleteRecursively() }
        val stage = File(stagingRoot, java.util.UUID.randomUUID().toString()).apply { check(mkdirs()) }
        try {
            require(root.usableSpace > 64L * 1024 * 1024) { "فضای خالی کافی نیست / Insufficient storage" }
            val pack = File(stage, "download.part")
            progress("download", 0, 0)
            download(packageUrl, pack, DirectSongPack.MAX_BYTES, hosts) { bytes, total -> progress("download", bytes, total) }
            require(root.usableSpace > pack.length() * 2 + 32L * 1024 * 1024) { "فضای خالی کافی نیست / Insufficient storage" }
            val sha256 = hash(pack)
            require(name.sha256 == null || sha256 == name.sha256) { "هش بسته با نام فایل یکی نیست / Package hash does not match the file name" }
            require(announced.sha256 == null || sha256 == announced.sha256) {
                "فایل روی هاست با فایل ثبت‌شده در کاتالوگ یکی نیست / The hosted file does not match the catalog (sha256)"
            }
            val payload = DirectSongPack.payload(song, language, name.version, sha256, PackVersions.announced(source).version)
            progress("decrypt", pack.length(), pack.length())
            val zip = File(stage, "authenticated.zip")
            decrypt(pack, zip, payload)
            return validateAndActivate(stage, zip, payload, song, language, null, catalogAccess, progress, direct = true)
        } finally { withContext(NonCancellable) { stage.deleteRecursively() } }
    }
    /** Bundled bytes are authenticated by the signed APK and use the same app key as network exports. */
    suspend fun installBundled(song: String, catalogAccess: String?, progress: suspend (String, Long, Long) -> Unit): JsonObject = lock.withLock { withContext(Dispatchers.IO) {
        require(song.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*")))
        recoverLocked()
        val index = context.assets.open("bundled_packs.json").use { PackVerifier.strictJson(it.readBytes(), 65536) }
        val entry = index.obj(song)
        require(entry.get("requiresReexport")?.asBoolean != true) { "Bundled song must be re-exported with the current distribution key" }
        val name = entry.s("fileName")
        require(name.isNotEmpty()) { "No bundled song is available" }
        val language = entry.s("language"); require(language in TARGET_LANGUAGE_CODES)
        importBundledPack(song, language, name, entry.n("sizeBytes").takeIf { it > 0 }, catalogAccess, progress)
    } }
    private suspend fun importBundledPack(song: String, language: String, name: String, expectedSize: Long?,
        catalogAccess: String?, progress: suspend (String, Long, Long) -> Unit): JsonObject {
        val match = Regex("^v([0-9]{6,10})-([a-f0-9]{64})\\.rdpack$").matchEntire(name)
            ?: error("Invalid bundled download filename")
        val version = match.groupValues[1].toLong(); require(version in 1..Int.MAX_VALUE.toLong())
        require(match.groupValues[1] == version.toString().padStart(6, '0'))
        val expectedHash = match.groupValues[2]
        val parent = File(root, ".staging").apply { mkdirs() }
        val stage = File(parent, java.util.UUID.randomUUID().toString()).apply { check(mkdirs()) }
        try {
            val pack = File(stage, "bundled.part")
            progress("copy", 0, expectedSize ?: 0L)
            context.assets.open("packs/$song/$name").use { input -> pack.outputStream().use { output ->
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
            require(hash(pack) == expectedHash) { "Bundled download hash mismatch" }
            val payload = JsonObject().apply {
                addProperty("manifestVersion", 1)
                addProperty("songId", song)
                addProperty("targetLanguage", language)
                addProperty("contentVersionCode", version)
                add("package", JsonObject().apply {
                    addProperty("sha256", expectedHash)
                    addProperty("encryptionKeyId", "enc-main")
                })
            }
            progress("decrypt", pack.length(), pack.length())
            val zip = File(stage, "authenticated.zip"); decrypt(pack, zip, payload)
            return validateAndActivate(stage, zip, payload, song, language, null, catalogAccess, progress)
        } finally { withContext(NonCancellable) { stage.deleteRecursively() } }
    }
    private suspend fun validateAndActivate(stage: File, zip: File, payload: JsonObject,
        expectedSong: String?, expectedLanguage: String?, manifest: File?, catalogAccess: String?, progress: suspend (String, Long, Long) -> Unit,
        direct: Boolean = false): JsonObject {
            val output = File(stage, "content"); StrictPackZip.extract(zip, output)
            progress("validate", 0, 0)
            require(File(output, "lesson.json").length() <= 4 * 1024 * 1024)
            val lesson = PackVerifier.strictJson(File(output, "lesson.json").readBytes(), 4 * 1024 * 1024)
            val schema = context.assets.open("lesson.schema.json").use { PackVerifier.strictJson(it.readBytes(), 131072) }
            // Direct packs: the version is the one inside the authenticated pack (release), else the file name's.
            if(direct) payload.addProperty("contentVersionCode",
                DirectSongPack.version(lesson, payload.get("contentVersionCode")?.asInt, payload.get("catalogVersion")?.asInt))
            LessonValidation(schema).apply { validate(lesson); semantics(lesson); release(lesson, payload.n("contentVersionCode")) }
            val song = lesson.s("songId"); val language = lesson.s("targetLanguage")
            require(expectedSong == null || song == expectedSong) {
                "شناسهٔ آهنگ داخل بسته ($song) با کاتالوگ ($expectedSong) یکی نیست / Pack songId does not match the catalog"
            }
            require(expectedLanguage == null || language == expectedLanguage) {
                "زبان بسته ($language) با کاتالوگ ($expectedLanguage) یکی نیست / Pack language does not match the catalog"
            }
            // Whole-pack access (PREMIUM_ACCESS_ANDROID_FA.md §4.1–4.2): the tier is the pack's own; the catalog record
            // must carry the same value, or nothing is installed. The schema already refused a pack without access.
            val tier = PackAccessReader.read(lesson)
            catalogAccessProblem(tier, catalogAccess)?.let { problem ->
                android.util.Log.w("PackInstaller", "$song: $problem")
                throw IllegalArgumentException(CATALOG_MISMATCH)
            }
            val spec = payload.obj("package")
            val bundled = manifest == null && !direct
            if(direct) {
                // Checked again under the install lock with the version inside the pack: it only grows.
                val installed = dao.installed(song)
                DirectSongPack.check(payload.n("contentVersionCode").toInt(), installed?.activeVersionCode, dao.seen(song)?.highestVersionCode,
                    spec.s("sha256"), installed?.let { PackVersions.installedSha256(it.activePath, it.signedPayloadSha256) })
            } else if(manifest == null) {
                require(dao.seen(song) == null) { "Unsigned test/bundled content cannot replace a signed publisher download" }
                val old = dao.installed(song)
                require(old == null || payload.n("contentVersionCode") > old.activeVersionCode) { "Test/bundled version must increase" }
            }
            val mappings = lesson.a("vocabulary").associate { it.s("lexemeId") to it.s("normalizedKey") }
            dao.installedPackages().filter { it.state in listOf("VERIFIED", "BUNDLED", "DIRECT", "DIRECT_TEST", "LOCAL_PASSWORD") }.forEach { previous ->
                val oldFile = File(previous.activePath, "lesson.json")
                require(oldFile.length() <= 4 * 1024 * 1024 && oldFile.isFile)
                val old = PackVerifier.strictJson(oldFile.readBytes(), 4 * 1024 * 1024)
                old.a("vocabulary").forEach { word ->
                    mappings[word.s("lexemeId")]?.let { require(it == word.s("normalizedKey") && old.s("targetLanguage") == language) { "Lexeme identity changed" } }
                }
            }
            val media = lesson.obj("media")
            val expected = mutableSetOf("lesson.json")
            // Song class (L3): class-teacher.* / class-model.* are checked like storyAudio (mime by `audio.<ext>`, magic, hash, duration).
            // Teacher voices (SONG_VOICES_FA.md §10.2): every box brings voice-<id>.<ext>, checked the same way; V11 fixed its name.
            val tracks = listOf("audio", "cover", "storyAudio", "classTeacher", "classModel").filter { media.has(it) }.map { it to media.obj(it) } +
                lesson.obj("voices").a("boxes").map { "voice" to it.obj("audio") }
            for((kind, item) in tracks) {
                val file = File(output, item.s("path")); require(file.name !in expected) { "Repeated pack file ${file.name}" }; expected += file.name
                PackMedia.checkTypeAndMagic(kind, file, item.s("mimeType"))
                require(file.isFile && hash(file) == item.s("sha256")) { "Media hash mismatch" }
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
            require(output.listFiles()!!.map { it.name }.toSet() == expected) { "فایل‌های بسته با درس نمی‌خوانند / Pack files do not match lesson media" }
            val version = payload.n("contentVersionCode").toInt()
            val parent = File(root, song).apply { mkdirs() }; syncDirectory(root)
            // Unique immutable generation: a crash can only leave an unreferenced directory.
            val target = File(parent, "$version-${spec.s("sha256")}-${stage.name}")
            withContext(NonCancellable) {
                File(output, ".activation-pending").writeText("pending")
                output.listFiles()!!.forEach { file -> java.io.FileOutputStream(file, true).use { it.fd.sync() } }
                syncDirectory(output)
                check(output.renameTo(target))
                syncDirectory(parent)
                try {
                    database.withTransaction {
                        // Rows saved as "DIRECT_TEST" by older debug builds stay readable; new installs never use it.
                        val state = when { manifest != null -> "VERIFIED"; direct -> "DIRECT"; else -> "BUNDLED" }
                        val provenance = if(manifest != null) {
                            PackVerifier.sha256(PackVerifier.base64(PackVerifier.strictJson(manifest.readBytes(), 32768).s("payload")))
                        } else "$state:${spec.s("sha256")}"
                        dao.saveInstalled(InstalledPackage(song, version, provenance, target.path, state, System.currentTimeMillis()))
                        if(manifest != null || direct) dao.saveSeen(SeenManifest(song, version, spec.s("sha256")))
                    }
                } catch(e: Exception) { target.deleteRecursively(); throw e }
                // Recorded under the same install lock; a crash before this line is repaired at the next start (§4.1).
                ContentAccessStore.get(context).put(song, tier, version.toLong(), spec.s("sha256"))
                File(target, ".activation-pending").delete(); syncDirectory(target)
            }
            progress("installed", 0, 0)
            return lesson
    }
}
