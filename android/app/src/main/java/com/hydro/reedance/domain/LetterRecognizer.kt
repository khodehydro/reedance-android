package com.hydro.reedance.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Offline handwriting recognizer for one Latin letter (a–z, written lower- or upper-case).
 *
 * It is the $P point-cloud recognizer (Vatavu, Anthony & Wobbrock, 2012): a letter is resampled into a cloud of
 * [CLOUD_SIZE] points, scaled and centred, then compared with hand-made templates. Stroke order, direction and
 * stroke count do not matter (an "a" in one stroke or two is the same cloud). Everything runs on the device —
 * no model download or Google service, so it also works where those are unreachable.
 *
 * Spelling practice already knows which letter is expected, so it asks [accepts] rather than trusting the first
 * guess: the expected letter only needs to be among the closest few, which forgives untidy finger writing while
 * still rejecting a clearly different letter.
 *
 * Handwriting varies a lot, so besides print shapes the templates include handwritten/cursive forms (the
 * "fish" a — α, looped l/e/f/g/y, tails), every template is also used slanted right and left, and letters that
 * end on the baseline also get a joining tail ([LetterTemplates.variants]). On top of that, the learner's own
 * accepted or taught letters become personal templates ([rank] `personal`), so the board adapts to their hand.
 */
internal object LetterRecognizer {
    const val CLOUD_SIZE = 32

    /** One touch point; [stroke] numbers the finger-down … finger-up runs. */
    data class Point(val x: Float, val y: Float, val stroke: Int)

    data class Match(val letter: Char, val distance: Float)

    private class Template(val letter: Char, cloud: List<Point>) {
        val xs = FloatArray(cloud.size) { cloud[it].x }
        val ys = FloatArray(cloud.size) { cloud[it].y }
    }

    private val templates: List<Template> by lazy {
        LetterTemplates.variants().mapNotNull { (letter, strokes) ->
            normalize(strokes.withIndex().flatMap { (index, stroke) -> stroke.map { Point(it.first, it.second, index) } })
                ?.let { Template(letter, it) }
        }
    }

    /** Builds the templates ahead of the first letter (call off the main thread). */
    fun warmUp() { templates.size }

    /** Letters the templates cover (what a spelling blank may hide). */
    val alphabet: Set<Char> = ('a'..'z').toSet()

    /**
     * Best distance per letter, closest first. Empty when there is no usable ink. [personal] adds the learner's
     * own letters (clouds from [learn]) to the built-in templates.
     */
    fun rank(points: List<Point>, personal: Map<Char, List<List<Point>>> = emptyMap()): List<Match> {
        val cloud = normalize(points) ?: return emptyList()
        val input = Template(' ', cloud)
        val best = HashMap<Char, Float>()
        var overall = Float.MAX_VALUE
        // Personal letters first: they are usually the closest, which makes early abandoning effective.
        val candidates = personal.flatMap { (letter, clouds) -> clouds.filter { it.size == cloud.size }.map { Template(letter.lowercaseChar(), it) } } + templates
        for(template in candidates) {
            // A letter far behind the best can never be accepted, so its exact distance is not needed.
            val limit = minOf(best[template.letter] ?: Float.MAX_VALUE, if(overall == Float.MAX_VALUE) Float.MAX_VALUE else overall * ABANDON + TIE)
            val distance = cloudDistance(input, template, limit)
            if(distance < (best[template.letter] ?: Float.MAX_VALUE)) best[template.letter] = distance
            if(distance < overall) overall = distance
        }
        return best.map { Match(it.key, it.value) }.sortedBy { it.distance }
    }

    /** The ink as a personal template cloud, or null when there is nothing usable. */
    fun learn(points: List<Point>): List<Point>? = normalize(points)

    /** Compact text form of a template cloud (for preferences). */
    fun encodeCloud(cloud: List<Point>): String =
        cloud.joinToString(";") { "%.4f,%.4f,%d".format(java.util.Locale.ROOT, it.x, it.y, it.stroke) }

