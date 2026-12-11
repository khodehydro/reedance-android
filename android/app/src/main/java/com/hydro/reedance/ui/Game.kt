package com.hydro.reedance.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.media.ToneGenerator
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.GameActivity
import com.hydro.reedance.R
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.s
import com.hydro.reedance.domain.GameWordDefinition
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.buildHoneycombBoard
import com.hydro.reedance.domain.gameWordKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class SolvedWordColor(val tile: Color, val onDarkSurface: Color)

// A level has at most five words. Use its saved positions, not discovery order.
private val solvedWordPalette = listOf(
    SolvedWordColor(Color(0xFF187451), Color(0xFF80DCB2)), // green
    SolvedWordColor(Color(0xFF6B49AA), Color(0xFFD0B7FF)), // violet
    SolvedWordColor(Color(0xFFA84C19), Color(0xFFFFB990)), // orange
    SolvedWordColor(Color(0xFF2363A4), Color(0xFF9FCBFF)), // blue
    SolvedWordColor(Color(0xFFA53868), Color(0xFFFFAACF))  // rose
)

@Composable internal fun SolvedWordColor.ink(): Color =
    if (MaterialTheme.colorScheme.background.luminance() > .5f) tile else onDarkSurface

internal object GameSounds {
    private val lock = Any()
    private var tones: ToneGenerator? = null
    private var soundPool: SoundPool? = null
    private var winSoundId = 0
    private val loadedSounds = mutableSetOf<Int>()

    fun prepare(context: Context) = synchronized(lock) {
        if(soundPool != null) return@synchronized
        tones = ToneGenerator(AudioManager.STREAM_MUSIC, 42)
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        loadedSounds.clear()
        val pool = SoundPool.Builder().setAudioAttributes(attributes).setMaxStreams(3).build()
        soundPool = pool
        pool.setOnLoadCompleteListener { callbackPool, sampleId, status ->
            synchronized(lock) {
                if(soundPool === callbackPool && status == 0) loadedSounds += sampleId
            }
        }
        winSoundId = pool.load(context.applicationContext, R.raw.game_win, 1)
    }

    fun connect() = tones?.startTone(ToneGenerator.TONE_PROP_BEEP, 45)
    fun release() = tones?.startTone(ToneGenerator.TONE_PROP_NACK, 75)
    fun incorrect() = tones?.startTone(ToneGenerator.TONE_PROP_NACK, 150)

    fun win() = synchronized(lock) {
        val pool = soundPool
        if(pool != null && winSoundId != 0 && winSoundId in loadedSounds) {
            pool.play(winSoundId, .82f, .82f, 1, 0, 1f)
        } else tones?.startTone(ToneGenerator.TONE_PROP_ACK, 180)
    }

    fun dispose() = synchronized(lock) {
        soundPool?.release()
        soundPool = null
        winSoundId = 0
        loadedSounds.clear()
        tones?.release()
        tones = null
    }
}

internal object GameKind { const val WORDS = 0; const val BOAT = 1; const val SLICE = 2 }

private data class GameTile(val kind: Int, val icon: Int, val backdrop: Int, val color: Color)

private val gameTiles = listOf(
    GameTile(GameKind.WORDS, UiIcons.Words, UiIcons.WordsFilled, Color(0xFF8B3DF5)),
    GameTile(GameKind.BOAT, UiIcons.Game, UiIcons.GameFilled, Color(0xFF0284C7)),
    GameTile(GameKind.SLICE, UiIcons.Fruit, UiIcons.FruitFilled, Color(0xFFE0453A))
)

@Composable internal fun gameTitle(kind: Int): String = when(kind) {
    GameKind.BOAT -> tr("قایق‌ران", "Boat run")
    GameKind.SLICE -> tr("شکار حروف", "Letter Slice")
    else -> tr("واژه‌سازی", "Word game")
}

/**
 * The Game page: a hub of tiles like Learn. Each game opens full screen in its own activity (GameActivity);
 * when the word game asks for Premium, the activity closes and Premium opens here.
 */
@Composable fun GameScreen(model: AppModel, premium: () -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if(result.resultCode == GameActivity.RESULT_PREMIUM) premium()
    }
    GameHubScreen { kind -> launcher.launch(GameActivity.intent(context, kind)) }
}

