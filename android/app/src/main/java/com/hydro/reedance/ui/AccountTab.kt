package com.hydro.reedance.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import kotlinx.coroutines.launch
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.account.AccountRepository
import com.hydro.reedance.account.AccountServices
import com.hydro.reedance.account.AccountSession
import com.hydro.reedance.account.InviteStats
import com.hydro.reedance.account.displayPhone
import com.hydro.reedance.account.refreshInvites
import com.hydro.reedance.comments.CommentServices
import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import kotlinx.coroutines.CancellationException
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** The account tab (after Learn): the learning chart, the account and the invite code. Settings stay behind the header's gear. */
internal const val AccountRoute = "account"
/** One kind's list (words, voices, …) opened from the chart: every item side by side. */
internal const val CollectionRoute = "collection"
/** The downloaded songs of the song language, opened from «یادگیری من» (above the words). */
internal const val DownloadedSongsRoute = "downloaded-songs"


/** Each kind's colour on the chart, its label pill, its legend row and its cards. */
internal val CollectionKind.color: Color get() = when(this) {
    CollectionKind.Words -> TabTint.Words
    CollectionKind.Voices -> TabTint.Voices
    CollectionKind.Grammar -> TabTint.Grammar
    CollectionKind.Notes -> TabTint.Notes
    CollectionKind.Questions -> TabTint.Questions
    CollectionKind.Sentences -> TabTint.Expressions
    CollectionKind.Stories -> TabTint.Stories
}

internal val CollectionKind.icon: Int get() = when(this) {
    CollectionKind.Words -> UiIcons.WordsFilled
    CollectionKind.Voices -> UiIcons.HeadphonesFilled
    CollectionKind.Grammar -> UiIcons.NotesFilled
    CollectionKind.Notes -> UiIcons.Bulb
    CollectionKind.Questions -> UiIcons.QuizFilled
    CollectionKind.Sentences -> UiIcons.PhrasesFilled
    CollectionKind.Stories -> UiIcons.BookOpenFilled
}

@Composable internal fun collectionLabel(kind: CollectionKind) = tr(kind.labelFa, kind.labelEn)

@Composable private fun accountNumber(value: Int): String = appNumber(value)

/** The downloaded songs' collection in the song language; read again when songs, Premium or the catalog change. */
@Composable internal fun rememberLearningCollection(model: AppModel, targetLanguage: String): State<LearningCollection?> {
    val installed by model.installedIds.collectAsStateWithLifecycle()
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    return produceState<LearningCollection?>(null, installed, catalog, subscribed, targetLanguage) {
        value = try { model.learningCollection(targetLanguage) }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(_: Exception) { LearningCollection.Empty }
    }
}

@Composable internal fun AccountTabScreen(model: AppModel, targetLanguage: String, openCollection: (CollectionKind) -> Unit,
    openPremium: () -> Unit, openSongs: () -> Unit, openSettings: () -> Unit) {
    val collection by rememberLearningCollection(model, targetLanguage)
    val context = LocalContext.current
    val repository = remember(context) { AccountServices.repository(context) }
    val session by repository.session.collectAsStateWithLifecycle()
    // No big title and no app header over the main tabs. My learning first, then settings and the song language
    // (the user's order), then the account.
    GroupedPage {
        LearningChartCard(collection, openSongs, openCollection)
        SettingsCard(targetLanguage, model::targetLanguage, openSettings)
        AccountCard(session, repository)
        PremiumCard(openPremium)
        InviteCard(session, repository)
    }
}

// ——— Settings (moved here from the removed header: the gear and the song-language flag) ———

@Composable private fun SettingsCard(targetLanguage: String, onLanguage: (String) -> Unit, openSettings: () -> Unit) {
    var choosingLanguage by rememberSaveable { mutableStateOf(false) }
    val languageName = languageDisplayName(targetLanguage)
    GroupedSection(tr("تنظیمات", "Settings")) {
        GroupedRow(UiIcons.GlobeFilled, UiTint.Blue, tr("زبان آهنگ‌ها", "Song language"), value = languageName, trailing = {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(songLanguageFlag(targetLanguage)), null,
                Modifier.size(24.dp).clip(CircleShape))
        }) { choosingLanguage = true }
        GroupedDivider()
        GroupedRow(UiIcons.Gear, UiTint.Gray, tr("تنظیمات اپ", "App settings"), onClick = openSettings)
    }
    if(choosingLanguage) SongLanguageSheet(targetLanguage, onLanguage) { choosingLanguage = false }
}

// ——— The chart ———

