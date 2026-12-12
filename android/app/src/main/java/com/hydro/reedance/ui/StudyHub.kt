package com.hydro.reedance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val StudyHubRoute = "study"
internal const val StoriesRoute = "stories"
internal const val DialoguesRoute = "dialogues"
internal const val ReeTalkName = "ReeTalk"
/** Language learning with film scenes (REEVIEW_ANDROID_FA.md §10.1). */
internal const val ReeViewRoute = "reeview"
/** Sections in the shared study look (StudySectionStyle.kt), each washed in its tile colour; they draw their own header. */
internal val studyStyledRoutes = setOf("review", "gym")
internal val studySectionRoutes = setOf("review", "gym", SpellingRoute, EssentialWordsRoute, Words1100Route, "game", "library", StoriesRoute, DialoguesRoute,
    Words4000Route, Words4000Book1Route, Words4000Book2Route, Words4000Book3Route, Words4000Book4Route, Words4000Book5Route,
    Words4000Book6Route, ReeViewRoute)

@Composable internal fun studySectionTitle(route: String): String = when(route) {
    "review" -> tr("لایتنر", "Leitner") // spaced repetition with Leitner boxes
    "gym" -> tr("باشگاه", "Gym")
    SpellingRoute -> tr("املانویس", "SpellPad")
    EssentialWordsRoute -> tr("۵۰۴ واژه", "504 Words")
    Words1100Route -> tr("۱۱۰۰ واژه", "1100 Words")
    Words4000Route -> tr("۴۰۰۰ واژه", "4000 Words")
    Words4000Book1Route -> tr("۴۰۰۰ واژه · کتاب اول", "4000 Words · Book 1")
    Words4000Book2Route -> tr("۴۰۰۰ واژه · کتاب دوم", "4000 Words · Book 2")
    Words4000Book3Route -> tr("۴۰۰۰ واژه · کتاب سوم", "4000 Words · Book 3")
    Words4000Book4Route -> tr("۴۰۰۰ واژه · کتاب چهارم", "4000 Words · Book 4")
    Words4000Book5Route -> tr("۴۰۰۰ واژه · کتاب پنجم", "4000 Words · Book 5")
    Words4000Book6Route -> tr("۴۰۰۰ واژه · کتاب ششم", "4000 Words · Book 6")
    "game" -> tr("بازی", "Game")
    "library" -> tr("کتابخانه", "Library")
    DialoguesRoute -> ReeTalkName
    ReeViewRoute -> tr("ری‌ویو", "ReeView")
    StoriesRoute -> tr("داستان‌ها", "Stories")
    else -> tr("یادگیری", "Learn")
}

/** [language]: shown only while that learning language is selected (null: always). */
private data class StudyTile(val route: String, val icon: Int, val backdrop: Int, val color: Color, val language: String? = null)

// Bright, saturated tiles matching the Review flashcard blue; all keep white text legible.
private val studyTiles = listOf(
    StudyTile("review", UiIcons.Review, UiIcons.ReviewFilled, ReviewBlue),
    StudyTile("gym", UiIcons.Dumbbell, UiIcons.DumbbellFilled, GymGreen),
    StudyTile(SpellingRoute, UiIcons.Pencil, UiIcons.PencilFilled, Color(0xFF4F46E5)),
    StudyTile(EssentialWordsRoute, UiIcons.Words, UiIcons.WordsFilled, EssentialWordsColor, language = "en"),
    StudyTile(Words1100Route, UiIcons.Notes, UiIcons.NotesFilled, Words1100Color, language = "en"),
    StudyTile(Words4000Route, UiIcons.BookOpen, UiIcons.BookOpenFilled, Words4000Color, language = "en"),
    StudyTile("game", UiIcons.Game, UiIcons.GameFilled, Color(0xFF8B3DF5)),
    StudyTile("library", UiIcons.Library, UiIcons.LibraryFilled, Color(0xFFE8590C)),
    StudyTile(StoriesRoute, UiIcons.HeadphonesFilled, UiIcons.HeadphonesFilled, Color(0xFFE83E8C)),
    StudyTile(DialoguesRoute, UiIcons.Phrases, UiIcons.PhrasesFilled, Color(0xFF0891B2)),
    StudyTile(ReeViewRoute, UiIcons.Play, UiIcons.PlayFilled, Color(0xFFDC2626))
)

/** The word books (504, 1100, 4000) are wide rows in the App Store "Arcade / Events" style; the rest stay tiles. */
private val bookRoutes = setOf(EssentialWordsRoute, Words1100Route, Words4000Route)