@Composable internal fun GameHubScreen(open: (Int) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp + LocalOverlayBottomInset.current),
        verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Heading(tr("بازی‌ها", "Games"), tr("یک بازی انتخاب کن؛ هر بازی تمام‌صفحه باز می‌شود.", "Pick a game; each one opens full screen."))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            gameTiles.chunked(2).forEach { tiles ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    tiles.forEach { tile ->
                        HubTile(gameTitle(tile.kind), tile.icon, tile.backdrop, tile.color, Modifier.weight(1f)) { open(tile.kind) }
                    }
                    if(tiles.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** The content of a game activity: one game, full screen, with its own way back. */
@Composable internal fun GameDestination(model: AppModel, kind: Int, back: () -> Unit, premium: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(context) {
        GameSounds.prepare(context)
        onDispose { GameSounds.dispose() }
    }
    when(kind) {
        GameKind.BOAT -> BoatGameScreen(model, Modifier.fillMaxSize(), exit = back)
        GameKind.SLICE -> SliceGameScreen(model, Modifier.fillMaxSize(), exit = back)
        else -> Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                PressIconButton(back) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
                Text(gameTitle(kind), style = MaterialTheme.typography.titleLarge)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { WordGame(model, premium) }
        }
    }
}

@Composable private fun WordGame(model: AppModel, premium: () -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val installedIds by model.installedIds.collectAsStateWithLifecycle()
    val progress by model.gameWordProgress(settings.targetLanguage).collectAsStateWithLifecycle(initialValue = emptyList())
    var definitions by remember { mutableStateOf<Map<String, GameWordDefinition>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(settings.targetLanguage, subscribed, catalog, installedIds) {
        busy = true
        definitions = emptyMap()
        try {
            val indexed = withContext(Dispatchers.IO) { model.syncGameWords(settings.targetLanguage, subscribed) }
            definitions = withContext(Dispatchers.Default) { indexed.associateBy { key(it.songId, it.lexemeId) } }
        } finally { busy = false }
    }
    val byKey = definitions
    val availableProgress = remember(progress, byKey) { progress.filter { key(it.songId, it.lexemeId) in byKey } }
    val levels = remember(availableProgress) { availableProgress.filter { it.levelIndex != null }.groupBy { it.levelIndex!! }.toSortedMap() }
    val activeRound = levels.entries.firstOrNull { (_, words) -> words.any { !it.solved } }
    val roundIndex = activeRound?.key ?: ((levels.keys.maxOrNull() ?: -1) + 1)
    val words = activeRound?.value.orEmpty().sortedBy { it.positionInLevel }
    val current = words.firstOrNull { !it.solved }
    val roundTargets = words.mapNotNull { byKey[key(it.songId, it.lexemeId)] }
    val boardIdentity = roundTargets.joinToString("|") { "${it.songId}:${it.lexemeId}:${it.letterAnswer}" }
    val letterBoard = remember(boardIdentity) { buildHoneycombBoard(roundTargets) }
    val solvedTargetKeys = words.filter { it.solved }.map { gameWordKey(it.songId, it.lexemeId) }.toSet()
    val wordColors = words.associate { word ->
        gameWordKey(word.songId, word.lexemeId) to solvedWordPalette[word.positionInLevel % solvedWordPalette.size]
    }
    val solvedCellIndices = words.filter { it.solved }.associate { word ->
        val saved = word.solvedCellIndices.split(',').mapNotNull { it.toIntOrNull() }
        val wordKey = gameWordKey(word.songId, word.lexemeId)
        wordKey to letterBoard.restoredSolvedPath(wordKey, saved)
    }
    val matchingInstalledSongs = catalog.filter { it.s("id") in installedIds && it.s("language") == settings.targetLanguage }
    val canUseAnyInstalledSong = matchingInstalledSongs.any { subscribed || it.s("access") != "paid" }
    val noDownloads = installedIds.isEmpty()
    val scroll = rememberScrollState()

    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp + LocalOverlayBottomInset.current), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(tr("واژه‌های آهنگ‌های دانلودشده‌ات", "Words from your downloaded songs"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        when {
            noDownloads -> Panel {
                AppIcon(UiIcons.Library, null, Modifier.size(32.dp), MaterialTheme.colorScheme.primary)
                Text(tr("برای شروع بازی، حداقل یک آهنگ دانلود کن.", "Download at least one song to start playing."), style = MaterialTheme.typography.titleMedium)
                Text(tr("واژه‌های آهنگ‌های دانلودشده به مرحله‌های بازی اضافه می‌شوند.", "Words from your downloaded songs will appear in game rounds."), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            matchingInstalledSongs.isEmpty() -> Panel {
                AppIcon(UiIcons.Library, null, Modifier.size(32.dp), MaterialTheme.colorScheme.primary)
                Text(tr("برای این زبان هنوز آهنگ دانلودشده‌ای نداری.", "No downloaded songs for this language yet."), style = MaterialTheme.typography.titleMedium)
                Text(tr("یک آهنگ به زبان آموزشی‌ات دانلود کن تا واژه‌هایش وارد بازی شوند.", "Download a song in your learning language to add its words to the game."), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            !canUseAnyInstalledSong && !subscribed -> Panel {
                AppIcon(UiIcons.Crown, null, Modifier.size(32.dp), MaterialTheme.colorScheme.primary)
                Text(tr("آهنگ‌های دانلودشدهٔ زبان آموزشی‌ات پریمیوم‌اند.", "Your downloaded songs for this language are premium."), style = MaterialTheme.typography.titleMedium)
                Text(tr("با خرید اشتراک، واژه‌های آن‌ها هم به بازی اضافه می‌شوند.", "Subscribe to unlock their words in the game."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Action(tr("دیدن اشتراک پریمیوم", "Explore Premium"), Modifier.fillMaxWidth(), onClick = premium)
            }
            else -> {
                val playableCount = availableProgress.count { it.levelIndex != null }
                val solvedCount = availableProgress.count { it.solved }
                Panel {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("مرحلهٔ ${roundIndex + 1}", "Level ${roundIndex + 1}"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(tr("${words.count { it.solved }} از ${words.size} واژه", "${words.count { it.solved }} of ${words.size} words"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LinearProgressIndicator(progress = { if(words.isEmpty()) 0f else words.count { it.solved }.toFloat() / words.size }, modifier = Modifier.fillMaxWidth())
                }
                if(current != null && roundTargets.isNotEmpty()) {
                    HoneycombPuzzle(
                        model = model,
                        targetLanguage = settings.targetLanguage,
                        board = letterBoard,
                        roundIndex = roundIndex,
                        targets = roundTargets,
                        solvedTargetKeys = solvedTargetKeys,
                        solvedCellIndices = solvedCellIndices,
                        wordColors = wordColors
                    )
                    Panel {
                        Text(tr("واژه‌های این مرحله", "Words in this level"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        words.forEach { word ->
                            val target = byKey[key(word.songId, word.lexemeId)] ?: return@forEach
                            val wordColor = if (word.solved) wordColors.getValue(gameWordKey(word.songId, word.lexemeId)).ink()
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            Row(
                                Modifier.fillMaxWidth().clip(InsetControlShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .32f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AppIcon(
                                    if(word.solved) UiIcons.CheckFilled else UiIcons.Words,
                                    null,
                                    Modifier.size(20.dp),
                                    wordColor
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    target.translationFa.ifBlank { "—" },
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    if(word.solved) target.lemma else "${target.letterAnswer.length} ${tr("حرف", "letters")}",
                                    color = wordColor,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if(word.solved) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                } else if(busy) {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else if(playableCount == 0) {
                    Panel {
                        Text(tr("هنوز واژهٔ کافی برای یک مرحله نیست", "Not enough words for a round yet"), style = MaterialTheme.typography.titleMedium)
                        Text(tr("برای هر مرحله دست‌کم ۳ واژه لازم است. با دانلود آهنگ دیگری، واژه‌های تازه اضافه می‌شوند.", "Each round needs at least 3 words. Download another song to add more words."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Panel {
                        Text(tr("همهٔ واژه‌ها پیدا شدند!", "All words solved!"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(tr("${solvedCount} از ${playableCount} واژه تکمیل شد.", "$solvedCount of $playableCount words completed."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun key(songId: String, lexemeId: String) = "$songId::$lexemeId"
