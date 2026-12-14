package com.hydro.reedance.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import com.hydro.reedance.R
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Widget text in the app font. Launchers inflate widgets with a restricted context, and a TextView there ignores
 * app font resources (@font), so every text of the widget is drawn here with Estedad (Manrope for Cyrillic, the
 * system font for Korean and IPA, as in the app) into a bitmap shown by an ImageView. Emoji fall back to the
 * system emoji font. One instance per render: identical requests share one bitmap.
 */
internal class WidgetText(context: Context) {
    enum class Weight { Regular, Bold, Black }

    private val resources = context.resources
    private val metrics = resources.displayMetrics
    private val regular: Typeface by lazy { face(R.font.estedad, Typeface.DEFAULT) }
    private val bold: Typeface by lazy { face(R.font.estedad_bold, Typeface.DEFAULT_BOLD) }
    private val black: Typeface by lazy { face(R.font.estedad_black, Typeface.DEFAULT_BOLD) }
    private val cyrillic: Typeface by lazy { face(R.font.manrope_bold, Typeface.DEFAULT_BOLD) }
    private val cache = HashMap<String, Bitmap>()

    private fun face(id: Int, fallback: Typeface): Typeface = try { resources.getFont(id) } catch(_: Exception) { fallback }

    fun px(dp: Float): Int = (dp * metrics.density).roundToInt()
    fun dp(px: Int): Float = px / metrics.density
    private fun sp(value: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, metrics)

    fun typeface(weight: Weight): Typeface = when(weight) { Weight.Regular -> regular; Weight.Bold -> bold; Weight.Black -> black }

    /** The face for a word of the song language: the app's per-language choice (see targetFontFor in Theme.kt). */
    fun wordTypeface(language: String, text: String): Typeface = when {
        language == "ru" -> cyrillic
        language == "ko" || hasIpa(text) -> Typeface.DEFAULT_BOLD
        else -> bold
    }

    /** IPA symbols Estedad lacks: such a transcription is drawn entirely in the system font. */
    fun hasIpa(text: String): Boolean = text.any { it in '\u0250'..'\u02FF' || it in '\u1D00'..'\u1DBF' || it == 'θ' }

    /**
     * [text] in [face] at [sizeSp]. [widthDp]: the bitmap width, lines wrap and the last one ellipsizes inside it
     * (null: as wide as the text). [heightDp]: a fixed height with the text centred vertically (null: as high as its
     * lines). [center]: centre each line, otherwise lines start at the text's own reading start.
     */
    fun bitmap(text: CharSequence, sizeSp: Float, color: Int, face: Typeface = bold, widthDp: Float? = null, heightDp: Float? = null,
        maxLines: Int = 1, center: Boolean = true, lineSpacing: Float = 1f): Bitmap {
        val key = listOf(text.toString(), (text as? Spanned)?.let { s -> s.getSpans(0, s.length, Any::class.java).size } ?: 0,
            sizeSp, color, System.identityHashCode(face), widthDp, heightDp, maxLines, center, lineSpacing).joinToString("\u0001")
        return cache.getOrPut(key) { draw(text, sizeSp, color, face, widthDp, heightDp, maxLines, center, lineSpacing) }
    }

    private fun draw(text: CharSequence, sizeSp: Float, color: Int, face: Typeface, widthDp: Float?, heightDp: Float?,
        maxLines: Int, center: Boolean, lineSpacing: Float): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = face; textSize = sp(sizeSp); this.color = color
        }
        val limit = widthDp?.let { max(1, px(it)) }
        val natural = ceil(Layout.getDesiredWidth(text, paint)).toInt() + 2
        val width = limit ?: max(1, natural)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(if(center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            // Any Persian letter: RTL, also when the meaning opens with an English word (the app-wide rule).
            .setTextDirection(TextDirectionHeuristics.ANYRTL_LTR)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(0f, lineSpacing)
            .setIncludePad(true)
            .build()
        val height = heightDp?.let { max(1, px(it)) } ?: max(1, layout.height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(0f, ((height - layout.height) / 2f).coerceAtLeast(0f))
        layout.draw(canvas)
        return bitmap
    }

    /** A Leitner box: its count on top (black), the box name under it (regular, smaller). */
    fun boxLabel(count: Int, name: String, persian: Boolean = false): CharSequence = SpannableStringBuilder().apply {
        append(if(persian) com.hydro.reedance.domain.PersianDigits.all(count.toString()) else count.toString(), FontSpan(black), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        append("\n")
        val start = length
        append(name)
        setSpan(RelativeSizeSpan(.62f), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(FontSpan(regular), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Sets a typeface on a run of text (drawn locally, never parcelled, so a Typeface object is fine). */
    private class FontSpan(private val face: Typeface): MetricAffectingSpan() {
        override fun updateMeasureState(paint: TextPaint) { paint.typeface = face }
        override fun updateDrawState(paint: TextPaint) { paint.typeface = face }
    }
}
