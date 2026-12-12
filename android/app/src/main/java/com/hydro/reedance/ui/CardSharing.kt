package com.hydro.reedance.ui

import com.hydro.reedance.domain.targetLanguageOf
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.google.gson.JsonObject
import com.hydro.reedance.BuildConfig
import com.hydro.reedance.R
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.s
import com.hydro.reedance.data.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal data class ShareCardText(val heading: String, val meaning: String, val example: String,
    val persianHeading: Boolean = false)

internal fun shareCardText(card: JsonObject, type: String): ShareCardText {
    val grammar = type == "grammar"
    val rawExample = card.get("example")
    return ShareCardText(
        if(grammar) card.tr("title", true) else card.s(if(type == "vocabulary") "lemma" else "text"),
        if(grammar) card.tr("body", true).ifBlank { card.tr("tip", true).ifBlank { card.tr("takeaway", true) } }
        else card.tr("translation", true),
        when {
            rawExample?.isJsonObject == true -> rawExample.asJsonObject.s("text")
            rawExample?.isJsonPrimitive == true && rawExample.asJsonPrimitive.isString -> rawExample.asString
            else -> ""
        },
        persianHeading = grammar
    )
}

@Composable internal fun ShareableSaveAction(model: AppModel, lesson: JsonObject?, card: JsonObject,
    type: String, id: String, canShare: Boolean) {
    var show by remember(lesson, type, id) { mutableStateOf(false) }
    SaveAction(model, type, id, share = if(canShare && lesson != null) ({ show = true }) else null)
    if(show && canShare && lesson != null) CardShareDialog(model, lesson, card, type) { show = false }
}

/** [card] is the content card paired with each background; [soft] tints its inner panels; [badge] colours the example bar. */
internal data class PosterPalette(val fa: String, val en: String, val color: Int, val accent: Int,
    val card: Int, val soft: Int, val badge: Int)
