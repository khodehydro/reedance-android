package com.hydro.reedance.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.comments.CommentServices
import com.hydro.reedance.comments.CommentThread
import com.hydro.reedance.comments.ContentLikes
import com.hydro.reedance.comments.JalaliText
import com.hydro.reedance.comments.compactCount
import kotlinx.coroutines.launch

/** A content's likes and the toggle; the same store as the download page, so a like shows on both. */
internal class ContentLikeState(val likes: ContentLikes?, val toggle: () -> Unit)

/** Likes of a song or ReeTalk lesson ([thread] keys them like its comments); [publishedLikes]: the catalog total. */
@Composable internal fun rememberContentLikes(thread: CommentThread, publishedLikes: Int?): ContentLikeState {
    val context = LocalContext.current
    val repository = remember(context) { CommentServices.likes(context) }
    val likes by remember(thread, publishedLikes) { repository.observe(thread, publishedLikes) }.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val failed = tr("انجام نشد؛ دوباره تلاش کن.", "That didn't work. Please try again.")
    val current = rememberUpdatedState(likes)
    val toggle = remember(thread) {
        {
            current.value?.let { now ->
                scope.launch {
                    try { repository.setLiked(thread, !now.likedByMe) }
                    catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch(ignored: Exception) { android.widget.Toast.makeText(context, failed, android.widget.Toast.LENGTH_SHORT).show() }
                }
            }
            Unit
        }
    }
    return ContentLikeState(likes, toggle)
}

/** The heart springs when it fills. */
@Composable private fun likePop(liked: Boolean): Float {
    val reduced = LocalReducedMotion.current
    val pop = remember { Animatable(1f) }
    LaunchedEffect(liked) {
        if(liked && !reduced) { pop.snapTo(.6f); pop.animateTo(1f, spring(dampingRatio = .4f, stiffness = 700f)) }
    }
    return pop.value
}

@Composable private fun likeDescription(likes: ContentLikes?): Pair<String, String> {
    val fa = LocalFa.current
    val count = likes?.count ?: 0
    val label = if(fa) "پسندیدن، ${JalaliText.digits(count, true)} پسند" else "Like, $count likes"
    val state = if(likes?.likedByMe == true) tr("پسندیده‌ای", "Liked") else tr("نپسندیده‌ای", "Not liked")
    return label to state
}

/**
 * The playback card's like: a heart over its count, beside the song title. It fits inside the cover's height, so the
 * card keeps its size.
 */
@Composable internal fun PlaybackLikeButton(state: ContentLikeState, modifier: Modifier = Modifier) {
    val likes = state.likes
    val liked = likes?.likedByMe == true
    val colors = MaterialTheme.colorScheme
    val fa = LocalFa.current
    val ink by animateColorAsState(if(liked) LikeRed else colors.onSurface, tween(160), label = "playback-like-ink")
    val scale = likePop(liked)
    val (label, stateText) = likeDescription(likes)
    Column(modifier.widthIn(min = 48.dp).clip(InsetControlShape)
        .clickable(enabled = likes != null, role = Role.Button, onClick = state.toggle)
        .semantics(mergeDescendants = true) { contentDescription = label; stateDescription = stateText }
        .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        AppIcon(if(liked) UiIcons.HeartFilled else UiIcons.Heart, null, Modifier.size(24.dp).scale(scale), ink)
        Text(likes?.let { compactCount(it.count, fa) } ?: " ", Modifier.clearAndSetSemantics { }, fontSize = 11.sp,
            fontWeight = FontWeight.Bold, color = if(liked) LikeRed else colors.onSurfaceVariant, maxLines = 1)
    }
}

/** A small heart-and-count pill for a page header (ReeTalk lessons while reading). */
@Composable internal fun LikePill(state: ContentLikeState, modifier: Modifier = Modifier) {
    val likes = state.likes
    val liked = likes?.likedByMe == true
    val colors = MaterialTheme.colorScheme
    val fa = LocalFa.current
    val scale = likePop(liked)
    val (label, stateText) = likeDescription(likes)
    val container by animateColorAsState(if(liked) LikeRed.copy(alpha = .14f) else colors.surfaceContainerHigh.copy(alpha = .9f),
        tween(160), label = "like-pill")
    Surface(onClick = state.toggle, enabled = likes != null, shape = CircleShape, color = container,
        contentColor = if(liked) LikeRed else colors.onSurface,
        modifier = modifier.heightIn(min = 36.dp).semantics(mergeDescendants = true) { contentDescription = label; stateDescription = stateText }) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppIcon(if(liked) UiIcons.HeartFilled else UiIcons.Heart, null, Modifier.size(18.dp).scale(scale), if(liked) LikeRed else colors.onSurface)
            Text(likes?.let { compactCount(it.count, fa) } ?: "—", Modifier.clearAndSetSemantics { },
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}