    fun decodeCloud(text: String): List<Point>? = text.split(';').map { part ->
        val values = part.split(',')
        Point(values.getOrNull(0)?.toFloatOrNull() ?: return null, values.getOrNull(1)?.toFloatOrNull() ?: return null,
            values.getOrNull(2)?.toIntOrNull() ?: return null)
    }.takeIf { it.size == CLOUD_SIZE }

    /**
     * Whether the ink can be read as [expected]: it ranks within the closest [MAX_RANK] letters and is at most
     * [TOLERANCE] times the best distance. Case does not matter.
     */
    fun accepts(points: List<Point>, expected: Char, personal: Map<Char, List<List<Point>>> = emptyMap()): Boolean =
        acceptsRanking(rank(points, personal), expected)

    internal fun acceptsRanking(ranking: List<Match>, expected: Char): Boolean {
        val letter = expected.lowercaseChar()
        if(ranking.isEmpty()) return false
        val index = ranking.indexOfFirst { it.letter == letter }
        if(index < 0) return false
        if(index == 0) return true
        return index < MAX_RANK && ranking[index].distance <= ranking[0].distance * TOLERANCE + TIE // TIE: i ≡ l, o ≡ 0 …
    }

    private const val MAX_RANK = 3
    private const val TOLERANCE = 1.18f
    /** Distances above best × this are abandoned early (must stay ≥ [TOLERANCE]). */
    private const val ABANDON = 1.6f
    private const val TIE = .05f

    // ---- $P ----------------------------------------------------------------------------------------------

    /** Drops dots (an i/j dot is optional on a phone), resamples, scales to the unit box and centres. */
    internal fun normalize(raw: List<Point>): List<Point>? {
        if(raw.size < 2) return null
        val minX = raw.minOf { it.x }; val maxX = raw.maxOf { it.x }
        val minY = raw.minOf { it.y }; val maxY = raw.maxOf { it.y }
        val size = max(maxX - minX, maxY - minY)
        if(size <= 0f) return null
        val strokes = raw.groupBy { it.stroke }.values.filter { pathLength(it) > size * DOT_FRACTION }
        val points = strokes.withIndex().flatMap { (index, stroke) -> stroke.map { it.copy(stroke = index) } }
        if(points.size < 2) return null
        return translateToOrigin(scale(resample(points, CLOUD_SIZE)))
    }

    private const val DOT_FRACTION = .12f

    private fun pathLength(points: List<Point>): Float {
        var length = 0f
        for(i in 1 until points.size) if(points[i].stroke == points[i - 1].stroke) length += distance(points[i - 1], points[i])
        return length
    }

    private fun resample(input: List<Point>, n: Int): List<Point> {
        val interval = pathLength(input) / (n - 1)
        if(interval <= 0f) return List(n) { input[0] }
        val points = input.toMutableList()
        var accumulated = 0f
        val result = mutableListOf(points[0])
        var i = 1
        while(i < points.size) {
            if(points[i].stroke == points[i - 1].stroke) {
                val d = distance(points[i - 1], points[i])
                if(accumulated + d >= interval && d > 0f) {
                    val t = (interval - accumulated) / d
                    val q = Point(points[i - 1].x + t * (points[i].x - points[i - 1].x),
                        points[i - 1].y + t * (points[i].y - points[i - 1].y), points[i].stroke)
                    result += q
                    points.add(i, q)
                    accumulated = 0f
                } else accumulated += d
            }
            i++
        }
        while(result.size < n) result += points.last()
        return result.take(n)
    }

    private fun scale(points: List<Point>): List<Point> {
        val minX = points.minOf { it.x }; val maxX = points.maxOf { it.x }
        val minY = points.minOf { it.y }; val maxY = points.maxOf { it.y }
        val size = max(maxX - minX, maxY - minY).takeIf { it > 0f } ?: 1f
        return points.map { Point((it.x - minX) / size, (it.y - minY) / size, it.stroke) }
    }

    private fun translateToOrigin(points: List<Point>): List<Point> {
        val cx = points.sumOf { it.x.toDouble() }.toFloat() / points.size
        val cy = points.sumOf { it.y.toDouble() }.toFloat() / points.size
        return points.map { Point(it.x - cx, it.y - cy, it.stroke) }
    }

