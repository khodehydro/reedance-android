package com.hydro.reedance.ui

import com.hydro.reedance.domain.TARGET_LANGUAGES
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.graphics.ColorFilter
import com.hydro.reedance.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val songLanguages = TARGET_LANGUAGES

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun MainHeader(targetLanguage: String, onLanguage: (String) -> Unit, settings: () -> Unit, route: String = "home") {
    var choosingLanguage by rememberSaveable { mutableStateOf(false) }
    val selected = songLanguages.firstOrNull { it.code == targetLanguage } ?: songLanguages.first()
    val selectedName = languageDisplayName(selected.code)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PressIconButton({ choosingLanguage = true }, Modifier.size(48.dp)) {
            Image(painterResource(selected.flag), tr("انتخاب زبان آهنگ: $selectedName", "Choose song language: $selectedName"), Modifier.size(32.dp).clip(CircleShape))
        }
        // Home shows the brand (the two typographic logos); every other tab names itself in the middle («یادگیری»…).
        val title = mainHeaderTitle(route)
        AnimatedContent(targetState = title, modifier = Modifier.weight(1f), contentAlignment = Alignment.Center,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) using null }, label = "header-title") { name ->
            if(name == null) CyclingBrand(Modifier.fillMaxWidth())
            else Box(Modifier.fillMaxWidth().height(48.dp).semantics { heading() }, contentAlignment = Alignment.Center) {
                Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // Settings only (a gear): the account has its own tab after Learn.
        PressIconButton(settings, Modifier.size(48.dp)) {
            Surface(Modifier.size(36.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Box(contentAlignment = Alignment.Center) {
                    AppIcon(UiIcons.Gear, tr("تنظیمات", "Settings"), Modifier.size(20.dp))
                }
            }
        }
    }
    // The sheet in the page's colours, not the floating header's white-on-blue (FloatingHeader.kt).
    if(choosingLanguage) HeaderSheetTheme { ReedanceBottomSheet(onDismissRequest = { choosingLanguage = false }) {
        val dismissSheet = LocalSheetDismiss.current
        // Seven languages: the list scrolls so the last row stays reachable on small screens and large fonts.
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("زبان آهنگ‌ها", "Song language"), style = MaterialTheme.typography.titleLarge)
            Text(tr("می‌خوای با آهنگ‌های کدوم زبان یاد بگیری؟", "Which language would you like to learn through music?"), style = MaterialTheme.typography.bodyMedium)
            songLanguages.forEach { language ->
                val name = languageDisplayName(language.code)
                val comingSoon = !language.launched
                Row(Modifier.fillMaxWidth().alpha(if (comingSoon) 0.72f else 1f).clip(CircleShape).selectable(
                    selected = language.code == selected.code,
                    role = Role.RadioButton,
                    enabled = !comingSoon,
                    onClick = { dismissSheet { onLanguage(language.code) } }
                ).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Image(painterResource(language.flag), null, Modifier.size(36.dp).clip(CircleShape))
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (comingSoon) {
                        Text(tr("به‌زودی", "Coming soon"), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        PressRadioButton(language.code == selected.code, null)
                    }
                }
            }
        }
    } }
}

/** The header's middle on a main tab: null (the brand) on Home, else the tab's name as on the bottom bar. */
@Composable internal fun mainHeaderTitle(route: String): String? = when(route) {
    PlayerRoute -> tr("پلیر", "Player")
    "explore" -> tr("کشف", "Explore")
    ReeViewRoute -> tr("ری‌ویو", "ReeView")
    StudyHubRoute -> studySectionTitle(StudyHubRoute)
    AccountRoute -> tr("حساب", "Account")
    else -> null
}

// The timer and animation state are isolated here: no periodic catalog recomposition.
// The header's brand: the two typographic logos (Drop's logo_typo_en / logo_typo_fa) take turns every 3 s, starting with
// the app language's; reduced motion keeps that one. White masks tinted with the header's text colour (light, dark, ReeView).
private const val TypoEnAspect = 696f / 120f
private const val TypoFaAspect = 434f / 120f
@Composable private fun CyclingBrand(modifier: Modifier = Modifier) {
    val reduced = LocalReducedMotion.current
    val paused = LocalBackgroundMotion.current.paused
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val fa = LocalFa.current
    var other by remember { mutableStateOf(false) }
    LaunchedEffect(reduced, paused, lifecycle) {
        if(reduced) other = false
        if(!reduced && !paused) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while(isActive) {
                delay(3_000)
                other = !other
            }
        }
    }
    val ink = LocalContentColor.current
    Box(modifier.height(48.dp).clipToBounds().clearAndSetSemantics { contentDescription = "Reedance" }, contentAlignment = Alignment.Center) {
        AnimatedContent(targetState = fa != (other && !reduced), contentAlignment = Alignment.Center,
            transitionSpec = {
                (slideInVertically(tween(450)) { it } + fadeIn(tween(450))) togetherWith
                    (slideOutVertically(tween(450)) { -it } + fadeOut(tween(450))) using null
            }, label = "header-brand") { persian ->
            Image(painterResource(if(persian) R.drawable.reedance_typo_fa else R.drawable.reedance_typo_en), null,
                Modifier.height(if(persian) 24.dp else 22.dp).aspectRatio(if(persian) TypoFaAspect else TypoEnAspect),
                colorFilter = ColorFilter.tint(ink))
        }
    }
}
