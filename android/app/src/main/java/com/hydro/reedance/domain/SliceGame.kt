package com.hydro.reedance.domain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * «شکار حروف» — the fruit-slicing game (from khodehydro/Drop fruit-sword-game-development, "Slice Club"). Pure game
 * state and physics in world units: the world is [SliceWorldWidth] wide and as tall as the screen allows.
 *
 * Fruits with letters on them are thrown up from the bottom; a swipe cuts every fruit its path crosses. With words from
 * the downloaded songs the Persian meaning is shown at the top and the word's letters have to be cut in order: the
 * right next letter fills the word, a wrong letter or a bomb costs one of three lives, and a finished word gives one
 * back (as in the boat game). Without words it plays like the original: every fruit scores, quick cuts make combos.
 */
internal const val SliceWorldWidth = 397f

internal enum class SlicePhase { READY, PLAYING, PAUSED, OVER }

/** What took the last life. */
internal enum class SliceEnd { BOMB, LETTERS }

/** The eight fruits of the original, with the colours of their juice and of the cut face (ARGB). */
internal enum class FruitKind(val juice: Long, val inside: Long) {
    WATERMELON(0xFFF36550, 0xFFF78370),
    ORANGE(0xFFFFB22F, 0xFFFFC34C),
    APPLE(0xFFFF6651, 0xFFFFE2B0),
    LEMON(0xFFFFD957, 0xFFFFF2B2),
    PEAR(0xFFD2DE61, 0xFFF2E8A4),
    STRAWBERRY(0xFFF94D49, 0xFFFFC6A5),
    PLUM(0xFFA86FC1, 0xFFEAC2D2),
    KIWI(0xFF9FBF48, 0xFFDCE79A)
}

/** A thrown fruit; [rot] and [spin] are in radians. [letter] is lowercase, like the words. */
internal class SliceFruit(val kind: FruitKind, val letter: Char, var x: Float, var y: Float, val r: Float,
    var vx: Float, var vy: Float, var rot: Float, val spin: Float) {
    /** Thrown before the last word was finished: cutting it now neither helps nor hurts. */
    var free = false
}

internal class SliceBomb(var x: Float, var y: Float, val r: Float, var vx: Float, var vy: Float, var rot: Float, val spin: Float)

/** One half of a cut fruit; [side] -1 is the left half. */
internal class SliceHalf(val kind: FruitKind, val side: Int, var x: Float, var y: Float, val r: Float,
    var vx: Float, var vy: Float, var rot: Float, val spin: Float) { var age = 0f }

/** A drop of juice or a spark of a bomb; [color] is ARGB. */
internal class Juice(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float, val color: Long,
    val life: Float, var rotation: Float) { var age = 0f }

internal enum class FloatKind { POINTS, COMBO, LIFE, WRONG, WORD }

/** A number or word that rises and fades where something was cut; the UI words it ([value]: points or combo). */
internal class FloatingText(val x: Float, var y: Float, val kind: FloatKind, val value: Int, val size: Float) {
    var age = 0f
    val life = .86f
}

internal class BladePoint(val x: Float, val y: Float, val t: Float)

internal class SliceGame(seed: Int = Random.nextInt()) {
    private val random = Random(seed)

    var height = 760f
        private set
    /** World units at the top covered by the score and the word card: throws peak below it. */
    var topReserve = 90f

    var phase = SlicePhase.READY
        private set
    var score = 0
        private set
    var lives = MaxLives
        private set
    /** Seconds of play in this run (drives the pace); [clock] always runs (drives every animation). */
    var elapsed = 0f
        private set
    var clock = 0f
        private set
    var overAt = -1f
        private set
    var end = SliceEnd.BOMB
        private set

    var combo = 0
        private set
    var bestCombo = 0
        private set
    var cutCount = 0
        private set
    private var lastCutAt = -10f

    var shakeUntil = -1f
        private set
    var damageUntil = -1f
        private set
    var hitUntil = -1f
        private set

