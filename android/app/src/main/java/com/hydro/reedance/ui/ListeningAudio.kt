package com.hydro.reedance.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import java.io.File
import kotlinx.coroutines.CancellationException

/** Clip in the media timeline, never with a wall-clock timer or a padded seek. */
internal fun clipMediaItem(audio: File, startMs: Long?, endMs: Long?): androidx.media3.common.MediaItem {
    val item = androidx.media3.common.MediaItem.Builder().setUri(android.net.Uri.fromFile(audio))
    if(startMs != null && endMs != null) {
        item.setClippingConfiguration(androidx.media3.common.MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs).setEndPositionMs(endMs).build())
    }
    return item.build()
}

/** Main-thread ownership shared by all foreground previews, not the MediaSession. */
internal object ClipPlaybackOwner {
    private var stopCurrent: (() -> Unit)? = null
    fun claim(stop: () -> Unit) { stopCurrent?.invoke(); stopCurrent = stop }
    fun release(stop: () -> Unit) { if(stopCurrent === stop) stopCurrent = null }
}

/**
 * A listening question's clip, exactly the pack's `listen.startMs`–`endMs` (ANDROID_PACKS_HANDOFF_FA.md §B7.4).
 * A locked Premium pack plays nothing (the whole pack is locked; there is no free first part). [replay]: the answer
 * card's «پخش دوباره».
 */
@Composable internal fun ListeningAudio(model: AppModel, entry: GymQuestion, access: LessonAccess, replay: Boolean = false, onUnlock: () -> Unit) {
    val clip = entry.listening ?: return
    val clips = if(access.locked) emptyList() else listOf(CardClip(clip.startMs, clip.endMs))
    SongClipButton(model, entry.source, SongCardClips(clips, access.locked), onUnlock,
        label = if(replay) tr("پخش دوباره", "Play again") else tr("پخش تکهٔ آهنگ", "Play song clip"), gymStyle = true)
}

@Composable internal fun SongCardAudio(model: AppModel, source: JsonObject, card: JsonObject, section: String,
    access: LessonAccess, onUnlock: (() -> Unit)? = null, enabled: Boolean = true, compact: Boolean = false,
    tonal: Boolean = false) {
    if(!enabled) return
    val clips = remember(source, card, section, access) {
        val ids = when(section) {
            "vocabulary" -> songWordLineIds(source, card)
            // Grammar and notes (Studio 1.0.74) name several lines; a sentence or question one.
            "grammar", "notes" -> card.strings("lineIds")
            else -> listOf(card.s("lineId")).filter(String::isNotBlank)
        }
        songCardClips(source, ids, access)
    }
    SongClipButton(model, source, clips, onUnlock, compact = compact || tonal, tonal = tonal)
}

@Composable private fun SongClipButton(model: AppModel, source: JsonObject, clips: SongCardClips,
    onUnlock: (() -> Unit)? = null, label: String = tr("شنیدن در آهنگ", "Hear it in the song"), gymStyle: Boolean = false,
    compact: Boolean = false, tonal: Boolean = false) {
    if(clips.playable.isEmpty() && !(clips.locked && onUnlock != null)) return
    val installed by model.installedIds.collectAsState()
    val songId = source.s("songId")
    val file by produceState<Pair<JsonObject, File>?>(null, source, songId in installed) {
        value = null
        if(songId in installed) value = try { model.listeningAudio(source)?.let { source to it } }
        catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
    }
    val audio = file?.takeIf { it.first === source && songId in installed }?.second ?: return
    key(source, audio, clips) {
        ForegroundClipButtons(audio, clips.playable, label, onUnlock = onUnlock.takeIf { clips.locked }, beforePlay = model::pause, gymStyle = gymStyle, compact = compact, tonal = tonal)
    }
}

@Composable private fun ForegroundClipButtons(audio: File, clips: List<CardClip>, label: String,
    onUnlock: (() -> Unit)?, beforePlay: () -> Unit, gymStyle: Boolean, compact: Boolean = false, tonal: Boolean = false) {
    val active = LocalPageActive.current && LocalDeckInteractive.current
    var selected by remember(active) { mutableIntStateOf(-1) }
    var failed by remember(active) { mutableStateOf(false) }
    var last by remember(active) { mutableIntStateOf(-1) }
    val clip = clips.getOrNull(selected)
    if(active && clip != null) key(selected) {
        ClippedPlayback(audio, clip, music = true, beforePlay = beforePlay,
            onEnd = { selected = -1 }, onError = { failed = true; selected = -1 })
    }
    val select: (Int) -> Unit = { index ->
        if(clips.isEmpty()) onUnlock?.invoke()
        else { failed = false; selected = if(selected == index) -1 else index }
    }
    // One round button: a tap stops the clip or plays the next place it occurs in the song.
    if(compact) CompactClipButton(selected >= 0, label, active, tonal, failed) {
        if(selected >= 0 || clips.isEmpty()) select(selected.coerceAtLeast(0))
        else { last = (last + 1) % clips.size; select(last) }
    }
    else {
        ClipButtons(clips.size, selected, label, active, gymStyle, select)
        if(failed) ClipPlaybackError()
    }
}

