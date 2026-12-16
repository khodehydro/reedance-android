package com.hydro.reedance.data

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Main-safe catalog and installed production lesson reads. */
class LocalContentRepository(context: Context, private val dao: LearningDao,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val cpu: CoroutineDispatcher = Dispatchers.Default) {
    private val app = context.applicationContext
    private val access = com.hydro.reedance.install.ContentAccessStore.get(app)
    private val offload = com.hydro.reedance.install.MediaOffloadStore.get(app)
    // Bound retained parsed lessons; catalog reads must not grow memory with the whole library.
    private data class CachedLesson(val row: InstalledPackage, val data: JsonObject)
    private val lessonCache = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, CachedLesson>(4, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedLesson>?): Boolean = size > 4
    })
    fun cachedLesson(id: String): JsonObject? = lessonCache[id]?.data

    private suspend fun assetText(name: String) = withContext(io) { app.assets.open(name).bufferedReader().use { it.readText() } }
    private suspend fun parseObject(text: String) = withContext(cpu) { JsonParser.parseString(text).asJsonObject }
    suspend fun catalog(): List<JsonObject> = withContext(cpu) {
        val text = assetText("catalog_preview.json")
        val songs = JsonParser.parseString(text).asJsonArray.map { it.asJsonObject }
        val distribution = try { parseObject(assetText("pack_distribution.json")) } catch(_: java.io.FileNotFoundException) { parseObject(assetText("pack_distribution_default.json")) }
        val bundled = try { parseObject(assetText("bundled_packs.json")) } catch(_: java.io.FileNotFoundException) { JsonObject() }
        songs.forEach { song ->
            val bundledEntry = bundled.obj(song.s("id"))
            val packSize = bundledEntry.n("sizeBytes")
            if(packSize > 0) song.addProperty("packageSizeBytes", packSize)
            if(bundledEntry.s("fileName").isNotEmpty()) {
                song.addProperty("bundledPackReady", bundledEntry.get("requiresReexport")?.asBoolean != true)
            }
            val actualId = distribution.obj("catalogBindings").s(song.s("distributionRef"))
            val distributionId = actualId.ifEmpty { song.s("id") }
            val source = distribution.obj("songs").obj(distributionId)
            // An in-APK manifest is downloadable only once its package link is configured.
            val bundledManifestReady = source.has("manifestAsset") && source.s("packageUrl").isNotBlank()
            // Show the download size from the in-APK manifest (display only; the installer verifies it).
            if(!song.has("packageSizeBytes") && source.s("manifestAsset") == "packs/$distributionId/latest.json") try {
                val payload = java.util.Base64.getUrlDecoder().decode(parseObject(assetText(source.s("manifestAsset"))).s("payload"))
                JsonParser.parseString(String(payload, Charsets.UTF_8)).asJsonObject.obj("package").n("sizeBytes")
                    .takeIf { it > 0 }?.let { song.addProperty("packageSizeBytes", it) }
            } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { }
            // Studio 1.0.28+: a bare .rdpack link (vNNNNNN-<sha256>.rdpack) installs without latest.json.
            if(source.has("manifestUrl") || bundledManifestReady || com.hydro.reedance.install.DirectSongPack.isDirect(source)) {
                song.addProperty("remotePackReady", true)
            }
            // The reviewed pack's version/hash (panel catalog `packageVersion`/`packageSha256`), only when well-formed:
            // they drive the update button (PackVersions) and the installer checks the download against them.
            val announced = com.hydro.reedance.install.PackVersions.announced(source)
            announced.version?.let { song.addProperty("packageVersion", it) }
            announced.sha256?.let { song.addProperty("packageSha256", it) }
            if(actualId.isNotEmpty()) song.addProperty("id", actualId)
        }
        val replacedPreviewIds = mutableSetOf<String>()
        val installed = dao.installedPackages().filter { it.state in listOf("VERIFIED", "BUNDLED", "DIRECT", "DIRECT_TEST", "LOCAL_PASSWORD") }.mapNotNull { row ->
            installedLesson(row.songId)?.let { data ->
                // Metadata match is only for merging a display placeholder; identity always comes from lesson.json.
                val preview = songs.firstOrNull { it.s("id") == row.songId } ?: songs.firstOrNull {
                    it.s("title") == data.s("title") && it.s("artist") == data.s("artist") && it.s("language") == data.s("targetLanguage")
                }
                preview?.let { replacedPreviewIds += it.s("id") }
                (preview?.deepCopy() ?: JsonObject()).apply {
                    addProperty("id", row.songId); addProperty("title", data.s("title")); addProperty("artist", data.s("artist"))
                    addProperty("language", data.s("targetLanguage")); addProperty("level", data.s("level"))
                    // Installed: the tier recorded from the pack itself (PREMIUM_ACCESS_ANDROID_FA.md §4.3, A-5), never the
                    // catalog's; the catalog's own value is kept apart for the next update's check (A-4).
                    preview?.let { com.hydro.reedance.domain.catalogAccessOf(it) }?.let { addProperty("catalogAccess", it) }
                    addProperty("access", access.tierOf(row.songId).catalogValue)
                    addProperty("bundled", row.state == "BUNDLED")
                    addProperty("directTest", row.state == "DIRECT_TEST")
                    // What is on the device, for the update button (never inferred from the catalog).
                    addProperty("installedVersion", row.activeVersionCode)
                    // Media offload: what the learner removed (the «بدون صوت» badge, «دانلود صوت» instead of «به‌روزرسانی»).
                    val removed = offload.removed(row.songId)
                    if(removed.isNotEmpty()) addProperty("mediaRemoved", true)
                    if(com.hydro.reedance.domain.MediaGroup.SONG in removed) addProperty("audioRemoved", true)
                    com.hydro.reedance.install.PackVersions.installedSha256(row.activePath, row.signedPayloadSha256)?.let { addProperty("installedSha256", it) }
                }
            }
        }
        installed + songs.filter { it.s("id") !in replacedPreviewIds }
    }
    /**
     * Pull-to-refresh hook for the content server: download what changed (song catalog, artists) into
     * the app's files so the next reads see it, and return true when anything did. The app is in test mode until the
     * server is connected: everything comes from the bundled assets and installed packs, so there is nothing to fetch.
     */
    suspend fun syncRemote(): Boolean = false
    /** Registered artists: shown in Explore even before their first song is published. */
    suspend fun artists(): List<JsonObject> = withContext(cpu) {
        val text = try { assetText("artists.json") } catch(_: java.io.FileNotFoundException) { return@withContext emptyList() }
        JsonParser.parseString(text).asJsonObject.a("artists").filter { it.s("name").isNotBlank() }
    }
    suspend fun installedLesson(id: String): JsonObject? = withContext(io) {
        val row = dao.installed(id) ?: run { lessonCache.remove(id); return@withContext null }
        val file = File(row.activePath, "lesson.json")
        check(file.isFile && row.state in listOf("VERIFIED", "BUNDLED", "DIRECT", "DIRECT_TEST", "LOCAL_PASSWORD")) { "Installed package is unavailable" }
        require(file.length() <= 4 * 1024 * 1024)
        lessonCache[id]?.takeIf { it.row == row }?.let { return@withContext it.data }
        val bytes = file.inputStream().use { it.readBytes() }
        withContext(cpu) { com.hydro.reedance.contract.PackVerifier.strictJson(bytes, 4 * 1024 * 1024) }
            .also { lessonCache[id] = CachedLesson(row, it) }
    }
    /** The song's audio, or null when the learner removed it to free space (MEDIA_OFFLOAD_ANDROID_FA.md §5, never an error). */
    suspend fun audioFile(id: String, lesson: JsonObject): File? = withContext(io) {
        val row = dao.installed(id) ?: error("Package not installed")
        val name = lesson.obj("media").obj("audio").s("path")
        require(name.isNotBlank() && '/' !in name && '\\' !in name)
        File(row.activePath, name).takeIf { it.isFile }
    }
    suspend fun storyAudioFile(id: String, lesson: JsonObject): File? = withContext(io) {
        val row = dao.installed(id) ?: return@withContext null
        val name = lesson.obj("media").obj("storyAudio").s("path")
        if(name !in listOf("story.mp3", "story.m4a", "story.wav")) return@withContext null
        File(row.activePath, name).takeIf { it.isFile }
    }
    /** Song class voices (class-teacher.* and class-model.*), only when both are installed. */
    suspend fun classAudioFiles(id: String, lesson: JsonObject): Pair<File, File>? = withContext(io) {
        val row = dao.installed(id) ?: return@withContext null
        val media = lesson.obj("media")
        val teacher = media.obj("classTeacher").s("path")
        val model = media.obj("classModel").s("path")
        if(teacher !in listOf("class-teacher.mp3", "class-teacher.m4a", "class-teacher.wav")) return@withContext null
        if(model !in listOf("class-model.mp3", "class-model.m4a", "class-model.wav")) return@withContext null
        val files = File(row.activePath, teacher) to File(row.activePath, model)
        files.takeIf { it.first.isFile && it.second.isFile }
    }
    /** Teacher voices: one box file `voice-<boxId>.<ext>` (V11 guarantees the name), or null when not installed. */
    suspend fun voiceAudioFile(id: String, boxId: String, path: String): File? = withContext(io) {
        val row = dao.installed(id) ?: return@withContext null
        if(path !in listOf("mp3", "m4a", "wav").map { "voice-$boxId.$it" }) return@withContext null
        File(row.activePath, path).takeIf { it.isFile }
    }
    suspend fun coverPath(id: String, lesson: JsonObject): String? = withContext(io) {
        val row = dao.installed(id) ?: return@withContext null
        val name = lesson.obj("media").obj("cover").s("path")
        if(name.isBlank()) return@withContext null
        File(row.activePath, name).takeIf { it.isFile }?.path
    }
}
