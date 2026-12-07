package com.hydro.reedance.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.alternateLyricLanguage
import java.util.Locale

/** A play action at the start of the original line; translation sits below the text, not the button. */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun LyricLine(line: JsonObject, mode: Int, active: Boolean, onPlay: () -> Unit, onToken: ((JsonObject) -> Unit)?, playing: Boolean = false, single: Boolean = false, onLine: (() -> Unit)? = null, songLanguage: String = "",
    highlighted: Set<String> = emptySet()) {
    val fa = LearningLanguage.persian
    val interfaceDirection = LayoutDirection.Rtl
    val lineAction = if(onLine == null) Modifier else Modifier.clip(GroupedCardShape)
        .clickable(onClickLabel = tr("یادگیری این خط", "Learn this line"), onClick = onLine)
    Panel(modifier = lineAction, tone = if(active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if(!single) PressIconButton(onPlay, Modifier.size(48.dp)) {
                    AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled,
                        if(playing) tr("مکث خط: ${line.s("text")}", "Pause line: ${line.s("text")}") else tr("پخش خط: ${line.s("text")}", "Play line: ${line.s("text")}"), Modifier.size(18.dp),
                        tint = if(active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    alternateLyricLanguage(songLanguage, line.s("language"))?.let { language ->
                        val code = language.uppercase(Locale.ROOT)
                        val names = remember(language) {
                            val locale = Locale.forLanguageTag(language)
                            locale.getDisplayLanguage(Locale.forLanguageTag("fa")) to locale.getDisplayLanguage(Locale.ENGLISH)
                        }
                        val label = tr(names.first, names.second).takeUnless { it.isBlank() || it.equals(language, ignoreCase = true) } ?: code
                        Surface(Modifier.align(if(single) Alignment.CenterHorizontally else Alignment.Start),
                            shape = InsetControlShape, color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
                            Text(label, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = if(single) Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(2.dp)) {
                        val markColor = MaterialTheme.colorScheme.primary
                        val importantLabel = tr("واژهٔ مهم", "Key word")
                        line.a("tokens").forEach { token ->
                            // A song highlight: a dotted underline (a shape, not only a colour) and a TalkBack state.
                            val important = highlighted.isNotEmpty() && token.s("lexemeId") in highlighted
                            val action = if(onToken == null) Modifier else Modifier.clickable(onClickLabel = tr("معنی واژه", "Word meaning")) { onToken(token) }
                            val mark = if(!important) Modifier else Modifier.semantics { stateDescription = importantLabel }
                            Column(action.then(mark).padding(horizontal = 3.dp, vertical = 8.dp), horizontalAlignment = if(single) Alignment.CenterHorizontally else Alignment.Start) {
                                Text(token.s("surface"), modifier = if(important) Modifier.importantWordUnderline(markColor) else Modifier,
                                    style = MaterialTheme.typography.titleMedium.target())
                                if(mode == 2) Text(token.tr("translation", fa), style = MaterialTheme.typography.labelSmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Rtl), color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    if(mode == 1) CompositionLocalProvider(LocalLayoutDirection provides interfaceDirection) {
                        Text(com.hydro.reedance.domain.BidiText.anchorLatin(line.tr("translation", fa)), Modifier.fillMaxWidth(), style = LocalTextStyle.current.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Rtl), textAlign = if(single) TextAlign.Center else if(fa) TextAlign.Right else TextAlign.Left)
                    }
                }
            }
        }
    }
}

/** Dotted underline for a highlighted lyric word; drawn under the glyphs, so it never shifts the layout. */
private fun Modifier.importantWordUnderline(color: Color): Modifier = drawBehind {
    val stroke = 1.6.dp.toPx()
    val y = size.height - stroke
    drawLine(color.copy(alpha = .85f), Offset(0f, y), Offset(size.width, y), strokeWidth = stroke, cap = StrokeCap.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(.1f, stroke * 2.2f)))
}
