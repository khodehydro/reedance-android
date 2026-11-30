package com.hydro.reedance.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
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

private data class PosterPalette(val fa: String, val en: String, val color: Int, val accent: Int)
private val posterPalettes = listOf(
    PosterPalette("آبی", "Blue", 0xFFB3C8FF.toInt(), 0xFF213B77.toInt()),
    PosterPalette("یاسی", "Lilac", 0xFFD7C5F6.toInt(), 0xFF503578.toInt()),
    PosterPalette("نعنایی", "Mint", 0xFFB6DBC8.toInt(), 0xFF1B5341.toInt()),
    PosterPalette("هلویی", "Peach", 0xFFFFCCB3.toInt(), 0xFF753D30.toInt()),
    PosterPalette("زغالی", "Charcoal", 0xFF232936.toInt(), 0xFFCAD6F9.toInt()),
    PosterPalette("آبی ری‌دنس", "Reedance blue", Blue.toArgb(), 0xFFFFFFFF.toInt()),
    PosterPalette("خاکستری تیره", "Dark gray", 0xFF272727.toInt(), 0xFFF4F4F4.toInt())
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
    val flag = when(lesson.s("targetLanguage")) {
        "en" -> R.drawable.flag_gb_circle
        "tr" -> R.drawable.flag_tr_circle
        "es" -> R.drawable.flag_es_circle
        "ko" -> R.drawable.flag_kr_circle
        else -> 0
    }
    val kind = when(type) { "vocabulary" -> "واژه"; "grammar" -> "گرامر"; "idioms" -> "اصطلاح"; else -> "جمله" }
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
    val preview by produceState<Bitmap?>(null, palette, cover, title, artist, flag, kind, text) {
        // Preview and export use the same drawing code and aspect ratio.
        value = withContext(Dispatchers.Default) { drawPoster(app, 360, palette, title, artist, flag, cover, kind, text) }
    }
    fun share(instagram: Boolean) {
        if(!canExport) return
        busy = true
        error = ""
        scope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val dir = File(app.cacheDir, "shared-cards").apply { mkdirs() }
                    val cutoff = System.currentTimeMillis() - 86_400_000L
                    dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
                    val file = File.createTempFile("reedance-card-", ".png", dir)
                    val bitmap = drawPoster(app, 1080, palette, title, artist, flag, cover, kind, text)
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
                close()
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(_: ActivityNotFoundException) { error = if(instagram) unavailable else failed }
            catch(_: Exception) { error = failed }
            finally { busy = false }
        }
    }
    Dialog(onDismissRequest = { if(!busy) close() }, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)) {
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

@Composable private fun PosterShareAction(@DrawableRes icon: Int?, title: String, enabled: Boolean,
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
        // Keep a Persian paragraph RTL even if it opens with a Latin term. Metadata and
        // source excerpts use their own first strong character, not the device locale.
        .setTextDirection(if(direction == PosterTextDirection.PERSIAN) TextDirectionHeuristics.RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR)
        .setAlignment(if(centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
        .apply { if(maxLines != Int.MAX_VALUE) setEllipsize(TextUtils.TruncateAt.END).setMaxLines(maxLines) }.build()

private fun drawPoster(context: Context, width: Int, palette: PosterPalette, title: String, artist: String,
    @DrawableRes flag: Int, cover: Bitmap?, kind: String, text: ShareCardText): Bitmap {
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
    // Both preview and export use packaged fonts for every text run.
    val regular = checkNotNull(ResourcesCompat.getFont(context, R.font.vazirmatn))
    val boldFace = checkNotNull(ResourcesCompat.getFont(context, R.font.vazirmatn_bold))
    val ink = 0xFF19212D.toInt()
    val secondary = 0xFF526174.toInt()
    fun label(value: String, x: Float, y: Float, w: Int, size: Float, color: Int,
        maxLines: Int = 1, bold: Boolean = false, rtl: Boolean = false, center: Boolean = false): Int {
        if(value.isBlank()) return 0
        val style = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color
            typeface = if(bold) boldFace else regular
        }
        val direction = if(rtl) PosterTextDirection.PERSIAN else PosterTextDirection.SOURCE
        val layout = posterTextLayout(value, style, w, maxLines, direction, center)
        canvas.save(); canvas.translate(x, y); layout.draw(canvas); canvas.restore()
        return layout.height
    }
    val accent = palette.accent
    // An original record-sleeve layout: a music masthead, vinyl artwork and a clean editorial card.
    label("REEDANCE  /  MUSIC LESSON", 82f, 235f, 780, 28f, accent, bold = true)
    panel(82f, 290f, 998f, 293f, 1f, translucent(accent, 95))
    paint.color = translucent(accent, 40)
    canvas.drawCircle(311f, 508f, 163f, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2f
    paint.color = translucent(accent, 85)
    for(radius in listOf(151f, 136f, 121f, 106f, 91f, 76f)) canvas.drawCircle(311f, 508f, radius, paint)
    paint.style = Paint.Style.FILL
    panel(89f, 381f, 355f, 647f, 30f, translucent(accent, 65))
    panel(82f, 370f, 348f, 636f, 30f, 0xFFE2EAF4.toInt())
    if(cover != null) {
        val rect = RectF(82f, 370f, 348f, 636f)
        canvas.save()
        canvas.clipPath(android.graphics.Path().apply { addRoundRect(rect, 30f, 30f, android.graphics.Path.Direction.CW) })
        canvas.drawBitmap(cover, null, rect, paint)
        canvas.restore()
    } else ContextCompat.getDrawable(context, R.drawable.uicon_lyrics)?.mutate()?.apply {
        setTint(secondary)
        setBounds(174, 462, 256, 544)
        draw(canvas)
    }
    if(flag != 0) ContextCompat.getDrawable(context, flag)?.apply { setBounds(928, 356, 998, 426); draw(canvas) }
    label(title, 500f, 441f, 498, 43f, accent, maxLines = 2, bold = true)
    label(artist, 500f, 558f, 498, 32f, accent, maxLines = 2)

    panel(88f, 738f, 1008f, 1520f, 52f, translucent(accent, 54))
    panel(76f, 724f, 996f, 1506f, 52f, 0xFFFDFEFF.toInt())
    panel(126f, 778f, 211f, 786f, 4f, 0xFF7288B0.toInt())
    label(kind, 685f, 756f, 258, 31f, secondary, bold = true, rtl = true)
    fun contentLayout(value: String, size: Float, w: Int, color: Int, bold: Boolean, rtl: Boolean): StaticLayout? {
        if(value.isBlank()) return null
        val style = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if(bold) boldFace else regular
        }
        val direction = if(rtl) PosterTextDirection.PERSIAN else PosterTextDirection.SOURCE
        return posterTextLayout(value, style, w, Int.MAX_VALUE, direction)
    }
    fun contentAt(scale: Float) = listOfNotNull(
        contentLayout(text.heading, 59f * scale, 816, ink, true, text.persianHeading)?.let { 0 to it },
        contentLayout(text.meaning, 42f * scale, 816, ink, false, true)?.let { 1 to it },
        contentLayout(text.example, 34f * scale, 735, ink, false, false)?.let { 2 to it }
    )
    fun contentHeight(layouts: List<Pair<Int, StaticLayout>>) = layouts.sumOf { (kind, layout) ->
        layout.height + if(kind == 2) 88 else 20
    }
    val available = 616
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
    // Keep the original paragraph boundaries and avoid clipping even with unusually many newlines.
    canvas.save()
    canvas.translate(0f, 836f)
    canvas.scale(1f, minOf(1f, available.toFloat() / contentHeight(layouts).coerceAtLeast(1)))
    var y = 0f
    for((section, layout) in layouts) {
        val example = section == 2
        if(example) {
            val end = y + layout.height + 78f
            panel(126f, y, 943f, end, 26f, 0xFFEDF1F7.toInt())
            panel(126f, y + 20f, 133f, end - 20f, 3f, 0xFF7288B0.toInt())
            label("مثال", 160f, y + 12f, 735, 27f, secondary, bold = true, rtl = true)
        }
        canvas.save()
        canvas.translate(if(example) 160f else 126f, y + if(example) 50f else 0f)
        layout.draw(canvas)
        canvas.restore()
        y += layout.height + if(example) 88 else 20
    }
    canvas.restore()
    label("ری‌دنس · Reedance", 76f, 1579f, 928, 47f, accent, bold = true, center = true)
    label("آموزش زبان با آهنگ‌های معروف", 76f, 1644f, 928, 36f, accent, rtl = true, center = true)
    return bitmap
}
