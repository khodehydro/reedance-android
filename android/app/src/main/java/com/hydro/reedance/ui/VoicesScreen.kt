package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.VoicesProgressStore
import com.hydro.reedance.data.a
import com.hydro.reedance.data.n
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.ClassAnswer
import com.hydro.reedance.domain.ClassCheck
import com.hydro.reedance.domain.ClassLyric
import com.hydro.reedance.domain.ClassQuestion
import com.hydro.reedance.domain.LessonAccess
import com.hydro.reedance.domain.NextVoiceBox
import com.hydro.reedance.domain.SongVoices
import com.hydro.reedance.domain.VOICE_END_BOX_FA
import com.hydro.reedance.domain.VOICE_GOT_IT_FA
import com.hydro.reedance.domain.VOICE_LISTEN_AGAIN_FA
import com.hydro.reedance.domain.VOICE_NEXT_BOX_FA
import com.hydro.reedance.domain.VOICE_NEXT_QUESTION_FA
import com.hydro.reedance.domain.VOICE_PLAY_ALL_FA
import com.hydro.reedance.domain.VOICE_RESTART_FA
import com.hydro.reedance.domain.VOICE_WAITING_FA
import com.hydro.reedance.domain.VoiceBox
import com.hydro.reedance.domain.VoiceCheck
import com.hydro.reedance.domain.VoiceHeaderState
import com.hydro.reedance.domain.VoiceResult
import com.hydro.reedance.domain.VoiceSegmentTone
import com.hydro.reedance.domain.VoiceTiming
import com.hydro.reedance.domain.VoicesProgress
import com.hydro.reedance.domain.faDigits
import com.hydro.reedance.domain.gradeClassCheck
import com.hydro.reedance.domain.lyricLineRange
import com.hydro.reedance.domain.nextVoiceBox
import com.hydro.reedance.domain.openVoiceBoxes
import com.hydro.reedance.domain.playAllQueue
import com.hydro.reedance.domain.shuffledOrder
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import java.io.File

/**
 * The teacher voices tab (SONG_VOICES_FA.md §6): a list of short teacher recordings ("boxes") about the song, each
 * with its lines, note, examples, player and 1–3 questions. Always Persian, right to left; English stays left to right.
 *
 * State lives here, the rows are LazyListScope items of the song page (header + one item per box) so the page scrolls
 * as one list and a library bookmark can scroll to its box.
 */
