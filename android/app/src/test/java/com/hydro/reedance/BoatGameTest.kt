package com.hydro.reedance

import com.hydro.reedance.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoatGameTest {
    private fun game() = BoatGame(seed = 7).apply { resize(700f) }

    @Test fun runStartsEmptyAndAtZero() {
        val g = game()
        assertEquals(BoatPhase.READY, g.phase)
        assertEquals(0, g.score); assertEquals(0, g.coins)
        assertTrue(g.enemies.isEmpty())
        // The water keeps moving on the start screen, but nothing is spawned.
        repeat(120) { g.step(1 / 60f) }
        assertTrue(g.enemies.isEmpty() && g.gems.isEmpty())
        assertEquals(BoatWorldWidth / 2, g.playerX, .01f)
    }

    @Test fun holdingASideGlidesThatWayAndStopsSoftly() {
        val g = game(); g.start()
        val x0 = g.playerX
        g.steer = 1
        g.step(1 / 60f)
        val firstStep = g.playerX - x0
        assertTrue("accelerates, no jump: $firstStep", firstStep in .1f..6f)
        repeat(20) { g.step(1 / 60f) }
        assertTrue(g.playerX > x0 + 40f)
        assertTrue("leans into the turn", g.tilt > 3f)
        g.steer = 0
        val released = g.playerX
        repeat(6) { g.step(1 / 60f) }
        assertTrue("glides on after the finger lifts", g.playerX > released + 3f)
        repeat(120) { g.step(1 / 60f) }
        assertTrue("then settles", abs(g.playerVx) < 2f && abs(g.tilt) < 1f)
        g.steer = -1
        repeat(300) { g.step(1 / 60f) }
        assertEquals(BoatEdge, g.playerX, .01f)
    }

    @Test fun speedRisesSmoothlyAndIsCapped() {
        val g = game(); g.start()
        val s0 = g.speed()
        var last = s0
        var t = 0
        // Keep the boat out of trouble by sailing an empty river: clear spawns as they come.
        while(t < 60 * 240) {
            g.step(1 / 60f); g.enemies.clear(); g.gates.clear(); t++
            val s = g.speed()
            assertTrue("never drops while playing", s >= last - 1e-3f)
            assertTrue("no jumps", s - last < 1f)
            last = s
        }
        assertTrue(s0 in 120f..180f)
        assertTrue(last > s0 * 1.8f && last <= 325f)
    }

    @Test fun boatsPassingScoreAndHitsEndTheRun() {
        val g = game(); g.start()
        g.enemies += BoatEnemy(1, 40f, g.playerY - 30f, 28f, 0f, 0f, 0f)
        g.steer = 0
        repeat(60) { g.step(1 / 60f) }
        assertTrue(g.score >= 1)
        assertEquals(BoatPhase.PLAYING, g.phase)
        g.enemies += BoatEnemy(2, g.playerX, g.playerY - 40f, 28f, 0f, 0f, 0f)
        var crashed = false
        repeat(60) { g.step(1 / 60f); crashed = crashed || g.crashed }
        assertEquals(BoatPhase.OVER, g.phase)
        assertTrue(crashed)
        g.restart()
        assertEquals(0, g.score); assertEquals(BoatPhase.PLAYING, g.phase)
    }

    @Test fun gemsAndGatesGiveBonus() {
        val g = game(); g.start()
        g.gems += BoatGem(g.playerX, g.playerY - 20f)
        repeat(10) { g.step(1 / 60f) }
        assertEquals(1, g.coins); assertEquals(1, g.score)
        g.gates += BoatGate(g.playerY - 60f)
        repeat(60) { g.step(1 / 60f); g.enemies.clear() }
        assertEquals(BoatPhase.PLAYING, g.phase)
        assertEquals(3, g.score)
        // A buoy is solid.
        g.gates += BoatGate(g.playerY - 90f)
        repeat(90) {
            val diff = BoatGate.LEFT_BUOY - g.playerX
            g.steer = if(abs(diff) < 3f) 0 else if(diff > 0) 1 else -1
            g.step(1 / 60f); g.enemies.clear()
        }
        assertEquals(BoatPhase.OVER, g.phase)
    }

    @Test fun pauseFreezesTheWorld() {
        val g = game(); g.start()
        repeat(30) { g.step(1 / 60f) }
        g.pause()
        val clock = g.clock; val x = g.playerX
        repeat(30) { g.step(1 / 60f) }
        assertEquals(clock, g.clock, 0f); assertEquals(x, g.playerX, 0f)
        g.resume(); g.step(1 / 60f)
        assertTrue(g.clock > clock)
    }

    @Test fun recordsMerge() {
        assertEquals(12, BoatGame.best(12, 5)); assertEquals(20, BoatGame.best(12, 20))
        assertEquals(Int.MAX_VALUE, BoatGame.totalCoins(Int.MAX_VALUE - 1, 5))
    }

    private fun abs(f: Float) = kotlin.math.abs(f)
}