    val fruits = mutableListOf<SliceFruit>()
    val bombs = mutableListOf<SliceBomb>()
    val halves = mutableListOf<SliceHalf>()
    val juice = mutableListOf<Juice>()
    val texts = mutableListOf<FloatingText>()
    val blade = mutableListOf<BladePoint>()

    private var spawnTimer = .5f
    private var bombTimer = 4.5f

    // Words: the same words and rules as the boat game.
    private var words: List<BoatWord> = emptyList()
    private var alphabet = "abcdefghijklmnopqrstuvwxyz"
    private val deck = ArrayDeque<BoatWord>()
    var word: BoatWord? = null
        private set
    var filled = 0
        private set
    var wordsDone = 0
        private set
    /** When the current word was finished (it stays on show for a moment), or -1. */
    var wordDoneAt = -1f
        private set
    private var sinceNeeded = 0

    /** The next letter to cut, or null between words and without words. */
    val needed: Char? get() = if(wordDoneAt >= 0f) null else word?.letters?.getOrNull(filled)
    val wordMode: Boolean get() = words.isNotEmpty()

    private var events = 0
    /** What happened since the last call (EV_* bits), for sound and haptics. */
    fun drainEvents(): Int { val e = events; events = 0; return e }

    init { reset() }

    fun resize(worldHeight: Float) { height = max(480f, worldHeight) }

    fun setWords(list: List<BoatWord>, spare: String) {
        words = list
        alphabet = spare.ifBlank { alphabet }
        deck.clear()
        if(phase == SlicePhase.READY) reset()
    }

    private fun nextWord(): BoatWord? {
        if(words.isEmpty()) return null
        if(deck.isEmpty()) {
            val last = word
            deck.addAll(words.shuffled(random))
            if(deck.size > 1 && deck.first() === last) deck.addLast(deck.removeFirst())
        }
        return deck.removeFirst()
    }

    fun reset() {
        phase = SlicePhase.READY
        score = 0; lives = MaxLives; elapsed = 0f; overAt = -1f; end = SliceEnd.BOMB
        combo = 0; bestCombo = 0; cutCount = 0; lastCutAt = -10f
        shakeUntil = -1f; damageUntil = -1f; hitUntil = -1f
        fruits.clear(); bombs.clear(); halves.clear(); juice.clear(); texts.clear(); blade.clear()
        spawnTimer = .5f; bombTimer = 4.5f
        word = nextWord(); filled = 0; wordsDone = 0; wordDoneAt = -1f; sinceNeeded = 0
        events = 0
    }

    fun start() { if(phase == SlicePhase.READY) { phase = SlicePhase.PLAYING; spawnTimer = .3f; bombTimer = firstBomb() } }
    fun pause() { if(phase == SlicePhase.PLAYING) { phase = SlicePhase.PAUSED; blade.clear() } }
    fun resume() { if(phase == SlicePhase.PAUSED) phase = SlicePhase.PLAYING }
    fun restart() { reset(); phase = SlicePhase.PLAYING; spawnTimer = .3f; bombTimer = firstBomb() }

    // Words need reading: the first bomb comes later and throws are a little further apart.
    private fun firstBomb() = if(wordMode) 9f else 4.2f

    /** Pulls everything down; in world units per second², scaled with the screen so a throw always takes ~1.7 s. */
    private val gravity: Float get() = 1.9f * max(height, 640f)

    /** 0 at the start of a run, approaching 1 after a couple of minutes: the pace rises smoothly, never in steps. */
    private fun ramp() = 1f - exp(-elapsed / 90f)

