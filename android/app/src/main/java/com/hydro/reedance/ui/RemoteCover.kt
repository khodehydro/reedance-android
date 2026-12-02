package com.hydro.reedance.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val coverByteLimit = 4 * 1024 * 1024L
private const val diskCoverByteLimit = 64 * 1024 * 1024L
private const val diskCoverEntryLimit = 256
// Decoded images kept in memory: 1/8 of the heap, between 6 and 32 MB.
private val remoteCovers = object : LruCache<String, Bitmap>(
    (Runtime.getRuntime().maxMemory() / 8).coerceIn(6L * 1024 * 1024, 32L * 1024 * 1024).toInt()) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}
// One lock per URL (the same image is fetched once even if many tiles ask for it), and one
// short lock for disk writes and eviction. A slow download no longer holds up images that
// are already on disk.
private val urlLocks = ConcurrentHashMap<String, Mutex>()
private val diskLock = Mutex()
@Volatile private var legacyCacheMoved = false
private val coverClient = OkHttpClient.Builder().followRedirects(false)
    .callTimeout(15, TimeUnit.SECONDS).build()

/** Already-decoded image for [link], if any; lets a tile draw its image on the first frame. */
internal fun cachedRemoteCover(link: String): Bitmap? =
    if(link.isBlank()) null else allowedCoverUrl(link)?.let { remoteCovers.get(it.toString()) }

/**
 * Network images (song covers, artist photos, ReeTalk topic/season/dialogue covers) are
 * downloaded once and kept on disk, so screens and app restarts reuse them without data.
 * The store lives in app files (not the system-clearable cache) and is capped by size/count.
 */
internal suspend fun remoteCover(context: Context, link: String): Bitmap? {
    if(link.isBlank()) return null
    val url = allowedCoverUrl(link) ?: return null
    val key = url.toString()
    remoteCovers.get(key)?.let { return it }
    return withContext(Dispatchers.IO) {
        val lock = urlLocks.getOrPut(key) { Mutex() }
        try {
            lock.withLock {
                remoteCovers.get(key) ?: run {
                    val dir = artworkDir(context)
                    val name = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
                        .joinToString("") { "%02x".format(it.toInt() and 255) }
                    val file = File(dir, name)
                    readCachedCover(file)?.let { bitmap ->
                        file.setLastModified(System.currentTimeMillis())
                        remoteCovers.put(key, bitmap)
                        return@withLock bitmap
                    }
                    // A missing link was checked recently: do not probe the CDN again on every screen.
                    missingCovers[key]?.let { if(System.currentTimeMillis() - it < missingRetryMs) return@withLock null }
                    for(candidate in coverUrlCandidates(key)) {
                        val bytes = downloadCover(candidate) ?: continue
                        // Whatever the extension says, the bytes decide the format; undecodable files try the next link.
                        val bitmap = decodeRemoteCover(bytes) ?: continue
                        missingCovers.remove(key)
                        remoteCovers.put(key, bitmap)
                        diskLock.withLock { cacheCover(dir, file, bytes) }
                        return@withLock bitmap
                    }
                    missingCovers[key] = System.currentTimeMillis()
                    null
                }
            }
        } finally {
            if(!lock.isLocked) urlLocks.remove(key, lock)
        }
    }
}

private val missingCovers = ConcurrentHashMap<String, Long>()
private const val missingRetryMs = 5 * 60 * 1000L

private fun downloadCover(link: String): ByteArray? = try {
    val url = allowedCoverUrl(link) ?: throw IOException("not allowed")
    coverClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
        val body = response.body ?: return@use null
        if(!response.isSuccessful || body.contentLength() > coverByteLimit) return@use null
        val source = body.source()
        if(source.request(coverByteLimit + 1)) return@use null
        source.readByteArray()
    }
} catch(_: IOException) { null }

private fun artworkDir(context: Context): File {
    val dir = File(context.noBackupFilesDir, "remote-artwork")
    if(!legacyCacheMoved) {
        legacyCacheMoved = true
        // Earlier builds kept these in cacheDir; keep what was already downloaded.
        val legacy = File(context.cacheDir, "remote-artwork-v1")
        if(legacy.isDirectory && !dir.exists() && !legacy.renameTo(dir)) legacy.deleteRecursively()
    }
    return dir
}

private fun decodeRemoteCover(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if(bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) return null
    var sample = 1
    while(maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

private fun readCachedCover(file: File): Bitmap? {
    if(!file.isFile) return null
    val decoded = try {
        if(file.length() in 1..coverByteLimit) decodeRemoteCover(file.readBytes()) else null
    } catch(_: IOException) { null }
    if(decoded == null) file.delete()
    return decoded
}

// Keep the original validated bytes so offline/restarted screens share the artwork.
// Each file is written under its own temporary name and renamed into place; failure never
// prevents display.
private fun cacheCover(dir: File, file: File, bytes: ByteArray) {
    if(!dir.isDirectory && !dir.mkdirs()) return
    val pending = File(dir, file.name + ".pending")
    try {
        pending.writeBytes(bytes)
        if(!pending.renameTo(file)) return
        val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".pending") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        var count = files.size
        for(entry in files) {
            if(total <= diskCoverByteLimit && count <= diskCoverEntryLimit) break
            val size = entry.length()
            if(entry.delete()) { total -= size; count-- }
        }
    } catch(_: IOException) {
        // In low storage the in-memory image remains usable.
    } finally { pending.delete() }
}