    /** $P cloud distance; stops early (returning a value ≥ [limit]) once it cannot beat [limit]. */
    private fun cloudDistance(a: Template, b: Template, limit: Float): Float {
        val n = a.xs.size
        val step = max(1, floor(n.toDouble().pow(1 - EPSILON)).toInt())
        var best = limit
        var start = 0
        while(start < n) {
            best = min(best, greedy(a, b, start, best))
            best = min(best, greedy(b, a, start, best))
            start += step
        }
        return best
    }

    private const val EPSILON = .5

    private fun greedy(a: Template, b: Template, start: Int, limit: Float): Float {
        val n = a.xs.size
        val matched = BooleanArray(n)
        var sum = 0f
        var i = start
        do {
            var index = -1
            var nearest = Float.MAX_VALUE
            val ax = a.xs[i]; val ay = a.ys[i]
            for(j in 0 until n) if(!matched[j]) {
                val dx = ax - b.xs[j]; val dy = ay - b.ys[j]
                val d = dx * dx + dy * dy
                if(d < nearest) { nearest = d; index = j }
            }
            matched[index] = true
            val weight = 1f - ((i - start + n) % n).toFloat() / n
            sum += weight * kotlin.math.sqrt(nearest)
            if(sum >= limit) return sum
            i = (i + 1) % n
        } while(i != start)
        return sum
    }

    private fun distance(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)
}

/**
 * Hand-drawn letter shapes in a box where y grows downwards: 0 = cap/ascender top, .4 = x-height,
 * 1 = baseline, 1.45 = descender. Each letter lists the common ways it is written; a stroke is a polyline.
 */
internal typealias LetterStroke = List<Pair<Float, Float>>

internal object LetterTemplates {

    private fun line(vararg xy: Float): LetterStroke = xy.toList().chunked(2).map { it[0] to it[1] }

    /** Elliptic arc from [from]° to [to]° (0° = right, 90° = down, as on screen). */
    private fun arc(cx: Float, cy: Float, rx: Float, ry: Float, from: Float, to: Float, steps: Int = 20): LetterStroke =
        (0..steps).map { step ->
            val angle = (from + (to - from) * step / steps) * PI.toFloat() / 180f
            (cx + rx * cos(angle)) to (cy + ry * sin(angle))
        }

    private fun circle(cx: Float, cy: Float, rx: Float, ry: Float) = arc(cx, cy, rx, ry, 0f, 360f, 28)

    /** Letters that usually end at the bottom right and get a joining tail in handwriting. */
    private const val TAILED = "acdehiklmnqtu"

    /**
     * Every template as drawn, slanted right (most handwriting) and slightly left, plus a version with a
     * joining tail for [TAILED] letters.
     */
    fun variants(): List<Pair<Char, List<LetterStroke>>> {
        val base = all + handwritten
        val tailed = base.filter { it.first in TAILED }.mapNotNull { (letter, strokes) -> withTail(strokes)?.let { letter to it } }
        return (base + tailed).flatMap { (letter, strokes) ->
            listOf(letter to strokes, letter to slant(strokes, .28f), letter to slant(strokes, -.14f))
        }
    }

    /** Shears around the baseline: positive leans the top to the right. */
    private fun slant(strokes: List<LetterStroke>, amount: Float) = strokes.map { stroke ->
        stroke.map { (x, y) -> (x + amount * (1f - y)) to y }
    }

    /** Adds a small upward flick to the right of the stroke end lowest on the baseline. */
    private fun withTail(strokes: List<LetterStroke>): List<LetterStroke>? {
        var bestStroke = -1; var atStart = false; var bestScore = Float.NEGATIVE_INFINITY
        strokes.forEachIndexed { index, stroke ->
            if(stroke.size < 2) return@forEachIndexed
            listOf(true to stroke.first(), false to stroke.last()).forEach { (start, point) ->
                val score = point.second * 2f + point.first
                if(point.second >= .85f && point.second <= 1.1f && score > bestScore) { bestScore = score; bestStroke = index; atStart = start }
            }
        }
        if(bestStroke < 0) return null
        val stroke = strokes[bestStroke].let { if(atStart) it.reversed() else it }
        val (x, y) = stroke.last()
        val tail = listOf((x + .06f) to (y + .04f), (x + .14f) to (y + .02f), (x + .22f) to (y - .08f))
        return strokes.mapIndexed { index, original -> if(index == bestStroke) stroke + tail else original }
    }