    fun step(dt: Float) {
        if(phase == SlicePhase.PAUSED) return
        val d = dt.coerceIn(0f, .04f)
        clock += d
        blade.removeAll { clock - it.t > .28f }
        val playing = phase == SlicePhase.PLAYING
        if(playing) {
            elapsed += d
            nextWordWhenShown()
            spawnTimer -= d
            bombTimer -= d
            if(spawnTimer <= 0f) {
                if(wordDoneAt < 0f) spawnWave()
                spawnTimer = (if(wordMode) between(1.1f, 1.6f) * (1f - .2f * ramp()) else between(.92f, 1.48f) * (1f - .25f * ramp()))
            }
            if(bombTimer <= 0f) {
                spawnBomb()
                bombTimer = (if(wordMode) between(7f, 10f) else between(5.8f, 8.6f)) * (1f - .3f * ramp())
            }
        }
        if(phase == SlicePhase.READY) return
        val g = gravity
        // After the last life everything still in the air falls on; nothing new is thrown.
        for(f in fruits) { f.vy += g * d; f.x += f.vx * d; f.y += f.vy * d; f.rot += f.spin * d }
        for(b in bombs) { b.vy += g * d; b.x += b.vx * d; b.y += b.vy * d; b.rot += b.spin * d }
        fruits.removeAll { it.vy > 0f && it.y > height + it.r * 2.8f || it.x < -it.r * 2f || it.x > SliceWorldWidth + it.r * 2f }
        bombs.removeAll { it.vy > 0f && it.y > height + it.r * 2.8f || it.x < -it.r * 2f || it.x > SliceWorldWidth + it.r * 2f }
        for(h in halves) { h.age += d; h.vy += g * .79f * d; h.x += h.vx * d; h.y += h.vy * d; h.rot += h.spin * d }
        halves.removeAll { it.age > 1.35f || it.y > height + it.r * 2f }
        for(j in juice) { j.age += d; j.vy += g * .42f * d; j.x += j.vx * d; j.y += j.vy * d; j.rotation += j.vx * d * .018f }
        juice.removeAll { it.age >= it.life }
        for(t in texts) { t.age += d; t.y -= height * .16f * d }
        texts.removeAll { it.age >= it.life }
    }

    /** A finished word stays on show for a moment, then the next one comes. */
    private fun nextWordWhenShown() {
        if(wordDoneAt >= 0f && clock - wordDoneAt > 1.4f) {
            word = nextWord(); filled = 0; wordDoneAt = -1f; sinceNeeded = 0
            spawnTimer = min(spawnTimer, .45f)
        }
    }

    /**
     * One to three fruits are thrown together, spread side by side. With a word, the next letter is among them more
     * often than not, never in every throw and always after two throws without it; beside it come spare letters,
     * often letters of the same word, so the order has to be recalled from the meaning.
     */
    private fun spawnWave() {
        val roll = random.nextFloat()
        val count = if(wordMode) (if(roll < .38f) 1 else if(roll < .86f) 2 else 3) else (if(roll < .32f) 1 else if(roll < .83f) 2 else 3)
        val letters = waveLetters(count)
        val baseR = min(SliceWorldWidth * .103f, 44f)
        val baseX = between(SliceWorldWidth * .2f, SliceWorldWidth * .8f)
        val g = gravity
        letters.forEachIndexed { index, letter ->
            val r = between(baseR * .8f, baseR * 1.06f)
            val offset = index - (letters.size - 1) / 2f
            val x = (baseX + offset * r * 2.25f).coerceIn(r, SliceWorldWidth - r)
            val y = height + r * 1.1f
            // The peak lands in the open water under the score and word card, never behind them.
            val top = topReserve + r + 14f
            val peak = between(top, top + (height - top) * .38f)
            val vy = -sqrt(2f * g * (y - peak))
            var vx = between(-SliceWorldWidth * .1f, SliceWorldWidth * .1f) + offset * 24f
            if(x < SliceWorldWidth * .28f) vx = abs(vx) else if(x > SliceWorldWidth * .72f) vx = -abs(vx)
            fruits += SliceFruit(FruitKind.entries[random.nextInt(FruitKind.entries.size)], letter, x, y, r, vx, vy,
                between(-.42f, .42f), between(-1.25f, 1.25f))
        }
    }

