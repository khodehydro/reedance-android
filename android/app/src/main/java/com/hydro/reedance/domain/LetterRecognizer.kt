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
 */
internal object LetterRecognizer {
    const val CLOUD_SIZE = 32

    /** One touch point; [stroke] numbers the finger-down … finger-up runs. */
    data class Point(val x: Float, val y: Float, val stroke: Int)

    data class Match(val letter: Char, val distance: Float)

    private class Template(val letter: Char, val cloud: List<Point>)

    private val templates: List<Template> by lazy {
        LetterTemplates.all.mapNotNull { (letter, strokes) ->
            normalize(strokes.withIndex().flatMap { (index, stroke) -> stroke.map { Point(it.first, it.second, index) } })
                ?.let { Template(letter, it) }
        }
    }

    /** Letters the templates cover (what a spelling blank may hide). */
    val alphabet: Set<Char> = ('a'..'z').toSet()

    /** Best distance per letter, closest first. Empty when there is no usable ink. */
    fun rank(points: List<Point>): List<Match> {
        val cloud = normalize(points) ?: return emptyList()
        val best = HashMap<Char, Float>()
        for(template in templates) {
            val distance = cloudDistance(cloud, template.cloud)
            if(distance < (best[template.letter] ?: Float.MAX_VALUE)) best[template.letter] = distance
        }
        return best.map { Match(it.key, it.value) }.sortedBy { it.distance }
    }

    /**
     * Whether the ink can be read as [expected]: it ranks within the closest [MAX_RANK] letters and is at most
     * [TOLERANCE] times the best distance. Case does not matter.
     */
    fun accepts(points: List<Point>, expected: Char): Boolean = acceptsRanking(rank(points), expected)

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

    private fun cloudDistance(a: List<Point>, b: List<Point>): Float {
        val n = a.size
        val step = max(1, floor(n.toDouble().pow(1 - EPSILON)).toInt())
        var best = Float.MAX_VALUE
        var start = 0
        while(start < n) {
            best = min(best, min(greedy(a, b, start), greedy(b, a, start)))
            start += step
        }
        return best
    }

    private const val EPSILON = .5

    private fun greedy(a: List<Point>, b: List<Point>, start: Int): Float {
        val n = a.size
        val matched = BooleanArray(n)
        var sum = 0f
        var i = start
        do {
            var index = -1
            var nearest = Float.MAX_VALUE
            for(j in 0 until n) if(!matched[j]) {
                val d = distance(a[i], b[j])
                if(d < nearest) { nearest = d; index = j }
            }
            matched[index] = true
            val weight = 1f - ((i - start + n) % n).toFloat() / n
            sum += weight * nearest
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
