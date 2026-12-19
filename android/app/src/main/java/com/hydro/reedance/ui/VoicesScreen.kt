package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.VoicesProgressStore
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.BidiText
import com.hydro.reedance.domain.VoiceAnswer
import com.hydro.reedance.domain.VoiceCheckType
import com.hydro.reedance.domain.VoiceLyric
import com.hydro.reedance.domain.VoiceQuestion
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.NextVoiceBox
import com.hydro.reedance.domain.SongVoices
import com.hydro.reedance.domain.VOICE_END_BOX_FA
import com.hydro.reedance.domain.VOICE_GOT_IT_FA
import com.hydro.reedance.domain.VOICE_LISTEN_AGAIN_FA
import com.hydro.reedance.domain.VOICE_NEXT_BOX_FA
import com.hydro.reedance.domain.VOICE_NEXT_QUESTION_FA
import com.hydro.reedance.domain.VOICE_RESTART_FA
import com.hydro.reedance.domain.VoiceBox
import com.hydro.reedance.domain.VoiceCheck
import com.hydro.reedance.domain.VoiceHeaderState
import com.hydro.reedance.domain.VoiceResult
import com.hydro.reedance.domain.VoiceSegmentTone
import com.hydro.reedance.domain.VoicesProgress
import com.hydro.reedance.domain.voiceDigits
import com.hydro.reedance.domain.gradeVoiceCheck
import com.hydro.reedance.domain.lyricLineRange
import com.hydro.reedance.domain.nextVoiceBox
import com.hydro.reedance.domain.openVoiceBoxes
import com.hydro.reedance.domain.voiceShuffledOrder
import com.hydro.reedance.domain.voiceBoxesProgressText
import com.hydro.reedance.domain.voiceClock
import com.hydro.reedance.domain.voiceFeedbackHeadline
import com.hydro.reedance.domain.voiceHeaderDescription
import com.hydro.reedance.domain.voiceHeaderState
import com.hydro.reedance.domain.voiceQuestionCounter
import com.hydro.reedance.domain.voiceReplayStart
import com.hydro.reedance.domain.voiceResult
import com.hydro.reedance.domain.voiceResultLine
import com.hydro.reedance.domain.voiceScoreText
import com.hydro.reedance.domain.voiceSegmentTones
import kotlinx.coroutines.CoroutineScope
import java.io.File

/**
 * The teacher voices tab (SONG_VOICES_FA.md §6, Studio 1.0.76): one take `voice.<ext>` narrates every box in order, so
 * the tab has **one player above the boxes** (teacher name, position, play/pause) and then the list of boxes. A box opens
 * with «متوجه شدم» — nothing waits for a clock — and asks its own 1–3 questions. Always Persian, right to left; English
 * stays left to right.
 *
 * State lives here, the rows are LazyListScope items of the song page (header + one item per box) so the page scrolls
 * as one list and a library bookmark can scroll to its box.
 */
