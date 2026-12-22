package com.hydro.reedance.ui

import com.hydro.reedance.account.AccountServices
import com.hydro.reedance.domain.targetLanguageOf
import com.hydro.reedance.domain.TARGET_LANGUAGES
import com.hydro.reedance.domain.PremiumEntitlement
import com.hydro.reedance.domain.similarSongs
import com.hydro.reedance.comments.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonObject
import com.hydro.reedance.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

internal val PremiumGold = Color(0xFFE6A800)
internal val FreeGreen = Color(0xFF12A150)
internal val LikeRed = Color(0xFFE5484D)

/**
 * A song before it is installed, laid out like an App Store product page: cover, title and a "Get" pill; a row
 * of facts (likes, comments, free / premium, level, language, duration); comments and likes; what the lesson
 * includes; and a row of similar songs. "See all" / "Write a comment" open the full discussion on this page.
 */
@Composable fun SongDownloadScreen(model: AppModel, songId: String, back: () -> Unit, openSong: (String) -> Unit,
    openPremium: () -> Unit, onDownloaded: () -> Unit) {
    val catalog by model.catalog.collectAsStateWithLifecycle()
    val installedIds by model.installedIds.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val subscribed by PremiumEntitlement.active.collectAsStateWithLifecycle()
    val song = catalog.firstOrNull { it.s("id") == songId } ?: JsonObject()
    LaunchedEffect(songId, installedIds) { if(songId in installedIds) onDownloaded() }

    val context = LocalContext.current
    val commentsConfig = remember(context) { CommentServices.config(context) }
    val commentsOn = commentsConfig.enabledFor(CommentThreadKind.SONG)
    val thread = remember(songId) { CommentThread(CommentThreadKind.SONG, songId) }
    var discussion by rememberSaveable(songId) { mutableStateOf(false) }
    var writeComment by rememberSaveable(songId) { mutableStateOf(false) }
    BackHandler(discussion && LocalPageActive.current) { discussion = false; writeComment = false }

    if(discussion && commentsOn) {
        Column(Modifier.fillMaxSize()) {
            HeaderSurface {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PressIconButton({ discussion = false; writeComment = false }) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(tr("نظرها و بحث", "Comments"), style = MaterialTheme.typography.titleMedium)
                        if(song.s("title").isNotBlank()) Text(song.s("title"), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(48.dp))
                }
            }
            CommentsPane(thread, Modifier.weight(1f), focusComposer = writeComment)
        }
        return
    }

    val list = rememberLazyListState()
    // The title moves into the bar once the cover row has scrolled away, like the App Store.
    val titleInBar by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 320 } }
    val titleAlpha by animateFloatAsState(if(titleInBar) 1f else 0f, tween(if(LocalReducedMotion.current) 0 else 180), label = "download-bar-title")
    Column(Modifier.fillMaxSize()) {
        HeaderSurface {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PressIconButton(back) { AppIcon(UiIcons.Back, tr("بازگشت", "Back")) }
                Text(song.s("title").ifEmpty { tr("دریافت آهنگ", "Get song") }, Modifier.weight(1f).alpha(titleAlpha),
                    style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(48.dp))
            }
        }
        if(song.size() == 0) {
            Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else StoreBody(model, song, songId, catalog, installedIds, busy, subscribed, thread, commentsOn, commentsConfig, list,
            openSong, openPremium, seeAll = { writeComment = false; discussion = true }, write = { writeComment = true; discussion = true })
    }
}

