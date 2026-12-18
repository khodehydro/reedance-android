package com.hydro.reedance.install

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hydro.reedance.data.*
import java.io.File

/**
 * What the host said about a pack file when it was downloaded or checked: its `Last-Modified`, `ETag` and length.
 *
 * Versions are not written in the app: the only version is the one inside the pack (`release.contentVersionCode`,
 * `contentVersionCode`). Whether the host now serves another pack than the installed one is told by these headers, so a
 * new pack uploaded under the same link (`01.rdpack`) shows «به‌روزرسانی» without any change to the app.
 */
internal data class RemoteStamp(val lastModified: String? = null, val etag: String? = null, val length: Long? = null) {
    val known: Boolean get() = lastModified != null || etag != null || length != null

    fun toJson() = JsonObject().apply {
        lastModified?.let { addProperty("lastModified", it) }
        etag?.let { addProperty("etag", it) }
        length?.let { addProperty("length", it) }
    }

    companion object {
        /** From response headers; blank values and an unknown length (≤ 0) are dropped, a weak `W/` ETag prefix too. */
        fun of(lastModified: String?, etag: String?, length: Long?) = RemoteStamp(
            lastModified?.trim()?.takeIf { it.isNotEmpty() },
            etag?.trim()?.removePrefix("W/")?.takeIf { it.isNotEmpty() },
            length?.takeIf { it > 0 })

        fun fromJson(json: JsonObject?): RemoteStamp? = json?.let {
            of(it.s("lastModified"), it.s("etag"), it.get("length")?.takeIf { value -> value.isJsonPrimitive }?.asLong)
        }?.takeIf { it.known }
    }
}

internal object RemoteStamps {
    /**
     * Whether the host serves another file than the installed one: true → offer the update, false → up to date, null →
     * unknown (no answer, offline, or a host that sends none of the three headers), which shows nothing.
     *
     * A different length is always a different file; otherwise `Last-Modified` decides, then the `ETag`. An install
     * without a stamp (installed before stamps existed) counts as changed: the update downloads the pack once, and the
     * same version again only records the stamp (no reinstall, no error).
     */
    fun changed(installed: RemoteStamp?, host: RemoteStamp?): Boolean? {
        if(host == null || !host.known) return null
        if(installed == null || !installed.known) return true
        if(host.length != null && installed.length != null && host.length != installed.length) return true
        if(host.lastModified != null && installed.lastModified != null) return host.lastModified != installed.lastModified
        if(host.etag != null && installed.etag != null) return host.etag != installed.etag
        if(host.length != null && installed.length != null) return false
        return null
    }
}

/** The stamp of every installed pack (key: the song id, or `reeview:<movieId>`), a small JSON file in the app's files. */
internal class RemoteStampStore private constructor(private val file: File) {
    private var items: Map<String, RemoteStamp> = read()

    private fun read(): Map<String, RemoteStamp> = try {
        if(!file.isFile) emptyMap() else JsonParser.parseString(file.readText()).asJsonObject.entrySet().mapNotNull { (key, value) ->
            RemoteStamp.fromJson(value.takeIf { it.isJsonObject }?.asJsonObject)?.let { key to it }
        }.toMap()
    } catch(_: Exception) { emptyMap() }

    @Synchronized fun get(key: String): RemoteStamp? = items[key]

    @Synchronized fun put(key: String, stamp: RemoteStamp) {
        if(!stamp.known || items[key] == stamp) return
        save(items + (key to stamp))
    }

    @Synchronized fun remove(key: String) {
        if(key !in items) return
        save(items - key)
    }

    private fun save(next: Map<String, RemoteStamp>) {
        val json = JsonObject().apply { next.forEach { (key, stamp) -> add(key, stamp.toJson()) } }
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(json.toString())
        check(temp.renameTo(file)) { "Could not save the pack stamps" }
        items = next
    }

    companion object {
        @Volatile private var instance: RemoteStampStore? = null
        fun get(context: Context): RemoteStampStore = instance ?: synchronized(this) {
            instance ?: RemoteStampStore(File(context.applicationContext.filesDir, "remote_pack_stamps.json")).also { instance = it }
        }
    }
}
