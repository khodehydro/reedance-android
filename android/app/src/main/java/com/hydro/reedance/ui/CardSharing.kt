package com.hydro.reedance.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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

internal data class ShareCardText(val heading: String, val meaning: String, val example: String)

internal fun shareCardText(card: JsonObject, type: String): ShareCardText {
    val grammar = type == "grammar"
    val rawExample = card.get("example")
    return ShareCardText(
        if(grammar) card.tr("title", true) else card.s(if(type == "vocabulary") "lemma" else "text"),
        if(grammar) card.tr("takeaway", true).ifBlank { card.tr("body", true).ifBlank { card.tr("tip", true) } }
        else card.tr("translation", true),
        when {
            rawExample?.isJsonObject == true -> rawExample.asJsonObject.s("text")
            rawExample?.isJsonPrimitive == true && rawExample.asJsonPrimitive.isString -> rawExample.asString
            else -> ""
        }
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
    PosterPalette("زغالی", "Charcoal", 0xFF232936.toInt(), 0xFFCAD6F9.toInt())
)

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
        val bitmap = try { songShortcutArtwork(app, id, model.songCoverPath(id, lesson), url) }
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
                Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    posterPalettes.forEachIndexed { i, choice ->
                        val label = tr(choice.fa, choice.en)
                        Box(Modifier.size(40.dp).clip(CircleShape).selectable(i == index, enabled = !busy, role = Role.RadioButton) { index = i }
                            .semantics { contentDescription = label }
                            .then(if(i == index) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                            .padding(5.dp).background(Color(choice.color), CircleShape))
                    }
                }
                if(error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                PressButton({ share(true) }, Modifier.fillMaxWidth(), enabled = canExport) {
                    if(busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Text(tr("استوری اینستاگرام", "Instagram Story"))
                }
                PressOutlinedButton({ share(false) }, Modifier.fillMaxWidth(), enabled = canExport) { Text(tr("سایر برنامه‌ها", "Other apps")) }
                PressTextButton(close, enabled = !busy) { Text(tr("لغو", "Cancel")) }
            }
        }
    }
}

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
    val ink = 0xFF19212D.toInt()
    val secondary = 0xFF526174.toInt()
    fun label(value: String, x: Float, y: Float, w: Int, size: Float, color: Int,
        maxLines: Int = 1, bold: Boolean = false, rtl: Boolean = false, center: Boolean = false): Int {
        if(value.isBlank()) return 0
        val style = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color
            typeface = Typeface.create("sans-serif", if(bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val layout = StaticLayout.Builder.obtain(value, 0, value.length, style, w)
            .setTextDirection(if(rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setAlignment(if(center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setEllipsize(TextUtils.TruncateAt.END).setMaxLines(maxLines).build()
        canvas.save(); canvas.translate(x, y); layout.draw(canvas); canvas.restore()
        return layout.height
    }
    panel(68f, 296f, 1012f, 1508f, 60f, 0xFFFDFEFF.toInt())
    panel(126f, 354f, 260f, 488f, 32f, 0xFFE2EAF4.toInt())
    if(cover != null) {
        canvas.save()
        canvas.clipPath(android.graphics.Path().apply { addRoundRect(RectF(126f, 354f, 260f, 488f), 32f, 32f, android.graphics.Path.Direction.CW) })
        canvas.drawBitmap(cover, null, RectF(126f, 354f, 260f, 488f), paint)
        canvas.restore()
    } else label("♫", 126f, 384f, 134, 52f, secondary, center = true)
    label(title, 287f, 361f, 540, 43f, ink, bold = true)
    label(artist, 287f, 421f, 540, 34f, secondary)
    if(flag != 0) ContextCompat.getDrawable(context, flag)?.apply { setBounds(866, 377, 938, 449); draw(canvas) }
    panel(126f, 534f, 954f, 537f, 1f, 0xFFE4E9F1.toInt())
    label(kind, 126f, 586f, 828, 33f, secondary, rtl = true)
    val headingBottom = 662f + label(text.heading, 126f, 662f, 828, 57f, ink, 3, bold = true)
    label(text.meaning, 126f, headingBottom + 26, 828, 41f, ink, 3, rtl = true)
    if(text.example.isNotBlank()) {
        panel(126f, 1190f, 954f, 1448f, 28f, 0xFFEDF2FA.toInt())
        label(text.example, 155f, 1222f, 770, 35f, secondary, 3)
    }
    label("ری‌دنس · Reedance", 68f, 1600f, 944, 48f, palette.accent, bold = true, center = true)
    label("آموزش زبان با آهنگ‌های معروف", 68f, 1680f, 944, 39f, palette.accent, rtl = true, center = true)
    return bitmap
}
