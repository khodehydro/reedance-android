package com.hydro.reedance.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hydro.reedance.data.ActivePlayback
import com.hydro.reedance.data.MusicTrack
import com.hydro.reedance.data.isLocalTrackId
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection

/**
 * The mini player as a blue tab tucked behind the navigation bar: its lower part sits under the bar (the bar is drawn
 * over it), so it looks like part of the bar coming out from behind it. Laid out left to right: cover, name (scrolling
 * when long), play / pause, invite. [MiniPlayerTabHeight] tall; place it [MiniPlayerTabLift] above the bar's bottom.
 */
@Composable fun MiniPlayer(
    song: ActivePlayback,
    playing: Boolean,
    toggle: () -> Unit,
    openSong: () -> Unit,
    /** The playing song in the music queue (a phone song's art comes from it); null for a lesson's song. */
    track: MusicTrack? = null,
    compact: Boolean = false,
    menuWidth: () -> Dp = { navigationMenuWidth(compact) }
) {
    var shareDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Box(Modifier.fillMaxWidth().padding(horizontal = navigationMenuHorizontalInset + MiniPlayerTabInset), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.navigationBarWidth { menuWidth() - MiniPlayerTabInset * 2 }.height(MiniPlayerTabHeight)
            .clip(MiniPlayerTabShape).background(MiniPlayerTabColor)) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth().height(MiniPlayerTabContent).padding(start = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp).clip(InsetControlShape).clickable(onClick = openSong)
                        .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MiniCover(song, track)
                        // A long name scrolls sideways on its own.
                        MarqueeText(song.title, Modifier.weight(1f, fill = false), color = Color.White, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    PressIconButton(toggle, Modifier.size(44.dp)) {
                        AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled,
                            if(playing) tr("مکث", "Pause") else tr("پخش", "Play"), Modifier.size(17.dp), tint = Color.White)
                    }
                    PressIconButton({ shareDialog = true }, Modifier.size(44.dp)) {
                        AppIcon(UiIcons.CoffeeFilled, tr("دعوت دوستان", "Invite friends"), Modifier.size(18.dp), tint = Color.White)
                    }
                }
            }
        }
    }
    if(shareDialog) ShareAppDialog(onDismiss = { shareDialog = false }, onShare = {
        shareDialog = false
        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,
            "Reedance — learn languages through music. https://github.com/khodehydro/reedance-android")
        context.startActivity(Intent.createChooser(share, null))
    })
}

@Composable private fun MiniCover(song: ActivePlayback, track: MusicTrack?) {
    // A phone song: its album art from the phone (never a Reedance cover by its id); a note when it has none.
    if(isLocalTrackId(song.songId)) {
        val art = track?.let { phoneArtwork(it.id, it.uri, it.artworkUri, SmallArt) }
        Box(Modifier.size(30.dp).clip(CircleShape).background(Color.White.copy(alpha = .2f)), contentAlignment = Alignment.Center) {
            if(art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else AppIcon(UiIcons.MusicNoteFilled, null, Modifier.size(15.dp), tint = Color.White)
        }
        return
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val image = installedArtwork(song.coverPath.takeIf { song.coverUrl.isBlank() }, size)
    Box(Modifier.size(30.dp).clip(CircleShape).onSizeChanged { size = it }) {
        if(image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else CoverImage(song.songId, song.title, Modifier.fillMaxSize(), coverUrl = song.coverUrl)
    }
}

/** The tab's blue (the Home blue) and its top-rounded shape; its bottom is hidden under the navigation bar. */
private val MiniPlayerTabColor = UiTint.Blue
private val MiniPlayerTabShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
/** How much narrower the tab is than the bar on each side (the bar's rounded corners show around it). */
private val MiniPlayerTabInset = 14.dp
/** The visible row of controls, close above the bar: the bar's middle bump rises just into the empty space under the name. */
private val MiniPlayerTabContent = 44.dp
/** Below the controls: a thin strip, then the part hidden under the bar's flat top. */
private val MiniPlayerTabTucked = 4.dp + 22.dp
internal val MiniPlayerTabHeight = MiniPlayerTabContent + MiniPlayerTabTucked
/** The tab's bottom edge above the bar's bottom: the bar (64dp under its 16dp bump) covers its lowest 22dp. */
internal val MiniPlayerTabLift = 64.dp - 22.dp