    private fun waveLetters(count: Int): List<Char> {
        val current = word
        val need = needed
        if(current == null || need == null) return List(count) { alphabet[random.nextInt(alphabet.length)] }
        // A copy still on its way up makes another one wait; one already falling does not.
        val rising = fruits.any { !it.free && it.letter == need && it.vy < 0f }
        val includeNeed = sinceNeeded >= 2 || (!rising && random.nextFloat() < .65f)
        val chars = mutableListOf<Char>()
        if(includeNeed) chars += need
        val fromWord = current.letters.toSet().filter { it != need }
        var guard = 0
        while(chars.size < count && guard++ < 30) {
            val c = if(fromWord.isNotEmpty() && random.nextFloat() < .45f) fromWord[random.nextInt(fromWord.size)]
                else alphabet[random.nextInt(alphabet.length)]
            if(c != need && c !in chars) chars += c
        }
        if(chars.isEmpty()) chars += alphabet.first { it != need }
        chars.shuffle(random)
        sinceNeeded = if(need in chars) 0 else sinceNeeded + 1
        return chars
    }

    private fun spawnBomb() {
        val r = min(SliceWorldWidth * between(.062f, .078f), 34f)
        val y = height + r * 1.3f
        val top = topReserve + r + 20f
        val peak = between(top + (height - top) * .1f, top + (height - top) * .45f)
        bombs += SliceBomb(between(SliceWorldWidth * .23f, SliceWorldWidth * .77f), y, r,
            between(-SliceWorldWidth * .095f, SliceWorldWidth * .095f), -sqrt(2f * gravity * (y - peak)),
            between(-.35f, .35f), between(-.8f, .8f))
    }

    /** A finger went down at ([x], [y]): the blade starts there. */
    fun touch(x: Float, y: Float) {
        if(phase != SlicePhase.PLAYING) return
        blade += BladePoint(x, y, clock)
    }

    /**
     * The blade moved from ([x0], [y0]) to ([x1], [y1]): a bomb on the way costs a life and ends the cut; fruits on the
     * way are cut in the order the blade reaches them (so a word's letters can be cut in one stroke).
     */
    fun swipe(x0: Float, y0: Float, x1: Float, y1: Float) {
        if(phase != SlicePhase.PLAYING) return
        blade += BladePoint(x1, y1, clock)
        if(blade.size > 32) blade.subList(0, blade.size - 32).clear()
        val bomb = bombs.lastOrNull { distanceToSegment(it.x, it.y, x0, y0, x1, y1) <= it.r * .82f }
        if(bomb != null) { hitBomb(bomb); return }
        val hits = fruits.filter { distanceToSegment(it.x, it.y, x0, y0, x1, y1) <= it.r * .88f }
            .sortedBy { along(it.x, it.y, x0, y0, x1, y1) }
        for(f in hits) {
            if(phase != SlicePhase.PLAYING) break
            cut(f)
        }
    }

    private fun hitBomb(bomb: SliceBomb) {
        bombs.remove(bomb)
        lives = max(0, lives - 1)
        shakeUntil = clock + .27f; damageUntil = clock + .22f
        combo = 0; lastCutAt = -10f
        burst(bomb.x, bomb.y, longArrayOf(0xFFFFBF52, 0xFFFF7046, 0xFFF04B3E, 0xFFFFF0C4), 24, 260f)
        texts += FloatingText(bomb.x, bomb.y - bomb.r, FloatKind.LIFE, 1, 24f)
        events = events or EV_BOMB
        if(lives == 0) over(SliceEnd.BOMB)
    }

