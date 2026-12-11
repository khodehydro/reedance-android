package com.hydro.reedance.ui

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.ClassProgressStore
import com.hydro.reedance.data.a
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.*
// Explicit: androidx.compose.runtime.* also exposes a CheckResult, and an explicit import wins over both star imports.
import com.hydro.reedance.domain.CheckResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

/*
 * Song class screens (SONG_CLASS_FA.md §6.1): the class page (title, summary, goals, length in both modes, chapters
 * with progress, start / continue / from the start, full or quick), the class itself (board ≈ 70 % of the height,
 * caption bar, chapter-segmented progress, controls) and the report card (§5.7). The class is Persian even when the
 * app is in English (§1): this screen always renders in Persian, right to left.
 */

private const val PhaseIntro = "intro"
private const val PhaseClass = "class"
private const val PhaseReport = "report"

/** The class voices while they are prepared: a spinner while loading, the «not found» message only on failure. */
private sealed interface ClassTracks {
    data object Loading : ClassTracks
    data object Missing : ClassTracks
    data class Ready(val files: Triple<File, File, File>) : ClassTracks
}

private fun persianDigits(value: Int): String = value.toString().map { if(it in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[it - '0'] else it }.joinToString("")
private fun minutes(ms: Long): Int = (ms / 60_000.0).roundToInt().coerceAtLeast(1)

/** System «remove animations» (animator duration scale 0) or the app's own reduced-motion flag. */
@Composable internal fun classReducedMotion(): Boolean {
    val context = LocalContext.current
    val app = LocalReducedMotion.current
    return remember(app) {
        app || Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

@Composable internal fun SongClassScreen(model: AppModel, songId: String, back: () -> Unit, review: () -> Unit) {
    val lesson by produceState(model.cachedLesson(songId), model, songId) {
        try { model.lessonForReview(songId)?.let { value = it } }
        catch(cancelled: CancellationException) { throw cancelled }
        catch(_: Exception) { }
    }
    val source = lesson
    val songClass = remember(source) { source?.let { runCatching { SongClass.parse(it) }.getOrNull() } }
    CompositionLocalProvider(LocalFa provides true, LocalLayoutDirection provides LayoutDirection.Rtl) {
        if(source == null || songClass == null) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
                PressIconButton(back) { AppIcon(UiIcons.Back, "بازگشت") }
                Text("کلاس این آهنگ در دسترس نیست.")
            }
        } else key(songId, songClass) {
            SongClassFlow(model, songId, source, songClass, back, review)
        }
    }
}

@Composable private fun SongClassFlow(model: AppModel, songId: String, lesson: JsonObject, songClass: SongClass, back: () -> Unit, review: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ClassProgressStore(context) }
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val song = catalog.find { it.s("id") == songId } ?: JsonObject()
    // §1: full lesson access is full class access; a preview plays only the first chapter.
    val preview = LessonAccess(premium = song.s("access") == "paid", subscribed = subscribed).preview
    val versionCode by produceState(-1L, songId) { value = model.installedVersion(songId) }
    if(versionCode < 0) return
    var progress by remember(versionCode) {
        mutableStateOf(store.load(songId)?.reconciled(songClass, versionCode) ?: ClassProgress(versionCode))
    }
    val save: (ClassProgress) -> Unit = { next -> progress = next; store.save(songId, next) }
    var phase by rememberSaveable(songId) { mutableStateOf(PhaseIntro) }
    var quick by rememberSaveable(songId) { mutableStateOf(progress.quick) }
    var startFrom by rememberSaveable(songId) { mutableStateOf<String?>(null) } // a step id; null = saved place
    var resumed by rememberSaveable(songId) { mutableStateOf(false) }
    var session by rememberSaveable(songId) { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { model.pause() } // the song in PlaybackService stops when the class starts (§5.8)
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    when(phase) {
        PhaseIntro -> ClassIntro(songClass, progress, preview, quick, { quick = it }, back,
            start = { fresh ->
                if(fresh) save(ClassProgress(versionCode, quick))
                else if(progress.quick != quick) save(progress.copy(quick = quick))
                resumed = !fresh && progress.stepId != null
                startFrom = if(fresh) null else progress.stepId
                session++
                phase = PhaseClass
            })
        PhaseClass -> key(session) {
            BackHandler { phase = PhaseIntro }
            val plan = remember(songClass, quick) { ClassPlan(songClass, quick) }
            ClassPlayer(model, songId, lesson, songClass, plan, { progress }, save, preview,
                startStepId = startFrom, resumed = resumed, close = { phase = PhaseIntro },
                finished = { save(it.copy(finished = true)); phase = PhaseReport })
        }
        else -> {
            BackHandler { phase = PhaseIntro }
            ClassReportCard(lesson, classReport(ClassPlan(songClass, progress.quick), progress), review = review,
                again = {
                    save(ClassProgress(versionCode, quick))
                    resumed = false; startFrom = null; session++
                    phase = PhaseClass
                }, toSong = back)
        }
    }
}

@Composable internal fun ClassIntro(c: SongClass, progress: ClassProgress, preview: Boolean, quick: Boolean, setQuick: (Boolean) -> Unit,
    back: () -> Unit, start: (fresh: Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val plan = remember(c, quick) { ClassPlan(c, quick) }
    val canResume = progress.stepId != null && !progress.finished
    Column(Modifier.fillMaxSize().background(scheme.background).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PressIconButton(back) { AppIcon(UiIcons.Back, "بازگشت") }
            Text("کلاس", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(scheme.primary.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
                    AppIcon(UiIcons.ChalkboardFilled, null, Modifier.size(28.dp), tint = scheme.primary)
                }
                PersianText(c.titleFa, Modifier.weight(1f), MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
            }
            PersianText(c.summaryFa, style = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurfaceVariant))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("در این کلاس:", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                c.goalsFa.forEach { goal ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("•", color = scheme.primary)
                        PersianText(goal, Modifier.weight(1f), MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            val full = minutes(ClassTiming.estimateMs(c, quick = false))
            val short = minutes(ClassTiming.estimateMs(c, quick = true))
            SegmentedControl(listOf(SegmentOption("کامل · ${persianDigits(full)} دقیقه"), SegmentOption("سریع · ${persianDigits(short)} دقیقه")),
                if(quick) 1 else 0, { setQuick(it == 1) }, height = 48.dp)
            if(preview) PersianText("در پیش‌نمایش فقط فصل اول پخش می‌شود؛ کلاس کامل با اشتراک.",
                style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant))
            Text("فصل‌ها", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            c.chapters.forEachIndexed { index, chapter ->
                val ids = plan.steps.filter { c.chapterOf(it.id) == index }.map { it.id }
                val done = ids.count { it in progress.done }
                val complete = ids.isNotEmpty() && done == ids.size
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).background(scheme.surfaceContainer)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .semantics(mergeDescendants = true) { stateDescription = if(complete) "تمام‌شده" else "${persianDigits(done)} از ${persianDigits(ids.size)}" },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(persianDigits(index + 1), style = MaterialTheme.typography.titleMedium, color = scheme.primary)
                    PersianText(chapter.titleFa, Modifier.weight(1f), MaterialTheme.typography.bodyLarge)
                    when {
                        complete -> AppIcon(UiIcons.Check, null, Modifier.size(20.dp), tint = scheme.primary)
                        preview && index > 0 -> AppIcon(UiIcons.Lock, null, Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                        done > 0 -> Text("${persianDigits(done)}/${persianDigits(ids.size)}", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PressButton({ start(!canResume) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(if(canResume) "ادامه" else "شروع") }
            if(canResume) PressOutlinedButton({ start(true) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("از اول") }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable private fun ClassPlayer(model: AppModel, songId: String, lesson: JsonObject, c: SongClass, plan: ClassPlan, progress: () -> ClassProgress,
    save: (ClassProgress) -> Unit, preview: Boolean, startStepId: String?, resumed: Boolean, close: () -> Unit, finished: (ClassProgress) -> Unit) {
    val context = LocalContext.current
    // Saved with the screen: true once this class session has played, so a recreated screen (system theme change,
    // the system closing the app) knows it is a restore. Read before the files load, so it is the restored value.
    var played by rememberSaveable { mutableStateOf(false) }
    val restored = remember { played }
    // Preparing the voices can take a while (copying out of the pack): «not found» only when it actually failed.
    val files by produceState<ClassTracks>(ClassTracks.Loading, lesson) {
        val loaded: ClassTracks = try { model.classAudio(lesson)?.let { ClassTracks.Ready(it) } ?: ClassTracks.Missing }
            catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { ClassTracks.Missing }
        value = loaded
    }
    val tracks = (files as? ClassTracks.Ready)?.files
    if(tracks == null) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PressIconButton(close) { AppIcon(UiIcons.Back, "بازگشت") }
            if(files == ClassTracks.Missing) Text("فایل‌های صوتی کلاس پیدا نشد. بستهٔ آهنگ را دوباره دانلود کنید.")
            else CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
        }
        return
    }
    val audio = remember(tracks) { ExoClassAudio(context, tracks.first, tracks.second, tracks.third) }
    var userPaused by rememberSaveable { mutableStateOf(false) }
    var speedIndex by rememberSaveable { mutableIntStateOf(1) }
    var captions by rememberSaveable { mutableStateOf(true) } // caption bar on by default (§5.8)
    // The board tap that is playing (its own player): a new tap replaces it; leaving the tap window stops it.
    val tapJob = remember { arrayOfNulls<Job>(1) }
    DisposableEffect(audio) {
        audio.onInterrupted = { userPaused = true; tapJob[0]?.cancel() }
        audio.start()
        onDispose { audio.release() }
    }
    LaunchedEffect(userPaused) { audio.paused.value = userPaused }
    // Applies at once, also to the segment that is playing (ExoClassAudio follows the flow).
    LaunchedEffect(speedIndex) { audio.speed.value = ClassTiming.SPEEDS[speedIndex] }
    // Background, a call or another app taking focus: pause; the class never plays in the background (§5.8).
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { userPaused = true; tapJob[0]?.cancel() }

    // [progress] reads the live state: onDone and the next onStep run back to back, before any recomposition.
    var elapsed by remember { mutableLongStateOf(progress().elapsedMs) }
    val locale = lesson.s("targetLanguage").ifBlank { "en" }
    val engine = remember(plan, audio) {
        ClassEngine(plan, audio, locale, previewChapters = if(preview) 1 else null,
            onStep = { step ->
                val chapter = c.chapterOf(step.id)?.let { c.chapters[it].id }
                save(progress().copy(stepId = step.id, chapterId = chapter, quick = plan.quick, elapsedMs = elapsed,
                    lastPlayedAt = System.currentTimeMillis(), finished = false))
            },
            onDone = { step -> save(progress().let { it.copy(done = it.done + step.id, elapsedMs = elapsed, lastPlayedAt = System.currentTimeMillis()) }) },
            onResult = { step, result, _ ->
                save(progress().let { it.copy(results = it.results + (step.id to result), lastPlayedAt = System.currentTimeMillis()) })
                // §5.7: words of a wrong or «نمی‌دونم» question go to the review box like a song-quiz miss.
                if(result == CheckResult.Wrong) model.recordClassMisses(songId, step.about.lexemeIds)
            },
            pastResults = progress().results)
    }
    val state by engine.state.collectAsStateWithLifecycle()
    // A restore continues from the start of the step that was playing (saved by onStep), silently: the screen was
    // only rebuilt, the user did not come back to the class, so no «resume» phrase.
    var runFrom by remember {
        mutableIntStateOf(plan.resumeIndex(if(restored) progress().stepId else startStepId, progress().chapterId))
    }
    var runResumed by remember { mutableStateOf(resumed && !restored) }
    LaunchedEffect(Unit) { played = true }
    var runToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(engine, runToken) { engine.run(runFrom, runResumed) }
    fun jump(index: Int) {
        engine.unansweredCheck()?.let { if(index > state.stepIndex) engine.skipUnanswered() }
        runFrom = index.coerceIn(0, plan.steps.size)
        runResumed = false
        runToken++
    }
    LaunchedEffect(engine) {
        while(true) {
            delay(1_000)
            if(!audio.paused.value && !engine.state.value.finished && !engine.state.value.previewEnded) elapsed += 1_000
        }
    }
    LaunchedEffect(state.finished) {
        if(state.finished) finished(progress().copy(stepId = null, elapsedMs = elapsed, lastPlayedAt = System.currentTimeMillis()))
    }
    DisposableEffect(engine) { onDispose { save(progress().copy(elapsedMs = elapsed)) } }

    val scope = rememberCoroutineScope()
    val reduced = classReducedMotion()
    val colors = boardColors()
    val tapEnabled = state.pause != null || userPaused
    LaunchedEffect(tapEnabled) { if(!tapEnabled) tapJob[0]?.cancel() } // the class goes on: never over a tap
    val env = BoardEnv(colors, boardTargetFamily(locale), reduced, state.playingLine,
        tapEnabled = tapEnabled,
        onTap = { element ->
            val previous = tapJob[0]
            tapJob[0] = scope.launch {
                previous?.cancelAndJoin()
                when(element) {
                    is BoardElement.Lyric -> c.songRange(element.lineId)?.let { audio.tapSong(it.first, it.second) }
                    is BoardElement.Dialogue -> element.lines.firstOrNull()?.segment?.let { c.segments[it] }?.let { audio.tapSegment(it) }
                    else -> element.tapSegment?.let { c.segments[it] }?.let { audio.tapSegment(it) }
                }
            }
        })
    var chapters by remember { mutableStateOf(false) }
    var subscription by remember { mutableStateOf(false) }
    LaunchedEffect(state.previewEnded) { if(state.previewEnded) subscription = true }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(scheme.background).safeDrawingPadding()) {
        // Top: close, chapter, chapter list.
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PressIconButton(close) { AppIcon(UiIcons.Back, "بستن کلاس") }
            val chapterTitle = c.chapters.getOrNull(state.chapter)?.titleFa.orEmpty()
            Text("فصل ${persianDigits(state.chapter + 1)} · $chapterTitle", Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1)
            PressIconButton({ chapters = true }) { AppIcon(UiIcons.Lines, "فهرست فصل‌ها") }
        }
        ChapterProgress(plan, state.stepIndex, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
        ClassBoard(state.board, env, Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp)) {
            BoardOverlays(state, env, engine, audio, c)
        }
        // Caption bar (§5.8): the text of the segment that is playing.
        if(captions) {
            Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
                state.caption?.let { PersianText(it, style = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface, textAlign = TextAlign.Center)) }
            }
        } else Spacer(Modifier.height(8.dp))
        ClassControls(userPaused, { userPaused = !userPaused }, speedIndex, { speedIndex = (speedIndex + 1) % ClassTiming.SPEEDS.size },
            captions, { captions = !captions },
            previous = { jump((state.stepIndex - 1).coerceAtLeast(0)) },
            repeat = { jump(state.stepIndex) },
            next = { if(state.stepIndex < plan.steps.size) jump(state.stepIndex + 1) })
    }
    if(chapters) ReedanceBottomSheet({ chapters = false }) {
        Text("فصل‌ها", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        c.chapters.forEachIndexed { index, chapter ->
            val ids = plan.steps.filter { c.chapterOf(it.id) == index }.map { it.id }
            val complete = ids.isNotEmpty() && ids.all { it in progress().done }
            val locked = preview && index > 0
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) {
                    chapters = false
                    if(locked) subscription = true else plan.chapterStart(index)?.let { jump(it) }
                }.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(persianDigits(index + 1), color = scheme.primary)
                PersianText(chapter.titleFa, Modifier.weight(1f), MaterialTheme.typography.bodyLarge)
                if(complete) AppIcon(UiIcons.Check, "تمام‌شده", Modifier.size(20.dp), tint = scheme.primary)
                else if(locked) AppIcon(UiIcons.Lock, "قفل", Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    if(subscription) ClipSubscriptionInfo(model) { subscription = false; if(state.previewEnded) close() }
}

/** Progress bar split into chapters (§6.1.3). */
@Composable private fun ChapterProgress(plan: ClassPlan, stepIndex: Int, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val counts = plan.songClass.chapters.indices.map { chapter -> plan.steps.count { plan.songClass.chapterOf(it.id) == chapter } }
    var before = 0
    Row(modifier.height(6.dp).semantics { contentDescription = "پیشرفت کلاس: قدم ${persianDigits(stepIndex.coerceAtMost(plan.steps.size))} از ${persianDigits(plan.steps.size)}" },
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        counts.forEach { count ->
            if(count > 0) {
                val filled = ((stepIndex - before).toFloat() / count).coerceIn(0f, 1f)
                Box(Modifier.weight(count.toFloat()).fillMaxHeight().clip(CircleShape).background(scheme.surfaceContainerHighest)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(filled).background(scheme.primary))
                }
            }
            before += count
        }
    }
}

@Composable private fun BoxScope.BoardOverlays(state: ClassUiState, env: BoardEnv, engine: ClassEngine, audio: ExoClassAudio, c: SongClass) {
    val scope = rememberCoroutineScope()
    val colors = env.colors
    val fade = if(env.reduced) ClassMotion.REDUCED_FADE_MS else 300
    // «مرور» during a replay (§5.5).
    if(state.replaying) {
        Text("مرور", Modifier.align(Alignment.TopCenter).padding(top = 10.dp).clip(CircleShape).background(colors.accent)
            .padding(horizontal = 14.dp, vertical = 4.dp), color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
    // Chapter card: fade in, stay, fade out within 1.2 s (§5.3, §6.3).
    AnimatedVisibility(state.chapterCard != null, Modifier.matchParentSize(), enter = fadeIn(tween(fade)), exit = fadeOut(tween(fade))) {
        val chapter = state.chapterCard ?: 0
        Column(Modifier.fillMaxSize().background(colors.surface), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("فصل ${persianDigits(chapter + 1)}", style = MaterialTheme.typography.titleMedium, color = colors.muted)
            Spacer(Modifier.height(6.dp))
            PersianText(c.chapters.getOrNull(chapter)?.titleFa.orEmpty(), Modifier.padding(horizontal = 24.dp),
                MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, color = colors.ink, textAlign = TextAlign.Center), fillWidth = false)
        }
    }
    // Pauses: «نوبت توست 🎤» with a ring for pauseFor, a faint ring for pauseMs; «ادامه» ends either early.
    state.pause?.let { pause ->
        val turn = pause.kind == ClassPauseKind.Turn
        Row(Modifier.align(Alignment.BottomCenter).padding(14.dp).clip(CircleShape)
            .background(if(turn) colors.accent.copy(alpha = .16f) else colors.card).padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator({ pause.progress }, Modifier.size(28.dp), color = if(turn) colors.accent else colors.muted.copy(alpha = .6f),
                strokeWidth = 3.dp, trackColor = colors.line)
            if(turn) Text("نوبت توست 🎤", style = MaterialTheme.typography.titleSmall, color = colors.ink)
            PressTextButton({ engine.skipPause?.invoke() }, Modifier.heightIn(min = 48.dp)) { Text("ادامه") }
        }
    }
    // `wait`: a big «ادامه»; the class stands still until it is tapped (§5.2).
    val question = state.question
    if(state.waitingTap && question == null) {
        PressButton({ engine.tap() }, Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth().heightIn(min = 60.dp)) {
            Text("ادامه", style = MaterialTheme.typography.titleMedium)
        }
    }
    AnimatedVisibility(question != null, Modifier.align(Alignment.BottomCenter),
        enter = if(env.reduced) fadeIn(tween(ClassMotion.REDUCED_FADE_MS)) else slideInVertically(tween(260)) { it / 3 } + fadeIn(tween(260)),
        exit = fadeOut(tween(fade))) {
        // Keeps the last card while it fades out (a plain holder: no state write during composition).
        val last = remember { arrayOfNulls<ClassQuestion>(1) }
        if(question != null) last[0] = question
        last[0]?.let { q ->
            ClassQuestionCard(q, env, state.waitingTap, submit = { engine.submit(it) },
                listenAgain = { id -> c.segments[id]?.let { scope.launch { audio.tapSegment(it) } } },
                proceed = { engine.tap() }, modifier = Modifier.padding(10.dp).fillMaxHeight(.88f).wrapContentHeight(Alignment.Bottom))
        }
    }
}

@Composable private fun ClassControls(paused: Boolean, togglePause: () -> Unit, speedIndex: Int, nextSpeed: () -> Unit, captions: Boolean,
    toggleCaptions: () -> Unit, previous: () -> Unit, repeat: () -> Unit, next: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val speed = ClassTiming.SPEEDS[speedIndex]
    val speedLabel = when(speed) { .75f -> "۰٫۷۵×"; 1.25f -> "۱٫۲۵×"; else -> "۱×" }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly) {
        PressTextButton(nextSpeed, Modifier.heightIn(min = 48.dp).semantics { contentDescription = "سرعت گفتار $speedLabel" }) { Text(speedLabel) }
        PressIconButton(previous, Modifier.size(48.dp)) { AppIcon(UiIcons.Back, "قدم قبل") }
        PressIconButton(repeat, Modifier.size(48.dp)) { AppIcon(UiIcons.Repeat, "تکرار این قدم") }
        PressFilledIconButton(togglePause, Modifier.size(60.dp)) {
            AppIcon(if(paused) UiIcons.PlayFilled else UiIcons.PauseFilled, if(paused) "پخش" else "مکث", Modifier.size(26.dp))
        }
        PressIconButton(next, Modifier.size(48.dp)) { AppIcon(UiIcons.Back, "قدم بعد", Modifier.graphicsLayerMirror()) }
        PressTextButton(toggleCaptions, Modifier.heightIn(min = 48.dp).semantics { stateDescription = if(captions) "روشن" else "خاموش" }) {
            Text("زیرنویس", color = if(captions) scheme.primary else scheme.onSurfaceVariant)
        }
    }
}

/** The back arrow pointed the other way (the next-step arrow), independent of the layout direction. */
private fun Modifier.graphicsLayerMirror(): Modifier = this.then(Modifier.graphicsLayer(scaleX = -1f))

/** Report card (§5.7): score, length, what to review, and «مرور این‌ها» / «کلاس دوباره» / «برو به آهنگ». */
@Composable internal fun ClassReportCard(lesson: JsonObject, report: ClassReport, review: () -> Unit, again: () -> Unit, toSong: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val words = lesson.a("vocabulary").associateBy { it.s("lexemeId") }
    val grammar = lesson.a("grammar").associateBy { it.s("id") }
    val idioms = lesson.a("idioms").associateBy { it.s("id") }
    val items = report.lexemeIds.mapNotNull { id -> words[id]?.let { it.s("lemma") to it.s("translationFa") } } +
        report.grammarIds.mapNotNull { id -> grammar[id]?.let { it.s("titleFa") to it.s("tagFa") } } +
        report.idiomIds.mapNotNull { id -> idioms[id]?.let { it.s("text") to it.s("translationFa") } }
    Column(Modifier.fillMaxSize().background(scheme.background).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PressIconButton(toSong) { AppIcon(UiIcons.Back, "برو به آهنگ") }
            Text("کارنامهٔ کلاس", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ReportTile("جواب درست", "${persianDigits(report.correct)} از ${persianDigits(report.asked)}", Modifier.weight(1f))
                ReportTile("مدت کلاس", "${persianDigits(minutes(report.durationMs))} دقیقه", Modifier.weight(1f))
            }
            // Questions passed with «بعد» were never answered: not in «N از M», named here instead.
            if(report.skipped > 0) PersianText("${persianDigits(report.skipped)} سؤال بدون جواب رد شد.",
                style = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurfaceVariant))
            Text("برای مرور", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            if(items.isEmpty()) PersianText("همهٔ سؤال‌ها را درست جواب دادی؛ چیزی برای مرور نمانده.",
                style = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurfaceVariant))
            items.forEach { (title, meaning) ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(scheme.surfaceContainer).padding(12.dp)
                    .semantics(mergeDescendants = true) { }) {
                    PersianText(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold))
                    if(meaning.isNotBlank()) PersianText(meaning, style = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurfaceVariant))
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if(report.lexemeIds.isNotEmpty()) PressButton(review, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("مرور این‌ها") }
            PressOutlinedButton(again, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("کلاس دوباره") }
            PressOutlinedButton(toSong, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("برو به آهنگ") }
        }
    }
}

@Composable private fun ReportTile(label: String, value: String, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(scheme.surfaceContainer).padding(14.dp)
        .semantics(mergeDescendants = true) { }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
    }
}
