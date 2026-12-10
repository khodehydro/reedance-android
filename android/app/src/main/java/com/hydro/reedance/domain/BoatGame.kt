package com.hydro.reedance.domain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * «قایق‌ران» — the boat game (art from khodehydro/Drop convert-image-to-game). Pure game state and physics in
 * world units: the world is [BoatWorldWidth] wide (the original 397 × 705 scene) and as tall as the screen allows.
 * The boat sails up the screen: the water, the dark boats, gems and buoy gates flow down past it. Holding the left or
 * right half of the screen steers; the boat accelerates and glides to a stop on the water instead of jumping.
 */
internal const val BoatWorldWidth = 397f
internal const val BoatEdge = 24f

internal enum class BoatPhase { READY, PLAYING, PAUSED, OVER }

internal class BoatEnemy(val id: Int, var x: Float, var y: Float, val size: Float, var vx: Float, val drift: Float,
    val phase: Float) {
    var passed = false
    /** 1 when moving right, -1 when moving left (the art is mirrored). */
    val facing: Int get() = if(vx >= 0f) 1 else -1
}

internal class BoatGem(var x: Float, var y: Float) { var taken = false; var takenAt = 0f }

/** Two buoys with a bridge between them (the original "gate"); the boat passes under the bridge, not the buoys. */
internal class BoatGate(var y: Float) {
    var passed = false
    /** True when the boat went between the buoys (a +2 bonus). */
    var threaded = false
    companion object {
        const val LEFT_BUOY = 147.5f   // centre x of the left buoy (25 × 41)
        const val RIGHT_BUOY = 251.5f
        const val BUOY_HALF_W = 12.5f
        const val BUOY_HALF_H = 20.5f
    }
}

/** A foam bubble of a wake or a splash; it rides the water and fades. */
internal class Foam(var x: Float, var y: Float, var vx: Float, var vy: Float, val life: Float, val radius: Float,
    val bright: Boolean) { var age = 0f }

/** A surface ripple: drawn as a short wave line that breathes and flows with the water. */
internal class Ripple(var x: Float, var y: Float, val length: Float, val light: Boolean, val phase: Float)

internal class BoatGame(seed: Int = Random.nextInt()) {
    private val random = Random(seed)

    var height = 705f
        private set
    /** Distance of the boat's centre from the bottom of the world (keeps it above the floating navigation). */
    var bottomMargin = 120f

    var phase = BoatPhase.READY
        private set
    var score = 0
        private set
    var coins = 0
        private set
    /** Seconds of play in this run (drives the speed); [clock] always runs (drives the water and bobbing). */
    var elapsed = 0f
        private set
    var clock = 0f
        private set
    var crashAt = -1f
        private set

    var playerX = BoatWorldWidth / 2
        private set
    var playerVx = 0f
        private set
    /** Smoothed lean in degrees: the boat banks into a turn. */
    var tilt = 0f
        private set
    /** -1 left, 0 none, 1 right — set from touches every frame. */
    var steer = 0

    val enemies = mutableListOf<BoatEnemy>()
    val gems = mutableListOf<BoatGem>()
    val gates = mutableListOf<BoatGate>()
    val foam = mutableListOf<Foam>()
    val ripples = mutableListOf<Ripple>()

    /** Events of the last [step] for sound and haptics. */
    var gemTaken = false
        private set
    var crashed = false
        private set
    var gateThreaded = false
        private set

    var travelled = 0f
        private set
    private var nextEnemyAt = 0f
    private var nextGemAt = 0f
    private var nextGateAt = 0f
    private var nextId = 0
    private var wakeDebt = 0f

    val playerY: Float get() = height - bottomMargin

    init { resize(height); reset() }

    fun resize(worldHeight: Float) {
        val old = height
        height = max(420f, worldHeight)
        if(ripples.isEmpty() || abs(old - height) > 1f) seedRipples()
    }

    private fun seedRipples() {
        ripples.clear()
        val count = (height / 9f).toInt().coerceIn(50, 110)
        repeat(count) { ripples += newRipple(random.nextFloat() * (height + 40f) - 20f) }
    }

    private fun newRipple(y: Float) = Ripple(random.nextFloat() * (BoatWorldWidth + 40f) - 20f, y,
        14f + random.nextFloat() * 26f, random.nextFloat() < .62f, random.nextFloat() * 6.283f)

    /** Back to the start screen: an empty, calm stretch of water. */
    fun reset() {
        phase = BoatPhase.READY
        score = 0; coins = 0; elapsed = 0f; crashAt = -1f
        playerX = BoatWorldWidth / 2; playerVx = 0f; tilt = 0f; steer = 0
        enemies.clear(); gems.clear(); gates.clear(); foam.clear()
        travelled = 0f; nextId = 0; wakeDebt = 0f
        // A short calm start, then the first boat; the first gate comes a bit later.
        nextEnemyAt = height * .55f
        nextGemAt = height * .35f
        nextGateAt = height * 1.6f
    }

