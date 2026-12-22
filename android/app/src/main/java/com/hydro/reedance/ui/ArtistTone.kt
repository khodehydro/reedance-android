package com.hydro.reedance.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.hydro.reedance.data.s
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The picture an artist card shows: the registered profile photo, else the first song's cover (the same order
 * [ArtistCover] draws them in, so the colour always comes from the picture the learner sees).
 */
internal fun artistPhotoUrl(artist: ExploreArtist): String = artist.imageUrl.ifBlank {
    artist.songs.firstOrNull { it.s("coverUrl").isNotBlank() }?.s("coverUrl").orEmpty()
}

/** Detected tones, per picture URL; a picture with no usable colour is remembered so it is never read twice. */
private val artistTones = java.util.concurrent.ConcurrentHashMap<String, Int>()
private val noArtistTone = java.util.Collections.synchronizedSet(HashSet<String>())

/**
 * The artist card's colour, detected from the artist's own cover once it has loaded — the same saturation-weighted
 * [coverTone] the player builds its halo from — so the count badge, the ring around the photo and the card's wash all
 * belong to that picture rather than to a fixed palette. [fallback] shows until the picture is read (or when it has none).
 */
@Composable internal fun rememberArtistTone(url: String, fallback: Color): Color {
    val context = LocalContext.current
    var found by remember(url) { mutableStateOf(artistTones[url]?.let { Color(it) }) }
    LaunchedEffect(url) {
        if(found != null || url.isBlank() || url in noArtistTone) return@LaunchedEffect
        val bitmap: android.graphics.Bitmap? = try {
            cachedRemoteCover(url) ?: remoteCover(context, url)
        } catch(cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch(_: Exception) {
            null
        }
        val tone = bitmap?.let { withContext(Dispatchers.Default) { coverTone(it) } }
        if(tone == null) noArtistTone += url else {
            artistTones[url] = tone
            found = Color(tone)
        }
    }
    return animateColorAsState(found ?: fallback, tween(500), label = "artist-tone").value
}
