package com.hydro.reedance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val StudyHubRoute = "study"
internal const val DialoguesRoute = "dialogues"
internal const val ReeTalkName = "ReeTalk"
/** Language learning with film scenes (REEVIEW_ANDROID_FA.md §10.1): its own main tab, between Explore and Learn. */
internal const val ReeViewRoute = "reeview"
/** Sections in the shared study look (StudySectionStyle.kt), each washed in its tile colour; they draw their own header. */
internal val studyStyledRoutes = setOf("review", "gym")
internal val studySectionRoutes = setOf("review", "gym", SpellingRoute, EssentialWordsRoute, Words1100Route, "game", "library", DialoguesRoute,
    Words4000Route, Words4000Book1Route, Words4000Book2Route, Words4000Book3Route, Words4000Book4Route, Words4000Book5Route,
    Words4000Book6Route)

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
    else -> tr("یادگیری", "Learn")
}

/** [language]: shown only while that learning language is selected (null: always). */
private data class StudyTile(val route: String, val icon: Int, val backdrop: Int, val color: Color, val language: String? = null)

// The account area's light, flat colours (GroupedUi.kt's [UiTint]) for every tile and book (4000 stays red), each
// badge holding its filled glyph like the account rows.
private val studyTiles = listOf(
    StudyTile("review", UiIcons.Review, UiIcons.ReviewFilled, UiTint.Blue),
    StudyTile("gym", UiIcons.Dumbbell, UiIcons.DumbbellFilled, UiTint.Green),
    StudyTile(SpellingRoute, UiIcons.Pencil, UiIcons.PencilFilled, UiTint.Indigo),
    StudyTile(EssentialWordsRoute, UiIcons.Words, UiIcons.WordsFilled, UiTint.Amber, language = "en"),
    StudyTile(Words1100Route, UiIcons.Notes, UiIcons.NotesFilled, UiTint.Teal, language = "en"),
    StudyTile(Words4000Route, UiIcons.BookOpen, UiIcons.BookOpenFilled, UiTint.Red, language = "en"),
    StudyTile("game", UiIcons.Game, UiIcons.GameFilled, UiTint.Purple),
    StudyTile("library", UiIcons.Library, UiIcons.LibraryFilled, UiTint.Orange),
    StudyTile(DialoguesRoute, UiIcons.Phrases, UiIcons.PhrasesFilled, UiTint.Pink)
)

/** The word books (504, 1100, 4000) are the rows of one grouped card; the rest are tiles. */
private val bookRoutes = setOf(EssentialWordsRoute, Words1100Route, Words4000Route)

/**
 * Learn in the account tab's look (GroupedUi.kt): the page title, the word books as rows of one white grouped card
 * (colour badge, title, progress, chevron, dividers after the badges) and the other sections as white tiles with a
 * colour badge and a line about each.
 */
@Composable internal fun StudyHubScreen(targetLanguage: String, open: (String) -> Unit) {
    val context = LocalContext.current
    val active = LocalPageActive.current
    // Passed lessons per book, re-read whenever Learn comes back into view (after a lesson's practice).
    val completed by produceState(emptyMap<String, Int>(), active) {
        if(active) value = withContext(Dispatchers.IO) { completedLessonsByBook(context) }
    }
    val shown = studyTiles.filter { it.language == null || it.language == targetLanguage }
    GroupedPage(top = 24.dp) {
        PageTitle(tr("یادگیری", "Learn"), tr("مرور کن، تمرین کن و به ذخیره‌هایت برگرد.", "Review, practise, and revisit what you’ve saved."))
        val books = shown.filter { it.route in bookRoutes }
        if(books.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GroupedSectionTitle(tr("کتاب‌های واژه", "Word books"), tr("واژه‌های پرکاربرد، درس به درس", "Essential words, lesson by lesson"))
            GroupedCard {
                books.forEachIndexed { index, tile ->
                    if(index > 0) GroupedDivider(StudyBookInset)
                    StudyBookRow(tile, bookSubtitle(tile.route, completed)) { open(tile.route) }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GroupedSectionTitle(tr("تمرین و مرور", "Practice & review"))
            shown.filter { it.route !in bookRoutes }.chunked(2).forEach { tiles ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    tiles.forEach { tile ->
                        StudySectionTile(tile, Modifier.weight(1f).fillMaxHeight()) { open(tile.route) }
                    }
                    if(tiles.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable private fun hubNumber(value: Int): String = appNumber(value)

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

/** The badge (44dp) plus the row's padding and gap: where a book row's text and the dividers start. */
private val StudyBookInset = 74.dp

/** A word book as a row of the grouped card, like the account tab's rows with a bigger badge. */
@Composable private fun StudyBookRow(tile: StudyTile, subtitle: String, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val title = studySectionTitle(tile.route)
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = title, onClick = open)
        .heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        StudyBookIcon(tile)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AppIcon(UiIcons.ChevronForward, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}

/** The book's flat colour squircle with its filled glyph in white (the account tab's [IconBadge], a size up). */
@Composable private fun StudyBookIcon(tile: StudyTile) = IconBadge(tile.backdrop, tile.color, 44.dp)

@Composable private fun StudySectionTile(tile: StudyTile, modifier: Modifier, open: () -> Unit) =
    HubTile(studySectionTitle(tile.route), tile.icon, tile.backdrop, tile.color, modifier, studySectionHint(tile.route), open)

/** One line under a section tile's title. */
@Composable private fun studySectionHint(route: String): String = when(route) {
    "review" -> tr("مرور هوشمند با جعبه‌ها", "Smart review in boxes")
    "gym" -> tr("تمرین سریع واژه‌ها", "Quick word workouts")
    SpellingRoute -> tr("واژه‌ها را با دست بنویس", "Write words by hand")
    "game" -> tr("با بازی یاد بگیر", "Learn by playing")
    "library" -> tr("چیزهایی که ذخیره کردی", "What you’ve saved")
    DialoguesRoute -> tr("گفت‌وگوهای روزمره", "Everyday conversations")
    else -> ""
}

/**
 * A section tile (Learn and the Game hub) in the account tab's look: a white grouped card with the section's flat
 * colour badge, its title and an optional [hint]; its glyph rests faintly in the corner in the same colour.
 */
@Composable internal fun HubTile(title: String, icon: Int, backdrop: Int, color: Color, modifier: Modifier, hint: String = "", open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Surface(modifier.heightIn(min = 132.dp).clip(GroupedCardShape).clickable(role = Role.Button, onClickLabel = title, onClick = open),
        shape = GroupedCardShape, color = colors.surface) {
        Box(Modifier.fillMaxWidth()) {
            AppIcon(backdrop, null, Modifier.align(Alignment.BottomEnd).offset(x = if(rtl) (-14).dp else 14.dp, y = 14.dp).size(84.dp)
                .graphicsLayer { rotationZ = -13f }, tint = color.copy(alpha = .09f))
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                IconBadge(backdrop, color, 40.dp) // the filled glyph, like the account rows
                Spacer(Modifier.height(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if(hint.isNotEmpty()) Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