/** A single, foreground-only player; the shared song session is never sought. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable internal fun ClippedPlayback(audio: File, clip: CardClip, music: Boolean = false,
    beforePlay: () -> Unit = {}, onEnd: () -> Unit, onError: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val pauseSong = rememberUpdatedState(beforePlay)
    val ended = rememberUpdatedState(onEnd)
    val failed = rememberUpdatedState(onError)
    DisposableEffect(context, lifecycle, audio, clip, music) {
        var player: ExoPlayer? = null
        val release = { player?.release(); player = null }
        val stop: () -> Unit = { release(); ended.value() }
        val observer = LifecycleEventObserver { _, event ->
            if(event == Lifecycle.Event.ON_PAUSE) {
                ClipPlaybackOwner.release(stop)
                stop()
            }
        }
        lifecycle.addObserver(observer)
        if(!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) ended.value()
        else try {
            ClipPlaybackOwner.claim(stop)
            pauseSong.value()
            val preview = ExoPlayer.Builder(context).build().also { player = it }
            if(music) preview.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            preview.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) { if(state == Player.STATE_ENDED) ended.value() }
                override fun onPlayerError(error: PlaybackException) { failed.value() }
            })
            preview.setMediaItem(clipMediaItem(audio, clip.startMs, clip.endMs))
            preview.prepare()
            preview.play()
        } catch(_: Exception) {
            ClipPlaybackOwner.release(stop)
            release()
            failed.value()
        }
        onDispose {
            lifecycle.removeObserver(observer)
            ClipPlaybackOwner.release(stop)
            release()
        }
    }
}

@Composable internal fun ClipButtons(count: Int, selected: Int, label: String, enabled: Boolean = true,
    gymStyle: Boolean = false, select: (Int) -> Unit) {
    PressOutlinedButton({ select(if(selected >= 0) selected else 0) }, modifier = Modifier.heightIn(min = 48.dp),
        enabled = enabled, shape = if(gymStyle) CircleShape else InsetControlShape,
        border = if(gymStyle) BorderStroke(1.dp, Color.White) else ButtonDefaults.outlinedButtonBorder(enabled),
        colors = if(gymStyle) ButtonDefaults.outlinedButtonColors(containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface) else ButtonDefaults.outlinedButtonColors()) {
        AppIcon(if(selected >= 0) UiIcons.PauseFilled else UiIcons.PlayFilled, null, Modifier.size(if(gymStyle) 20.dp else 18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if(selected >= 0) tr("توقف صدا", "Stop audio") else label)
    }
    if(count > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for(index in 0 until minOf(count, 8)) {
            val number = (index + 1).toString()
            PressFilterChip(selected = index == selected, enabled = enabled, onClick = { select(index) },
                label = { Text(tr(number.map { "۰۱۲۳۴۵۶۷۸۹"[it - '0'] }.joinToString(""), number)) })
        }
    }
}

/**
 * The round speaker control of the Review flashcard. [tonal] themes it for ordinary learning cards
 * (words, grammar, expressions); otherwise it is white-on-colour for the coloured flashcard.
 */
@Composable internal fun CompactClipButton(playing: Boolean, label: String, enabled: Boolean,
    tonal: Boolean = false, failed: Boolean = false, onClick: () -> Unit) {
    val icon: @Composable () -> Unit = {
        AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.VolumeFilled,
            if(playing) tr("توقف صدا", "Stop audio") else label, Modifier.size(20.dp))
    }
    if(tonal) { RoundCardButton(onClick, enabled = enabled, failed = failed, content = icon); return }
    PressFilledIconButton(onClick, Modifier.size(44.dp), enabled = enabled,
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White.copy(alpha = .2f),
            contentColor = Color.White, disabledContainerColor = Color.White.copy(alpha = .1f),
            disabledContentColor = Color.White.copy(alpha = .5f)), content = icon)
}

@Composable internal fun ClipPlaybackError() {
    Text(tr("پخش این تکه ممکن نیست. دوباره امتحان کن.", "Could not play this clip. Try again."), color = MaterialTheme.colorScheme.error)
}

@Composable internal fun ClipSubscriptionInfo(model: AppModel, dismiss: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(tr("اشتراک پریمیوم", "Premium subscription")) },
        text = { Text(tr("خرید اشتراک هنوز به فروشگاه متصل نشده؛ در این نسخه پرداختی انجام نمی‌شه.",
            "Subscription checkout is not connected yet. No payment is taken in this version.")) },
        confirmButton = { PressTextButton({ dismiss(); model.premiumRequired.tryEmit(Unit) }) { Text(tr("دیدن امکانات پریمیوم", "Explore Premium")) } },
        dismissButton = { PressTextButton(dismiss) { Text(tr("بعداً", "Later")) } })
}