private val PosterCream = 0xFFFFF8E1.toInt()
private val PosterCreamSoft = 0xFFF4EBCB.toInt()
internal val posterPalettes = listOf(
    PosterPalette("آبی", "Blue", 0xFFB3C8FF.toInt(), 0xFF213B77.toInt(), 0xFFFFFFFF.toInt(), 0xFFEDF2FF.toInt(), 0xFF2F5BD8.toInt()),
    PosterPalette("یاسی", "Lilac", 0xFFD7C5F6.toInt(), 0xFF503578.toInt(), 0xFFFCF9FF.toInt(), 0xFFF0E8FC.toInt(), 0xFF7A4FC0.toInt()),
    PosterPalette("نعنایی", "Mint", 0xFFB6DBC8.toInt(), 0xFF1B5341.toInt(), 0xFFF6FCF8.toInt(), 0xFFE3F2EA.toInt(), 0xFF1F8A5E.toInt()),
    PosterPalette("هلویی", "Peach", 0xFFFFCCB3.toInt(), 0xFF753D30.toInt(), 0xFFFFFAF6.toInt(), 0xFFFDEADF.toInt(), 0xFFD8643A.toInt()),
    PosterPalette("زغالی", "Charcoal", 0xFF232936.toInt(), 0xFFCAD6F9.toInt(), PosterCream, PosterCreamSoft, 0xFF3557F5.toInt()),
    PosterPalette("آبی ری‌دنس", "Reedance blue", Blue.toArgb(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFEAF1FD.toInt(), Blue.toArgb()),
    PosterPalette("خاکستری تیره", "Dark gray", 0xFF272727.toInt(), 0xFFF4F4F4.toInt(), PosterCream, PosterCreamSoft, 0xFF3557F5.toInt())
)

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun CardShareDialog(model: AppModel, lesson: JsonObject, card: JsonObject, type: String, close: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val catalog by model.catalog.collectAsState()
    val id = lesson.s("songId")
    val song = catalog.firstOrNull { it.s("id") == id }
    val title = song?.s("title").orEmpty().ifBlank { lesson.s("title") }
    val artist = song?.s("artist").orEmpty().ifBlank { lesson.s("artist") }
    val url = song?.s("coverUrl").orEmpty()
    val flag = targetLanguageOf(lesson.s("targetLanguage"))?.flag ?: 0
    val text = remember(card, type) { shareCardText(card, type) }
    var index by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val unavailable = tr("اینستاگرام در دسترس نیست. از «سایر برنامه‌ها» استفاده کنید.", "Instagram is unavailable. Try Other apps.")
    val failed = tr("اشتراک‌گذاری تصویر انجام نشد.", "Could not share the image.")
    val artwork by produceState<Pair<Boolean, Bitmap?>>(false to null, lesson, url) {
        val bitmap = try { songShortcutArtwork(app, id, model.songCoverPath(id, lesson), url, size = 320) }
            catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
        value = true to bitmap
    }
    val cover = artwork.second
    val canExport = artwork.first && !busy
    val palette = posterPalettes[index]
    val preview by produceState<Bitmap?>(null, palette, cover, title, artist, flag, text) {
        // Preview and export use the same drawing code and aspect ratio.
        value = withContext(Dispatchers.Default) { drawPoster(app, 360, palette, title, artist, flag, cover, text) }
    }
    fun share(instagram: Boolean) {
        if(!canExport) return
        busy = true
        error = ""
        scope.launch {
            try {
                shareRenderedImage(context, instagram) { drawPoster(app, 1080, palette, title, artist, flag, cover, text) }
                close()
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(_: ActivityNotFoundException) { error = if(instagram) unavailable else failed }
            catch(_: Exception) { error = failed }
            finally { busy = false }
        }
    }
    Dialog(onDismissRequest = { if(!busy) close() }, properties = DialogProperties(securePolicy = SecureFlagPolicy.Inherit)) {
        Surface(shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("اشتراک‌گذاری کارت", "Share card"), style = MaterialTheme.typography.titleLarge)
                Box(Modifier.width(153.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(12.dp))
                    .background(Color(palette.color)), contentAlignment = Alignment.Center) {
                    preview?.let { Image(it.asImageBitmap(), tr("پیش‌نمایش پوستر", "Poster preview"), Modifier.fillMaxSize()) }
                }
                Text(tr("رنگ پس‌زمینه", "Background color"), style = MaterialTheme.typography.labelLarge)
                FlowRow(Modifier.fillMaxWidth().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    posterPalettes.forEachIndexed { i, choice ->
                        val label = tr(choice.fa, choice.en)
                        Box(Modifier.size(40.dp).clip(CircleShape).selectable(i == index, enabled = !busy, role = Role.RadioButton) { index = i }
                            .semantics { contentDescription = label }
                            .then(if(i == index) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                            .padding(5.dp).background(Color(choice.color), CircleShape))
                    }
                }
                if(error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if(busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column {
                        PosterShareAction(R.drawable.uicon_instagram, tr("استوری اینستاگرام", "Instagram Story"), canExport, featured = true) { share(true) }
                        SettingsDivider()
                        PosterShareAction(UiIcons.Share, tr("سایر برنامه‌ها", "Other apps"), canExport) { share(false) }
                    }
                }
                Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    PosterShareAction(null, tr("لغو", "Cancel"), !busy, onClick = close)
                }
            }
        }
    }
}

/**
 * Renders a share image with [render] (off the main thread), keeps it as a PNG in the cache's shared-cards folder
 * (served by the FileProvider; files older than a day are removed) and opens Instagram Stories or the share sheet.
 * Throws [ActivityNotFoundException] when Instagram (or any target) is missing.
 */
internal suspend fun shareRenderedImage(context: Context, instagram: Boolean, render: () -> Bitmap) {
    val app = context.applicationContext
    val uri = withContext(Dispatchers.IO) {
        val dir = File(app.cacheDir, "shared-cards").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 86_400_000L
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        val file = File.createTempFile("reedance-card-", ".png", dir)
        val bitmap = render()
        try { file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
        finally { bitmap.recycle() }
        FileProvider.getUriForFile(app, "${app.packageName}.sharedcards", file)
    }
    val intent = if(instagram) Intent("com.instagram.share.ADD_TO_STORY").apply {
        setPackage("com.instagram.android")
        setDataAndType(uri, "image/png")
        BuildConfig.INSTAGRAM_APP_ID.takeIf { it.isNotBlank() }?.let { putExtra("source_application", it) }
    } else Intent(Intent.ACTION_SEND).apply {
        setType("image/png")
        putExtra(Intent.EXTRA_STREAM, uri)
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri("Reedance card", uri)
    context.startActivity(if(instagram) intent else Intent.createChooser(intent, null))
}

@Composable internal fun PosterShareAction(@DrawableRes icon: Int?, title: String, enabled: Boolean,
    featured: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = (if(featured) colors.primary else colors.onSurface).copy(alpha = if(enabled) 1f else .4f)
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        if(icon != null) AppIcon(icon, null, Modifier.size(18.dp), tint = tint)
        Text(title, style = if(featured || icon == null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            color = tint)
    }
}

internal enum class PosterTextDirection { SOURCE, PERSIAN }

internal fun posterTextLayout(value: String, paint: TextPaint, width: Int, maxLines: Int,
    direction: PosterTextDirection, centered: Boolean = false): StaticLayout =
    StaticLayout.Builder.obtain(value, 0, value.length, paint, width)
        // Keep a Persian paragraph RTL even if it opens with a Latin term. Metadata and source excerpts follow the
        // app-wide rule (any Persian letter: RTL, otherwise LTR), not the device locale.
        .setTextDirection(if(direction == PosterTextDirection.PERSIAN) TextDirectionHeuristics.RTL else TextDirectionHeuristics.ANYRTL_LTR)
        .setAlignment(if(centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
        .apply { if(maxLines != Int.MAX_VALUE) setEllipsize(TextUtils.TruncateAt.END).setMaxLines(maxLines) }.build()

private fun drawPoster(context: Context, width: Int, palette: PosterPalette, title: String, artist: String,
    @DrawableRes flag: Int, cover: Bitmap?, text: ShareCardText): Bitmap {
    val bitmap = Bitmap.createBitmap(width, width * 16 / 9, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(width / 1080f, width / 1080f)
    canvas.drawColor(palette.color)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    fun panel(left: Float, top: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        paint.color = color
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
    }
    fun translucent(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)
    fun roundedBitmap(image: Bitmap, rect: RectF, radius: Float) {
        canvas.save()
        canvas.clipPath(android.graphics.Path().apply { addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW) })
        canvas.drawBitmap(image, null, rect, paint)
        canvas.restore()
    }
    // Single-colour marks: the bitmap's alpha is kept and filled with the call-to-action ink.
    fun tinted(@DrawableRes id: Int, box: RectF, tint: Int) {
        val mark = BitmapFactory.decodeResource(context.resources, id) ?: return
        val scale = minOf(box.width() / mark.width, box.height() / mark.height)
        val w = mark.width * scale
        val h = mark.height * scale
        val target = RectF(box.centerX() - w / 2f, box.centerY() - h / 2f, box.centerX() + w / 2f, box.centerY() + h / 2f)
        val markPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(mark, null, target, markPaint)
        mark.recycle()
    }
    fun icon(@DrawableRes id: Int, left: Int, top: Int, size: Int, tint: Int) {
        ContextCompat.getDrawable(context, id)?.mutate()?.apply {
            setTint(tint); setBounds(left, top, left + size, top + size); draw(canvas)
        }
    }
    // Both preview and export use packaged fonts for every text run.
    // Estedad (the website's font) for Persian and Latin text. It has no Cyrillic: on API 29+ those glyphs come
    // from the packaged Manrope instead of a system font. The wordmark uses Estedad Black like the app header.
    val regular = withCyrillicFallback(context, R.font.estedad, R.font.manrope) ?: checkNotNull(ResourcesCompat.getFont(context, R.font.estedad))
    val boldFace = withCyrillicFallback(context, R.font.estedad_bold, R.font.manrope_bold) ?: checkNotNull(ResourcesCompat.getFont(context, R.font.estedad_bold))
    val brandFace = ResourcesCompat.getFont(context, R.font.estedad_black) ?: boldFace
    val ink = 0xFF19212D.toInt()
    val secondary = 0xFF5B6575.toInt()
    val barColor = palette.badge
    val cardColor = palette.card
    val softColor = palette.soft
    fun label(value: String, x: Float, y: Float, w: Int, size: Float, color: Int,
        maxLines: Int = 1, bold: Boolean = false, rtl: Boolean = false, center: Boolean = false,
        face: Typeface? = null): Int {
        if(value.isBlank()) return 0
        val style = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color
            typeface = face ?: if(bold) boldFace else regular
        }
        val direction = if(rtl) PosterTextDirection.PERSIAN else PosterTextDirection.SOURCE
        val layout = posterTextLayout(value, style, w, maxLines, direction, center)
        canvas.save(); canvas.translate(x, y); layout.draw(canvas); canvas.restore()
        return layout.height
    }
    val accent = palette.accent

    // Fixed geometry; only the card's height follows its content.
    val canvasHeight = 1920f
    val cardLeft = 64f
    val cardRight = 984f
    val inner = 58f
    val coverSize = 148f
    val button = 92f
    val left = cardLeft + inner
    val right = cardRight - inner
    val mastheadHeight = 244f       // logo top to card top, including the tagline
    val ctaGap = 40f
    val capsuleHeight = 84f
    val headerHeight = inner + coverSize + 52f
    val footerHeight = 36f + button + inner
    val maxCardHeight = canvasHeight - 2 * 92f - mastheadHeight - ctaGap - capsuleHeight

    fun contentLayout(value: String, size: Float, w: Int, bold: Boolean, rtl: Boolean): StaticLayout? {
        if(value.isBlank()) return null
        val style = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            color = ink
            typeface = if(bold) boldFace else regular
        }
        val direction = if(rtl) PosterTextDirection.PERSIAN else PosterTextDirection.SOURCE
        return posterTextLayout(value, style, w, Int.MAX_VALUE, direction)
    }
    val contentWidth = (right - left).toInt()
    fun contentAt(scale: Float) = listOfNotNull(
        contentLayout(text.heading, 66f * scale, contentWidth, true, text.persianHeading)?.let { 0 to it },
        contentLayout(text.meaning, 42f * scale, contentWidth, false, true)?.let { 1 to it },
        contentLayout(text.example, 34f * scale, contentWidth - 68, false, false)?.let { 2 to it }
    )
    fun contentHeight(layouts: List<Pair<Int, StaticLayout>>) = layouts.sumOf { (section, layout) ->
        layout.height + if(section == 2) 88 else 24
    }
    val available = (maxCardHeight - headerHeight - footerHeight).toInt()
    var layouts = contentAt(1f)
    if(contentHeight(layouts) > available) {
        var low = .01f
        var high = 1f
        layouts = contentAt(low)
        repeat(10) {
            val middle = (low + high) / 2f
            val candidate = contentAt(middle)
            if(contentHeight(candidate) <= available) { low = middle; layouts = candidate } else high = middle
        }
    }
    val usedContent = minOf(contentHeight(layouts), available).toFloat()
    val cardHeight = headerHeight + usedContent + footerHeight
    // Masthead stays pinned to the top and the call to action to the bottom;
    // the card sits centred in the space between them.
    val top = 92f
    val capsuleTop = canvasHeight - 92f - capsuleHeight
    val cardSpaceTop = top + mastheadHeight
    val cardSpaceBottom = capsuleTop - ctaGap

    // Masthead: English name on the left, the logo in the middle, the Persian name on the right.
    label("Reedance", 72f, top + 30f, 380, 52f, accent, face = brandFace)
    label("ری‌دنس", 628f, top + 22f, 380, 52f, accent, bold = true, rtl = true)
    // The same outlined mascot as the Home header, kept at its own aspect ratio.
    BitmapFactory.decodeResource(context.resources, R.drawable.reedance_header)?.let { logo ->
        val height = 136f
        val logoWidth = height * logo.width / logo.height
        canvas.drawBitmap(logo, null, RectF(540f - logoWidth / 2f, top, 540f + logoWidth / 2f, top + height), paint)
        logo.recycle()
    }
    // What Reedance is, for people who meet the app through this image.
    label("آموزش زبان با موسیقی و مکالمه", 64f, top + 158f, 952, 32f, translucent(accent, 225), rtl = true, center = true)

    // Content card, with a second sheet peeking out behind it like a stacked feed.
    val cardTop = cardSpaceTop + (cardSpaceBottom - cardSpaceTop - cardHeight) / 2f
    val cardBottom = cardTop + cardHeight
    panel(cardLeft + 72f, cardTop + 44f, cardRight + 52f, cardBottom - 44f, 64f, translucent(accent, 70))
    panel(cardLeft, cardTop, cardRight, cardBottom, 64f, cardColor)

    // Song header at the top of the card: cover, title, artist and the lesson language flag.
    val coverRect = RectF(left, cardTop + inner, left + coverSize, cardTop + inner + coverSize)
    panel(coverRect.left, coverRect.top, coverRect.right, coverRect.bottom, 32f, softColor)
    if(cover != null) roundedBitmap(cover, coverRect, 32f)
    else icon(R.drawable.uicon_lyrics, (coverRect.left + 37f).toInt(), (coverRect.top + 37f).toInt(), 74, secondary)
    val flagSize = 60
    if(flag != 0) ContextCompat.getDrawable(context, flag)?.apply {
        val flagTop = (coverRect.top + 8f).toInt()
        setBounds((right - flagSize).toInt(), flagTop, right.toInt(), flagTop + flagSize)
        draw(canvas)
    }
    val textLeft = coverRect.right + 30f
    val textWidth = (right - textLeft - if(flag != 0) flagSize + 20f else 0f).toInt()
    val titleHeight = label(title, textLeft, coverRect.top + 4f, textWidth, 44f, ink, maxLines = 2, bold = true)
    label(artist, textLeft, coverRect.top + 14f + titleHeight, textWidth, 32f, secondary)

    // Keep the original paragraph boundaries and avoid clipping even with unusually many newlines.
    val contentTop = cardTop + headerHeight
    canvas.save()
    canvas.translate(0f, contentTop)
    canvas.scale(1f, minOf(1f, available.toFloat() / contentHeight(layouts).coerceAtLeast(1)))
    var y = 0f
    for((section, layout) in layouts) {
        val example = section == 2
        if(example) {
            val end = y + layout.height + 78f
            panel(left, y, right, end, 28f, softColor)
            panel(left, y + 20f, left + 7f, end - 20f, 3f, barColor)
            label("مثال", left + 34f, y + 12f, contentWidth - 68, 27f, secondary, bold = true, rtl = true)
        }
        canvas.save()
        canvas.translate(if(example) left + 34f else left, y + if(example) 50f else 0f)
        layout.draw(canvas)
        canvas.restore()
        y += layout.height + if(example) 88 else 24
    }
    canvas.restore()

    // Save and share actions inside the card's bottom edge.
    val actionsTop = cardBottom - inner - button
    val shareLeft = right - button
    val saveLeft = shareLeft - button - 22f
    for((x, id) in listOf(saveLeft to R.drawable.uicon_bookmark, shareLeft to R.drawable.uicon_share)) {
        paint.color = translucent(ink, 22)
        canvas.drawCircle(x + button / 2f, actionsTop + button / 2f, button / 2f, paint)
        icon(id, (x + 24f).toInt(), (actionsTop + 24f).toInt(), 44, ink)
    }

    // Call to action beneath the card: monochrome Bazaar bag, the line itself, then the Reedance mascot.
    val cta = "ری‌دنس را از بازار دریافت کنید"
    val ctaSize = 32f
    val ctaWidth = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = ctaSize; typeface = boldFace }.measureText(cta) + 8f
    val bazaarSize = 38f
    val mascotSize = 46f
    val gap = 14f
    val capsulePadding = 22f
    val capsuleWidth = capsulePadding * 2 + bazaarSize + mascotSize + gap * 2 + ctaWidth
    val capsuleLeft = 540f - capsuleWidth / 2f
    val capsuleMiddle = capsuleTop + capsuleHeight / 2f
    panel(capsuleLeft, capsuleTop, capsuleLeft + capsuleWidth, capsuleTop + capsuleHeight, capsuleHeight / 2f, translucent(accent, 34))
    val bazaarLeft = capsuleLeft + capsulePadding
    tinted(R.drawable.bazaar_icon, RectF(bazaarLeft, capsuleMiddle - bazaarSize / 2f, bazaarLeft + bazaarSize, capsuleMiddle + bazaarSize / 2f), accent)
    label(cta, bazaarLeft + bazaarSize + gap, capsuleTop + 20f, ctaWidth.toInt(), ctaSize, accent, bold = true, rtl = true, center = true)
    val appLeft = capsuleLeft + capsuleWidth - capsulePadding - mascotSize
    tinted(R.drawable.reedance_mark_mono, RectF(appLeft, capsuleMiddle - mascotSize / 2f, appLeft + mascotSize, capsuleMiddle + mascotSize / 2f), accent)
    return bitmap
}

/** [primary] with [fallback] for the glyphs it lacks (Typeface.CustomFallbackBuilder, API 29+); null below 29 or on error. */
internal fun withCyrillicFallback(context: Context, primary: Int, fallback: Int): Typeface? {
    if(android.os.Build.VERSION.SDK_INT < 29) return null
    return try {
        val res = context.resources
        val main = android.graphics.fonts.FontFamily.Builder(android.graphics.fonts.Font.Builder(res, primary).build()).build()
        val extra = android.graphics.fonts.FontFamily.Builder(android.graphics.fonts.Font.Builder(res, fallback).build()).build()
        Typeface.CustomFallbackBuilder(main).addCustomFallback(extra).build()
    } catch(_: Exception) { null }
}
