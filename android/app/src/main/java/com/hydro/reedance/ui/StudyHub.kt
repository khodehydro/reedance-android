package com.hydro.reedance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal const val StudyHubRoute = "study"
internal const val StoriesRoute = "stories"
internal const val DialoguesRoute = "dialogues"
internal const val ReeTalkName = "ReeTalk"
/** Sections in the shared study look (StudySectionStyle.kt), each washed in its tile colour; they draw their own header. */
internal val studyStyledRoutes = setOf("review", "gym")
internal val studySectionRoutes = setOf("review", "gym", SpellingRoute, EssentialWordsRoute, Words1100Route, "game", "library", StoriesRoute, DialoguesRoute,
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
    StudyTile(DialoguesRoute, UiIcons.Phrases, UiIcons.PhrasesFilled, Color(0xFF0891B2))
)

@Composable internal fun StudyHubScreen(targetLanguage: String, open: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp + LocalOverlayBottomInset.current),
        verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Heading(tr("یادگیری", "Learn"), tr("مرور کن، تمرین کن و به ذخیره‌هایت برگرد.", "Review, practise, and revisit what you’ve saved."))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            studyTiles.filter { it.language == null || it.language == targetLanguage }.chunked(2).forEach { tiles ->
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
