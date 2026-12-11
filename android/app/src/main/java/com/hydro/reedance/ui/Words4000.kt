package com.hydro.reedance.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.domain.EssentialWordsLanguage

/**
 * One of the six books of 4000 Essential English Words in its own tile colour (Book 1 red, Book 2 yellow, Book 3 turquoise,
 * Book 4 purple, Book 5 green, Book 6 medium dark blue);
 * [route] is null while a book is not bundled (all six are now).
 */
private data class Words4000Book(val number: Int, val ordinalFa: String, val route: String?, val color: Color = Words4000Color,
                                 val units: Int = 30, val words: Int = 600)

private val words4000Books = listOf(
    Words4000Book(1, "اول", Words4000Book1Route),
    Words4000Book(2, "دوم", Words4000Book2Route, Words4000Book2Color),
    Words4000Book(3, "سوم", Words4000Book3Route, Words4000Book3Color),
    Words4000Book(4, "چهارم", Words4000Book4Route, Words4000Book4Color),
    Words4000Book(5, "پنجم", Words4000Book5Route, Words4000Book5Color),
    Words4000Book(6, "ششم", Words4000Book6Route, Words4000Book6Color)
)

private const val PersianDigits = "۰۱۲۳۴۵۶۷۸۹"
private fun faDigits(value: String): String = value.map { if(it in '0'..'9') PersianDigits[it - '0'] else it }.joinToString("")

/** The red "4000" section of Learn: six book tiles, each opening its 30 units. */
@Composable internal fun Words4000Screen(model: AppModel, open: (String) -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val fa = LocalFa.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp + LocalOverlayBottomInset.current),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Heading(tr("۴۰۰۰ واژهٔ ضروری انگلیسی", "4000 Essential English Words"),
            if(settings.targetLanguage != EssentialWordsLanguage)
                tr("این بخش برای انگلیسی است. زبان آموزشی را از بالای صفحهٔ خانه روی انگلیسی بگذار.",
                    "This section is for English. Switch the learning language to English from the top of Home.")
            else tr("شش کتاب، هر کتاب ${faDigits("30")} واحد و ${faDigits("600")} واژه؛ از کتاب اول شروع کن.",
                "Six books of 30 units and 600 words each; start with Book 1."))
        if(settings.targetLanguage == EssentialWordsLanguage) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            words4000Books.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { book ->
                        Words4000BookTile(book, fa, Modifier.weight(1f)) { book.route?.let(open) }
                    }
                    if(pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * A square book tile in the Learn hub style: an available book is solid in its colour with a tilted open-book
 * backdrop; one still to come is a soft red tint with a lock and "Coming soon" (not clickable), readable in light and dark.
 */
@Composable private fun Words4000BookTile(book: Words4000Book, fa: Boolean, modifier: Modifier, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val available = book.route != null
    val tone = book.color
    val container = if(available) tone else lerp(colors.surfaceContainerLow, tone, .10f)
    val ink = if(available) Color.White else colors.onSurfaceVariant
    val soon = tr("به‌زودی", "Coming soon")
    val title = tr("کتاب ${book.ordinalFa}", "Book ${book.number}")
    val tap = if(available) Modifier.clickable(role = Role.Button, onClickLabel = title, onClick = open)
        else Modifier.semantics { stateDescription = soon }
    Surface(modifier.aspectRatio(1f).clip(GroupedCardShape).then(tap), shape = GroupedCardShape, color = container,
        contentColor = ink, border = if(available) null else BorderStroke(1.dp, tone.copy(alpha = .28f))) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val tileWidth = maxWidth
            AppIcon(UiIcons.BookOpenFilled, null, Modifier.align(Alignment.CenterEnd).size(tileWidth * .62f)
                .graphicsLayer { rotationZ = -13f },
                tint = if(available) Color.White.copy(alpha = .16f) else tone.copy(alpha = .08f))
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = NestedTileShape, contentColor = if(available) Color.White else tone,
                        color = if(available) Color.White.copy(alpha = .16f) else tone.copy(alpha = .12f)) {
                        Box(Modifier.size(minOf(42.dp, tileWidth * .3f)), contentAlignment = Alignment.Center) {
                            Text(if(fa) faDigits("${book.number}") else "${book.number}", style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if(!available) AppIcon(UiIcons.Lock, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = if(available) Color.White else colors.onSurface)
                    Text(if(available) tr("${faDigits("${book.units}")} واحد · ${faDigits("${book.words}")} واژه", "${book.units} units · ${book.words} words")
                        else soon, style = MaterialTheme.typography.labelMedium,
                        color = if(available) Color.White.copy(alpha = .86f) else colors.onSurfaceVariant)
                }
            }
        }
    }
}
