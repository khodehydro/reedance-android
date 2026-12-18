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
    private data class CachedLesson(val row: InstalledPackage, val language: String, val data: JsonObject)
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
            // A song pack link (versioned `v000003.rdpack` or simple `01.rdpack`) with the catalog's required
            // `packageVersion` (PACK_FILE_NAMES_FA.md): without a well-formed version nothing is downloaded.
            // The catalog version drives the button (PackVersions.state); the installer checks the pack against it.
            if(com.hydro.reedance.install.DirectSongPack.installable(source)) {
                song.addProperty("remotePackReady", true)
                com.hydro.reedance.install.PackVersions.version(source)?.let { song.addProperty("packageVersion", it) }
            }
            if(actualId.isNotEmpty()) song.addProperty("id", actualId)
        }
        val replacedPreviewIds = mutableSetOf<String>()
        val installed = dao.installedPackages().filter { it.state in InstalledStates.USABLE }.mapNotNull { row ->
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
                    // What is on the device, for the update button (never inferred from the catalog).
                    addProperty("installedVersion", row.activeVersionCode)
                    // Media offload: what the learner removed (the «بدون صوت» badge, «دانلود صوت» instead of «به‌روزرسانی»).
                    val removed = offload.removed(row.songId)
                    if(removed.isNotEmpty()) addProperty("mediaRemoved", true)
                    if(com.hydro.reedance.domain.MediaGroup.SONG in removed) addProperty("audioRemoved", true)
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
    /**
     * The installed lesson in the learner's teaching language (TEACHING_LANGUAGES_FA.md §6): `lesson.json`, or the pack's
     * `lang-XX.json` when the teaching language is XX and that file is sound; a broken one falls back silently.
     */
    suspend fun installedLesson(id: String, language: String = LearningLanguage.teaching): JsonObject? = withContext(io) {
        val row = dao.installed(id) ?: run { lessonCache.remove(id); return@withContext null }
        val file = File(row.activePath, "lesson.json")
        check(file.isFile && row.state in InstalledStates.USABLE) { "Installed package is unavailable" }
        require(file.length() <= 4 * 1024 * 1024)
        lessonCache[id]?.takeIf { it.row == row && it.language == language }?.let { return@withContext it.data }
        val bytes = file.inputStream().use { it.readBytes() }
        val base = withContext(cpu) { com.hydro.reedance.contract.PackVerifier.strictJson(bytes, 4 * 1024 * 1024) }
        val lesson = if(language == "fa" || language == "en") base else teachingLesson(row, base, language)
        lesson.also { lessonCache[id] = CachedLesson(row, language, it) }
    }
    private val lessonValidator by lazy {
        com.hydro.reedance.install.LessonValidation(app.assets.open("lesson.schema.json").use {
            com.hydro.reedance.contract.PackVerifier.strictJson(it.readBytes(), 131072)
        })
    }
    private suspend fun teachingLesson(row: InstalledPackage, base: JsonObject, language: String): JsonObject {
        val dir = File(row.activePath)
        return withContext(cpu) {
            com.hydro.reedance.install.TeachingLanguages.select(base, language, row.activeVersionCode.toLong(), lessonValidator,
                read = { name -> File(dir, name).takeIf { it.isFile && it.length() <= 4 * 1024 * 1024 }?.readBytes() },
                log = { problem -> com.hydro.reedance.AppLog.w("teaching", "${row.songId}: $problem") }).lesson
        }
    }
    /** Teaching languages an installed song carries (its lang-XX.json files); empty when none or not installed. */
    suspend fun teachingLanguages(id: String): List<String> = withContext(io) {
        val row = dao.installed(id) ?: return@withContext emptyList()
        com.hydro.reedance.install.TeachingLanguages.available(File(row.activePath).list().orEmpty().asIterable())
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