    fun start() { if(phase == BoatPhase.READY) phase = BoatPhase.PLAYING }
    fun pause() { if(phase == BoatPhase.PLAYING) { phase = BoatPhase.PAUSED; steer = 0 } }
    fun resume() { if(phase == BoatPhase.PAUSED) phase = BoatPhase.PLAYING }
    fun restart() { reset(); phase = BoatPhase.PLAYING }

    /**
     * Water speed in world units per second: brisk from the first second and rising smoothly (no steps) towards
     * a cap, so a run gets harder without ever jumping. The original crawled at ~35 u/s.
     */
    fun speed(): Float = when(phase) {
        BoatPhase.READY -> 46f
        BoatPhase.OVER -> max(0f, 150f - (clock - crashAt) * 300f)
        else -> 150f + 175f * (1f - exp(-elapsed / 70f))
    }

    /** Advances the world by [dt] seconds (clamped against hitches). */
    fun step(dt: Float) {
        gemTaken = false; crashed = false; gateThreaded = false
        if(phase == BoatPhase.PAUSED) return
        val d = dt.coerceIn(0f, 1f / 20f)
        clock += d
        val playing = phase == BoatPhase.PLAYING
        if(playing) elapsed += d
        val v = speed()
        val dy = v * d
        travelled += dy

        steerBoat(d, playing)
        flowWater(d, dy)
        if(playing) spawn()
        moveThings(d, dy, playing)
        wake(d, v)
        if(playing) collide()
    }

    private fun steerBoat(d: Float, playing: Boolean) {
        val input = if(playing) steer else 0
        val maxV = 255f + 45f * (1f - exp(-elapsed / 70f))
        val target = input * maxV
        // Firm when pushing, soft when gliding: the boat keeps a little momentum after the finger lifts.
        val k = if(input != 0) 6.5f else 3.6f
        playerVx += (target - playerVx) * (1f - exp(-k * d))
        playerX += playerVx * d
        if(playerX < BoatEdge) { playerX = BoatEdge; if(playerVx < 0) playerVx *= -.18f }
        if(playerX > BoatWorldWidth - BoatEdge) { playerX = BoatWorldWidth - BoatEdge; if(playerVx > 0) playerVx *= -.18f }
        val lean = (playerVx / maxV).coerceIn(-1f, 1f) * 15f
        tilt += (lean - tilt) * (1f - exp(-9f * d))
    }

    private fun flowWater(d: Float, dy: Float) {
        for(r in ripples) {
            r.y += dy
            r.x += sin(clock * .35f + r.phase) * 3f * d // a slow sideways sway, like a current
            if(r.y > height + 24f) { val n = newRipple(-20f - random.nextFloat() * 30f); r.x = n.x; r.y = n.y }
        }
    }

    private fun spawn() {
        if(travelled >= nextGateAt) {
            val y = -60f
            // Keep the bridge clear of boats so it never closes the river.
            if(enemies.none { abs(it.y - y) < 150f }) {
                gates += BoatGate(y)
                nextGateAt = travelled + 1500f + random.nextFloat() * 900f
                nextEnemyAt = max(nextEnemyAt, travelled + 190f)
            } else nextGateAt = travelled + 60f
        }
        if(travelled >= nextEnemyAt) {
            val big = random.nextFloat() < .22f
            val size = if(big) 56f else 28f + random.nextFloat() * 3f
            val margin = size / 2 + 10f
            val nearGate = gates.any { abs(it.y + 20f) < 140f }
            if(!nearGate) {
                val x = margin + random.nextFloat() * (BoatWorldWidth - 2 * margin)
                val dir = if(random.nextBoolean()) 1f else -1f
                val sideways = (if(big) 7f else 12f) + random.nextFloat() * (if(big) 12f else 22f)
                enemies += BoatEnemy(++nextId, x, -size, size, dir * sideways, random.nextFloat() * 18f, random.nextFloat() * 6.283f)
            }
            val ramp = 1f - exp(-elapsed / 80f)
            val gap = (225f - 80f * ramp) + random.nextFloat() * (140f - 50f * ramp)
            nextEnemyAt = travelled + gap
        }
        if(travelled >= nextGemAt) {
            // A lane away from the nearest boats near the top.
            val x = (0 until 6).map { 40f + random.nextFloat() * (BoatWorldWidth - 80f) }
                .maxByOrNull { gx -> enemies.filter { it.y < 140f }.minOfOrNull { abs(it.x - gx) } ?: 999f } ?: (BoatWorldWidth / 2)
            gems += BoatGem(x, -30f)
            nextGemAt = travelled + 520f + random.nextFloat() * 520f
        }
    }

