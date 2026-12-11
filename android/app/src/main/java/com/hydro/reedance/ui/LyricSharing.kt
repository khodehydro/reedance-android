package com.hydro.reedance.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

/** Share sheet for one lyric line: a story-sized (9:16) preview, its colour choices, then Instagram Story or the share sheet. */
@OptIn(ExperimentalLayoutApi::class)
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
    var index by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val unavailable = tr("اینستاگرام در دسترس نیست. از «سایر برنامه‌ها» استفاده کنید.", "Instagram is unavailable. Try Other apps.")
    val failed = tr("اشتراک‌گذاری تصویر انجام نشد.", "Could not share the image.")
    // Song cover (top half of the card) and artist photo (footer); the photo falls back to the cover, then to an initial.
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
    val palette = posterPalettes[index]
    val preview by produceState<Bitmap?>(null, images, text, palette) {
        // Preview and export use the same drawing code and aspect ratio.
        if(images.first) value = withContext(Dispatchers.Default) { drawLyricPoster(app, 360, palette, cover, photo, text) }
    }
    fun share(instagram: Boolean) {
        if(!canExport) return
        busy = true
        error = ""
        scope.launch {
            try {
                shareRenderedImage(context, instagram) { drawLyricPoster(app, 1080, palette, cover, photo, text) }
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
                Box(Modifier.width(171.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(12.dp))
                    .background(Color(palette.color)), contentAlignment = Alignment.Center) {
                    preview?.let { Image(it.asImageBitmap(), tr("پیش‌نمایش استوری خط", "Line story preview"), Modifier.fillMaxSize()) }
                        ?: CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
                // Each choice recolours the whole story: background, brand and call to action, card and its accents.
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

/** Fixed geometry of the lyric story, in its 1080 × 1920 design space; the card is a rounded square. */
internal object LyricPoster {
    const val Width = 1080f
    const val Height = 1920f
    const val Margin = 92f              // top and bottom edge of the story
    const val Brand = "REEDANCE"
    const val BrandSize = 50f
    const val CardLeft = 64f
    const val Card = 952f               // square: Width - 2 × CardLeft
    const val CardRadius = 64f
    const val Seam = Card / 2f          // top half of the card: song cover; bottom half: content and footer
    const val Side = 64f                // text margin inside the card
    const val Logo = 104f               // app icon, a rounded square on the seam
    const val LogoRadius = 26f
    const val Avatar = 68f
    const val FooterGap = 44f           // card bottom to the footer row's bottom
    const val LyricSize = 64f           // largest size; single line, shrinks to fit
    const val MeaningSize = 42f
    const val MinTextSize = 18f
    const val Tagline = "آموزش زبان با موسیقی"
    const val Download = "ری‌دنس را از بازار دانلود کنید"
    const val CapsuleHeight = 88f
}

/** Text size at which [value] fits one line of [width] (≤ [max]); shorter text keeps [max]. */
internal fun singleLineSize(value: String, paint: TextPaint, width: Float, max: Float, min: Float = LyricPoster.MinTextSize): Float {
    paint.textSize = max
    val measured = paint.measureText(value)
    return if(measured <= width || measured <= 0f) max else maxOf(min, max * width / measured * .98f)
}

/**
 * The lyric story (9:16), in the style of the grammar and word stories: the palette's background, the brand at the
 * top centre, then a rounded square card — song cover on its top half, the app icon (rounded square) on the seam,
 * the lyric and its Persian meaning each on one line (shrinking instead of wrapping), and a footer with the
 * artist's round photo and name beside the song title — and beneath it the tagline and a "get it on Bazaar"
 * capsule with the Bazaar and Reedance marks. Every text is Estedad; the palette recolours everything.
 */
internal fun drawLyricPoster(context: Context, width: Int, palette: PosterPalette, cover: Bitmap?, artistPhoto: Bitmap?,
    text: LyricShareText): Bitmap {
    val p = LyricPoster
    val bitmap = Bitmap.createBitmap(width, width * 16 / 9, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(width / p.Width, width / p.Width)
    canvas.drawColor(palette.color)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val accent = palette.accent
    val ink = 0xFF111418.toInt()
    val secondary = 0xFF4A5261.toInt()
    val muted = 0xFF7C8494.toInt()
    fun translucent(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)
    val regular = withCyrillicFallback(context, R.font.estedad, R.font.manrope) ?: checkNotNull(ResourcesCompat.getFont(context, R.font.estedad))
    val boldFace = withCyrillicFallback(context, R.font.estedad_bold, R.font.manrope_bold) ?: checkNotNull(ResourcesCompat.getFont(context, R.font.estedad_bold))
    fun style(size: Float, color: Int, face: Typeface) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; this.color = color; typeface = face
    }
    // Single-colour marks (Bazaar bag, Reedance mascot): the bitmap's alpha filled with [tint].
    fun tinted(id: Int, box: RectF, tint: Int) {
        val mark = BitmapFactory.decodeResource(context.resources, id) ?: return
        val scale = minOf(box.width() / mark.width, box.height() / mark.height)
        val w = mark.width * scale
        val h = mark.height * scale
        val target = RectF(box.centerX() - w / 2f, box.centerY() - h / 2f, box.centerX() + w / 2f, box.centerY() + h / 2f)
        canvas.drawBitmap(mark, null, target, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
        })
        mark.recycle()
    }
    fun centered(value: String, textPaint: TextPaint, centerX: Float, middle: Float) {
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(value, centerX, middle - (textPaint.ascent() + textPaint.descent()) / 2f, textPaint)
    }

    // Brand at the top centre.
    val brand = style(p.BrandSize, accent, boldFace).apply { letterSpacing = .3f }
    centered(p.Brand, brand, p.Width / 2f, p.Margin + 40f)
    val brandBottom = p.Margin + 80f

    // Call to action pinned to the bottom: the tagline, then the Bazaar capsule.
    val capsuleTop = p.Height - p.Margin - p.CapsuleHeight
    val taglineMiddle = capsuleTop - 52f
    centered(p.Tagline, style(36f, translucent(accent, 230), boldFace), p.Width / 2f, taglineMiddle)
    val ctaStyle = style(34f, accent, boldFace)
    val ctaWidth = ctaStyle.measureText(p.Download)
    val bazaarSize = 40f
    val mascotSize = 48f
    val gap = 16f
    val capsulePadding = 26f
    val capsuleWidth = capsulePadding * 2 + bazaarSize + mascotSize + gap * 2 + ctaWidth
    val capsuleLeft = p.Width / 2f - capsuleWidth / 2f
    val capsuleMiddle = capsuleTop + p.CapsuleHeight / 2f
    paint.color = translucent(accent, 34)
    canvas.drawRoundRect(capsuleLeft, capsuleTop, capsuleLeft + capsuleWidth, capsuleTop + p.CapsuleHeight, p.CapsuleHeight / 2f, p.CapsuleHeight / 2f, paint)
    val bazaarLeft = capsuleLeft + capsulePadding
    tinted(R.drawable.bazaar_icon, RectF(bazaarLeft, capsuleMiddle - bazaarSize / 2f, bazaarLeft + bazaarSize, capsuleMiddle + bazaarSize / 2f), accent)
    centered(p.Download, ctaStyle, bazaarLeft + bazaarSize + gap + ctaWidth / 2f, capsuleMiddle)
    val mascotLeft = capsuleLeft + capsuleWidth - capsulePadding - mascotSize
    tinted(R.drawable.reedance_mark_mono, RectF(mascotLeft, capsuleMiddle - mascotSize / 2f, mascotLeft + mascotSize, capsuleMiddle + mascotSize / 2f), accent)

    // The rounded square card, centred between the brand and the tagline, with a second sheet peeking out behind it.
    val spaceTop = brandBottom
    val spaceBottom = taglineMiddle - 40f
    val cardTop = spaceTop + (spaceBottom - spaceTop - p.Card) / 2f
    val card = RectF(p.CardLeft, cardTop, p.CardLeft + p.Card, cardTop + p.Card)
    paint.color = translucent(accent, 70)
    canvas.drawRoundRect(card.left + 72f, card.top + 44f, card.right + 52f, card.bottom - 44f, p.CardRadius, p.CardRadius, paint)
    paint.color = palette.card
    canvas.drawRoundRect(card, p.CardRadius, p.CardRadius, paint)

    canvas.save()
    canvas.translate(card.left, card.top)
    // Top half: the cover, centre-cropped to 2:1 and clipped to the card's rounded top corners.
    val half = RectF(0f, 0f, p.Card, p.Seam)
    canvas.save()
    canvas.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, p.Card, p.Card), p.CardRadius, p.CardRadius, Path.Direction.CW) })
    if(cover != null) {
        val side = minOf(cover.width, cover.height)
        val cropHeight = side / 2
        val left = (cover.width - side) / 2
        val cropTop = (cover.height - cropHeight) / 2
        canvas.drawBitmap(cover, Rect(left, cropTop, left + side, cropTop + cropHeight), half, paint)
    } else {
        paint.shader = LinearGradient(0f, 0f, p.Card, p.Seam, palette.badge, accent, Shader.TileMode.CLAMP)
        canvas.drawRect(half, paint)
        paint.shader = null
    }
    paint.shader = LinearGradient(0f, p.Seam - 110f, 0f, p.Seam, 0x00000000, 0x33000000, Shader.TileMode.CLAMP)
    canvas.drawRect(0f, p.Seam - 110f, p.Card, p.Seam, paint)
    paint.shader = null
    canvas.restore()

    // App icon on the seam: a rounded square with a rim in the card colour and a soft shadow.
    val logo = RectF(p.Card / 2f - p.Logo / 2f, p.Seam - p.Logo / 2f, p.Card / 2f + p.Logo / 2f, p.Seam + p.Logo / 2f)
    paint.color = 0x22000000
    canvas.drawRoundRect(RectF(logo.left - 8f, logo.top - 4f, logo.right + 8f, logo.bottom + 14f), p.LogoRadius + 8f, p.LogoRadius + 8f, paint)
    paint.color = palette.card
    canvas.drawRoundRect(RectF(logo.left - 8f, logo.top - 8f, logo.right + 8f, logo.bottom + 8f), p.LogoRadius + 8f, p.LogoRadius + 8f, paint)
    BitmapFactory.decodeResource(context.resources, R.drawable.reedance_logo)?.let { icon ->
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(logo, p.LogoRadius, p.LogoRadius, Path.Direction.CW) })
        canvas.drawBitmap(icon, null, logo, paint)
        canvas.restore()
        icon.recycle()
    }

    // Lyric and Persian meaning: one line each; a long line gets a smaller size instead of wrapping.
    val contentWidth = p.Card - 2 * p.Side
    val lyricStyle = style(p.LyricSize, ink, boldFace)
    lyricStyle.textSize = singleLineSize(text.lyric, lyricStyle, contentWidth, p.LyricSize)
    val meaningStyle = style(p.MeaningSize, secondary, regular)
    meaningStyle.textSize = singleLineSize(text.meaning, meaningStyle, contentWidth, p.MeaningSize)
    val lyricLine = posterTextLayout(text.lyric, lyricStyle, contentWidth.toInt(), 1, PosterTextDirection.SOURCE, centered = true)
    val meaningLine = text.meaning.takeIf { it.isNotBlank() }?.let {
        posterTextLayout(it, meaningStyle, contentWidth.toInt(), 1, PosterTextDirection.PERSIAN, centered = true)
    }
    val footerBottom = p.Card - p.FooterGap
    val avatarTop = footerBottom - p.Avatar
    val bodyTop = logo.bottom + 8f
    val bodyBottom = avatarTop - 8f
    val between = 18f
    val bodyHeight = lyricLine.height + (meaningLine?.let { it.height + between } ?: 0f)
    var y = bodyTop + maxOf(0f, (bodyBottom - bodyTop - bodyHeight) / 2f)
    canvas.save(); canvas.translate(p.Side, y); lyricLine.draw(canvas); canvas.restore()
    y += lyricLine.height + between
    meaningLine?.let { canvas.save(); canvas.translate(p.Side, y); it.draw(canvas); canvas.restore() }

    // Footer: round artist photo + name, a hairline, then the song title — centred as one row.
    val nameStyle = style(30f, ink, boldFace)
    val titleStyle = style(28f, muted, regular)
    val name = TextUtils.ellipsize(text.artist, nameStyle, 320f, TextUtils.TruncateAt.END).toString()
    val songTitle = TextUtils.ellipsize(text.title, titleStyle, 320f, TextUtils.TruncateAt.END).toString()
    val photoGap = 20f
    val divider = if(songTitle.isBlank()) 0f else 52f
    val rowWidth = p.Avatar + photoGap + nameStyle.measureText(name) + divider + titleStyle.measureText(songTitle)
    var x = (p.Card - rowWidth) / 2f
    val middle = avatarTop + p.Avatar / 2f
    val avatar = RectF(x, avatarTop, x + p.Avatar, footerBottom)
    if(artistPhoto != null) {
        val side = minOf(artistPhoto.width, artistPhoto.height)
        val left = (artistPhoto.width - side) / 2
        val photoTop = (artistPhoto.height - side) / 2
        canvas.save()
        canvas.clipPath(Path().apply { addOval(avatar, Path.Direction.CW) })
        canvas.drawBitmap(artistPhoto, Rect(left, photoTop, left + side, photoTop + side), avatar, paint)
        canvas.restore()
    } else {
        paint.color = palette.badge
        canvas.drawOval(avatar, paint)
        centered(text.artist.trim().take(1).uppercase(), style(32f, 0xFFFFFFFF.toInt(), boldFace), avatar.centerX(), middle)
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
    if(songTitle.isNotBlank()) {
        paint.color = translucent(ink, 40)
        canvas.drawRect(x + divider / 2f - 1f, middle - 20f, x + divider / 2f + 1f, middle + 20f, paint)
        x += divider
        drawInline(songTitle, titleStyle)
    }
    canvas.restore()
    return bitmap
}