@Stable internal class VoicesTabState(val model: AppModel, val lesson: JsonObject, val voices: SongVoices, private val store: VoicesProgressStore,
    val player: VoicePlayer, private val sounds: VoiceFeedbackSounds, private val scope: CoroutineScope) {
    val songId: String = lesson.s("songId")
    val locale: String = lesson.s("targetLanguage").ifBlank { "en" }
    val lyrics: List<VoiceLyric> = VoiceLyric.of(lesson)
    var openCount by mutableStateOf(voices.boxes.size)
    var onLocked: () -> Unit = {}
    var progress by mutableStateOf(store.load(songId).reconciled(voices))
        private set
    /** One box open at a time (§6.2). */
    var expanded by mutableStateOf<String?>(null)
    /** The question on screen with its answer, until «سؤال بعدی» / «پایان باکس» (answers are already saved). */
    val shown = mutableStateMapOf<String, VoiceQuestion>()
    /** Boxes just ended in this visit: only the end card shows (§6.5). */
    val ended = mutableStateMapOf<String, Boolean>()
    /** The one take of the installed pack; null while it loads (or when the learner removed the media). */
    var take by mutableStateOf<File?>(null)
    var takeLoaded by mutableStateOf(false)
    var playingLine by mutableStateOf<String?>(null)
    private val orders = mutableMapOf<String, List<String>>()

    fun locked(index: Int) = index >= openCount

    private fun update(box: VoiceBox, change: (com.hydro.reedance.domain.VoiceBoxProgress) -> com.hydro.reedance.domain.VoiceBoxProgress) {
        progress = progress.with(box.id, change(progress.of(box)))
        store.save(songId, progress)
    }

    fun toggle(box: VoiceBox, index: Int) {
        if(locked(index)) { onLocked(); return }
        expanded = if(expanded == box.id) null else box.id
        ended.remove(box.id)
    }

    fun open(boxId: String) {
        val index = voices.indexOf(boxId)
        if(index < 0) return
        if(locked(index)) { onLocked(); return }
        expanded = boxId
    }

    /** The take plays from the top of the tab; the song pauses (they never play together). */
    fun playTake(fromMs: Long?) {
        model.pause(); playingLine = null
        player.play(fromMs)
    }

    fun toggleTake() {
        if(!player.state.value.playWhenReady) { model.pause(); playingLine = null }
        player.toggle()
    }

    fun seekTake(ms: Long) = player.seek(ms)

    /** «دوباره گوش بده» of a question: the take from that question's `replayFromMs`, else from its start. */
    fun replay(check: VoiceCheck) = playTake(voiceReplayStart(check, voices.audio))

    fun playLine(lineId: String) {
        val (start, end) = lyricLineRange(lyrics, lineId) ?: return
        player.pause()
        playingLine = lineId
        model.playLine(songId, start, end)
    }

    fun pauseLine() { playingLine = null; model.pause() }

    fun pauseTake() { player.pause() }

    /** «متوجه شدم»: the box's questions open; the take keeps playing. */
    fun gotIt(box: VoiceBox) = update(box) { it.reveal() }

    fun question(check: VoiceCheck): VoiceQuestion =
        VoiceQuestion(check, orders.getOrPut(check.id) { (check.check as? VoiceCheckType.Order)?.let { voiceShuffledOrder(it.chunks) }.orEmpty() })

    /** Graded at once, saved and never asked again (§6.4). A miss sends the box's words to review. */
    fun answer(box: VoiceBox, check: VoiceCheck, answer: VoiceAnswer) {
        if(progress.of(box).results.getOrNull(check.index) != null) return
        val grade = gradeVoiceCheck(check.check, answer, locale)
        val result = voiceResult(grade)
        update(box) { it.answer(check.index, result).finish() }
        shown[box.id] = question(check).copy(answer = answer, grade = grade)
        sounds.play(result == VoiceResult.Correct, underVoice = player.state.value.playing)
        if(result != VoiceResult.Correct && box.links.lexemeIds.isNotEmpty()) model.recordVoiceMisses(songId, box.links.lexemeIds)
    }

    fun nextQuestion(box: VoiceBox) { shown.remove(box.id) }

    fun endBox(box: VoiceBox) { shown.remove(box.id); ended[box.id] = true; update(box) { it.finish() } }

    fun nextBox(box: VoiceBox) {
        when(val next = nextVoiceBox(voices, box.id, openCount)) {
            is NextVoiceBox.Open -> { ended.remove(box.id); expanded = next.id }
            NextVoiceBox.Locked -> onLocked()
            NextVoiceBox.None -> {}
        }
    }

    /** «شروع دوباره»: every box from the start (the only way questions are asked again). */
    fun restart() {
        pauseTake(); store.clear(songId)
        progress = VoicesProgress().reconciled(voices)
        shown.clear(); ended.clear(); orders.clear()
    }
}