/** The product page under the bar: hero, facts, premium note, likes and comments, contents, similar songs. */
@Composable private fun ColumnScope.StoreBody(model: AppModel, song: JsonObject, songId: String, catalog: List<JsonObject>,
    installedIds: Collection<String>, busy: Boolean, subscribed: Boolean, thread: CommentThread, commentsOn: Boolean, commentsConfig: CommentsConfig,
    list: androidx.compose.foundation.lazy.LazyListState, openSong: (String) -> Unit, openPremium: () -> Unit, seeAll: () -> Unit, write: () -> Unit) {
    val context = LocalContext.current
    run {
        val bundled = song.get("bundledPack")?.asBoolean == true
        val bundledReady = song.get("bundledPackReady")?.asBoolean == true
        val available = if(bundled) bundledReady else song.get("remotePackReady")?.asBoolean == true
        val premium = tilePremium(song)
        // The account was made in Setup (the app is not entered without one): getting a song just starts. A Premium song
        // is Premium as a whole: without a subscription Get opens the Premium sheet instead of downloading.
        val onGet: () -> Unit = { when {
            premium && !subscribed -> openPremium()
            bundled -> model.installBundledPackage(songId)
            else -> model.installPackage(songId)
        } }
        val transfer by model.installTransfer.collectAsStateWithLifecycle()
        val publishedLikes = song.get("likeCount")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt
        val store = rememberStoreSocial(thread, publishedLikes, commentsOn)
        val likes = store.likes
        val comments = store.comments
        val similar = remember(catalog, songId) { similarSongs(catalog, song) }

        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)) {
            item(key = "store-hero") {
                StoreHero(song, songId, premium, subscribed, available, busy, transfer, onGet, model::cancelInstall)
                // The VPN tip sits right under the Get button, before the facts (it used to be at the end of "What's Included").
                if(available && !busy) VpnTip()
            }
            item(key = "store-facts") {
                StoreSectionDivider()
                // Likes and comments need the backend that comes with the later releases (domain/ServerFeatures.kt);
                // without it the strip keeps access, level, language, duration and words and drops those two.
                val social = com.hydro.reedance.domain.ServerFeatures.Comments
                StoreFacts(song, premium, subscribed, if(social) likes else null, comments?.size.takeIf { commentsOn && social })
                StoreSectionDivider()
            }
            if(!available || (bundled && bundledReady)) item(key = "store-availability") {
                Text(
                    when {
                        available -> tr("این آهنگ همراه برنامه ارائه شده. امضای مستقل ناشر برای فایل همراه برنامه تأیید نشده.", "This song is included with the app. The bundled file does not have an independently verified publisher signature.")
                        bundled -> tr("نسخهٔ همراه برنامه با سازوکار رمزنگاری قدیمی ساخته شده و باید از Windows Studio دوباره صادر بشه.", "The bundled copy uses the retired encryption setup and must be re-exported from Windows Studio.")
                        else -> tr("برای این پیش‌نمایش هنوز فایل صوتی و محتوای آموزشی منتشر نشده.", "Audio and learning content have not been published for this preview yet.")
                    },
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if(premium && !subscribed) item(key = "store-premium") {
                // Installed but locked now (PREMIUM_ACCESS_ANDROID_FA.md §10.2): when it ended, and that it all comes back.
                if(songId in installedIds) PremiumNote(openPremium, tr("این محتوا پریمیومه", "This is premium content"), lockedContentText())
                else PremiumNote(openPremium)
            }
            // Hidden, not removed: «پسندها و نظرها» is a server feature and no server ships yet.
            if(com.hydro.reedance.domain.ServerFeatures.Comments) item(key = "store-likes") {
                LikesAndComments(likes, comments, commentsOn, commentsConfig, store.toggleLike,
                    seeAll = seeAll, write = write, subjectFa = "این آهنگ", subjectEn = "this song")
            }
            item(key = "store-content") {
                StoreSectionDivider()
                IncludedContent(song)
            }
            if(similar.isNotEmpty()) item(key = "store-similar") {
                StoreSectionDivider()
                SimilarContent(similar, installedIds, openSong)
            }
        }
    }
}

@Composable internal fun StoreSectionDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
}