@Stable internal class VoicesTabState(val model: AppModel, val lesson: JsonObject, val voices: SongVoices, private val store: VoicesProgressStore,
    val player: VoicePlayer, private val sounds: VoiceFeedbackSounds, private val scope: CoroutineScope) {
    val songId: String = lesson.s("songId")
    val locale: String = lesson.s("targetLanguage").ifBlank { "en" }
    val lyrics: List<ClassLyric> = lesson.a("lyrics").map { ClassLyric(it.s("id"), it.s("text"), it.n("startMs"), if(it.has("endMs")) it.n("endMs") else null) }
    var openCount by mutableStateOf(voices.boxes.size)
    var onLocked: () -> Unit = {}
    var progress by mutableStateOf(store.load(songId).reconciled(voices))
        private set
    /** One box open at a time (§6.2). */
    var expanded by mutableStateOf<String?>(null)
    /** The question on screen with its answer, until «سؤال بعدی» / «پایان باکس» (answers are already saved). */
    val shown = mutableStateMapOf<String, ClassQuestion>()
    /** Boxes just ended in this visit: only the end card shows (§6.5). */
    val ended = mutableStateMapOf<String, Boolean>()
    val files = mutableStateMapOf<String, File>()
    var filesLoaded by mutableStateOf(false)
    var playingLine by mutableStateOf<String?>(null)
    private val orders = mutableMapOf<String, List<String>>()
    private var playAll: Job? = null
    var playingAll by mutableStateOf(false)
        private set

    init {
        player.onEnded = { id -> if(!playingAll) voices.box(id)?.let { box -> update(box) { it.heardToEnd(openQuestions = true) } } }
    }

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

    fun open(boxId: String, play: Boolean) {
        val index = voices.indexOf(boxId)
        if(index < 0) return
        if(locked(index)) { onLocked(); return }
        expanded = boxId
        if(play) voices.box(boxId)?.let { playVoice(it, 0) }
    }

    /** Song and teacher never play together: any box voice pauses the song and ends «پخش همه» when the user starts it. */
    fun playVoice(box: VoiceBox, fromMs: Long?) {
        val file = files[box.id] ?: return
        stopPlayAll()
        model.pause(); playingLine = null
        player.play(box.id, file, box.audio.durationMs, fromMs)
    }

    fun toggleVoice(box: VoiceBox) {
        val file = files[box.id] ?: return
        stopPlayAll()
        if(player.state.value.boxId != box.id || !player.state.value.playWhenReady) { model.pause(); playingLine = null }
        player.toggle(box.id, file, box.audio.durationMs)
    }

    fun seekVoice(box: VoiceBox, ms: Long) { files[box.id]?.let { player.seek(box.id, it, box.audio.durationMs, ms) } }

    fun playLine(lineId: String) {
        val (start, end) = lyricLineRange(lyrics, lineId) ?: return
        stopPlayAll(); player.pause()
        playingLine = lineId
        model.playLine(songId, start, end)
    }

    fun pauseLine() { playingLine = null; model.pause() }

    /** «پخش همه» (§6.6): the open boxes in order, 600 ms apart, questions closed; then the sheet when boxes stay locked. */
    fun startPlayAll() {
        stopPlayAll()
        model.pause(); playingLine = null
        val queue = playAllQueue(voices, openCount)
        playingAll = true
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                for((position, id) in queue.withIndex()) {
                    val box = voices.box(id) ?: continue
                    val file = files[id] ?: continue
                    if(position > 0) delay(VoiceTiming.PLAY_ALL_GAP_MS)
                    expanded = id
                    if(!player.playToEnd(id, file, box.audio.durationMs)) return@launch
                    update(box) { it.heardToEnd(openQuestions = false) }
                }
                if(openCount < voices.boxes.size) onLocked()
            } finally {
                // A cancelled run must not clear the flag of the run that replaced it.
                if(playAll === job) { playAll = null; playingAll = false }
            }
        }
        playAll = job
        job.start()
    }

    fun stopPlayAll() { playAll?.cancel(); playAll = null; playingAll = false }

    fun pauseAll() { stopPlayAll(); player.pause() }

    /** «متوجه شدم»: the questions open; the teacher keeps talking. */
    fun gotIt(box: VoiceBox) = update(box) { it.reveal() }

    fun question(check: VoiceCheck): ClassQuestion =
        ClassQuestion(check.step, orders.getOrPut(check.id) { (check.check as? ClassCheck.Order)?.let { shuffledOrder(it.chunks) }.orEmpty() })

    /** Graded like the class; saved at once and never asked again (§6.4). A miss sends the box's words to review. */
    fun answer(box: VoiceBox, check: VoiceCheck, answer: ClassAnswer) {
        if(progress.of(box).results.getOrNull(check.index) != null) return
        val grade = gradeClassCheck(check.check, answer, locale)
        val result = voiceResult(grade)
        update(box) { it.answer(check.index, result).finish() }
        shown[box.id] = question(check).copy(answer = answer, grade = grade)
        sounds.play(result == VoiceResult.Correct, underVoice = player.state.value.playing)
        if(result != VoiceResult.Correct && box.links.lexemeIds.isNotEmpty()) model.recordClassMisses(songId, box.links.lexemeIds)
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
        pauseAll(); store.clear(songId)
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
    LaunchedEffect(state) {
        voices.boxes.forEach { box -> model.voiceAudio(lesson, box)?.let { state.files[box.id] = it } }
        state.filesLoaded = true
    }
    // The song starting (its own controls, the mini player, a lyric line) stops the teacher.
    LaunchedEffect(state) {
        model.playing.filter { it }.collect {
            if(state.playingLine == null) state.pauseAll()
        }
    }
    val playing by model.playing.collectAsStateWithLifecycle()
    LaunchedEffect(playing) { if(!playing) state.playingLine = null }
    // Backgrounded: the teacher pauses (§6.8). Focus loss and unplugged headphones are VoicePlayer's own.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { state.pauseAll() }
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

private val VoiceCardShape = RoundedCornerShape(20.dp)

@Composable private fun Rtl(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)

@Composable private fun VoicesHeader(state: VoicesTabState) = Rtl {
    val colors = MaterialTheme.colorScheme
    val board = boardColors()
    val finished = state.progress.finishedCount(state.voices)
    val total = state.voices.boxes.size
    var menu by remember { mutableStateOf(false) }
    var confirmRestart by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), shape = VoiceCardShape, color = colors.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // No teacher photo in the pack yet: the initial in a circle (§6.1).
                Box(Modifier.size(48.dp).clip(CircleShape).background(colors.primaryContainer).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                    Text(state.voices.teacher.initial, style = MaterialTheme.typography.titleLarge, color = colors.onPrimaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text("ویس‌های ${state.voices.teacher.nameFa}", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.semantics { heading() })
                    Text(voiceBoxesProgressText(finished, total), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Box {
                    PressIconButton({ menu = true }, Modifier.size(44.dp)) { AppIcon(UiIcons.MoreDots, "گزینه‌های ویس‌ها", Modifier.size(18.dp)) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(VOICE_RESTART_FA) }, { menu = false; confirmRestart = true })
                    }
                }
            }
            // One thin piece per box: done, open, rest (§6.1). Flat colours, no gradients.
            Row(Modifier.fillMaxWidth().height(6.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                voiceSegmentTones(state.voices, state.progress, state.expanded).forEach { tone ->
                    Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(when(tone) {
                        VoiceSegmentTone.Done -> board.good
                        VoiceSegmentTone.Open -> colors.primary
                        VoiceSegmentTone.Rest -> colors.surfaceContainerHighest
                    }))
                }
            }
            val playAllLabel = if(state.playingAll) "توقف پخش همه" else VOICE_PLAY_ALL_FA
            PressButton({ if(state.playingAll) state.pauseAll() else state.startPlayAll() }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = state.filesLoaded && state.files.isNotEmpty(), shape = InsetControlShape) {
                AppIcon(if(state.playingAll) UiIcons.PauseFilled else UiIcons.PlayFilled, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp)); Text(playAllLabel)
            }
        }
    }
    if(confirmRestart) AlertDialog(
        onDismissRequest = { confirmRestart = false },
        title = { Text(VOICE_RESTART_FA) },
        text = { Text("جواب‌های همهٔ باکس‌های این آهنگ پاک می‌شود و سؤال‌ها از نو پرسیده می‌شوند.") },
        confirmButton = { PressTextButton({ confirmRestart = false; state.restart() }) { Text(VOICE_RESTART_FA) } },
        dismissButton = { PressTextButton({ confirmRestart = false }) { Text("بی‌خیال") } })
}