@Composable private fun LearningChartCard(collection: LearningCollection?, openSongs: () -> Unit, open: (CollectionKind) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface) {
        Column(Modifier.padding(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr("یادگیری من", "My learning"), style = MaterialTheme.typography.titleLarge)
                Text(tr("همهٔ چیزهایی که آهنگ‌های دانلودشده‌ات یاد می‌دن؛ روی هر بخش بزن.",
                    "Everything your downloaded songs teach. Tap a part to see it all."),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            LearningDonut(collection, open)
            if(collection != null && collection.total == 0) Text(
                tr("یه آهنگ دانلود کن تا واژه‌ها، ویس‌ها، نکته‌ها، سؤال‌ها و داستانش این‌جا جمع بشن.",
                    "Download a song and its words, voices, tips, questions and story gather here."),
                Modifier.fillMaxWidth().padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            Column {
                // The downloaded songs first (the user's request): one tap to every song on the phone.
                SongsLegendRow(collection?.songs, openSongs)
                CollectionKind.entries.forEach { kind ->
                    GroupedDivider()
                    CollectionLegendRow(kind, collection?.count(kind)) { open(kind) }
                }
            }
        }
    }
}

/** A flat colour squircle with the kind's glyph in white (like the Learn books' icons). */
@Composable private fun KindBadge(kind: CollectionKind, size: Int = 36) = IconBadge(kind.icon, kind.color, size.dp)

@Composable private fun CollectionLegendRow(kind: CollectionKind, count: Int?, open: () -> Unit) =
    GroupedRow(kind.icon, kind.color, collectionLabel(kind), Modifier.clip(InsetControlShape),
        value = count?.let { accountNumber(it) } ?: "…", boldValue = (count ?: 0) > 0, onClick = open)

@Composable private fun SongsLegendRow(count: Int?, open: () -> Unit) =
    GroupedRow(UiIcons.MusicNoteFilled, TabTint.Downloaded, tr("آهنگ‌ها", "Songs"), Modifier.clip(InsetControlShape),
        value = count?.let { accountNumber(it) } ?: "…", boldValue = (count ?: 0) > 0, onClick = open)

/**
 * The downloaded songs of the song language, as on Home (cover, title, artist): a tap opens the song (a Premium song
 * without a subscription opens on its store page, as everywhere). Newest download first.
 */
@Composable internal fun DownloadedSongsScreen(model: AppModel, targetLanguage: String, openSong: (String) -> Unit) {
    val installed by model.installedIds.collectAsStateWithLifecycle()
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val loaded by produceState<List<JsonObject>?>(null, installed, catalog, targetLanguage) {
        value = try { model.downloadedSongs(targetLanguage) }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(_: Exception) { emptyList() }
    }
    val songs = loaded
    if(songs == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val colors = MaterialTheme.colorScheme
    if(songs.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            IconBadge(UiIcons.MusicNoteFilled, TabTint.Downloaded, 56.dp)
            Text(tr("هنوز آهنگی دانلود نکردی؛ از صفحهٔ خانه یه آهنگ انتخاب کن.", "No downloaded songs yet. Pick one on Home."),
                style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        return
    }
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp + LocalOverlayBottomInset.current),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        items(songs, key = { it.s("id") }, contentType = { "song" }) { song ->
            SongTile(song, Modifier.fillMaxWidth()) { openSong(song.s("id")) }
        }
    }
}

private const val SliceStaggerMs = 110
private const val SliceGrowMs = 650

/**
 * The ring of the chart: one thick rounded slice per kind (sized by its count), separated by gaps, with a coloured
 * label pill outside each slice and the number of downloaded songs in the middle. The slices grow in one after the
 * other (and the pills pop in with them) the first time the tab is on screen and whenever the numbers change; with
 * reduced motion they are simply there. Tapping a slice or its pill opens that kind's list.
 */
@Composable private fun LearningDonut(collection: LearningCollection?, open: (CollectionKind) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val counts = remember(collection) { collection?.let { c -> CollectionKind.entries.map { it to c.count(it) } }.orEmpty() }
    val sweeps = remember(counts) { collectionSweeps(counts, minimum = 28f) }
    val reduced = LocalReducedMotion.current
    val active = LocalPageActive.current
    val appear = remember { Animatable(0f) }
    var played by remember { mutableStateOf<List<Pair<CollectionKind, Float>>?>(null) }
    val total = SliceGrowMs + SliceStaggerMs * (sweeps.size - 1).coerceAtLeast(0)
    LaunchedEffect(sweeps, active, reduced) {
        if(sweeps.isEmpty() || played == sweeps) return@LaunchedEffect
        if(reduced) { appear.snapTo(1f); played = sweeps; return@LaunchedEffect }
        if(!active) return@LaunchedEffect // grow while it is seen, not off screen
        played = sweeps
        appear.snapTo(0f)
        appear.animateTo(1f, tween(total, easing = LinearEasing))
    }
    fun progress(index: Int): Float {
        val elapsed = appear.value * total - index * SliceStaggerMs
        return FastOutSlowInEasing.transform((elapsed / SliceGrowMs).coerceIn(0f, 1f))
    }
    val density = LocalDensity.current
    val stroke = with(density) { 30.dp.toPx() }
    val gapDegrees = 5f
    val songs = collection?.songs ?: 0
    val summary = buildString {
        append(tr("آهنگ دانلودشده: ", "Downloaded songs: ")); append(songs)
        counts.filter { it.second > 0 }.forEach { (kind, count) -> append("، "); append(tr(kind.labelFa, kind.labelEn)); append(' '); append(count) }
    }
    val labels = CollectionKind.entries.associateWith { collectionLabel(it) }
    Box(Modifier.fillMaxWidth().height(300.dp)) {
        // Ring geometry, shared by the canvas, the taps and the pills.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val widthPx = constraints.maxWidth.toFloat()
            val heightPx = constraints.maxHeight.toFloat()
            val center = Offset(widthPx / 2f, heightPx / 2f)
            val radius = minOf(widthPx, heightPx) * .3f
            val capDegrees = Math.toDegrees((stroke / 2f / radius).toDouble()).toFloat()
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = summary }.pointerInput(sweeps, radius) {
                detectTapGestures { tap ->
                    val distance = hypot(tap.x - center.x, tap.y - center.y)
                    if(distance < radius - stroke || distance > radius + stroke) return@detectTapGestures
                    val angle = (Math.toDegrees(atan2((tap.y - center.y).toDouble(), (tap.x - center.x).toDouble())).toFloat() + 90f + 360f) % 360f
                    var start = 0f
                    for((kind, sweep) in sweeps) {
                        if(angle < start + sweep) { open(kind); break }
                        start += sweep
                    }
                }
            }) {
                val box = Size(radius * 2, radius * 2)
                val topLeft = Offset(center.x - radius, center.y - radius)
                if(sweeps.isEmpty()) {
                    drawArc(colors.surfaceContainerHigh, 0f, 360f, false, topLeft, box, style = Stroke(stroke))
                    return@Canvas
                }
                var start = -90f
                sweeps.forEachIndexed { index, (kind, sweep) ->
                    val grown = progress(index)
                    // Round caps reach past the arc's ends: keep them inside the slice and leave the gap free.
                    val body = (sweep - gapDegrees - 2 * capDegrees).coerceAtLeast(.5f)
                    if(grown > 0f) drawArc(kind.color.copy(alpha = .35f + .65f * grown), start + gapDegrees / 2 + capDegrees, body * grown,
                        false, topLeft, box, style = Stroke(stroke * (.62f + .38f * grown), cap = StrokeCap.Round))
                    start += sweep
                }
            }
            // The number of downloaded songs in the middle, counting up with the slices.
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("آهنگ", "Songs"), style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                val shown = if(sweeps.isEmpty()) songs else (songs * FastOutSlowInEasing.transform(appear.value)).roundToInt()
                Text(accountNumber(shown), style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Black))
                Text(tr("دانلودشده", "downloaded"), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            // Label pills around the ring, at each slice's middle angle.
            val pillReach = radius + stroke / 2f + with(density) { 24.dp.toPx() }
            Layout(content = {
                sweeps.forEachIndexed { index, (kind, _) ->
                    val grown = progress(index)
                    val ink = if(dark) lerp(kind.color, Color.White, .45f) else lerp(kind.color, Color.Black, .25f)
                    val label = labels.getValue(kind)
                    Row(Modifier.alpha(grown).scale(.6f + .4f * grown).clip(CircleShape)
                        .background(kind.color.copy(alpha = if(dark) .24f else .14f))
                        .clickable(role = Role.Button, onClickLabel = label) { open(kind) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1)
                        Text(accountNumber(counts.first { it.first == kind }.second), style = MaterialTheme.typography.labelMedium
                            .copy(fontWeight = FontWeight.Bold), color = ink, maxLines = 1)
                    }
                }
            }, modifier = Modifier.fillMaxSize()) { measurables, layoutConstraints ->
                val loose = layoutConstraints.copy(minWidth = 0, minHeight = 0)
                val placeables = measurables.map { it.measure(loose) }
                layout(layoutConstraints.maxWidth, layoutConstraints.maxHeight) {
                    var start = -90f
                    placeables.forEachIndexed { index, placeable ->
                        val sweep = sweeps[index].second
                        val middle = Math.toRadians((start + sweep / 2f).toDouble())
                        start += sweep
                        val dx = cos(middle).toFloat(); val dy = sin(middle).toFloat()
                        // Centred on the ray, pushed outwards by half its size so it never covers the ring.
                        val x = center.x + dx * pillReach - placeable.width / 2f + dx * placeable.width / 2f
                        val y = center.y + dy * pillReach - placeable.height / 2f + dy * placeable.height / 2f
                        placeable.place(x.roundToInt().coerceIn(0, (layoutConstraints.maxWidth - placeable.width).coerceAtLeast(0)),
                            y.roundToInt().coerceIn(0, (layoutConstraints.maxHeight - placeable.height).coerceAtLeast(0)))
                    }
                }
            }
        }
    }
}

