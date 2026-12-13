package com.hydro.reedance.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.hydro.reedance.data.a
import com.hydro.reedance.data.n
import com.hydro.reedance.data.obj
import com.hydro.reedance.install.InstalledReeView
import com.hydro.reedance.install.ReeViewFilm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/*
 * ReeView's look on top of the song pages: the film's own cover across the top of the film page and the scene page,
 * fully visible at the top and melting into the background (like the Gym and Leitner wash), and a picture of every
 * scene in the scene list.
 */

/** Small frames of the scenes (a list of 24 scenes stays well under the budget), keyed by clip, time and width. */
private val sceneFrames = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

/** At most two clips are opened at once, so a fast scroll through the list does not stall the phone. */
private val frameGate = Semaphore(2)

private fun frameKey(clip: File, atMs: Long, width: Int) = "${clip.path}@$atMs/$width"

/** The time of a scene's picture: just after its first sentence starts (someone is speaking), else its first second. */
internal fun reeViewSceneFrameMs(card: JsonObject): Long {
    val duration = card.obj("clip").n("durationMs")
    val first = card.a("lines").firstOrNull()
    val at = if(first != null) first.n("startMs") + ((first.n("endMs") - first.n("startMs")) / 3).coerceIn(0, 800) else 1_000L
    return if(duration > 0) at.coerceIn(0, (duration - 100).coerceAtLeast(0)) else at.coerceAtLeast(0)
}

/** A frame of [clip] at [atMs], at most [width] pixels on its long side (null for a clip this phone cannot read). */
internal suspend fun reeViewSceneFrame(clip: File, atMs: Long, width: Int): Bitmap? {
    val key = frameKey(clip, atMs, width)
    sceneFrames.get(key)?.let { return it }
    return frameGate.withPermit {
        withContext(Dispatchers.IO) {
            sceneFrames.get(key) ?: run {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(clip.path)
                    val us = atMs * 1000
                    val frame = if(Build.VERSION.SDK_INT >= 27)
                        retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, width, width)
                    else retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { full ->
                        val scale = width.toFloat() / maxOf(full.width, full.height)
                        if(scale >= 1f) full else Bitmap.createScaledBitmap(full, (full.width * scale).toInt().coerceAtLeast(1),
                            (full.height * scale).toInt().coerceAtLeast(1), true).also { if(it !== full) full.recycle() }
                    }
                    frame?.also { sceneFrames.put(key, it) }
                } catch(_: Exception) {
                    null
                } finally {
                    try { retriever.release() } catch(_: Exception) {}
                }
            }
        }
    }
}

/** A scene's picture, cropped to [modifier]'s box; a dark tile with a play mark until it is read (or if it can't be). */
@Composable internal fun ReeViewSceneThumb(clip: File?, atMs: Long, modifier: Modifier, width: Int = 384) {
    val key = clip?.let { frameKey(it, atMs, width) }
    val frame by produceState(key?.let { sceneFrames.get(it) }, key) {
        if(clip != null && value == null) value = reeViewSceneFrame(clip, atMs, width)
    }
    Box(modifier.background(Color(0xFF1C1C21)), contentAlignment = Alignment.Center) {
        val bitmap = frame
        if(bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        else AppIcon(UiIcons.PlayFilled, null, Modifier.size(18.dp), tint = Color.White.copy(alpha = .55f))
    }
}

/** The film's cover as a bitmap: the catalog cover, else the first scene's frame once installed; null while loading. */
@Composable private fun rememberFilmPicture(film: ReeViewFilm, installed: InstalledReeView?): Bitmap? {
    val context = LocalContext.current.applicationContext
    val url = film.coverUrl
    val clip = installed?.clips?.get("c-1")
    val picture by produceState(if(url.isNotBlank()) cachedRemoteCover(url) else null, url, clip) {
        if(url.isNotBlank()) {
            if(value != null) return@produceState
            // Like the cover tiles: retried while the page is open (offline, timeout).
            for(wait in listOf(0L, 3_000L, 10_000L, 30_000L)) {
                delay(wait)
                remoteCover(context, url)?.let { value = it; return@produceState }
            }
        } else if(clip != null) value = reeViewSceneFrame(clip, 1_000, 720)
    }
    return picture
}

/**
 * The film's cover behind the top of a ReeView page: the whole picture at the top, fading to the page background
 * (light and dark). [scrolled] is how far the page has scrolled, in pixels (a large value once its first item is
 * gone); the picture drifts up a little and fades out with it, so the content below always reads on the plain
 * background. Nothing is drawn until the cover is there.
 */
@Composable internal fun ReeViewBackdrop(film: ReeViewFilm, installed: InstalledReeView?, height: Dp = 440.dp, scrolled: () -> Float) {
    val picture = rememberFilmPicture(film, installed) ?: return
    val background = MaterialTheme.colorScheme.background
    val reduced = LocalReducedMotion.current
    Box(Modifier.fillMaxWidth().height(height).graphicsLayer {
        val distance = scrolled().coerceAtLeast(0f)
        val span = size.height * .85f
        alpha = (1f - distance / span).coerceIn(0f, 1f)
        if(!reduced) translationY = -distance.coerceAtMost(span) * .35f
    }) {
        Image(picture.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alignment = Alignment.Center)
        // A see-through dark layer over the picture, so the page's content stands apart from the cover behind it.
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = if(background.luminance() < .5f) .42f else .32f)))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to background.copy(alpha = 0f), .30f to background.copy(alpha = .12f), .62f to background.copy(alpha = .62f),
            .85f to background.copy(alpha = .92f), 1f to background)))
    }
}

/** The page header over the backdrop: clear while the cover shows, the plain background once the page scrolls. */
@Composable internal fun ReeViewHeaderSurface(solid: Boolean, content: @Composable () -> Unit) {
    val background = MaterialTheme.colorScheme.background
    val color by animateColorAsState(if(solid) background else background.copy(alpha = 0f),
        tween(if(LocalReducedMotion.current) 0 else 180), label = "reeview-header")
    Surface(color = color, contentColor = MaterialTheme.colorScheme.onSurface, tonalElevation = 0.dp, shadowElevation = 0.dp, content = content)
}

/** A header button that stays readable over the cover: a soft round backing while the header is clear. */
@Composable internal fun ReeViewHeaderButton(overCover: Boolean, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val backing by animateColorAsState(if(overCover) colors.surface.copy(alpha = .72f) else colors.surface.copy(alpha = 0f),
        tween(if(LocalReducedMotion.current) 0 else 180), label = "reeview-header-button")
    Surface(shape = CircleShape, color = backing, contentColor = colors.onSurface) { content() }
}