@Composable internal fun rememberVoicesTab(model: AppModel, lesson: JsonObject, voices: SongVoices, access: LessonAccess, onLocked: () -> Unit): VoicesTabState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val songId = lesson.s("songId")
    val player = remember(songId) { VoicePlayer(context) }
    val sounds = remember(songId) { VoiceFeedbackSounds(context) }
    val state = remember(songId, voices) { VoicesTabState(model, lesson, voices, VoicesProgressStore(context), player, sounds, scope) }
    state.openCount = openVoiceBoxes(voices, access.limit("voices"))
    state.onLocked = onLocked
    DisposableEffect(player, sounds) { onDispose { player.release(); sounds.release() } }
    // One file for every box (1.0.76): loaded once, and handed to the player with the length the lesson declares.
    LaunchedEffect(state) {
        model.voiceTake(lesson)?.let { file -> state.take = file; state.player.load(file, voices.audio.durationMs) }
        state.takeLoaded = true
    }
    // The song starting (its own controls, the mini player, a lyric line) stops the teacher.
    LaunchedEffect(state) {
        model.playing.collect {
            if(it && state.playingLine == null) state.pauseTake()
        }
    }
    val playing by model.playing.collectAsStateWithLifecycle()
    LaunchedEffect(playing) { if(!playing) state.playingLine = null }
    // Backgrounded: the teacher pauses (§6.8). Focus loss and unplugged headphones are VoicePlayer's own.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { state.pauseTake() }
    return state
}

/* ---------------------------------------------------------------- list items */

internal const val VOICES_ITEMS_BEFORE_BOXES = 1

internal fun LazyListScope.voicesItems(state: VoicesTabState) {
    item(key = "voices-header", contentType = "voices-header") { VoicesHeader(state) }
    itemsIndexed(state.voices.boxes, key = { _, box -> "voice-box-${box.id}" }, contentType = { _, _ -> "voice-box" }) { index, box ->
        VoiceBoxCard(state, box, index)
    }
}

/*
 * The tab follows the app language like the other tabs: labels, digits and layout direction (Persian right to left with
 * Persian digits, English left to right with Latin digits). Pack texts (titles, notes, questions) stay as written,
 * each in its own direction, and everything is set in Estedad.
 */

@Composable private fun VoicesHeader(state: VoicesTabState) {
    val colors = MaterialTheme.colorScheme
    val tints = voiceTints()
    val fa = LocalFa.current
    val finished = state.progress.finishedCount(state.voices)
    val total = state.voices.boxes.size
    var menu by remember { mutableStateOf(false) }
    var confirmRestart by remember { mutableStateOf(false) }
    val restartLabel = tr(VOICE_RESTART_FA, "Start over")
    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // No teacher photo in the pack yet: the initial in a circle (§6.1).
                Box(Modifier.size(48.dp).clip(CircleShape).background(colors.primaryContainer).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                    Text(state.voices.teacher.initial, style = MaterialTheme.typography.titleLarge, color = colors.onPrimaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text(tr("ویس‌های معلم", "Teacher voices"), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.semantics { heading() })
                    Text(BidiText.isolate(state.voices.teacher.nameFa) + " · " + voiceBoxesProgressText(finished, total, fa),
                        style = MaterialTheme.typography.bodySmall, color = tints.secondary)
                }
                Box {
                    PressIconButton({ menu = true }, Modifier.size(44.dp)) { AppIcon(UiIcons.MoreDots, tr("گزینه‌های ویس‌ها", "Voice options"), Modifier.size(18.dp)) }
                    IosMenu(menu, { menu = false }, listOf(IosMenuItem(restartLabel, UiIcons.Repeat) { confirmRestart = true }))
                }
            }
            // One thin piece per box: done, open, rest (§6.1). Flat colours, no gradients.
            Row(Modifier.fillMaxWidth().height(6.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                voiceSegmentTones(state.voices, state.progress, state.expanded).forEach { tone ->
                    Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(when(tone) {
                        VoiceSegmentTone.Done -> tints.good
                        VoiceSegmentTone.Open -> colors.primary
                        VoiceSegmentTone.Rest -> colors.surfaceContainerHighest
                    }))
                }
            }
            // The one take of the whole tab: one player, above the boxes (§6).
            TakePlayer(state)
        }
    }
    if(confirmRestart) AlertDialog(
        onDismissRequest = { confirmRestart = false },
        title = { Text(restartLabel) },
        text = { Text(tr("جواب‌های همهٔ باکس‌های این آهنگ پاک می‌شه و سؤال‌ها از نو پرسیده می‌شن.",
            "All answers for this song's boxes will be cleared and the questions asked again.")) },
        confirmButton = { PressTextButton({ confirmRestart = false; state.restart() }) { Text(restartLabel) } },
        dismissButton = { PressTextButton({ confirmRestart = false }) { Text(tr("بی‌خیال", "Cancel")) } })
}