    private fun moveThings(d: Float, dy: Float, playing: Boolean) {
        val bottom = height + 80f
        val it = enemies.iterator()
        while(it.hasNext()) {
            val e = it.next()
            e.y += dy + e.drift * d
            if(phase != BoatPhase.OVER) e.x += e.vx * d
            val margin = e.size / 2 + 6f
            if(e.x < margin && e.vx < 0 || e.x > BoatWorldWidth - margin && e.vx > 0) e.vx = -e.vx
            if(playing && !e.passed && e.y - e.size * .3f > playerY + 18f) { e.passed = true; score++ }
            if(e.y > bottom) it.remove()
        }
        gems.forEach { it.y += dy }
        gems.removeAll { it.y > bottom || it.taken && clock - it.takenAt > .45f }
        for(g in gates) {
            g.y += dy
            if(playing && !g.passed && g.y + BoatGate.BUOY_HALF_H > playerY) {
                g.passed = true
                if(playerX > BoatGate.LEFT_BUOY + BoatGate.BUOY_HALF_W && playerX < BoatGate.RIGHT_BUOY - BoatGate.BUOY_HALF_W) {
                    g.threaded = true; gateThreaded = true; score += 2
                    splash(playerX, playerY - 10f, 8, bright = true)
                }
            }
        }
        gates.removeAll { it.y > bottom }
    }

    private fun wake(d: Float, v: Float) {
        // Foam stays where it was laid on the water, so it streams back from the stern as a V.
        val f = foam.iterator()
        while(f.hasNext()) {
            val p = f.next()
            p.age += d
            p.x += p.vx * d; p.y += (v + p.vy) * d
            p.vx *= exp(-1.6f * d)
            if(p.age >= p.life || p.y > height + 20f) f.remove()
        }
        if(phase == BoatPhase.OVER) return
        // More foam the faster the boat moves through the water.
        wakeDebt += d * (14f + v * .16f + abs(playerVx) * .05f)
        while(wakeDebt >= 1f) {
            wakeDebt -= 1f
            val side = if(random.nextBoolean()) 1f else -1f
            val sternX = playerX - playerVx * .02f + side * (5f + random.nextFloat() * 3f)
            foam += Foam(sternX, playerY + 14f, side * (16f + random.nextFloat() * 20f) - playerVx * .25f,
                -random.nextFloat() * 10f, .7f + random.nextFloat() * .7f, 1.2f + random.nextFloat() * 1.4f, random.nextFloat() < .7f)
        }
        // Dark boats leave a short trail behind them, sideways.
        for(e in enemies) if(random.nextFloat() < d * (6f + abs(e.vx) * .25f)) {
            val back = -e.facing * e.size * .42f
            foam += Foam(e.x + back, e.y + e.size * .2f + (random.nextFloat() - .5f) * e.size * .2f,
                -e.facing * (6f + random.nextFloat() * 10f), (random.nextFloat() - .5f) * 6f,
                .6f + random.nextFloat() * .5f, 1f + random.nextFloat() * 1.3f, random.nextFloat() < .6f)
        }
        if(foam.size > 420) foam.subList(0, foam.size - 420).clear()
    }

    private fun collide() {
        val px = playerX; val py = playerY
        for(g in gems) if(!g.taken && abs(g.x - px) < 25f && abs(g.y - py) < 25f) {
            g.taken = true; g.takenAt = clock; score++; coins++; gemTaken = true
            splash(g.x, g.y, 10, bright = true)
        }
        // Slightly forgiving boxes: a graze that looks clear is clear.
        val hitEnemy = enemies.firstOrNull { e ->
            abs(e.x - px) < e.size * .40f + 7f && abs(e.y - py) < e.size * .22f + 12f
        }
        val hitBuoy = gates.any { g ->
            val cy = g.y + BoatGate.BUOY_HALF_H
            listOf(BoatGate.LEFT_BUOY, BoatGate.RIGHT_BUOY).any { bx ->
                abs(bx - px) < BoatGate.BUOY_HALF_W + 7f && abs(cy - py) < BoatGate.BUOY_HALF_H + 10f
            }
        }
        if(hitEnemy != null || hitBuoy) {
            phase = BoatPhase.OVER; crashAt = clock; crashed = true; steer = 0
            playerVx *= .2f
            splash(px, py - 6f, 26, bright = true)
        }
    }

    private fun splash(x: Float, y: Float, count: Int, bright: Boolean) {
        repeat(count) {
            val a = random.nextFloat() * 6.283f
            val s = 30f + random.nextFloat() * 70f
            foam += Foam(x, y, kotlin.math.cos(a) * s, sin(a) * s - 20f, .4f + random.nextFloat() * .5f,
                1.5f + random.nextFloat() * 2f, bright)
        }
    }

    /** Gentle bobbing of anything floating, in world units (also used by the art). */
    fun bob(phaseOffset: Float, amount: Float = 1.6f): Float = sin(clock * 2.3f + phaseOffset) * amount

    /** Rolling angle in degrees from the swell (small, slow), added to the lean. */
    fun roll(phaseOffset: Float): Float = sin(clock * 1.4f + phaseOffset) * 1.4f

    companion object {
        /** Coins saved across runs and the best score are kept by the UI; this merges a finished run. */
        fun best(previous: Int, score: Int) = max(previous, score)
        fun totalCoins(previous: Int, earned: Int) = min(Int.MAX_VALUE.toLong(), previous.toLong() + earned).toInt()
    }
}