@Composable internal fun StudyHubScreen(targetLanguage: String, open: (String) -> Unit) {
    val context = LocalContext.current
    val active = LocalPageActive.current
    // Passed lessons per book, re-read whenever Learn comes back into view (after a lesson's practice).
    val completed by produceState(emptyMap<String, Int>(), active) {
        if(active) value = withContext(Dispatchers.IO) { completedLessonsByBook(context) }
    }
    // ReeView shows only when the catalog has at least one film in the current language (empty in release for now).
    val hasFilms by produceState(false, targetLanguage) { value = loadReeViewFilms(context, targetLanguage).isNotEmpty() }
    val shown = studyTiles.filter { (it.language == null || it.language == targetLanguage) && (it.route != ReeViewRoute || hasFilms) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp + LocalOverlayBottomInset.current),
        verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Heading(tr("یادگیری", "Learn"), tr("مرور کن، تمرین کن و به ذخیره‌هایت برگرد.", "Review, practise, and revisit what you’ve saved."))
        val books = shown.filter { it.route in bookRoutes }
        if(books.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            books.forEach { tile -> StudyBookRow(tile, bookSubtitle(tile.route, completed)) { open(tile.route) } }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            shown.filter { it.route !in bookRoutes }.chunked(2).forEach { tiles ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    tiles.forEach { tile ->
                        StudySectionTile(tile, Modifier.weight(1f)) { open(tile.route) }
                    }
                    if(tiles.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

private const val HubDigits = "۰۱۲۳۴۵۶۷۸۹"
@Composable private fun hubNumber(value: Int): String =
    if(LocalFa.current) "$value".map { HubDigits[it - '0'] }.joinToString("") else "%,d".format(value)

/** "42 lessons · 504 words", or how many lessons are passed once there are some ("1,984 Completed"). */
@Composable private fun bookSubtitle(route: String, completed: Map<String, Int>): String {
    val (key, lessonsFa, lessonsEn) = when(route) {
        EssentialWordsRoute -> Triple("504", "${hubNumber(42)} درس · ${hubNumber(504)} واژه", "42 lessons · 504 words")
        Words1100Route -> Triple("1100", "${hubNumber(46)} هفته · ${hubNumber(1100)} واژه", "46 weeks · 1,100 words")
        else -> Triple("4000", "${hubNumber(6)} کتاب · ${hubNumber(4000)} واژه", "6 books · 4,000 words")
    }
    val done = completed[key] ?: 0
    return if(done == 0) tr(lessonsFa, lessonsEn)
        else tr("${hubNumber(done)} ${if(key == "504") "درس" else if(key == "1100") "روز" else "واحد"} تکمیل‌شده",
            "${hubNumber(done)} ${if(key == "504") "lessons" else if(key == "1100") "days" else "units"} completed")
}

/**
 * A wide, rounded book row like the App Store's Arcade / Events cards: a glossy icon in the book's colour, title and
 * subtitle, a chevron, on a gradient that runs from the book's colour (icon side) into near black — mirrored in Persian.
 * The card stays dark enough for white text in light mode too.
 */
@Composable private fun StudyBookRow(tile: StudyTile, subtitle: String, open: () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val start = if(dark) lerp(tile.color, Color.Black, .38f) else lerp(tile.color, Color.Black, .12f)
    val end = if(dark) lerp(tile.color, Color(0xFF141414), .86f) else lerp(tile.color, Color(0xFF1C1C1E), .62f)
    val title = studySectionTitle(tile.route)
    Row(Modifier.fillMaxWidth().heightIn(min = 82.dp).clip(StudyBookShape)
        .drawBehind {
            val colors = if(rtl) listOf(end, start) else listOf(start, end)
            drawRect(Brush.horizontalGradient(colors))
            // A soft glow of the colour behind the icon, like light falling on the card.
            val glow = Offset(if(rtl) size.width - 42.dp.toPx() else 42.dp.toPx(), size.height / 2)
            val radius = 96.dp.toPx()
            drawCircle(Brush.radialGradient(listOf(tile.color.copy(alpha = if(dark) .35f else .28f), Color.Transparent), glow, radius),
                radius, glow)
        }
        .border(1.dp, Color.White.copy(alpha = .07f), StudyBookShape)
        .clickable(role = Role.Button, onClickLabel = title, onClick = open)
        .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        StudyBookIcon(tile)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .78f),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AppIcon(UiIcons.ChevronForward, null, Modifier.size(20.dp), tint = Color.White.copy(alpha = .62f))
    }
}

private val StudyBookShape = RoundedCornerShape(26.dp)

/** A small glossy "app icon": a squircle lit from the top in the book's colour with its filled glyph in white. */
@Composable private fun StudyBookIcon(tile: StudyTile) {
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.size(52.dp).shadow(8.dp, shape, ambientColor = tile.color, spotColor = tile.color).clip(shape)
        .background(Brush.verticalGradient(listOf(lerp(tile.color, Color.White, .32f), tile.color, lerp(tile.color, Color.Black, .22f))))
        .drawBehind {
            // Top gloss.
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = .28f), Color.Transparent), endY = size.height * .5f))
        }
        .border(1.dp, Color.White.copy(alpha = .22f), shape),
        contentAlignment = Alignment.Center) {
        AppIcon(tile.backdrop, null, Modifier.size(28.dp).graphicsLayer { rotationZ = -8f }, tint = Color.White)
    }
}

@Composable private fun StudySectionTile(tile: StudyTile, modifier: Modifier, open: () -> Unit) =
    HubTile(studySectionTitle(tile.route), tile.icon, tile.backdrop, tile.color, modifier, open)

/** A square, brightly coloured hub tile (Learn and the Game hub): a big tilted backdrop icon and the title. */
@Composable internal fun HubTile(title: String, icon: Int, backdrop: Int, color: Color, modifier: Modifier, open: () -> Unit) {
    Surface(modifier.aspectRatio(1f).clip(GroupedCardShape).clickable(role = Role.Button, onClick = open),
        shape = GroupedCardShape, color = color, contentColor = Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val tileWidth = maxWidth
            AppIcon(backdrop, null, Modifier.align(Alignment.CenterEnd).size(tileWidth * .67f)
                .graphicsLayer { rotationZ = -13f }, tint = Color.White.copy(alpha = .16f))
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Surface(shape = NestedTileShape, color = Color.White.copy(alpha = .14f), contentColor = Color.White) {
                    Box(Modifier.size(minOf(42.dp, tileWidth * .3f)), contentAlignment = Alignment.Center) {
                        AppIcon(icon, null, Modifier.size(22.dp))
                    }
                }
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
