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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hydro.reedance.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val songLanguages = TARGET_LANGUAGES

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun MainHeader(targetLanguage: String, onLanguage: (String) -> Unit, settings: () -> Unit) {
    var choosingLanguage by rememberSaveable { mutableStateOf(false) }
    val selected = songLanguages.firstOrNull { it.code == targetLanguage } ?: songLanguages.first()
    val selectedName = languageDisplayName(selected.code)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PressIconButton({ choosingLanguage = true }, Modifier.size(48.dp)) {
            Image(painterResource(selected.flag), tr("انتخاب زبان آهنگ: $selectedName", "Choose song language: $selectedName"), Modifier.size(32.dp).clip(CircleShape))
        }
        CyclingBrand(Modifier.weight(1f))
        // Settings only (a gear): the account has its own tab after Learn.
        PressIconButton(settings, Modifier.size(48.dp)) {
            Surface(Modifier.size(36.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Box(contentAlignment = Alignment.Center) {
                    AppIcon(UiIcons.Gear, tr("تنظیمات", "Settings"), Modifier.size(20.dp))
                }
            }
        }
    }
    if(choosingLanguage) ReedanceBottomSheet(onDismissRequest = { choosingLanguage = false }) {
        val dismissSheet = LocalSheetDismiss.current
        // Seven languages: the list scrolls so the last row stays reachable on small screens and large fonts.
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("زبان آهنگ‌ها", "Song language"), style = MaterialTheme.typography.titleLarge)
            Text(tr("می‌خواهی با آهنگ‌های کدام زبان یاد بگیری؟", "Which language would you like to learn through music?"), style = MaterialTheme.typography.bodyMedium)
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
    }
}

// The timer and animation state are isolated here: no periodic catalog recomposition.
@Composable private fun CyclingBrand(modifier: Modifier = Modifier) {
    val reduced = LocalReducedMotion.current
    val paused = LocalBackgroundMotion.current.paused
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var showLogo by remember { mutableStateOf(false) }
    LaunchedEffect(reduced, paused, lifecycle) {
        if(reduced) showLogo = false
        if(!reduced && !paused) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while(isActive) {
                delay(3_000)
                showLogo = !showLogo
            }
        }
    }
    Box(modifier.height(48.dp).clipToBounds().clearAndSetSemantics { contentDescription = "Reedance" }, contentAlignment = Alignment.Center) {
        AnimatedContent(targetState = showLogo && !reduced, contentAlignment = Alignment.Center,
            transitionSpec = {
                (slideInVertically(tween(450)) { it } + fadeIn(tween(450))) togetherWith
                    (slideOutVertically(tween(450)) { -it } + fadeOut(tween(450))) using null
            }, label = "header-brand") { logo ->
            if(logo) Image(painterResource(R.drawable.reedance_header), null, Modifier.size(40.dp))
            else Text("Reedance", maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = BrandFont, fontWeight = FontWeight.Black))
        }
    }
}
