package com.hydro.reedance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.domain.*
import com.hydro.reedance.install.DirectSongPack
import com.hydro.reedance.install.PackVersions
import com.hydro.reedance.install.StudioEmbeddedKeys
import com.hydro.reedance.install.Update
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The desktop's media offload fixture (`contracts/v1/fixtures/media-offload/index.json`, MEDIA_OFFLOAD_ANDROID_FA.md
 * §12, Studio 1.0.72): removable files of the six real packs and the voices lesson, the 8 update decisions, the 7
 * restore plans and the 6 feature sets; plus the reconcile rules of §4.3 and the five media groups. "The same pack" is
 * the same version (deterministic packs): no hash is compared.
 */
class PackMediaTest {
    private fun resource(path: String) = javaClass.getResourceAsStream("/$path")!!.readBytes()
    private val index = JsonParser.parseString(resource("media-offload/index.json").decodeToString()).asJsonObject
    private val packs = index.getAsJsonArray("packs").map { it.asJsonObject }.associateBy { it.get("key").asString }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Every file of a fixture pack, decrypted with the test key: name → bytes. */
    private fun files(pack: JsonObject): Map<String, ByteArray> {
        val bytes = resource(pack.get("file").asString)
        val idLength = bytes[8].toInt() and 255
        val header = 29 + idLength
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(StudioEmbeddedKeys.packKey(), "AES"), GCMParameterSpec(128, bytes.copyOfRange(9 + idLength, 21 + idLength)))
        cipher.updateAAD(bytes, 0, header)
        val zip = cipher.doFinal(bytes, header, bytes.size - header)
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(zip.inputStream()).use { input -> while(true) { val e = input.nextEntry ?: break; out[e.name] = input.readBytes() } }
        return out
    }

    private fun kind(id: String) = PackKind.of(id)!!
    private fun content(pack: JsonObject): JsonObject =
        JsonParser.parseString(files(pack).getValue(pack.get("contentEntry").asString).decodeToString()).asJsonObject
    private fun groups(list: com.google.gson.JsonArray) = list.map { MediaGroup.of(it.asString)!! }

    @Test fun removableFilesOfTheRealPacks() {
        assertEquals(6, packs.size)
        packs.values.forEach { pack ->
            val key = pack.get("key").asString
            val all = files(pack)
            val json = JsonParser.parseString(all.getValue(pack.get("contentEntry").asString).decodeToString()).asJsonObject
            assertEquals(key, pack.get("sha256").asString, sha(resource(pack.get("file").asString)))
            assertEquals(key, pack.get("contentSha256").asString, sha(all.getValue(pack.get("contentEntry").asString)))
            val expected = pack.getAsJsonArray("removable").map { it.asJsonObject }
            val removable = PackMediaPlan.removable(kind(pack.get("kind").asString), json)
            assertEquals(key, expected.map { RemovableMedia(MediaGroup.of(it.get("group").asString)!!, it.get("path").asString, it.get("sha256").asString) }, removable)
            expected.forEach { assertEquals(key, it.get("bytes").asLong, all.getValue(it.get("path").asString).size.toLong()) }
            removable.forEach { assertEquals(key, it.sha256, sha(all.getValue(it.path))) }
            assertEquals(key, groups(pack.getAsJsonArray("groups")), PackMediaPlan.groups(kind(pack.get("kind").asString), json))
            val storage = PackMediaPlan.packStorage(kind(pack.get("kind").asString), json, all.mapValues { it.value.size.toLong() })
            assertEquals(key, pack.get("keptBytes").asLong, storage.keptBytes)
            assertEquals(key, pack.get("removableBytes").asLong, storage.removableBytes)
            // The content entry and the cover are never removable.
            assertTrue(key, pack.getAsJsonArray("kept").map { it.asJsonObject.get("path").asString }.none { path -> removable.any { it.path == path } })
        }
    }

    @Test fun removableFilesOfTheLesson() {
        val lessons = index.getAsJsonArray("lessons").map { it.asJsonObject }
        assertEquals(listOf("voices.lesson.json"), lessons.map { it.get("file").asString })
        lessons.forEach { lesson ->
            val file = lesson.get("file").asString
            val json = JsonParser.parseString(resource(file).decodeToString()).asJsonObject
            val expected = lesson.getAsJsonArray("removable").map { it.asJsonObject }
                .map { RemovableMedia(MediaGroup.of(it.get("group").asString)!!, it.get("path").asString, it.get("sha256").asString) }
            assertEquals(file, expected, PackMediaPlan.removable(kind(lesson.get("kind").asString), json))
            assertEquals(file, groups(lesson.getAsJsonArray("groups")), PackMediaPlan.groups(kind(lesson.get("kind").asString), json))
        }
    }

    /**
     * decideUpdate: restore-media / up-to-date / update. The app reads no catalog version: the fixture's `packageVersion`
     * stands for the pack the host serves, so the host's file changed exactly when it differs from the installed version
     * (deterministic packs). An older pack on the host shows «به‌روزرسانی» and is then refused by the installer.
     */
    @Test fun everyUpdateDecision() {
        val cases = index.getAsJsonArray("update").map { it.asJsonObject }
        assertEquals(8, cases.size)
        cases.forEach { case ->
            val installed = case.getAsJsonObject("installed")
            val installedVersion = installed.get("version").asInt
            val served = case.getAsJsonObject("catalog").get("packageVersion").asInt
            val state = DirectSongPack.decide(case.getAsJsonObject("catalog"), installedVersion, hostChanged = served != installedVersion,
                mediaRemoved = installed.get("mediaRemoved")?.asBoolean == true)
            val name = case.get("name").asString
            when(case.get("expect").asString) {
                "restore-media" -> assertEquals(name, Update.RESTORE_MEDIA, state)
                "up-to-date" -> assertEquals(name, Update.UP_TO_DATE, state)
                "update" -> {
                    assertEquals(name, Update.AVAILABLE, state)
                    PackVersions.requireInstallable(served, installedVersion, installedVersion)
                }
                "refuse" -> assertTrue("$name: $state", runCatching { PackVersions.requireInstallable(served, installedVersion, installedVersion) }.isFailure)
                else -> fail(name)
            }
        }
    }

    @Test fun everyRestorePlan() {
        val cases = index.getAsJsonArray("restore").map { it.asJsonObject }
        assertEquals(7, cases.size)
        cases.forEach { case ->
            val name = case.get("name").asString
            val installed = case.getAsJsonObject("installed")
            val pack = packs.getValue(installed.get("pack").asString)
            val downloaded = packs.getValue(case.get("downloaded").asString)
            val plan = PackMediaPlan.planMediaRestore(kind(pack.get("kind").asString), content(pack),
                InstalledMedia(installed.get("version").asInt, groups(installed.getAsJsonArray("removed"))),
                downloaded.get("version").asInt)
            when(case.get("expect").asString) {
                "restore-media" -> assertEquals(name, case.getAsJsonArray("files").map { it.asString }, (plan as RestorePlan.RestoreMedia).files.map { it.path })
                "nothing-removed" -> assertEquals(name, RestorePlan.NothingRemoved, plan)
                "update" -> assertEquals(name, RestorePlan.Update, plan)
                "refuse" -> assertEquals(name, RestorePlan.Refuse(case.get("reason").asString), plan)
                else -> fail(name)
            }
        }
    }

    @Test fun everyFeatureSet() {
        val cases = index.getAsJsonArray("features").map { it.asJsonObject }
        assertEquals(6, cases.size)
        cases.forEach { case ->
            val source = case.get("source").asString
            val json = packs[source]?.let(::content) ?: JsonParser.parseString(resource(source).decodeToString()).asJsonObject
            val f = PackMediaPlan.offlineFeatures(kind(case.get("kind").asString), json, groups(case.getAsJsonArray("removed")))
            val e = case.getAsJsonObject("expect")
            val name = case.get("name").asString
            val keys = listOf("songAudio", "storyNarration", "voicesAudio", "voicesListenChecks", "dialogueAudio", "clipVideo", "text")
            assertEquals(name, keys.toSet(), e.keySet())
            assertEquals(name, keys.map { e.get(it).asBoolean },
                listOf(f.songAudio, f.storyNarration, f.voicesAudio, f.voicesListenChecks, f.dialogueAudio, f.clipVideo, f.text))
        }
    }

    @Test fun recordsRoundTripAndDropWhatTheyDoNotKnow() {
        val records = OffloadRecords().with("quiet-step", OffloadRecord(4, listOf(MediaGroup.SONG, MediaGroup.STORY), 1795773600000, 7340032))
            .with("reeview:en-lighthouse", OffloadRecord(1, listOf(MediaGroup.CLIPS), 1795777200000, 96468992))
        assertFalse(records.toJson().contains("sha256")) // the version alone names the pack
        assertEquals(records, OffloadRecords.parse(records.toJson()))
        assertEquals(OffloadRecords(), OffloadRecords.parse("not json"))
        assertEquals(OffloadRecords(), OffloadRecords.parse("""{"v":2,"items":{}}"""))
        val odd = OffloadRecords.parse("""{"v":1,"items":{"a":{"version":1,"sha256":"x","removed":["song","gold"],"removedAt":1,"freedBytes":2},"b":{"version":"x"}}}""")
        assertEquals(listOf(MediaGroup.SONG), odd.items.getValue("a").removed)
        assertFalse("b" in odd.items)
    }

    /** The song class is gone (Studio 1.0.67, handoff §D-3): five groups, and no class feature. */
    @Test fun fiveMediaGroupsAndNoClassFeature() {
        assertEquals(listOf("song", "story", "voices", "dialogue", "clips"), MediaGroup.entries.map { it.id })
        assertNull(MediaGroup.of("class"))
        val fields = OfflineFeatures::class.java.declaredFields.filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }.map { it.name }
        assertEquals(setOf("songAudio", "storyNarration", "voicesAudio", "voicesListenChecks", "dialogueAudio", "clipVideo"), fields.toSet())
    }

    /** §4.3 steps 2–6 on the voices lesson (song + three voice box files). */
    @Test fun reconcileFollowsTheSixSteps() {
        val lesson = JsonParser.parseString(resource("voices.lesson.json").decodeToString()).asJsonObject
        fun run(record: OffloadRecord?, onDisk: Set<String>, hashOk: Boolean = true) =
            reconcileOffload(PackKind.SONG, lesson, 3, record, { it in onDisk }, { hashOk }, now = 99)
        val all = setOf("lesson.json", "audio.wav", "voice-v-1.mp3", "voice-v-2.mp3", "voice-v-3.mp3")
        // Complete and no record: nothing.
        assertEquals(ReconcileResult(null, emptyList()), run(null, all))
        // Step 3: recorded but the removal stopped before the files went (and the restore check fails): finish it.
        val song = OffloadRecord(3, listOf(MediaGroup.SONG), 5, 100)
        assertEquals(ReconcileResult(song, listOf("audio.wav")), run(song, all, hashOk = false))
        // Step 5: every file back with the right hash (a restore stopped before clearing): the group is complete again.
        assertEquals(ReconcileResult(null, emptyList()), run(song, all, hashOk = true))
        // Step 4: a missing file without a record is "without this audio"; the group's other files go too.
        val missing = run(null, all - "voice-v-2.mp3")
        assertEquals(listOf(MediaGroup.VOICES), missing.record!!.removed)
        assertEquals(listOf("voice-v-1.mp3", "voice-v-3.mp3"), missing.delete)
        // Step 2: a record of another version is dropped (the new install is complete).
        assertEquals(ReconcileResult(null, emptyList()), run(OffloadRecord(2, listOf(MediaGroup.SONG), 5, 100), all))
        // Removed and gone: kept as it is.
        assertEquals(ReconcileResult(song, emptyList()), run(song, all - "audio.wav"))
    }

    @Test fun sizesReadNaturally() {
        assertEquals("63 KB", formatBytes(64_044, fa = false))
        assertEquals("6.4 MB", formatBytes(6_710_886, fa = false))
        assertEquals("۶٫۴ مگابایت", formatBytes(6_710_886, fa = true))
        assertEquals("120 MB", formatBytes(125_829_120, fa = false))
    }
}