/**
 * The tab's only player: the teacher's one take, which narrates every box in order. No per-box files, no timeline, no
 * cutting (Studio 1.0.76).
 */
@Composable private fun TakePlayer(state: VoicesTabState) {
    val colors = MaterialTheme.colorScheme
    val tints = voiceTints()
    val fa = LocalFa.current
    val voice by state.player.state.collectAsStateWithLifecycle()
    val available = state.take != null
    val declared = state.voices.audio.durationMs
    val duration = if(voice.durationMs > 0) voice.durationMs else declared
    val position = voice.positionMs.coerceIn(0, duration)
    var dragging by remember { mutableStateOf<Float?>(null) }
    // Media offload: the learner removed the teacher voices; the boxes' text and questions stay, the player is hidden.
    val offload by state.model.mediaOffload.changes.collectAsStateWithLifecycle()
    val voicesRemoved = com.hydro.reedance.domain.MediaGroup.VOICES in offload.items[state.songId]?.removed.orEmpty()
    if(voicesRemoved && !available) {
        Text(tr("ویس‌های این آهنگ حذف شده؛ برای شنیدن، از منوی ⋮ «دانلود صوت» رو بزن.", "This song's voices were removed; tap «Download audio» in the ⋮ menu to hear them."),
            Modifier.fillMaxWidth().clip(VoiceGroupShape).background(tints.group).padding(12.dp), style = MaterialTheme.typography.bodySmall, color = tints.secondary)
        return
    }
    val playing = voice.playWhenReady
    val playLabel = if(playing) tr("مکث ویس", "Pause voice") else tr("پخش ویس معلم", "Play the teacher's voice")
    val seekLabel = tr("جای پخش ویس", "Voice position")
    Column(Modifier.fillMaxWidth().clip(VoiceGroupShape).background(tints.group).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PressIconButton({ state.toggleTake() }, Modifier.size(48.dp).background(colors.primary, CircleShape), enabled = available) {
                AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, playLabel, Modifier.size(22.dp), tint = colors.onPrimary)
            }
            // Time runs left to right in both languages, like the song player.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Slider(value = dragging ?: position.toFloat(), onValueChange = { dragging = it },
                    onValueChangeFinished = { dragging?.let { state.seekTake(it.toLong()) }; dragging = null },
                    valueRange = 0f..duration.toFloat().coerceAtLeast(1f), enabled = available,
                    modifier = Modifier.weight(1f).semantics { contentDescription = seekLabel },
                    colors = SliderDefaults.colors(thumbColor = colors.primary, activeTrackColor = colors.primary))
            }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(voiceClock(dragging?.toLong() ?: position, fa), fontSize = 11.sp, color = tints.secondary)
                Text(voiceClock(duration, fa), fontSize = 11.sp, color = tints.secondary)
            }
        }
        if(state.takeLoaded && !available) Text(tr("فایل ویس در بستهٔ نصب‌شده پیدا نشد؛ آهنگ رو دوباره دریافت کن.",
            "The voice file is missing from the installed pack. Download the song again."), style = MaterialTheme.typography.bodySmall, color = colors.error)
        else if(voice.failed) Text(tr("پخش ویس ناموفق بود.", "Could not play this voice."),
            style = MaterialTheme.typography.bodySmall, color = colors.error)
    }
}

