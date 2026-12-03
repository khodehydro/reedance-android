package com.hydro.reedance.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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

// Download ceiling. ReeTalk season/dialogue art is often a large PNG; it is shrunk before it is stored.
private const val coverByteLimit = 16 * 1024 * 1024L
private const val diskCoverByteLimit = 96 * 1024 * 1024L
private const val diskCoverEntryLimit = 1024
// Longest side kept in memory and on disk (the largest cover is a full-width 16:9 ReeTalk season card).
private const val coverMaxSide = 720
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
// No whole-call limit: a big cover on a slow connection keeps downloading while bytes arrive;
// only a stalled connection (no data for 20 s) fails.
private val coverClient = OkHttpClient.Builder().followRedirects(false)
    .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

/** Already-decoded image for [link], if any; lets a tile draw its image on the first frame. */
internal fun cachedRemoteCover(link: String): Bitmap? =
    if(link.isBlank()) null else allowedCoverUrl(link)?.let { remoteCovers.get(it.toString()) }

/**
 * Network images (song covers, artist photos, ReeTalk topic/season/dialogue covers) are
 * downloaded once and kept on disk, so screens and app restarts reuse them without data.
 * The store lives in app files (not the system-clearable cache) and is capped by size/count.
 */
internal suspend fun remoteCover(context: Context, link: String, keepInMemory: Boolean = true): Bitmap? {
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
                    val file = coverFile(dir, key)
                    readCachedCover(file)?.let { bitmap ->
                        file.setLastModified(System.currentTimeMillis())
                        if(keepInMemory) remoteCovers.put(key, bitmap)
                        return@withLock bitmap
                    }
                    // A missing link was checked recently: do not probe the CDN again on every screen.
                    missingCovers[key]?.let { if(System.currentTimeMillis() - it < missingRetryMs) return@withLock null }
                    var definitelyMissing = true
                    for(candidate in coverUrlCandidates(key)) {
                        val bytes = when(val result = downloadCover(candidate)) {
                            is CoverDownload.Bytes -> result.bytes
                            CoverDownload.Missing -> continue
                            // Offline, timed out or a server error: try again on the next visit, never "missing".
                            CoverDownload.Failed -> { definitelyMissing = false; continue }
                        }
                        // Whatever the extension says, the bytes decide the format; undecodable files try the next link.
                        val bitmap = decodeRemoteCover(bytes) ?: continue
                        missingCovers.remove(key)
                        if(keepInMemory) remoteCovers.put(key, bitmap)
                        // Stored already shrunk, so every later screen (and app start) opens it from disk at once.
                        diskLock.withLock { cacheCover(dir, file, compactCover(bitmap) ?: bytes) }
                        return@withLock bitmap
                    }
                    if(definitelyMissing) missingCovers[key] = System.currentTimeMillis()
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

private sealed interface CoverDownload {
    class Bytes(val bytes: ByteArray) : CoverDownload
    /** The server answered that this file does not exist (or is not a usable image). */
    data object Missing : CoverDownload
    /** No answer: offline, timeout, server error. Not remembered. */
    data object Failed : CoverDownload
}

private fun downloadCover(link: String): CoverDownload = try {
    val url = allowedCoverUrl(link) ?: throw IOException("not allowed")
    coverClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
        val code = response.code
        val body = response.body
        when {
            code == 404 || code == 410 || code in 300..399 -> CoverDownload.Missing
            !response.isSuccessful || body == null -> CoverDownload.Failed
            body.contentLength() > coverByteLimit -> CoverDownload.Missing
            else -> {
                val source = body.source()
                if(source.request(coverByteLimit + 1)) CoverDownload.Missing else CoverDownload.Bytes(source.readByteArray())
            }
        }
    }
} catch(_: IOException) { CoverDownload.Failed }

/**
 * Warm the cache for a screen that is not open yet (e.g. every ReeTalk season and dialogue cover),
 * a few at a time, so it shows its art immediately — also offline — however it is reached.
 */
internal suspend fun prefetchRemoteCovers(context: Context, links: Collection<String>) {
    // Only what is not on disk yet is downloaded; prefetched images are not held in memory.
    val pending = withContext(Dispatchers.IO) {
        val dir = artworkDir(context)
        links.mapNotNull { allowedCoverUrl(it)?.toString() }.distinct().filter { !coverFile(dir, it).isFile }
    }
    if(pending.isEmpty()) return
    val gate = Semaphore(3)
    coroutineScope {
        pending.forEach { link -> launch { gate.withPermit { remoteCover(context, link, keepInMemory = false) } } }
    }
}

/** The decoded (already downsampled) cover as a small file: PNG when it has transparency, else JPEG. */
private fun compactCover(bitmap: Bitmap): ByteArray? = try {
    java.io.ByteArrayOutputStream().use { out ->
        val format = if(bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        if(bitmap.compress(format, 90, out)) out.toByteArray() else null
    }
} catch(_: Exception) { null }

private fun coverFile(dir: File, key: String): File = File(dir, MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
    .joinToString("") { "%02x".format(it.toInt() and 255) })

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
    if(bounds.outWidth !in 1..8192 || bounds.outHeight !in 1..8192) return null
    // Cheap power-of-two decode to just above the target, then one smooth scale to it.
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    var sample = 1
    while(longest / (sample * 2) >= coverMaxSide) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val side = maxOf(decoded.width, decoded.height)
    if(side <= coverMaxSide) return decoded
    val scale = coverMaxSide.toFloat() / side
    return Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
        .also { if(it !== decoded) decoded.recycle() }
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