    private fun cut(f: SliceFruit) {
        fruits.remove(f)
        combo = if(clock - lastCutAt < .62f) combo + 1 else 1
        lastCutAt = clock
        bestCombo = max(bestCombo, combo)
        cutCount++
        hitUntil = clock + .09f
        halves += SliceHalf(f.kind, -1, f.x - f.r * .08f, f.y, f.r, f.vx - between(70f, 150f), f.vy - between(35f, 105f),
            f.rot, f.spin - between(1.8f, 4.2f))
        halves += SliceHalf(f.kind, 1, f.x + f.r * .08f, f.y, f.r, f.vx + between(70f, 150f), f.vy - between(35f, 105f),
            f.rot, f.spin + between(1.8f, 4.2f))
        burst(f.x, f.y, longArrayOf(f.kind.juice, f.kind.inside, 0xFFFFF1C8), 11, 205f)
        events = events or EV_CUT
        val points = 10 + max(0, combo - 1) * 5
        val need = needed
        val current = word
        if(!wordMode || f.free || need == null || current == null) {
            // Without words every fruit scores; between words a cut is just juice.
            val gain = if(wordMode) 5 else points
            score += gain
            texts += FloatingText(f.x, f.y - f.r * .35f, FloatKind.POINTS, gain, 22f)
            if(combo > 1) { texts += FloatingText(f.x, f.y - f.r, FloatKind.COMBO, combo, 13f); events = events or EV_COMBO }
            return
        }
        if(f.letter == need) {
            filled++
            score += points
            events = events or EV_RIGHT
            texts += FloatingText(f.x, f.y - f.r * .35f, FloatKind.POINTS, points, 22f)
            if(combo > 1) { texts += FloatingText(f.x, f.y - f.r, FloatKind.COMBO, combo, 13f); events = events or EV_COMBO }
            if(filled >= current.letters.length) {
                val bonus = 20 + 5 * current.letters.length
                score += bonus
                wordsDone++; wordDoneAt = clock
                lives = min(MaxLives, lives + 1) // a finished word mends one mistake
                texts += FloatingText(SliceWorldWidth / 2, topReserve + 70f, FloatKind.WORD, bonus, 30f)
                events = events or EV_WORD
                fruits.forEach { it.free = true }
            }
        } else {
            lives = max(0, lives - 1)
            combo = 0; lastCutAt = -10f
            damageUntil = clock + .22f; shakeUntil = clock + .18f
            texts += FloatingText(f.x, f.y - f.r * .35f, FloatKind.WRONG, 0, 26f)
            events = events or EV_WRONG
            if(lives == 0) over(SliceEnd.LETTERS)
        }
    }

    private fun over(reason: SliceEnd) {
        phase = SlicePhase.OVER; overAt = clock; end = reason; blade.clear()
        events = events or EV_OVER
    }

    private fun burst(x: Float, y: Float, colors: LongArray, count: Int, speed: Float) {
        repeat(count) {
            val angle = between(0f, 6.2832f)
            val v = between(speed * .28f, speed)
            juice += Juice(x, y, kotlin.math.cos(angle) * v, kotlin.math.sin(angle) * v - between(10f, 90f),
                between(1.8f, 5.2f), colors[random.nextInt(colors.size)], between(.42f, .82f), angle)
        }
        if(juice.size > 400) juice.subList(0, juice.size - 400).clear()
    }

    private fun between(a: Float, b: Float) = a + random.nextFloat() * (b - a)

    companion object {
        const val MaxLives = 3
        const val EV_CUT = 1
        const val EV_RIGHT = 2
        const val EV_WRONG = 4
        const val EV_WORD = 8
        const val EV_BOMB = 16
        const val EV_OVER = 32
        const val EV_COMBO = 64

        fun distanceToSegment(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
            val dx = x2 - x1
            val dy = y2 - y1
            if(dx == 0f && dy == 0f) return hypot(px - x1, py - y1)
            val t = (((px - x1) * dx + (py - y1) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
            return hypot(px - (x1 + t * dx), py - (y1 + t * dy))
        }

        /** How far along the segment the point projects (0 at the start): the order the blade meets things. */
        fun along(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
            val dx = x2 - x1
            val dy = y2 - y1
            val len = dx * dx + dy * dy
            return if(len == 0f) 0f else ((px - x1) * dx + (py - y1) * dy) / len
        }
    }
}