    /** Handwritten / cursive forms that differ from print. */
    val handwritten: List<Pair<Char, List<LetterStroke>>> = listOf(
        // the "fish" a (α): a loop whose two ends cross out to the right
        'a' to listOf(line(.92f, .38f) + arc(.42f, .7f, .3f, .28f, -20f, -340f) + line(.95f, 1.04f)),
        'a' to listOf(line(.88f, .45f) + arc(.45f, .7f, .3f, .26f, -10f, -350f) + line(.9f, .98f)),
        // a stem that bends into a tail without returning up (one stroke, bowl first)
        'a' to listOf(arc(.4f, .7f, .27f, .28f, -30f, -390f) + line(.66f, .58f, .7f, .9f, .82f, 1f)),
        'b' to listOf(line(.15f, .6f, .48f, .12f, .42f, 0f, .3f, .08f, .28f, 1f) + arc(.46f, .78f, .2f, .22f, 180f, 500f)),
        'd' to listOf(arc(.42f, .7f, .26f, .28f, -20f, -360f) + line(.68f, .6f, .72f, 0f, .7f, 1f, .85f, .95f)),
        'e' to listOf(line(.1f, .85f, .55f, .62f) + arc(.42f, .6f, .16f, .18f, -30f, -300f) + line(.6f, .95f, .82f, .9f)),
        'e' to listOf(line(.15f, .75f, .6f, .62f) + arc(.4f, .68f, .22f, .28f, -20f, -330f)),
        'f' to listOf(line(.2f, .62f, .55f, .12f, .48f, 0f, .38f, .1f, .36f, 1.4f, .26f, 1.35f, .3f, 1.12f, .62f, .62f)),
        'g' to listOf(arc(.4f, .68f, .26f, .26f, -10f, -360f) + line(.66f, .45f, .66f, 1.3f, .55f, 1.45f, .4f, 1.38f, .48f, 1.15f, .85f, .95f)),
        'h' to listOf(line(.1f, .6f, .45f, .12f, .38f, 0f, .27f, .1f, .25f, 1f) + arc(.47f, .66f, .22f, .22f, 180f, 360f) + line(.69f, .66f, .7f, 1f)),
        'k' to listOf(line(.1f, .6f, .45f, .12f, .38f, 0f, .27f, .1f, .25f, 1f), line(.25f, .72f, .55f, .45f, .65f, .55f, .4f, .7f, .7f, 1f)),
        'l' to listOf(line(.1f, 1f, .45f, .35f, .58f, .1f, .5f, 0f, .4f, .1f, .38f, .5f, .38f, .95f, .62f, .9f)),
        'm' to listOf(line(.05f, .55f, .12f, .45f, .12f, 1f) + arc(.28f, .62f, .16f, .2f, 180f, 360f) + line(.44f, .62f, .44f, 1f) +
            line(.44f, .62f) + arc(.6f, .62f, .16f, .2f, 180f, 360f) + line(.76f, .62f, .78f, 1f)),
        'n' to listOf(line(.08f, .55f, .18f, .45f, .18f, 1f) + arc(.42f, .64f, .24f, .22f, 180f, 360f) + line(.66f, .64f, .68f, 1f)),
        'o' to listOf(arc(.45f, .7f, .28f, .28f, -90f, -450f) + line(.6f, .45f, .85f, .48f)),
        'p' to listOf(line(.1f, .55f, .22f, .42f, .22f, 1.45f), arc(.46f, .7f, .25f, .28f, 180f, 520f)),
        'q' to listOf(circle(.42f, .7f, .26f, .28f), line(.68f, .42f, .68f, 1.4f, .8f, 1.3f, .9f, 1.2f)),
        'r' to listOf(line(.1f, .95f, .25f, .42f, .4f, .5f, .52f, .44f, .55f, .95f)),
        'r' to listOf(line(.2f, .4f, .22f, 1f), line(.22f, .7f) + arc(.42f, .65f, .2f, .2f, 180f, 330f)),
        's' to listOf(line(.1f, .95f, .45f, .4f, .62f, .72f, .5f, .95f, .3f, .9f)),
        't' to listOf(line(.38f, .05f, .4f, .95f, .55f, 1f, .7f, .9f), line(.15f, .4f, .7f, .38f)),
        'u' to listOf(line(.08f, .5f, .2f, .42f, .2f, .78f) + arc(.4f, .78f, .2f, .22f, 180f, 0f) + line(.6f, .78f, .6f, .42f, .62f, 1f, .78f, .92f)),
        'v' to listOf(line(.1f, .5f, .18f, .4f, .45f, 1f, .7f, .42f, .85f, .45f)),
        'w' to listOf(line(.05f, .45f, .22f, 1f, .42f, .5f, .6f, 1f, .78f, .42f, .9f, .45f)),
        'x' to listOf(arc(.25f, .7f, .2f, .3f, -90f, 90f), arc(.68f, .7f, .2f, .3f, 270f, 90f)),
        'y' to listOf(line(.15f, .45f, .2f, .78f) + arc(.4f, .78f, .2f, .2f, 180f, 0f) + line(.6f, .78f, .6f, .42f, .6f, 1.3f, .5f, 1.45f,
            .35f, 1.38f, .45f, 1.15f, .8f, .95f)),
        'j' to listOf(line(.55f, .42f, .55f, 1.3f, .45f, 1.45f, .3f, 1.38f, .4f, 1.15f, .75f, .95f)),
        'z' to listOf(line(.15f, .45f, .7f, .45f, .2f, .95f, .55f, .95f, .65f, 1.2f, .5f, 1.45f, .35f, 1.3f)),
        'c' to listOf(line(.75f, .5f, .7f, .45f) + arc(.45f, .7f, .28f, .28f, -50f, -300f) + line(.8f, .9f)),
        'i' to listOf(line(.2f, .55f, .4f, .4f, .4f, 1f, .6f, .9f)),
    )