@Composable internal fun StoreSectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if(action != null) Text(action, Modifier.clip(InsetControlShape).clickable(role = Role.Button, onClick = onAction)
            .padding(horizontal = 10.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * Cover beside title and artist, the Get pill and the free / premium line under them. Laid out like the English page in
 * every app language (cover on the left, texts and the pill left-aligned beside it), like the song tiles; the rest of
 * the page follows the app's direction.
 */
@Composable private fun StoreHero(song: JsonObject, songId: String, premium: Boolean, subscribed: Boolean, available: Boolean,
    busy: Boolean, transfer: InstallTransferProgress?, onGet: () -> Unit, onCancel: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fraction = transfer?.takeIf { it.phase in listOf("download", "copy") }?.fraction
    val phaseText = when(transfer?.phase) {
        "download" -> tr("در حال دانلود آهنگ", "Downloading song")
        "copy", "decrypt" -> tr("در حال آماده‌سازی آهنگ", "Preparing song")
        "validate" -> tr("در حال بررسی فایل آهنگ", "Checking song file")
        "installed" -> tr("دانلود کامل شد", "Download complete")
        else -> tr("در حال آماده‌سازی", "Preparing")
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { StoreHeroLayout(
        cover = { modifier -> CoverImage(songId, song.s("title"),
            modifier, coverUrl = song.s("coverUrl"), cornerRadius = 26.dp) },
        title = song.s("title"), premium = premium, subtitle = song.s("artist"),
        button = {
            when {
                busy -> CancelRing(fraction, onCancel)
                available -> GetPill(onGet)
                else -> ComingSoonPill()
            }
        },
        // Only the download progress beside the button: free / premium is already shown in the facts row below.
        caption = if(busy) fraction?.takeIf { transfer?.phase == "download" }?.let { "${JalaliText.digits((it * 100f).roundToInt(), LocalFa.current)}٪ · $phaseText" }
                ?: phaseText else null,
        captionColor = colors.primary
    ) }
}

/** The App Store product header: a 118 dp cover beside the title (crown when premium), a subtitle, the action pill and a caption. */
@Composable internal fun StoreHeroLayout(cover: @Composable (Modifier) -> Unit, title: String, premium: Boolean, subtitle: String,
    button: @Composable () -> Unit, caption: String?, captionColor: Color,
    coverSize: DpSize = DpSize(118.dp, 118.dp), titleFollowsDirection: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            cover(Modifier.size(coverSize))
            Column(Modifier.weight(1f).heightIn(min = coverSize.height), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val titleStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                // Song titles are always left-aligned (SongTitle); a film's title follows the page (right in Persian).
                if(titleFollowsDirection) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if(premium) AppIcon(UiIcons.CrownFilled, tr("پریمیوم", "Premium"),
                        Modifier.size(with(LocalDensity.current) { titleStyle.fontSize.toDp() * .9f }), tint = PremiumGold)
                    Text(title, Modifier.weight(1f, fill = false), style = titleStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                else SongTitle(title, premium, titleStyle)
                if(subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    button()
                    if(caption != null) Text(caption, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium, color = captionColor,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Not published yet: a grey pill instead of Get. */
@Composable internal fun ComingSoonPill() {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(tr("به‌زودی", "Coming soon"), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Likes and comments of one page, and the like toggle (a failed write shows a toast). */
internal class StoreSocial(val likes: ContentLikes?, val comments: List<Comment>?, val toggleLike: () -> Unit)

@Composable internal fun rememberStoreSocial(thread: CommentThread, publishedLikes: Int?, commentsOn: Boolean): StoreSocial {
    val context = LocalContext.current
    // Shared with the playback pages (ContentLikeControls.kt): a like given here shows there, and back.
    val likes = rememberContentLikes(thread, publishedLikes)
    val comments by remember(thread, commentsOn) {
        if(commentsOn) CommentServices.repository(context).observe(thread) else kotlinx.coroutines.flow.flowOf(emptyList<Comment>())
    }.collectAsStateWithLifecycle(initialValue = null)
    return StoreSocial(likes.likes, comments, likes.toggle)
}

/** The App Store "Get" pill (the user's call: Get, not Download) with the cloud-download icon. */
@Composable internal fun GetPill(onGet: () -> Unit, text: String = tr("دریافت", "Get"), icon: Int = UiIcons.CloudDownloadFilled) {
    Surface(onClick = onGet, shape = CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.heightIn(min = 36.dp)) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppIcon(icon, null, Modifier.size(16.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** While installing: a progress ring with a stop square, like the App Store; tapping it cancels. */
@Composable internal fun CancelRing(fraction: Float?, onCancel: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = tr("لغو دریافت", "Cancel")
    Box(Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = onCancel)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        val track = colors.outlineVariant.copy(alpha = .6f)
        if(fraction != null) CircularProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, Modifier.fillMaxSize(), color = colors.primary,
            strokeWidth = 3.dp, trackColor = track, strokeCap = StrokeCap.Round)
        else CircularProgressIndicator(Modifier.fillMaxSize(), color = colors.primary, strokeWidth = 3.dp, trackColor = track, strokeCap = StrokeCap.Round)
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(colors.primary))
    }
}

/** One cell of the facts row: caption, a large value and a small line under it; [divider] before all but the first. */
@Composable internal fun FactCell(divider: Boolean, caption: String, sub: String, description: String,
    modifier: Modifier = Modifier, compact: Boolean = false, value: @Composable () -> Unit) {
    Row(modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
        if(divider) VerticalDivider(Modifier.fillMaxHeight().padding(vertical = 18.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))
        // Compact: the cell shares the row's width with the others (store strip); normal: at least 92dp (the film page).
        val column = if(compact) Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 10.dp)
            else Modifier.widthIn(min = 92.dp).padding(horizontal = 12.dp, vertical = 12.dp)
        Column(column.semantics(mergeDescendants = true) { contentDescription = description },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if(compact) 2.dp else 4.dp)) {
            Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.heightIn(min = if(compact) 22.dp else 26.dp), contentAlignment = Alignment.Center) { value() }
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable internal fun FactValue(text: String, color: Color = MaterialTheme.colorScheme.onSurface, compact: Boolean = false) {
    Text(text, style = if(compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * The App Store facts strip: likes, comments, free / premium, level, language, duration, words and grammar. Every cell
 * takes an equal share of the screen width, so the row always fills it and never scrolls sideways.
 */
@Composable private fun StoreFacts(song: JsonObject, premium: Boolean, subscribed: Boolean, likes: ContentLikes?, commentCount: Int?) {
    val fa = LocalFa.current
    val colors = MaterialTheme.colorScheme
    val accessName = if(premium) tr("پریمیوم", "Premium") else tr("رایگان", "Free")
    val accessSub = when { !premium -> tr("همهٔ محتوا", "Full lesson"); subscribed -> tr("باز برای تو", "Unlocked"); else -> tr("با اشتراک", "With Premium") }
    val level = song.s("level")
    val language = song.s("language")
    val duration = song.s("duration")
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically) {
        likes?.let { liked ->
            val count = compactCount(liked.count, fa)
            FactCell(false, tr("پسندها", "Likes"), tr("از کاربران", "from users"), tr("$count پسند", "$count likes"),
                Modifier.weight(1f), compact = true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FactValue(count, compact = true)
                    AppIcon(UiIcons.HeartFilled, null, Modifier.size(16.dp), LikeRed)
                }
            }
        }
        commentCount?.let { comments ->
            val count = compactCount(comments, fa)
            FactCell(likes != null, tr("نظرها", "Comments"), tr("نظر و پاسخ", "and replies"), tr("$count نظر", "$count comments"),
                Modifier.weight(1f), compact = true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FactValue(count, compact = true)
                    AppIcon(UiIcons.CommentFilled, null, Modifier.size(16.dp), colors.primary)
                }
            }
        }
        FactCell(likes != null || commentCount != null, tr("دسترسی", "Access"), accessSub, "$accessName، $accessSub",
            Modifier.weight(1f), compact = true) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if(premium) AppIcon(UiIcons.CrownFilled, null, Modifier.size(18.dp), PremiumGold)
                Text(accessName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    color = if(premium) PremiumGold else FreeGreen, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if(level.isNotBlank()) FactCell(true, tr("سطح", "Level"), "CEFR", tr("سطح $level", "Level $level"),
            Modifier.weight(1f), compact = true) { FactValue(level, compact = true) }
        if(language.isNotBlank()) {
            val name = languageDisplayName(language)
            val emoji = targetLanguageOf(language)?.emoji.orEmpty()
            FactCell(true, tr("زبان", "Language"), name, name, Modifier.weight(1f), compact = true) {
                Text(emoji.ifBlank { language.uppercase() }, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        if(duration.isNotBlank()) FactCell(true, tr("زمان", "Duration"), tr("دقیقه", "minutes"), duration,
            Modifier.weight(1f), compact = true) { FactValue(JalaliText.digits(duration, fa), compact = true) }
        if(song.has("vocabularyCount")) {
            val words = JalaliText.digits(song.n("vocabularyCount").toInt(), fa)
            FactCell(true, tr("لغت", "Words"), tr("واژه", "words"), tr("$words لغت", "$words words"),
                Modifier.weight(1f), compact = true) { FactValue(words, compact = true) }
        }
        // The grammar points were missing next to the words, which left the row looking empty there.
        if(song.has("grammarCount")) {
            val points = JalaliText.digits(song.n("grammarCount").toInt(), fa)
            FactCell(true, tr("گرامر", "Grammar"), tr("نکته", "points"), tr("$points نکتهٔ گرامری", "$points grammar points"),
                Modifier.weight(1f), compact = true) { FactValue(points, compact = true) }
        }
    }
}

/** Premium songs for non-subscribers: the song is Premium as a whole (no free part) and the way to Premium. */
@Composable internal fun PremiumNote(openPremium: () -> Unit, title: String = tr("آهنگ پریمیوم", "Premium song"),
    body: String = tr("این آهنگ کامل پریمیومه و بخش رایگان نداره؛ برای دریافت و یادگیری‌اش اشتراک لازمه.",
        "This song is Premium as a whole, with no free part; you need a subscription to get it and learn it.")) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), shape = GroupedCardShape, color = PremiumGold.copy(alpha = .12f)) {
        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIcon(UiIcons.CrownFilled, null, Modifier.size(24.dp), PremiumGold)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(body,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            PressTextButton(openPremium) { Text(tr("پریمیوم", "Premium"), color = PremiumGold, fontWeight = FontWeight.Bold) }
        }
    }
}

/** "Comments and likes": the like total with a like button, a row of the most liked comments, and write / see all. */
@Composable internal fun LikesAndComments(likes: ContentLikes?, comments: List<Comment>?, commentsOn: Boolean, config: CommentsConfig,
    onLike: () -> Unit, seeAll: () -> Unit, write: () -> Unit, subjectFa: String, subjectEn: String) {
    val fa = LocalFa.current
    val colors = MaterialTheme.colorScheme
    val top = remember(comments) {
        arrangeComments(comments.orEmpty(), CommentSort.TOP).map { it.root }.filterNot { it.reportedByMe }.take(8)
    }
    val now = remember(comments) { System.currentTimeMillis() }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StoreSectionTitle(if(commentsOn) tr("پسندها و نظرها", "Likes & Comments") else tr("پسندها", "Likes"),
            action = if(commentsOn && !comments.isNullOrEmpty()) tr("مشاهدهٔ همه", "See All") else null, onAction = seeAll)
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(likes?.let { compactCount(it.count, fa) } ?: "—", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
                Text(when {
                    likes == null -> " "
                    likes.likedByMe && likes.count > 1 -> tr("تو و ${JalaliText.digits(likes.count - 1, true)} نفر دیگه $subjectFa رو پسندیدین",
                        "You and ${likes.count - 1} others like $subjectEn")
                    likes.likedByMe -> tr("تو $subjectFa رو پسندیدی", "You like $subjectEn")
                    else -> tr("کاربر $subjectFa رو پسندیدن", if(likes.count == 1) "person likes $subjectEn" else "people like $subjectEn")
                }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            LikeButton(likes, onLike)
        }
        if(commentsOn) {
            when {
                comments == null -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                top.isEmpty() -> Text(tr("هنوز نظری نیست؛ اولین نفری باش که دربارهٔ $subjectFa می‌نویسه.", "No comments yet. Be the first to write about $subjectEn."),
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                else -> LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(top, key = { it.id }) { comment -> CommentPreviewCard(comment, config, now, seeAll) }
                }
            }
            Row(Modifier.padding(horizontal = 10.dp).clip(InsetControlShape).clickable(role = Role.Button, onClick = write)
                .padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(UiIcons.Pencil, null, Modifier.size(18.dp), colors.primary)
                Text(tr("نوشتن نظر", "Write a Comment"), style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }
        }
    }
}

@Composable private fun LikeButton(likes: ContentLikes?, onLike: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val liked = likes?.likedByMe == true
    val reduced = LocalReducedMotion.current
    val pop = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(liked) {
        if(liked && !reduced) { pop.snapTo(.7f); pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = .4f, stiffness = 700f)) }
    }
    val state = if(liked) tr("پسندیدی", "Liked") else tr("نپسندیدی", "Not liked")
    Surface(onClick = onLike, enabled = likes != null, shape = CircleShape,
        color = if(liked) LikeRed.copy(alpha = .14f) else colors.surfaceContainerHigh,
        contentColor = if(liked) LikeRed else colors.onSurface,
        modifier = Modifier.heightIn(min = 40.dp).semantics { stateDescription = state }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            AppIcon(if(liked) UiIcons.HeartFilled else UiIcons.Heart, null,
                Modifier.size(18.dp).scale(pop.value), if(liked) LikeRed else colors.onSurface)
            Text(if(liked) tr("پسندیدم", "Liked") else tr("می‌پسندم", "Like"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** An App Store review card: who, when, the comment (four lines) and its likes. Tapping opens the discussion. */
@Composable private fun CommentPreviewCard(comment: Comment, config: CommentsConfig, now: Long, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fa = LocalFa.current
    val (quote, body) = remember(comment.text) { splitCommentQuote(comment.text) }
    Surface(onClick = open, shape = GroupedCardShape, color = colors.surfaceContainerLow, modifier = Modifier.width(276.dp).height(156.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if(config.showAvatars) CommentAvatar(comment.authorName, 28)
                Column(Modifier.weight(1f)) {
                    Text(comment.authorName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if(config.showDates) Text(commentDateLabel(comment.createdAtMs, now, fa, config.dateStyle),
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
                }
                if(config.showLikeCounts && comment.likeCount > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    AppIcon(if(comment.likedByMe) UiIcons.HeartFilled else UiIcons.Heart, null, Modifier.size(14.dp),
                        if(comment.likedByMe) LikeRed else colors.onSurfaceVariant)
                    Text(compactCount(comment.likeCount, fa), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
            Text(body.ifBlank { quote.orEmpty() }, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

private data class IncludedPart(val icon: Int, val tint: Color, val label: String, val value: String)

/** The download tip under the store hero's Get button (songs and films); follows the app's direction like the rest of the page. */
@Composable internal fun VpnTip() {
    Text(tr("برای دانلود بهتر، VPN رو خاموش کن.", "For a smoother download, turn off your VPN."),
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What the lesson includes (word, grammar, sentence, note and question counts from the catalog). */
@Composable private fun IncludedContent(song: JsonObject) {
    fun count(key: String): String = if(song.has(key)) song.n(key).toString() else "—"
    // Studio 1.0.74 (CATALOG_JSON_FA.md): sentences & expressions and notes are counted per kind under `counts`.
    fun total(section: String): String = song.obj("counts").obj(section).takeIf { it.has("total") }?.n("total")?.toString() ?: "—"
    // Each part in its colour from the account tab's chart (TabTint): words purple, grammar teal, notes sky,
    // sentences & expressions amber, questions pink.
    val countItems = listOf(
        IncludedPart(UiIcons.WordsFilled, TabTint.Words, tr("لغت", "Words"), count("vocabularyCount")),
        IncludedPart(UiIcons.NotesFilled, TabTint.Grammar, tr("گرامر", "Grammar"), count("grammarCount")),
        IncludedPart(UiIcons.PhrasesFilled, TabTint.Expressions, tr("جمله‌ها و اصطلاحات", "Sentences & expressions"), total("sentences")),
        IncludedPart(UiIcons.Bulb, TabTint.Notes, tr("نکته‌ها", "Notes"), total("notes")),
        IncludedPart(UiIcons.QuizFilled, TabTint.Questions, tr("سؤال‌ها", "Questions"), count("questionCount"))
    )
    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StoreSectionTitle(tr("محتوای این آهنگ", "What's Included"))
        Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp), shape = GroupedCardShape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column {
                countItems.forEachIndexed { index, (icon, tint, label, value) ->
                    if(index > 0) DownloadContentDivider()
                    DownloadContentRow(icon, label, tint) {
                        Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** "Similar content": a row of songs in the same language (same artist and level first). */
@Composable private fun SimilarContent(songs: List<JsonObject>, installedIds: Collection<String>, openSong: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StoreSectionTitle(tr("محتوای مشابه", "You Might Also Like"))
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(songs, key = { it.s("id") }) { song -> SimilarTile(song, song.s("id") in installedIds) { openSong(song.s("id")) } }
        }
    }
}

@Composable private fun SimilarTile(song: JsonObject, installed: Boolean, onClick: () -> Unit) {
    val premium = tilePremium(song)
    val titleStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
    // Every tile keeps two lines for the title, so the artist and the free/premium line sit on one line across the row
    // whether a title takes one line or two.
    val measurer = rememberTextMeasurer()
    val twoLines = with(LocalDensity.current) { remember(titleStyle, measurer) { measurer.measure("Ag\nAg", titleStyle).size.height }.toDp() }
    // No clip on the tile: a rounded clip used to cut the first letter of «رایگان» at the bottom corner.
    Column(Modifier.width(124.dp).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CoverImage(songCoverId(song), song.s("title"), Modifier.size(124.dp), coverUrl = song.s("coverUrl"), cornerRadius = 24.dp)
        Spacer(Modifier.height(2.dp))
        Box(Modifier.fillMaxWidth().height(twoLines), contentAlignment = Alignment.TopStart) {
            SongTitle(song.s("title"), premium, titleStyle)
        }
        // The artist starts at the left like the title, in Persian too.
        Text(song.s("artist"), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Left)
        Text(when {
            installed -> tr("دریافت‌شده", "Downloaded")
            premium -> tr("پریمیوم", "Premium")
            else -> tr("رایگان", "Free")
        }, Modifier.fillMaxWidth().padding(horizontal = 2.dp), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
            color = when { installed -> MaterialTheme.colorScheme.primary; premium -> PremiumGold; else -> FreeGreen }, maxLines = 1)
    }
}

@Composable internal fun DownloadContentDivider() {
    HorizontalDivider(Modifier.padding(start = 58.dp, end = 14.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
}

/** One included part: its colour badge with a white glyph (like the account tab's rows, [IconBadge]), name and value. */
@Composable internal fun DownloadContentRow(icon: Int, label: String, tint: Color, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBadge(icon, tint, 32.dp)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        value()
    }
}

@Composable internal fun DownloadMetaChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable internal fun CircularWaveProgress(progress: Float?, modifier: Modifier = Modifier) {
    if(!LocalPageActive.current) return
    val motion = rememberInfiniteTransition(label = "download-ring-wave")
    val phase by motion.animateFloat(
        initialValue = 0f,
        targetValue = 2f * PI.toFloat(),
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "download-ring-phase"
    )
    val active = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .7f)
    val path = remember { Path() }
    Canvas(modifier) {
        val stroke = 4.dp.toPx()
        val radius = minOf(size.width, size.height) / 2f - stroke
        drawCircle(track, radius, style = Stroke(stroke))
        val sweep = if(progress == null) 94f else 360f * progress.coerceIn(0f, 1f)
        val start = if(progress == null) -90f + phase * 180f / PI.toFloat() else -90f
        val steps = sweep.roundToInt().coerceAtLeast(2)
        val waveAmplitude = 1.25.dp.toPx()
        val wavesPerTurn = 24f // Keep the spacing fixed (~6 waves per quarter turn).
        path.rewind()
        repeat(steps + 1) { index ->
            val fraction = index.toFloat() / steps
            val arcAngle = sweep * fraction * PI.toFloat() / 180f
            val angle = start * PI.toFloat() / 180f + arcAngle
            val radiusOffset = sin((arcAngle * wavesPerTurn - phase).toDouble()).toFloat() * waveAmplitude
            val r = radius + radiusOffset
            val point = Offset(
                size.width / 2f + cos(angle.toDouble()).toFloat() * r,
                size.height / 2f + sin(angle.toDouble()).toFloat() * r
            )
            if(index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        if(progress == null || progress > 0f) drawPath(path, active, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

@Composable internal fun languageDisplayName(code: String): String {
    val language = targetLanguageOf(code) ?: TARGET_LANGUAGES.first()
    return tr(language.fa, language.en)
}
