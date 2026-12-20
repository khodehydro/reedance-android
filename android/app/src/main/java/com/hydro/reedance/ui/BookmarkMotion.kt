package com.hydro.reedance.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics

@Composable internal fun AnimatedBookmarkIcon(saved: Boolean, description: String? = null,
    tint: Color = if(saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier) {
    val duration = if(LocalReducedMotion.current) 0 else 180
    AnimatedContent(saved, transitionSpec = {
        (fadeIn(tween(duration)) + scaleIn(tween(duration), initialScale = .65f)) togetherWith
            (fadeOut(tween(duration)) + scaleOut(tween(duration), targetScale = .8f))
    }, label = "bookmark-fill") { selected ->
        AppIcon(if(selected) UiIcons.BookmarkFilled else UiIcons.Bookmark, description, modifier, tint = tint)
    }
}

@Composable internal fun BookmarkButton(saved: Boolean, onClick: () -> Unit) {
    val state = if(saved) tr("نشان‌شده", "Saved") else tr("نشان نشده", "Not saved")
    PressIconButton(onClick, Modifier.semantics { selected = saved; stateDescription = state }) {
        AnimatedBookmarkIcon(saved, tr("نشان کردن آهنگ", "Bookmark song"))
    }
}

/**
 * The Leitner box of a word card (a package): its own mark, next to — and separate from — the library bookmark. A
 * word can sit in the library, in the box, in both, or in neither (data/AppModel.toggleLeitner).
 */
@Composable internal fun LeitnerButton(saved: Boolean, onClick: () -> Unit) {
    val state = if(saved) tr("در لایتنر", "In Leitner") else tr("در لایتنر نیست", "Not in Leitner")
    RoundCardButton(onClick, Modifier.semantics {
        selected = saved
        stateDescription = state
    }) {
        AnimatedLeitnerIcon(saved, if(saved) tr("برداشتن از لایتنر", "Remove from Leitner") else tr("افزودن به لایتنر", "Add to Leitner"),
            tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
    }
}

/** The box outline, becoming solid once the word is in the review box. */
@Composable internal fun AnimatedLeitnerIcon(saved: Boolean, description: String?, modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val duration = if(LocalReducedMotion.current) 0 else 180
    AnimatedContent(saved, transitionSpec = {
        (fadeIn(tween(duration)) + scaleIn(tween(duration), initialScale = .65f)) togetherWith
            (fadeOut(tween(duration)) + scaleOut(tween(duration), targetScale = .8f))
    }, label = "leitner-box") { inBox ->
        AppIcon(if(inBox) UiIcons.BoxFilled else UiIcons.Box, description, modifier, tint = tint)
    }
}

/** Learning-card bookmark: the same round tonal button as the card's play control; labels remain for TalkBack. */
@Composable internal fun ItemBookmarkButton(saved: Boolean, onClick: () -> Unit) {
    val state = if(saved) tr("نشان‌شده", "Saved") else tr("نشان نشده", "Not saved")
    RoundCardButton(onClick, Modifier.semantics {
        selected = saved
        stateDescription = state
    }) {
        AnimatedBookmarkIcon(saved, if(saved) tr("حذف نشان", "Remove bookmark") else tr("نشان کردن", "Save for later"),
            tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
    }
}
