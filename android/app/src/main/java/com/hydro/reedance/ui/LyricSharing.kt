package com.hydro.reedance.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.res.ResourcesCompat
import com.google.gson.JsonObject
import com.hydro.reedance.R
import com.hydro.reedance.data.AppModel
import com.hydro.reedance.data.s
import com.hydro.reedance.data.tr
import com.hydro.reedance.domain.BidiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a shared lyric image shows: the line, its Persian meaning, and the song it comes from. */
internal data class LyricShareText(val lyric: String, val meaning: String, val artist: String, val title: String)

internal fun lyricShareText(line: JsonObject, artist: String, title: String): LyricShareText =
    LyricShareText(line.s("text").trim(), BidiText.anchorLatin(line.tr("translation", true).trim()), artist.trim(), title.trim())

/** The registered artist photo (assets/artists.json) for a song's `artist`, matched like Explore groups artists. */
internal fun artistImageUrl(registry: List<JsonObject>, artist: String): String =
    registry.firstOrNull { artistKey(it.s("name")) == artistKey(artist) }?.s("imageUrl").orEmpty()

/** Share sheet for one lyric line: a square (1:1) preview, then Instagram Story or the system share sheet. */
@Composable internal fun LyricShareDialog(model: AppModel, lesson: JsonObject, song: JsonObject, line: JsonObject, close: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val registry by model.artists.collectAsState()
    val id = lesson.s("songId")
    val title = song.s("title").ifBlank { lesson.s("title") }
    val artist = song.s("artist").ifBlank { lesson.s("artist") }
    val coverUrl = song.s("coverUrl")
    val artistUrl = remember(registry, artist) { artistImageUrl(registry, artist) }
    val text = remember(line, artist, title) { lyricShareText(line, artist, title) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val unavailable = tr("اینستاگرام در دسترس نیست. از «سایر برنامه‌ها» استفاده کنید.", "Instagram is unavailable. Try Other apps.")
    val failed = tr("اشتراک‌گذاری تصویر انجام نشد.", "Could not share the image.")
    // Song cover (top half) and artist photo (footer); the photo falls back to the cover, then to an initial.
    val images by produceState<Triple<Boolean, Bitmap?, Bitmap?>>(Triple(false, null, null), lesson, coverUrl, artistUrl) {
        val cover = try { songShortcutArtwork(app, id, model.songCoverPath(id, lesson), coverUrl, size = 1080) }
            catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
        val photo = try { remoteCover(app, artistUrl) }
            catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { null }
        value = Triple(true, cover, photo)
    }
    val cover = images.second
    val photo = images.third ?: cover
    val canExport = images.first && !busy
    val preview by produceState<Bitmap?>(null, images, text) {
        if(images.first) value = withContext(Dispatchers.Default) { drawLyricPoster(app, 540, cover, photo, text) }
    }
    fun share(instagram: Boolean) {
        if(!canExport) return
        busy = true
        error = ""
        scope.launch {
            try {
                shareRenderedImage(context, instagram) { drawLyricPoster(app, 1080, cover, photo, text) }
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
                Text(tr("اشتراک‌گذاری خط", "Share line"), style = MaterialTheme.typography.titleLarge)
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                    preview?.let { Image(it.asImageBitmap(), tr("پیش‌نمایش تصویر خط", "Line image preview"), Modifier.fillMaxSize()) }
                        ?: CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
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

/** Fixed geometry of the square lyric image, in its 1080 × 1080 design space. */
internal object LyricPoster {
    const val Size = 1080f
    const val Seam = 540f              // top half: song cover; bottom half: content and footer
    const val Side = 96f               // text margin of the bottom half
    const val Logo = 112f              // app icon, a rounded square on the seam
    const val LogoRadius = 28f
    const val Brand = "REEDANCE"
    const val BrandTop = Seam + Logo / 2f + 22f
    const val Avatar = 68f
    const val FooterBottom = Size - 40f
    const val ContentTop = BrandTop + 58f
    const val ContentBottom = FooterBottom - Avatar - 26f
}

/**
 * The 1:1 lyric image, like an editorial feature card: the song cover fills the top half; the bottom half is white
 * with the app icon (rounded square) on the seam, the tracked "REEDANCE" label, the lyric in bold, its Persian
 * meaning below, and a footer with the artist's round photo and name beside the song title. All text is Estedad.
 */
internal fun drawLyricPoster(context: Context, width: Int, cover: Bitmap?, artistPhoto: Bitmap?, text: LyricShareText): Bitmap {
    val p = LyricPoster
    val bitmap = Bitmap.createBitmap(width, width, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(width / p.Size, width / p.Size)
    canvas.drawColor(0xFFFFFFFF.toInt())
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val brandBlue = Blue.toArgb()
    val ink = 0xFF111418.toInt()
    val secondary = 0xFF4A5261.toInt()
    val muted = 0xFF7C8494.toInt()
    val regular = withCyrillicFallback(context, R.font.estedad, R.font.manrope) ?: checkNotNull(ResourcesCompat.getFont(context, R.font.estedad))
    val boldFace = withCyrillicFallback(context, R.font.estedad_bold, R.font.manrope_bold) ?: checkNotNull(ResourcesCompat.getFont(context, R.font.estedad_bold))

    // Top half: the cover, centre-cropped to 2:1, with a soft shade at its foot so the seam reads cleanly.
    val top = RectF(0f, 0f, p.Size, p.Seam)
    if(cover != null) {
        val side = minOf(cover.width, cover.height)
        val cropHeight = side / 2
        val left = (cover.width - side) / 2
        val cropTop = (cover.height - cropHeight) / 2
        canvas.drawBitmap(cover, Rect(left, cropTop, left + side, cropTop + cropHeight), top, paint)
    } else {
        paint.shader = LinearGradient(0f, 0f, p.Size, p.Seam, brandBlue, 0xFF0A2EFE.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(top, paint)
        paint.shader = null
    }
    paint.shader = LinearGradient(0f, p.Seam - 120f, 0f, p.Seam, 0x00000000, 0x33000000, Shader.TileMode.CLAMP)
    canvas.drawRect(0f, p.Seam - 120f, p.Size, p.Seam, paint)
    paint.shader = null

    // App icon on the seam: a rounded square with a white rim and a soft shadow.
    val logoRect = RectF(p.Size / 2f - p.Logo / 2f, p.Seam - p.Logo / 2f, p.Size / 2f + p.Logo / 2f, p.Seam + p.Logo / 2f)
    paint.color = 0x22000000
    canvas.drawRoundRect(RectF(logoRect.left - 8f, logoRect.top - 4f, logoRect.right + 8f, logoRect.bottom + 14f), p.LogoRadius + 8f, p.LogoRadius + 8f, paint)
    paint.color = 0xFFFFFFFF.toInt()
    canvas.drawRoundRect(RectF(logoRect.left - 8f, logoRect.top - 8f, logoRect.right + 8f, logoRect.bottom + 8f), p.LogoRadius + 8f, p.LogoRadius + 8f, paint)
    BitmapFactory.decodeResource(context.resources, R.drawable.reedance_logo)?.let { logo ->
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(logoRect, p.LogoRadius, p.LogoRadius, Path.Direction.CW) })
        canvas.drawBitmap(logo, null, logoRect, paint)
        canvas.restore()
        logo.recycle()
    }

    fun style(size: Float, color: Int, face: Typeface) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; this.color = color; typeface = face
    }
    val contentWidth = (p.Size - 2 * p.Side).toInt()

    // Tracked brand label above the lyric (the "section" line of the reference card).
    val brand = style(30f, brandBlue, boldFace).apply { letterSpacing = .24f }
    posterTextLayout(p.Brand, brand, contentWidth, 1, PosterTextDirection.SOURCE, centered = true).let { layout ->
        canvas.save(); canvas.translate(p.Side, p.BrandTop); layout.draw(canvas); canvas.restore()
    }

    // Lyric (bold, its own direction) and its Persian meaning (RTL), shrunk together until they fit the body.
    fun body(scale: Float): List<StaticLayout> = listOfNotNull(
        text.lyric.takeIf { it.isNotBlank() }?.let {
            posterTextLayout(it, style(60f * scale, ink, boldFace), contentWidth, 4, PosterTextDirection.SOURCE, centered = true)
        },
        text.meaning.takeIf { it.isNotBlank() }?.let {
            posterTextLayout(it, style(38f * scale, secondary, regular), contentWidth, 3, PosterTextDirection.PERSIAN, centered = true)
        }
    )
    val gap = 22f
    fun height(layouts: List<StaticLayout>) = layouts.sumOf { it.height } + gap * (layouts.size - 1).coerceAtLeast(0)
    val available = p.ContentBottom - p.ContentTop
    var layouts = body(1f)
    if(height(layouts) > available) {
        var low = .45f
        var high = 1f
        layouts = body(low)
        repeat(8) {
            val middle = (low + high) / 2f
            val candidate = body(middle)
            if(height(candidate) <= available) { low = middle; layouts = candidate } else high = middle
        }
    }
    var y = p.ContentTop + maxOf(0f, (available - height(layouts)) / 2f)
    for(layout in layouts) {
        canvas.save(); canvas.translate(p.Side, y); layout.draw(canvas); canvas.restore()
        y += layout.height + gap
    }

    // Footer: round artist photo + name, a hairline, then the song title — centred as one row.
    val nameStyle = style(30f, ink, boldFace)
    val titleStyle = style(28f, muted, regular)
    val name = TextUtils.ellipsize(text.artist, nameStyle, 330f, TextUtils.TruncateAt.END).toString()
    val song = TextUtils.ellipsize(text.title, titleStyle, 330f, TextUtils.TruncateAt.END).toString()
    val photoGap = 20f
    val divider = if(song.isBlank()) 0f else 52f
    val rowWidth = p.Avatar + photoGap + nameStyle.measureText(name) + divider + titleStyle.measureText(song)
    var x = (p.Size - rowWidth) / 2f
    val avatarTop = p.FooterBottom - p.Avatar
    val middle = avatarTop + p.Avatar / 2f
    val avatar = RectF(x, avatarTop, x + p.Avatar, p.FooterBottom)
    if(artistPhoto != null) {
        val side = minOf(artistPhoto.width, artistPhoto.height)
        val left = (artistPhoto.width - side) / 2
        val photoTop = (artistPhoto.height - side) / 2
        canvas.save()
        canvas.clipPath(Path().apply { addOval(avatar, Path.Direction.CW) })
        canvas.drawBitmap(artistPhoto, Rect(left, photoTop, left + side, photoTop + side), avatar, paint)
        canvas.restore()
    } else {
        paint.color = brandBlue
        canvas.drawOval(avatar, paint)
        val initial = text.artist.trim().take(1).uppercase()
        val letter = style(32f, 0xFFFFFFFF.toInt(), boldFace).apply { textAlign = Paint.Align.CENTER }
        canvas.drawText(initial, avatar.centerX(), middle - (letter.ascent() + letter.descent()) / 2f, letter)
    }
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2f
    paint.color = 0x1A000000
    canvas.drawOval(avatar, paint)
    paint.style = Paint.Style.FILL
    x += p.Avatar + photoGap
    fun drawInline(value: String, textPaint: TextPaint) {
        canvas.drawText(value, x, middle - (textPaint.ascent() + textPaint.descent()) / 2f, textPaint)
        x += textPaint.measureText(value)
    }
    drawInline(name, nameStyle)
    if(song.isNotBlank()) {
        paint.color = 0xFFDADDE3.toInt()
        canvas.drawRect(x + divider / 2f - 1f, middle - 20f, x + divider / 2f + 1f, middle + 20f, paint)
        x += divider
        drawInline(song, titleStyle)
    }
    return bitmap
}
