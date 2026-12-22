package com.hydro.reedance.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.alternateLyricLanguage
import com.hydro.reedance.domain.isBoldLyricToken
import java.util.Locale

/** A play action at the start of the original line; translation sits below the text, not the button. */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun LyricLine(line: JsonObject, mode: Int, active: Boolean, onPlay: () -> Unit, onToken: ((JsonObject) -> Unit)?, playing: Boolean = false, single: Boolean = false, onLine: (() -> Unit)? = null, songLanguage: String = "",
    highlighted: Set<String> = emptySet(), onReply: (() -> Unit)? = null, onShare: (() -> Unit)? = null,
    onSlow: (() -> Unit)? = null, onLoop: (() -> Unit)? = null, practice: Int = 0) {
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
                        val importantLabel = tr("واژهٔ مهم", "Key word")
                        val foreign = alternateLyricLanguage(songLanguage, line.s("language")) != null
                        // Studio 1.0.29: key words (highlights.vocabulary, matched by lexemeId only) are bold and in the theme's
                        // blue (primary); the other words use the regular weight and colour (the theme's titleMedium is Bold,
                        // which would hide the difference). Fixed per line, never changing with time, so FlowRow lays out once.
                        val baseStyle = MaterialTheme.typography.titleMedium.target().copy(fontWeight = FontWeight.Normal)
                        val keyStyle = baseStyle.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        line.a("tokens").forEach { token ->
                            // A song highlight: bold and blue (a shape, not only a colour) and a TalkBack state.
                            val important = isBoldLyricToken(token, highlighted, foreign)
                            val action = if(onToken == null) Modifier else Modifier.clickable(onClickLabel = tr("معنی واژه", "Word meaning")) { onToken(token) }
                            val mark = if(!important) Modifier else Modifier.semantics { stateDescription = importantLabel }
                            // A word and its meaning are one stack: both are centred on the same axis (in the list too), so the
                            // narrower one sits exactly in the middle of the wider one and the pairs never drift apart.
                            Column(action.then(mark).padding(horizontal = 3.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(token.s("surface"), style = if(important) keyStyle else baseStyle, textAlign = TextAlign.Center)
                                if(mode == 2) Text(token.tr("translation", fa), textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    if(mode == 1) CompositionLocalProvider(LocalLayoutDirection provides interfaceDirection) {
                        Text(line.tr("translation", fa), Modifier.fillMaxWidth(), style = LocalTextStyle.current, textAlign = if(single) TextAlign.Center else if(fa) TextAlign.Right else TextAlign.Left)
                    }
                    // List mode: "play slowly", "repeat this line", "reply to this line" and "share this line as an image"
                    // sit under the line, at its end. Slow and repeat turn blue while they run; tapping again stops them.
                    if(!single && (onReply != null || onShare != null || onSlow != null || onLoop != null)) Row(Modifier.align(Alignment.End).offset(x = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        val actionTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .75f)
                        val runningTint = MaterialTheme.colorScheme.primary
                        // Once at three quarters of the speed (AppModel.practiceLine), then the normal speed again.
                        if(onSlow != null) PressIconButton(onSlow, Modifier.size(40.dp)) {
                            AppIcon(UiIcons.Turtle, if(practice == 1) tr("توقف پخش آهسته: ${line.s("text")}", "Stop slow play: ${line.s("text")}")
                                else tr("پخش آهستهٔ این خط: ${line.s("text")}", "Play this line slowly: ${line.s("text")}"), Modifier.size(18.dp),
                                tint = if(practice == 1) runningTint else actionTint)
                        }
                        // The line over and over, with a short breath between rounds, until tapped again.
                        if(onLoop != null) PressIconButton(onLoop, Modifier.size(40.dp)) {
                            AppIcon(UiIcons.RepeatOne, if(practice == 2) tr("توقف تکرار: ${line.s("text")}", "Stop repeating: ${line.s("text")}")
                                else tr("تکرار این خط: ${line.s("text")}", "Repeat this line: ${line.s("text")}"), Modifier.size(17.dp),
                                tint = if(practice == 2) runningTint else actionTint)
                        }
                        // Opens the discussion with this line already quoted.
                        if(onReply != null && !single) PressIconButton(onReply, Modifier.size(40.dp)) {
                            AppIcon(UiIcons.Comment, tr("پاسخ به این خط: ${line.s("text")}", "Reply to this line: ${line.s("text")}"), Modifier.size(17.dp),
                                tint = actionTint)
                        }
                        // A square image of the line and its meaning (LyricSharing.kt).
                        if(onShare != null) PressIconButton(onShare, Modifier.size(40.dp)) {
                            AppIcon(UiIcons.Share, tr("اشتراک‌گذاری این خط: ${line.s("text")}", "Share this line: ${line.s("text")}"), Modifier.size(17.dp),
                                tint = actionTint)
                        }
                    }
                }
            }
        }
    }
}