@Composable private fun VoiceBoxCard(state: VoicesTabState, box: VoiceBox, index: Int) = Rtl {
    val colors = MaterialTheme.colorScheme
    val board = boardColors()
    val locked = state.locked(index)
    val boxProgress = state.progress.of(box)
    val open = state.expanded == box.id && !locked
    val headerState = voiceHeaderState(boxProgress, locked)
    Surface(Modifier.fillMaxWidth(), shape = VoiceCardShape, color = colors.surface,
        border = if(open) androidx.compose.foundation.BorderStroke(1.5.dp, colors.primary.copy(alpha = .5f)) else null) {
        Column {
            // Header (§6.2): number, title, focus, duration; lock / score / waiting badge / chevron.
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .clickable(role = Role.Button) { state.toggle(box, index) }
                // TalkBack (§6.9): «باکس ۲، عنوان، تلفظ و شنیدن، ۲ دقیقه و ۱۰ ثانیه، سؤال‌ها منتظر تو هستند».
                .clearAndSetSemantics {
                    contentDescription = voiceHeaderDescription(index + 1, box, boxProgress, locked, open)
                    role = Role.Button
                    onClick { state.toggle(box, index); true }
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(if(boxProgress.finished) board.good.copy(alpha = .16f) else colors.surfaceContainerHigh),
                    contentAlignment = Alignment.Center) {
                    Text(faDigits(index + 1), style = MaterialTheme.typography.titleMedium, color = if(boxProgress.finished) board.good else colors.onSurface)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    PersianText(box.titleFa, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Text("${box.focus.labelFa} · ${voiceClock(box.audio.durationMs)}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                when(headerState) {
                    VoiceHeaderState.Locked -> AppIcon(UiIcons.Lock, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                    VoiceHeaderState.Finished -> Text(voiceScoreText(boxProgress), style = MaterialTheme.typography.labelMedium, color = board.good)
                    VoiceHeaderState.Waiting -> Text(VOICE_WAITING_FA, Modifier.clip(CircleShape).background(colors.tertiaryContainer)
                        .padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = colors.onTertiaryContainer)
                    // The chevron is auto-mirrored (points left in RTL): down when closed, up when open.
                    VoiceHeaderState.Toggle -> AppIcon(UiIcons.ChevronForward, null, Modifier.size(16.dp).rotate(if(open) 90f else -90f),
                        tint = colors.onSurfaceVariant)
                }
            }
            if(open) VoiceBoxBody(state, box, index)
        }
    }
}

@Composable private fun VoiceBoxBody(state: VoicesTabState, box: VoiceBox, index: Int) {
    val boxProgress = state.progress.of(box)
    val shown = state.shown[box.id]
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if(boxProgress.finished && shown == null) BoxEndCard(state, box)
        // Just ended: the box shrinks to its end card; opened again later, the whole box shows for review.
        if(state.ended[box.id] != true || shown != null) VoiceBoxContent(state, box, boxProgress, shown)
    }
}

@Composable private fun VoiceBoxContent(state: VoicesTabState, box: VoiceBox, boxProgress: com.hydro.reedance.domain.VoiceBoxProgress, shown: ClassQuestion?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VoiceLines(state, box)
        if(box.noteFa.isNotBlank()) PersianText(box.noteFa, style = MaterialTheme.typography.bodyMedium)
        box.examples.forEach { example ->
            Column(Modifier.fillMaxWidth().clip(NestedTileShape).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Foreign(example.text)
                if(example.meaningFa.isNotBlank()) PersianText(example.meaningFa, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        TeacherPlayer(state, box)
        when {
            shown != null -> QuestionArea(state, box, shown)
            boxProgress.finished -> {}
            boxProgress.opened -> boxProgress.nextQuestion?.let { next -> QuestionArea(state, box, state.question(box.checks[next])) }
            // Visible from the start: the questions open without waiting for the end (§6.3).
            else -> PressOutlinedButton({ state.gotIt(box) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = InsetControlShape) {
                Text(VOICE_GOT_IT_FA)
            }
        }
    }
}

@Composable private fun VoiceLines(state: VoicesTabState, box: VoiceBox) {
    val colors = MaterialTheme.colorScheme
    box.lineIds.forEach { lineId ->
        val line = state.lyrics.firstOrNull { it.id == lineId } ?: return@forEach
        val playing = state.playingLine == lineId
        Row(Modifier.fillMaxWidth().clip(NestedTileShape).background(colors.surfaceContainerLow).padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(vertical = 10.dp)) { Foreign(line.text) }
            PressIconButton({ if(playing) state.pauseLine() else state.playLine(lineId) }, Modifier.size(44.dp)) {
                AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, if(playing) "توقف خط" else "پخش این خط از آهنگ",
                    Modifier.size(18.dp), tint = if(playing) Blue else colors.onSurface)
            }
        }
    }
}

@Composable private fun TeacherPlayer(state: VoicesTabState, box: VoiceBox) {
    val colors = MaterialTheme.colorScheme
    val voice by state.player.state.collectAsStateWithLifecycle()
    val bookmarks by state.model.bookmarks.collectAsStateWithLifecycle()
    val mine = voice.boxId == box.id
    val duration = box.audio.durationMs
    val position = if(mine) voice.positionMs.coerceIn(0, duration) else 0L
    var dragging by remember(box.id) { mutableStateOf<Float?>(null) }
    val available = state.files.containsKey(box.id)
    val saved = bookmarks.any { it.songId == state.songId && it.itemType == "voice" && it.itemId == box.id }
    Column(Modifier.fillMaxWidth().clip(NestedTileShape).background(colors.surfaceContainer).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val playing = mine && voice.playWhenReady
            PressIconButton({ state.toggleVoice(box) }, Modifier.size(48.dp).background(colors.primary, CircleShape), enabled = available) {
                AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, if(playing) "مکث ویس" else "پخش ویس معلم",
                    Modifier.size(22.dp), tint = colors.onPrimary)
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Slider(value = dragging ?: position.toFloat(), onValueChange = { dragging = it },
                    onValueChangeFinished = { dragging?.let { state.seekVoice(box, it.toLong()) }; dragging = null },
                    valueRange = 0f..duration.toFloat().coerceAtLeast(1f), enabled = available,
                    modifier = Modifier.weight(1f).semantics { contentDescription = "جای پخش ویس" },
                    colors = SliderDefaults.colors(thumbColor = colors.primary, activeTrackColor = colors.primary))
            }
            ItemBookmarkButton(saved) { state.model.toggleBookmark("voice", box.id, state.songId) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(voiceClock(dragging?.toLong() ?: position), fontSize = 11.sp, color = colors.onSurfaceVariant)
            Text(voiceClock(duration), fontSize = 11.sp, color = colors.onSurfaceVariant)
        }
        if(state.filesLoaded && !available) PersianText("فایل این ویس در بستهٔ نصب‌شده پیدا نشد؛ آهنگ را دوباره دریافت کن.",
            style = MaterialTheme.typography.bodySmall, color = colors.error)
        else if(mine && voice.failed) PersianText("پخش این ویس ناموفق بود.", style = MaterialTheme.typography.bodySmall, color = colors.error)
    }
}

@Composable private fun QuestionArea(state: VoicesTabState, box: VoiceBox, question: ClassQuestion) {
    val check = box.checks.firstOrNull { it.id == question.step.id } ?: return
    val env = BoardEnv(boardColors(), boardTargetFamily(state.locale), LocalReducedMotion.current, playingLine = state.playingLine,
        tapEnabled = false, onTap = {})
    val last = check.index == box.checks.lastIndex
    Text(voiceQuestionCounter(check.index, box.checks.size), style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    androidx.compose.runtime.key(check.id) {
        ClassQuestionCard(question, env, waitingTap = false, submit = { state.answer(box, check, it) },
            listenAgain = { lineId -> state.playLine(lineId) }, proceed = {}, scrollable = false,
            headline = { grade -> voiceFeedbackHeadline(voiceResult(grade), check) }, rightAnswerWhenCorrect = false) {
            val grade = question.grade
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if(grade != null && !grade.correct) {
                    PressOutlinedButton({ state.playVoice(box, voiceReplayStart(check, box)) }, Modifier.weight(1f).heightIn(min = 48.dp),
                        enabled = state.files.containsKey(box.id)) { Text(VOICE_LISTEN_AGAIN_FA) }
                }
                PressButton({ if(last) state.endBox(box) else state.nextQuestion(box) }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(if(last) VOICE_END_BOX_FA else VOICE_NEXT_QUESTION_FA)
                }
            }
        }
    }
}

@Composable private fun BoxEndCard(state: VoicesTabState, box: VoiceBox) {
    val boxProgress = state.progress.of(box)
    val board = boardColors()
    val next = nextVoiceBox(state.voices, box.id, state.openCount)
    Column(Modifier.fillMaxWidth().clip(NestedTileShape).border(1.dp, board.good.copy(alpha = .4f), NestedTileShape)
        .background(board.good.copy(alpha = .08f)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PersianText(voiceResultLine(boxProgress), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = board.good)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PressOutlinedButton({ state.ended.remove(box.id); state.playVoice(box, 0) }, Modifier.weight(1f).heightIn(min = 48.dp),
                enabled = state.files.containsKey(box.id)) { Text(VOICE_LISTEN_AGAIN_FA, textAlign = TextAlign.Center) }
            if(next != NextVoiceBox.None) PressButton({ state.nextBox(box) }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                if(next == NextVoiceBox.Locked) { AppIcon(UiIcons.Lock, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
                Text(VOICE_NEXT_BOX_FA)
            }
        }
    }
}