// ——— Account ———

@Composable private fun AccountCard(session: AccountSession?, repository: AccountRepository) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val fa = LocalFa.current
    var confirm by remember { mutableStateOf(false) }
    // The display name is the commenter's name (CommentProfileStore): shown next to comments, edited here or in the composer.
    val profile = remember(context) { CommentServices.profile(context) }
    val commentConfig = remember(context) { CommentServices.config(context) }
    val displayName by profile.name.collectAsStateWithLifecycle()
    var editName by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GroupedSectionTitle(tr("حساب کاربری", "Account"))
        Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface) {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val name = displayName
                    if(name != null) CommentAvatar(name, 52)
                    else Box(Modifier.size(52.dp).clip(CircleShape).background(if(session != null) Blue else colors.surfaceContainerHigh),
                        contentAlignment = Alignment.Center) {
                        AppIcon(if(session != null) UiIcons.UserFilled else UiIcons.User, null, Modifier.size(24.dp),
                            tint = if(session != null) Color.White else colors.onSurfaceVariant)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if(name != null) Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if(session == null) {
                            Text(tr("وارد نشدی", "Not signed in"), style = if(name != null) MaterialTheme.typography.bodyMedium
                                else MaterialTheme.typography.titleMedium, color = if(name != null) colors.onSurfaceVariant else colors.onSurface)
                            Text(tr("برای ادامه دوباره با شمارهٔ موبایل وارد شو.",
                                "Sign in again with your mobile number to continue."),
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(displayPhone(session.phone, fa), style = if(name != null) MaterialTheme.typography.bodyMedium
                                        else MaterialTheme.typography.titleMedium, color = if(name != null) colors.onSurfaceVariant else colors.onSurface)
                                }
                                if(repository.isTest) Text(tr("آزمایشی", "Test"), Modifier.clip(CircleShape)
                                    .background(colors.tertiaryContainer).padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall, color = colors.onTertiaryContainer)
                            }
                            Text(tr("وارد شدی", "Signed in"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            session.inviteCode?.let { code ->
                                Text(tr("با کد دعوت ${BidiText.isolate(code)} آمدی", "Joined with invite code $code"), style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
                GroupedDivider()
                GroupedRow(UiIcons.PencilFilled, UiTint.Purple, tr("نام نمایشی", "Display name"),
                    subtitle = tr("کنار نظرهات نشون داده می‌شه", "Shown next to your comments"),
                    value = displayName?.let { BidiText.isolate(it) } ?: tr("انتخاب نشده", "Not set")) { editName = true }
                GroupedDivider()
                // Signing out goes back to Setup's number step: the app is not used without an account.
                if(session != null) GroupedRow(UiIcons.LockOpen, UiTint.Red, tr("خروج از حساب", "Sign out"), destructive = true) { confirm = true }
            }
        }
    }
    val nameSaved = tr("نام نمایشی ذخیره شد.", "Display name saved.")
    if(editName) CommentNameDialog(displayName.orEmpty(), commentConfig, onDismiss = { editName = false }) { name ->
        profile.setName(name)
        editName = false
        Toast.makeText(context, nameSaved, Toast.LENGTH_SHORT).show()
    }
    val signedOut = tr("از حساب خارج شدی.", "Signed out.")
    if(confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(tr("خروج از حساب؟", "Sign out?")) },
        text = { Text(tr("آهنگ‌های دریافت‌شده می‌مونن؛ برای ادامهٔ استفاده از ری‌دنس باید دوباره با شمارهٔ موبایل وارد بشی.", "Your songs stay; to keep using Reedance you'll sign in again with your mobile number.")) },
        confirmButton = { PressTextButton({
            confirm = false
            repository.signOut()
            Toast.makeText(context, signedOut, Toast.LENGTH_SHORT).show()
        }) { Text(tr("خروج", "Sign out"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { PressTextButton({ confirm = false }) { Text(tr("انصراف", "Cancel")) } })
}

// ——— Invite ———

@Composable private fun InviteCard(session: AccountSession?, repository: AccountRepository) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val stats by produceState<InviteStats?>(null, session) {
        value = session?.let {
            try { repository.refreshInvites(it) } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GroupedSectionTitle(tr("دعوت از دوستان", "Invite friends"))
        Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconBadge(UiIcons.Gift, UiTint.Orange, 40.dp)
                    Text(tr("کد دعوت مخصوص توست؛ هر دوستی که با اون وارد ری‌دنس بشه این‌جا شمرده می‌شه.",
                        "This invite code is yours. Every friend who joins Reedance with it is counted here."),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                InviteRewardBanner()
                if(session == null) return@Column
                val code = stats?.code
                // The code, big and spaced, always left to right.
                Box(Modifier.fillMaxWidth().clip(InsetControlShape).background(colors.surfaceContainerHigh)
                    .border(1.dp, colors.outlineVariant.copy(alpha = .6f), InsetControlShape).padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(code ?: "········", style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold, letterSpacing = 4.sp))
                    }
                }
                val copied = tr("کد دعوت کپی شد.", "Invite code copied.")
                val shareText = inviteShareText(code, LocalFa.current)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PressButton({
                        if(code != null) { clipboard.setText(AnnotatedString(code)); Toast.makeText(context, copied, Toast.LENGTH_SHORT).show() }
                    }, Modifier.weight(1f).heightIn(min = 46.dp), enabled = code != null, shape = InsetControlShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.secondaryContainer, contentColor = colors.onSecondaryContainer)) {
                        AppIcon(UiIcons.Copy, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("کپی", "Copy"))
                    }
                    PressButton({
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, shareText), "Reedance"))
                    }, Modifier.weight(1f).heightIn(min = 46.dp), enabled = code != null, shape = InsetControlShape) {
                        AppIcon(UiIcons.ShareFilled, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("ارسال برای دوستان", "Share"))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    InviteStat(UiIcons.Users, tr("دعوت‌شده", "Invited"), stats?.invited, UiTint.Blue, Modifier.weight(1f))
                    InviteStat(UiIcons.CheckFilled, tr("تأییدشده", "Confirmed"), stats?.confirmed, UiTint.Green, Modifier.weight(1f))
                }
                InviteRewardProgress(stats)
                if(repository.isTest) Text(tr("آزمایشی: تا وصل شدن سرور، شمار دعوت‌ها صفر می‌مونه.",
                    "Test mode: invite counts stay at zero until the server is connected."),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** The rule, in a tinted strip: three days of Premium for every friend who installs Reedance and joins with the code. */
@Composable private fun InviteRewardBanner() {
    Row(Modifier.fillMaxWidth().clip(InsetControlShape).background(UiTint.Amber.copy(alpha = .12f)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBadge(UiIcons.CrownFilled, UiTint.Amber, 34.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tr("${appNumber(InviteRewardDays)} روز پریمیوم برای هر دعوت موفق", "${appNumber(InviteRewardDays)} days of Premium for every successful invite"),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            Text(tr("وقتی دوستت ری‌دنس رو نصب کنه و با کد تو وارد بشه، اشتراک ${appNumber(InviteRewardDays)} روزه برات فعال می‌شه.",
                "When a friend installs Reedance and signs in with your code, ${appNumber(InviteRewardDays)} days of Premium are turned on for you."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** What the invites earned: all the Premium days, and how many are still left of the running reward. */
@Composable private fun InviteRewardProgress(stats: InviteStats?) {
    val until by PremiumEntitlement.inviteRewardUntil.collectAsStateWithLifecycle()
    val left = inviteRewardDaysLeft(until, System.currentTimeMillis())
    Surface(Modifier.fillMaxWidth(), shape = InsetControlShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        GroupedRow(UiIcons.Gift, UiTint.Orange, tr("پریمیوم هدیهٔ دعوت‌ها", "Premium from invites"),
            subtitle = if(left > 0) tr("${appNumber(left)} روز دیگه فعاله", "Active for ${appNumber(left)} more days")
                else tr("هنوز روز فعالی نداری", "No days running now"),
            value = stats?.let { tr("${appNumber(it.rewardDays)} روز", "${appNumber(it.rewardDays)} days") } ?: "…",
            boldValue = true, chevron = false)
    }
}

/** The text sent with Share: the code, the three-day reward and the app link (the account tab and the Premium sheet). */
internal fun inviteShareText(code: String?, fa: Boolean): String = if(fa)
    "با کد دعوت $code ری‌دنس رو نصب کن و با آهنگ زبان یاد بگیر؛ هر دعوت موفق $InviteRewardDays روز اشتراک پریمیوم هدیه داره: https://github.com/khodehydro/reedance-android"
    else "Join me on Reedance and learn languages through music. My invite code: $code (every successful invite gives $InviteRewardDays days of Premium) https://github.com/khodehydro/reedance-android"

@Composable private fun InviteStat(icon: Int, label: String, value: Int?, tint: Color, modifier: Modifier) =
    StatTile(icon, label, value?.let { accountNumber(it) } ?: "…", tint, modifier)

// ——— Premium ———

/**
 * Premium, managed here (it left Settings): the state (active or not) as a badge and a pill, what it opens, and the way
 * to the plans. Local builds have no verified store: the state comes from [PremiumEntitlement] and nothing here implies
 * that a purchase succeeded.
 */
@Composable private fun PremiumCard(openPremium: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val active by PremiumEntitlement.active.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GroupedSectionTitle(tr("اشتراک پریمیوم", "Premium"))
        GroupedCard {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconBadge(UiIcons.CrownFilled, if(active) UiTint.Amber else colors.outline, 52.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("ری‌دنس پریمیوم", "Reedance Premium"), style = MaterialTheme.typography.titleMedium)
                        Text(if(active) tr("فعال", "Active") else tr("غیرفعال", "Inactive"), Modifier.clip(CircleShape)
                            .background((if(active) UiTint.Green else UiTint.Gray).copy(alpha = .16f)).padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall, color = if(active) UiTint.Green else colors.onSurfaceVariant)
                    }
                    Text(if(active) tr("همهٔ آهنگ‌ها، درس‌ها و فیلم‌های پریمیوم برات بازه.", "Every Premium song, lesson and film is open to you.")
                        else tr("با پریمیوم، فراتر یاد بگیر.", "Take your learning further with Premium."),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    SubscriptionStatusLines()
                }
            }
            GroupedDivider()
            GroupedRow(UiIcons.HeadphonesFilled, UiTint.Blue, tr("دسترسی به همهٔ آهنگ‌های پریمیوم", "Access all Premium songs"), chevron = false,
                trailing = { PremiumCheck(active) })
            GroupedDivider()
            GroupedRow(UiIcons.ChalkboardFilled, UiTint.Purple, tr("آموزش کامل همهٔ آهنگ‌ها", "Full lessons for every song"), chevron = false,
                trailing = { PremiumCheck(active) })
            GroupedDivider()
            GroupedRow(UiIcons.BookmarkFilled, UiTint.Pink, tr("نشان‌گذاری نامحدود", "Unlimited saved items"), chevron = false,
                trailing = { PremiumCheck(active) })
            GroupedDivider()
            GroupedRow(UiIcons.VolumeFilled, UiTint.Teal, tr("پخش در پس‌زمینه", "Background playback"), chevron = false,
                trailing = { PremiumCheck(active) })
            GroupedDivider()
            GroupedRow(UiIcons.FilmFilled, UiTint.Indigo, tr("دسترسی کامل به فیلم‌ها و انیمیشن‌های ری‌ویو", "Full access to ReeView films and animations"),
                chevron = false, trailing = { PremiumCheck(active) })
            Box(Modifier.padding(16.dp)) {
                PressButton(openPremium, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = InsetControlShape,
                    colors = if(active) ButtonDefaults.buttonColors(containerColor = colors.secondaryContainer, contentColor = colors.onSecondaryContainer)
                        else ButtonDefaults.buttonColors(containerColor = UiTint.Amber, contentColor = Color.Black)) {
                    AppIcon(UiIcons.CrownFilled, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if(active) tr("مدیریت اشتراک", "Manage subscription") else tr("تهیهٔ پریمیوم", "Get Premium"))
                }
            }
        }
    }
}

/**
 * Under the Premium card's title: the subscription's rows (§10.1, [SubscriptionDetailRows]) and what the last sync
 * could not do.
 */
@Composable private fun SubscriptionStatusLines() {
    val state by PremiumEntitlement.state.collectAsStateWithLifecycle()
    val problem by com.hydro.reedance.install.EntitlementRuntime.problem.collectAsStateWithLifecycle()
    // §10.1: status, time left, end, purchases, total days, periods, last check and the clock warning.
    if(state != null) SubscriptionDetailRows()
    problem?.let {
        Text(when(it) {
            com.hydro.reedance.install.EntitlementSyncProblem.SIGN_IN_AGAIN ->
                tr("برای به‌روز شدن اشتراک، دوباره وارد حسابت شو.", "Sign in again to update your subscription.")
            com.hydro.reedance.install.EntitlementSyncProblem.DEVICE_LIMIT ->
                tr("اشتراکت روی همهٔ دستگاه‌های مجاز فعاله؛ روی یکی‌شون از حسابت خارج شو.",
                    "Your subscription is on as many devices as allowed. Sign out on one of them.")
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

/** A benefit's mark: green when Premium is active, a muted lock otherwise. */
@Composable private fun PremiumCheck(active: Boolean) {
    AppIcon(if(active) UiIcons.CheckFilled else UiIcons.Lock, if(active) tr("فعال", "Active") else tr("قفل", "Locked"), Modifier.size(18.dp),
        tint = if(active) UiTint.Green else MaterialTheme.colorScheme.onSurfaceVariant)
}

// ——— A kind's list ———

/**
 * Every item of one kind side by side (a grid of cards). The kinds are pages of a pager, like the main tabs: swipe
 * sideways to the next list, or tap its chip on top (the chips follow the finger and keep the open one in view).
 * The search field above filters the open list. Tapping a card opens its full card in a sheet, with a way to its song.
 */
@Composable internal fun CollectionScreen(model: AppModel, targetLanguage: String, initial: CollectionKind, openSong: (String) -> Unit,
    openStory: (String) -> Unit) {
    val collection by rememberLearningCollection(model, targetLanguage)
    val kinds = CollectionKind.entries
    val pager = rememberPagerState(initialPage = initial.ordinal) { kinds.size }
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    var query by rememberSaveable { mutableStateOf("") }
    var opened by remember { mutableStateOf<CollectionItem?>(null) }
    val colors = MaterialTheme.colorScheme
    // The chip under the finger while swiping, and the open list once it settles.
    val current = kinds[pager.targetPage.coerceIn(kinds.indices)]
    val chips = rememberLazyListState()
    LaunchedEffect(pager.targetPage) {
        if(reduced) chips.scrollToItem(pager.targetPage) else chips.animateScrollToItem((pager.targetPage - 1).coerceAtLeast(0))
    }
    Column(Modifier.fillMaxSize()) {
        LazyRow(Modifier.fillMaxWidth(), state = chips, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(kinds, key = { _, kind -> kind.key }) { index, option ->
                val active = index == pager.targetPage
                val label = collectionLabel(option)
                val fill by animateColorAsState(if(active) option.color else colors.surfaceContainerHigh,
                    if(reduced) snap() else tween(220), label = "collection-chip")
                val ink by animateColorAsState(if(active) Color.White else colors.onSurface,
                    if(reduced) snap() else tween(220), label = "collection-chip-ink")
                Row(Modifier.clip(CircleShape).background(fill)
                    .selectable(active, role = Role.Tab, onClick = {
                        scope.launch { if(reduced) pager.scrollToPage(index) else pager.animateScrollToPage(index) }
                    })
                    .semantics { contentDescription = label }
                    .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppIcon(option.icon, null, Modifier.size(16.dp), tint = if(active) Color.White else option.color)
                    Text(label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
                    collection?.count(option)?.let {
                        Text(accountNumber(it), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if(active) Color.White.copy(alpha = .85f) else colors.onSurfaceVariant)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(InsetControlShape)
            .background(colors.surfaceContainerHigh).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(UiIcons.Search, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            Box(Modifier.weight(1f)) {
                if(query.isEmpty()) Text(tr("جست‌وجو در ${collectionLabel(current)}", "Search ${collectionLabel(current).lowercase()}"),
                    style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1)
                BasicTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary))
            }
        }
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), beyondViewportPageCount = 1, key = { kinds[it].key }) { page ->
            // Each kind's page in its chip's colour (ColorTabs.kt).
            TabTinted(kinds[page].color) { CollectionGrid(kinds[page], collection, query) { opened = it } }
        }
    }
    opened?.let { item -> CollectionItemSheet(model, item, { opened = null }, { openStory(item.songId) }) { openSong(item.songId) } }
}

/** One kind's page: its cards in a grid (filtered by [query]), or a loading / empty state. */
@Composable private fun CollectionGrid(kind: CollectionKind, collection: LearningCollection?, query: String, open: (CollectionItem) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val items = remember(collection, kind, query) {
        val all = collection?.of(kind).orEmpty()
        val needle = query.trim().lowercase()
        if(needle.isEmpty()) all else all.filter { item ->
            item.title.lowercase().contains(needle) || item.detail.lowercase().contains(needle) || item.songTitle.lowercase().contains(needle)
        }
    }
    LazyVerticalGrid(GridCells.Adaptive(158.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp + LocalOverlayBottomInset.current),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if(collection == null) item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if(items.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                KindBadge(kind, 56)
                Text(if(query.isNotBlank()) tr("چیزی پیدا نشد.", "Nothing found.")
                    else tr("هنوز چیزی این‌جا نیست؛ آهنگ‌های بیشتری دانلود کن.", "Nothing here yet. Download more songs."),
                    style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
        items(items, key = { "${it.songId}|${it.kind.key}|${it.id}" }, contentType = { "card" }) { item ->
            CollectionCard(item) { open(item) }
        }
    }
}

@Composable private fun CollectionCard(item: CollectionItem, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button, onClick = open),
        shape = RoundedCornerShape(22.dp), color = colors.surface) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(22.dp).height(5.dp).clip(CircleShape).background(item.kind.color))
            PersianText(item.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            if(item.detail.isNotBlank()) Text(item.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                AppIcon(UiIcons.Lyrics, null, Modifier.size(12.dp), tint = colors.onSurfaceVariant)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(item.songTitle, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable private fun CollectionItemSheet(model: AppModel, item: CollectionItem, dismiss: () -> Unit, openStory: () -> Unit, openSong: () -> Unit) {
    ReedanceBottomSheet(onDismissRequest = dismiss) {
        val dismissSheet = LocalSheetDismiss.current
        // The sheet's buttons, seek bar and highlights in the kind's colour (voices orange, …).
        TabTinted(item.kind.color) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KindBadge(item.kind, 32)
                Text(collectionLabel(item.kind), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            }
            when(item.kind) {
                CollectionKind.Words -> WordLearningContent(item.json)
                CollectionKind.Grammar -> LearningNote(item.json)
                CollectionKind.Notes -> LessonNoteContent(item.json)
                CollectionKind.Sentences -> PhraseLearningContent(item.json)
                CollectionKind.Questions -> QuestionPreview(item.json)
                CollectionKind.Voices -> VoicePreview(model, item)
                CollectionKind.Stories -> StoryPreview(item.json)
            }
            // A story is read on its own page (with its audio); the song stays one tap further.
            if(item.kind == CollectionKind.Stories) Action(tr("خواندن داستان", "Read the story"), Modifier.fillMaxWidth(), icon = UiIcons.BookOpenFilled) {
                dismissSheet { openStory() }
            }
            Action(tr("رفتن به آهنگ «${BidiText.isolate(item.songTitle)}»", "Open “${item.songTitle}”"), Modifier.fillMaxWidth()) {
                dismissSheet { openSong() }
            }
        }
        }
    }
}

/**
 * A story's first lines: each sung-language line (left to right) with its Persian meaning hidden behind the spoiler
 * like the books, or the start of a prose story; and how many pages it has.
 */
@Composable private fun StoryPreview(story: JsonObject) {
    val colors = MaterialTheme.colorScheme
    val pages = remember(story) { story.get("pages")?.takeIf { it.isJsonArray }?.asJsonArray?.toList().orEmpty() }
    val lines = remember(story) {
        pages.asSequence().flatMap { page -> if(page.isJsonObject) page.asJsonObject.a("lines").asSequence() else emptySequence() }
            .filter { it.s("text").isNotBlank() }.take(3).toList()
    }
    val prose = remember(story) {
        pages.firstOrNull { it.isJsonPrimitive && it.asJsonPrimitive.isString && it.asString.isNotBlank() }?.asString
            ?: story.s("text")
    }
    Panel {
        PersianText(story.s("title"), style = MaterialTheme.typography.titleLarge)
        if(pages.size > 1) Text(tr("${appNumber(pages.size)} صفحه", "${pages.size} pages"), style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant)
        if(lines.isNotEmpty()) lines.forEach { line ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Foreign(line.s("text"))
                line.s("meaningFa").takeIf { it.isNotBlank() }?.let { meaning ->
                    SpoilerText(meaning, MaterialTheme.typography.bodyMedium.copy(color = colors.onSurfaceVariant),
                        showLabel = tr("نمایش معنی", "Show meaning"), hideLabel = tr("پنهان کردن معنی", "Hide meaning"),
                        hiddenState = tr("معنی پنهانه", "Meaning hidden"))
                }
            }
        } else if(prose.isNotBlank()) Foreign(if(prose.length > 220) prose.take(220).trimEnd() + "…" else prose)
    }
}

/** A question as a card: the prompt, the choices with the right one marked (or the accepted answer), the explanation. */
@Composable private fun QuestionPreview(question: JsonObject) {
    val colors = MaterialTheme.colorScheme
    val fa = LearningLanguage.persian
    Panel {
        question.tr("skill", fa).takeIf { it.isNotBlank() }?.let {
            PersianText(it, style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
        PersianText(question.tr("prompt", fa).ifBlank { question.tr("prompt", !fa) }, style = MaterialTheme.typography.titleMedium)
        question.s("context").takeIf { it.isNotBlank() }?.let { Foreign(it) }
        val correct = question.s("correctId")
        question.a("options").forEach { option ->
            val right = option.s("id") == correct
            Row(Modifier.fillMaxWidth().clip(InsetControlShape)
                .background(if(right) Color(0xFF1E9A50).copy(alpha = .14f) else colors.surfaceContainerHigh)
                .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    val primary = option.s("en").ifBlank { option.s("fa") }
                    PersianText(primary, style = MaterialTheme.typography.bodyLarge)
                    option.s("fa").takeIf { it.isNotBlank() && it != primary }?.let {
                        PersianText(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                if(right) AppIcon(UiIcons.CheckFilled, null, Modifier.size(18.dp), tint = Color(0xFF1E9A50))
            }
        }
        question.get("accepted")?.takeIf { it.isJsonArray && it.asJsonArray.size() > 0 }?.let { accepted ->
            LearningSection("پاسخ") { Foreign(accepted.asJsonArray[0].asString) }
        }
        question.tr("explanation", fa).takeIf { it.isNotBlank() }?.let { LearningSection("توضیح") { PersianText(it) } }
    }
}

/** A teacher voice box: its title, focus, its player (play / pause and a seek bar), the note and the examples. */
@Composable private fun VoicePreview(model: AppModel, item: CollectionItem) {
    val box = item.json
    val colors = MaterialTheme.colorScheme
    Panel {
        VoiceFocus.entries.firstOrNull { it.json == box.s("focus") }?.let {
            PersianText(tr(it.labelFa, it.labelEn), style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
        PersianText(box.s("titleFa"), style = MaterialTheme.typography.titleLarge)
        SheetVoicePlayer(model, item)
        box.s("noteFa").takeIf { it.isNotBlank() }?.let { PersianText(it) }
        box.a("examples").forEach { example ->
            LearningSection("مثال") {
                Foreign(example.s("text"))
                example.s("meaningFa").takeIf { it.isNotBlank() }?.let { PersianText(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

/**
 * The voice's own player in the sheet (the song page's [VoicePlayer]): play / pause and a seek bar with the times, which
 * run left to right in both languages. Like on the song page the voice and the song never play together, and the voice
 * pauses when the app goes to the background; closing the sheet stops it.
 */
@Composable private fun SheetVoicePlayer(model: AppModel, item: CollectionItem) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val fa = LocalFa.current
    val player = remember(item) { VoicePlayer(context) }
    DisposableEffect(player) { onDispose { player.release() } }
    val boxId = item.json.s("id")
    var file by remember(item) { mutableStateOf<java.io.File?>(null) }
    var loaded by remember(item) { mutableStateOf(false) }
    LaunchedEffect(item) {
        file = try { model.voiceAudio(item.songId, item.json) } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
        loaded = true
    }
    // The song starting (mini player, notification) pauses the voice; the app going to the background too.
    LaunchedEffect(player) { model.playing.collect { if(it) player.pause() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    val voice by player.state.collectAsStateWithLifecycle()
    val duration = item.json.obj("audio").n("durationMs").takeIf { it > 0 } ?: voice.durationMs
    val position = if(voice.boxId == boxId) voice.positionMs.coerceIn(0, duration.coerceAtLeast(0)) else 0L
    var dragging by remember(item) { mutableStateOf<Float?>(null) }
    val source = file
    val playing = voice.boxId == boxId && voice.playWhenReady
    val playLabel = if(playing) tr("مکث ویس", "Pause voice") else tr("پخش ویس", "Play voice")
    val seekLabel = tr("جای پخش ویس", "Voice position")
    Column(Modifier.fillMaxWidth().clip(InsetControlShape).background(colors.surfaceContainerHigh).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PressIconButton({
                if(source != null) {
                    if(!playing) model.pause() // the song stops while the teacher speaks
                    player.toggle(boxId, source, duration)
                }
            }, Modifier.size(48.dp).background(if(source != null) CollectionKind.Voices.color else colors.outlineVariant, CircleShape),
                enabled = source != null) {
                AppIcon(if(playing) UiIcons.PauseFilled else UiIcons.PlayFilled, playLabel, Modifier.size(22.dp), tint = Color.White)
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Slider(value = dragging ?: position.toFloat(), onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        val target = dragging
                        if(target != null && source != null) player.seek(boxId, source, duration, target.toLong())
                        dragging = null
                    },
                    valueRange = 0f..duration.toFloat().coerceAtLeast(1f), enabled = source != null,
                    modifier = Modifier.weight(1f).semantics { contentDescription = seekLabel },
                    colors = SliderDefaults.colors(thumbColor = CollectionKind.Voices.color, activeTrackColor = CollectionKind.Voices.color))
            }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(start = 60.dp, end = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(voiceClock(dragging?.toLong() ?: position, fa), fontSize = 11.sp, color = colors.onSurfaceVariant)
                Text(voiceClock(duration, fa), fontSize = 11.sp, color = colors.onSurfaceVariant)
            }
        }
        if(loaded && source == null) Text(tr("فایل این ویس در بستهٔ نصب‌شده پیدا نشد؛ آهنگ رو دوباره دریافت کن.",
            "This voice file is missing from the installed pack. Download the song again."),
            style = MaterialTheme.typography.bodySmall, color = colors.error)
        else if(voice.boxId == boxId && voice.failed) Text(tr("پخش این ویس ناموفق بود.", "Could not play this voice."),
            style = MaterialTheme.typography.bodySmall, color = colors.error)
    }
}