@Composable private fun VoiceBoxCard(state: VoicesTabState, box: VoiceBox, index: Int) {
    val colors = MaterialTheme.colorScheme
    val tints = voiceTints()
    val fa = LocalFa.current
    val locked = state.locked(index)
    val boxProgress = state.progress.of(box)
    val open = state.expanded == box.id && !locked
    val headerState = voiceHeaderState(boxProgress, locked)
    // Read here: semantics blocks are not composable.
    val description = voiceHeaderDescription(index + 1, box, boxProgress, locked, open, fa)
    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface,
        border = if(open) androidx.compose.foundation.BorderStroke(1.5.dp, colors.primary.copy(alpha = .5f)) else null) {
        Column {
            // Header (§6.2): number, title, focus; lock / score / chevron. The number leads in the reading direction of
            // the app (right in Persian, left in English).
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .clickable(role = Role.Button) { state.toggle(box, index) }
                // TalkBack (§6.9): «باکس ۲، عنوان، تلفظ و شنیدن، بسته».
                .clearAndSetSemantics {
                    contentDescription = description
                    role = Role.Button
                    onClick { state.toggle(box, index); true }
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(if(boxProgress.finished) tints.good.copy(alpha = .16f) else colors.surfaceContainerHigh),
                    contentAlignment = Alignment.Center) {
                    Text(voiceDigits(index + 1, fa), style = MaterialTheme.typography.titleMedium, color = if(boxProgress.finished) tints.good else colors.onSurface)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    // The title exactly as the pack has it. Direction from the title's letters (a Persian title may start with an English phrase); aligned like the line below.
                    Text(box.titleFa, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Text(if(fa) box.focus.labelFa else box.focus.labelEn, style = MaterialTheme.typography.bodySmall, color = tints.secondary)
                }
                when(headerState) {
                    VoiceHeaderState.Locked -> AppIcon(UiIcons.Lock, null, Modifier.size(18.dp), tint = tints.secondary)
                    VoiceHeaderState.Finished -> Text(voiceScoreText(boxProgress, fa), style = MaterialTheme.typography.labelMedium, color = tints.good)
                    // The chevron is auto-mirrored (points left in RTL, right in LTR): down when closed, up when open.
                    VoiceHeaderState.Toggle -> AppIcon(UiIcons.ChevronForward, null,
                        Modifier.size(16.dp).rotate(if(fa) (if(open) 90f else -90f) else (if(open) -90f else 90f)), tint = tints.secondary)
                }
            }
            if(open) VoiceBoxBody(state, box)
        }
    }
}

@Composable private fun VoiceBoxBody(state: VoicesTabState, box: VoiceBox) {
    val boxProgress = state.progress.of(box)
    val shown = state.shown[box.id]
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if(boxProgress.finished && shown == null) BoxEndCard(state, box)
        // Just ended: the box shrinks to its end card; opened again later, the whole box shows for review.
        if(state.ended[box.id] != true || shown != null) VoiceBoxContent(state, box, boxProgress, shown)
    }
}