    val all: List<Pair<Char, List<LetterStroke>>> = listOf(
        // ---- lower case ----
        'a' to listOf(circle(.4f, .7f, .28f, .3f), line(.68f, .42f, .68f, 1f)),
        'a' to listOf(arc(.4f, .7f, .28f, .3f, -20f, -360f) + line(.68f, .4f, .68f, 1f)),
        'a' to listOf(arc(.42f, .55f, .25f, .15f, 200f, 360f), line(.67f, .55f, .67f, 1f), circle(.42f, .82f, .25f, .18f)),
        'b' to listOf(line(.2f, 0f, .2f, 1f), circle(.46f, .7f, .26f, .3f)),
        'b' to listOf(line(.2f, 0f, .2f, 1f) + arc(.46f, .7f, .26f, .3f, 180f, 540f)),
        'c' to listOf(arc(.48f, .7f, .3f, .3f, -40f, -320f)),
        'd' to listOf(circle(.44f, .7f, .26f, .3f), line(.7f, 0f, .7f, 1f)),
        'd' to listOf(arc(.44f, .7f, .26f, .3f, 0f, -360f) + line(.7f, .7f, .7f, 0f, .7f, 1f)),
        'e' to listOf(line(.16f, .7f, .76f, .7f) + arc(.46f, .7f, .3f, .3f, 0f, -320f)),
        'f' to listOf(arc(.62f, .2f, .2f, .2f, -10f, -180f) + line(.42f, .2f, .42f, 1f), line(.2f, .45f, .66f, .45f)),
        'f' to listOf(line(.45f, 0f, .45f, 1f), line(.2f, .45f, .7f, .45f), line(.45f, 0f, .75f, 0f)),
        'g' to listOf(circle(.4f, .7f, .28f, .28f), line(.68f, .42f, .68f, 1.25f) + arc(.43f, 1.25f, .25f, .2f, 0f, 160f)),
        'g' to listOf(arc(.4f, .7f, .28f, .28f, 0f, -360f) + line(.68f, .7f, .68f, 1.25f) + arc(.43f, 1.25f, .25f, .2f, 0f, 160f)),
        'h' to listOf(line(.2f, 0f, .2f, 1f), arc(.45f, .64f, .25f, .22f, 180f, 360f) + line(.7f, .64f, .7f, 1f)),
        'i' to listOf(line(.4f, .4f, .4f, 1f)),
        'i' to listOf(line(.3f, .4f, .4f, .4f, .4f, 1f, .5f, 1f)),
        'j' to listOf(line(.55f, .4f, .55f, 1.25f) + arc(.35f, 1.25f, .2f, .2f, 0f, 160f)),
        'k' to listOf(line(.2f, 0f, .2f, 1f), line(.66f, .4f, .2f, .72f, .68f, 1f)),
        'k' to listOf(line(.2f, 0f, .2f, 1f), line(.66f, .4f, .32f, .68f), line(.4f, .64f, .68f, 1f)),
        'l' to listOf(line(.4f, 0f, .4f, 1f)),
        'l' to listOf(line(.35f, 0f, .35f, .9f) + arc(.45f, .9f, .1f, .1f, 180f, 90f, 6)),
        'm' to listOf(line(.1f, .4f, .1f, 1f), arc(.28f, .62f, .18f, .2f, 180f, 360f) + line(.46f, .62f, .46f, 1f),
            arc(.64f, .62f, .18f, .2f, 180f, 360f) + line(.82f, .62f, .82f, 1f)),
        'n' to listOf(line(.2f, .4f, .2f, 1f), arc(.45f, .64f, .25f, .22f, 180f, 360f) + line(.7f, .64f, .7f, 1f)),
        'o' to listOf(circle(.45f, .7f, .3f, .3f)),
        'p' to listOf(line(.2f, .4f, .2f, 1.45f), circle(.46f, .7f, .26f, .3f)),
        'p' to listOf(line(.2f, 1.45f, .2f, .4f) + arc(.46f, .7f, .26f, .3f, 180f, 540f)),
        'q' to listOf(circle(.44f, .7f, .26f, .3f), line(.7f, .4f, .7f, 1.45f)),
        'r' to listOf(line(.25f, .4f, .25f, 1f), arc(.45f, .62f, .2f, .2f, 180f, 310f)),
        's' to listOf(arc(.45f, .55f, .22f, .15f, 340f, 90f) + arc(.45f, .85f, .22f, .15f, 270f, 520f)),
        't' to listOf(line(.4f, .1f, .4f, .9f) + arc(.52f, .9f, .12f, .1f, 180f, 90f, 6), line(.15f, .4f, .68f, .4f)),
        't' to listOf(line(.42f, .05f, .42f, 1f), line(.15f, .4f, .7f, .4f)),
        'u' to listOf(line(.2f, .4f, .2f, .75f) + arc(.45f, .75f, .25f, .25f, 180f, 0f) + line(.7f, .75f, .7f, .4f), line(.7f, .4f, .7f, 1f)),
        'u' to listOf(line(.2f, .4f, .2f, .75f) + arc(.45f, .75f, .25f, .25f, 180f, 0f) + line(.7f, .75f, .7f, .4f)),
        'v' to listOf(line(.15f, .4f, .45f, 1f, .75f, .4f)),
        'w' to listOf(line(.05f, .4f, .25f, 1f, .45f, .55f, .65f, 1f, .85f, .4f)),
        'w' to listOf(line(.05f, .4f, .2f, .85f) + arc(.32f, .85f, .12f, .15f, 180f, 0f, 8) + line(.44f, .85f, .44f, .6f) +
            line(.44f, .85f) + arc(.56f, .85f, .12f, .15f, 180f, 0f, 8) + line(.68f, .85f, .82f, .4f)),
        'x' to listOf(line(.15f, .4f, .75f, 1f), line(.75f, .4f, .15f, 1f)),
        'y' to listOf(line(.15f, .4f, .45f, 1f), line(.75f, .4f, .3f, 1.45f)),
        'y' to listOf(line(.2f, .4f, .2f, .75f) + arc(.45f, .75f, .25f, .25f, 180f, 0f), line(.7f, .4f, .7f, 1.25f) +
            arc(.45f, 1.25f, .25f, .2f, 0f, 160f)),
        'z' to listOf(line(.15f, .4f, .75f, .4f, .15f, 1f, .75f, 1f)),
        // ---- upper case (read as the same letter) ----
        'a' to listOf(line(.1f, 1f, .45f, 0f, .8f, 1f), line(.25f, .6f, .65f, .6f)),
        'b' to listOf(line(.2f, 0f, .2f, 1f), arc(.2f, .25f, .42f, .25f, -90f, 90f), arc(.2f, .75f, .48f, .25f, -90f, 90f)),
        'c' to listOf(arc(.5f, .5f, .4f, .5f, -40f, -320f)),
        'd' to listOf(line(.2f, 0f, .2f, 1f), arc(.2f, .5f, .58f, .5f, -90f, 90f)),
        'e' to listOf(line(.75f, 0f, .2f, 0f, .2f, 1f, .75f, 1f), line(.2f, .5f, .65f, .5f)),
        'f' to listOf(line(.75f, 0f, .2f, 0f, .2f, 1f), line(.2f, .5f, .65f, .5f)),
        'g' to listOf(arc(.5f, .5f, .4f, .5f, -30f, -340f) + line(.88f, .68f, .88f, .55f, .55f, .55f)),
        'h' to listOf(line(.2f, 0f, .2f, 1f), line(.8f, 0f, .8f, 1f), line(.2f, .5f, .8f, .5f)),
        'i' to listOf(line(.5f, 0f, .5f, 1f), line(.3f, 0f, .7f, 0f), line(.3f, 1f, .7f, 1f)),
        'j' to listOf(line(.7f, 0f, .7f, .72f) + arc(.45f, .72f, .25f, .28f, 0f, 180f)),
        'j' to listOf(line(.4f, 0f, .9f, 0f), line(.7f, 0f, .7f, .72f) + arc(.45f, .72f, .25f, .28f, 0f, 180f)),
        'k' to listOf(line(.2f, 0f, .2f, 1f), line(.8f, 0f, .2f, .55f, .8f, 1f)),
        'l' to listOf(line(.2f, 0f, .2f, 1f, .75f, 1f)),
        'm' to listOf(line(.1f, 1f, .15f, 0f, .5f, .6f, .85f, 0f, .9f, 1f)),
        'n' to listOf(line(.2f, 1f, .2f, 0f, .8f, 1f, .8f, 0f)),
        'o' to listOf(circle(.5f, .5f, .4f, .5f)),
        'p' to listOf(line(.2f, 1f, .2f, 0f), arc(.2f, .27f, .48f, .27f, -90f, 90f)),
        'q' to listOf(circle(.5f, .5f, .4f, .5f), line(.6f, .72f, .92f, 1.05f)),
        'r' to listOf(line(.2f, 1f, .2f, 0f), arc(.2f, .27f, .48f, .27f, -90f, 90f), line(.35f, .54f, .82f, 1f)),
        's' to listOf(arc(.5f, .27f, .32f, .25f, 340f, 90f) + arc(.5f, .75f, .32f, .25f, 270f, 520f)),
        't' to listOf(line(.1f, 0f, .9f, 0f), line(.5f, 0f, .5f, 1f)),
        'u' to listOf(line(.2f, 0f, .2f, .6f) + arc(.5f, .6f, .3f, .4f, 180f, 0f) + line(.8f, .6f, .8f, 0f)),
        'v' to listOf(line(.1f, 0f, .5f, 1f, .9f, 0f)),
        'w' to listOf(line(.05f, 0f, .25f, 1f, .5f, .35f, .75f, 1f, .95f, 0f)),
        'x' to listOf(line(.1f, 0f, .9f, 1f), line(.9f, 0f, .1f, 1f)),
        'y' to listOf(line(.1f, 0f, .5f, .5f, .9f, 0f), line(.5f, .5f, .5f, 1f)),
        'z' to listOf(line(.1f, 0f, .9f, 0f, .1f, 1f, .9f, 1f)),
    )
}