@Composable private fun VoiceBoxContent(state: VoicesTabState, box: VoiceBox, boxProgress: com.hydro.reedance.domain.VoiceBoxProgress, shown: VoiceQuestion?) {
    val tints = voiceTints()
    val bookmarks by state.model.bookmarks.collectAsStateWithLifecycle()
    val saved = bookmarks.any { it.songId == state.songId && it.itemType == "voice" && it.itemId == box.id }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VoiceLines(state, box)
        if(box.noteFa.isNotBlank()) VoiceAutoText(box.noteFa, Modifier.fillMaxWidth(), MaterialTheme.typography.bodyMedium)
        box.examples.forEach { example ->
            Column(Modifier.fillMaxWidth().clip(VoiceGroupShape).background(tints.group).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                VoiceAutoText(example.text, Modifier.fillMaxWidth())
                if(example.meaningFa.isNotBlank()) VoiceAutoText(example.meaningFa, Modifier.fillMaxWidth(), MaterialTheme.typography.bodySmall, tints.secondary)
            }
        }
        when {
            shown != null -> QuestionArea(state, box, shown)
            boxProgress.finished -> {}
            boxProgress.opened -> boxProgress.nextQuestion?.let { next -> QuestionArea(state, box, state.question(box.checks[next])) }
            // Visible from the start: no clock decides when a box's questions open («متوجه شدم»).
            else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ItemBookmarkButton(saved) { state.model.toggleBookmark("voice", box.id, state.songId) }
                VoiceTintedButton(tr(VOICE_GOT_IT_FA, "Got it"), { state.gotIt(box) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable private fun VoiceLines(state: VoicesTabState, box: VoiceBox) {
    val tints = voiceTints()
    val stopLabel = tr("توقف خط", "Stop line")
    val playLabel = tr("پخش این خط از آهنگ", "Play this line of the song")
    val lines = box.lineIds.mapNotNull { id -> state.lyrics.firstOrNull { it.id == id } }
    if(lines.isEmpty()) return
    // An inset grouped list, one row per line of the song.
    Column(Modifier.fillMaxWidth().clip(VoiceGroupShape).background(tints.group)) {
        lines.forEachIndexed { index, line ->
            val playing = state.playingLine == line.id
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                VoiceAutoText(line.text, Modifier.weight(1f).padding(vertical = 10.dp))
                PressIconButton({ if(playing) state.pauseLine() else state.playLine(line.id) }, Modifier.size(44.dp)) {
                    AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, if(playing) stopLabel else playLabel,
                        Modifier.size(18.dp), tint = tints.tint)
                }
            }
            if(index < lines.lastIndex) HorizontalDivider(Modifier.padding(start = 14.dp), thickness = .5.dp, color = tints.separator)
        }
    }
}

@Composable private fun QuestionArea(state: VoicesTabState, box: VoiceBox, question: VoiceQuestion) {
    val check = box.checks.firstOrNull { it.id == question.check.id } ?: return
    val fa = LocalFa.current
    val last = check.index == box.checks.lastIndex
    val grade = question.grade
    key(check.id) {
        VoiceQuestionCard(check.id, check.check, question.order, voiceQuestionCounter(check.index, box.checks.size, fa), question.answer, grade,
            grade?.let { voiceFeedbackHeadline(voiceResult(it), check, fa) }, submit = { state.answer(box, check, it) },
            listenLine = { lineId -> state.playLine(lineId) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if(grade != null && !grade.correct) {
                    VoiceTintedButton(tr(VOICE_LISTEN_AGAIN_FA, "Listen again"), { state.replay(check) },
                        Modifier.weight(1f), enabled = state.take != null)
                }
                VoiceFilledButton(if(last) tr(VOICE_END_BOX_FA, "Finish box") else tr(VOICE_NEXT_QUESTION_FA, "Next question"),
                    { if(last) state.endBox(box) else state.nextQuestion(box) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable private fun BoxEndCard(state: VoicesTabState, box: VoiceBox) {
    val boxProgress = state.progress.of(box)
    val tints = voiceTints()
    val fa = LocalFa.current
    val next = nextVoiceBox(state.voices, box.id, state.openCount)
    Column(Modifier.fillMaxWidth().clip(VoiceGroupShape).background(tints.good.copy(alpha = .08f)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(tints.good), contentAlignment = Alignment.Center) {
                AppIcon(UiIcons.Check, null, Modifier.size(16.dp), tint = Color.White)
            }
            Text(voiceResultLine(boxProgress, fa), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = tints.good)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VoiceTintedButton(tr(VOICE_LISTEN_AGAIN_FA, "Listen again"), { state.ended.remove(box.id); state.playTake(0) },
                Modifier.weight(1f), enabled = state.take != null)
            if(next != NextVoiceBox.None) VoiceFilledButton(tr(VOICE_NEXT_BOX_FA, "Next box"), { state.nextBox(box) }, Modifier.weight(1f),
                leading = if(next == NextVoiceBox.Locked) ({ AppIcon(UiIcons.Lock, null, Modifier.size(16.dp)) }) else null)
        }
    }
}
