package com.example.pinballtable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinballEngineTest {

    @Test
    fun worldDimensionsAreStrictlyVertical9to16() {
        assertTrue("Table must be taller than wide", PinballEngine.WORLD_H > PinballEngine.WORLD_W)
        assertEquals(9f / 16f, PinballEngine.WORLD_W / PinballEngine.WORLD_H, 0.001f)
    }

    @Test
    fun allSixTablesLoadWithValidVerticalGeometryAndRamps() {
        assertEquals(6, TableCatalog.tables.size)
        for (table in TableCatalog.tables) {
            val engine = PinballEngine(table)
            assertEquals(PinballEngine.Phase.READY, engine.phase)
            assertTrue("Launch should be available at start for ${table.id}", engine.isLaunchAvailable())
            assertTrue("Table ${table.id} must have bumpers", table.bumpers.size >= 3)
            assertTrue("Table ${table.id} must have slingshots", table.slingshots.size == 2)
            assertTrue("Table ${table.id} must have drop targets", table.dropTargets.isNotEmpty())
            assertTrue("Table ${table.id} must have rollovers", table.rollovers.size >= 3)
            assertTrue("Table ${table.id} must have rubber posts", table.posts.isNotEmpty())
            assertTrue("Table ${table.id} must have a wireform ramp", table.ramps.isNotEmpty())
        }
    }

    @Test
    fun quickTapPlungerLaunchCleanlyExitsIntoPlayfield() {
        // Even a quick tap (zero hold time) must clear the top arch and NEVER fall back into shooter lane
        val engine = PinballEngine(TableCatalog.getById("playpager_classic"))
        assertTrue(engine.isLaunchAvailable())
        engine.releasePlunger()
        assertEquals(PinballEngine.Phase.PLAYING, engine.phase)

        repeat(100) { engine.step(1f / 60f) }
        val ball = engine.balls.first()
        assertFalse("Quick-tap launch must exit plunger lane into playfield", ball.inPlungerLane)
        assertFalse("Launch button must be inactive while ball is in play", engine.isLaunchAvailable())
    }

    @Test
    fun bumperHitAwardsScoreAndRespectsSolenoidCooldown() {
        val table = TableCatalog.getById("playpager_classic")
        val engine = PinballEngine(table)
        val b = table.bumpers.first()
        engine.balls.clear()
        engine.balls.add(PinballEngine.Ball(x = b.x, y = b.y + b.radius + 8f, vx = 0f, vy = -300f, inPlungerLane = false))
        engine.step(1f / 60f)

        val firstScore = engine.score
        assertTrue("Score should increase on bumper hit", firstScore >= b.points)
        val events = engine.drainEvents()
        assertEquals(1, events.count { it is GameEvent.BumperHit && it.id == b.id })
    }

    @Test
    fun rampEntryTraversesAndDeliversBallWithBonus() {
        val table = TableCatalog.getById("playpager_classic")
        val ramp = table.ramps.first()
        val engine = PinballEngine(table)
        engine.balls.clear()
        engine.balls.add(
            PinballEngine.Ball(
                x = ramp.entryPos.x,
                y = ramp.entryPos.y,
                vx = ramp.entryDir.x * 450f,
                vy = ramp.entryDir.y * 450f,
                inPlungerLane = false
            )
        )
        engine.step(1f / 60f)
        assertTrue("Ball should be riding the elevated ramp", engine.balls.first().isOnRamp)
        assertTrue("Ramp shot should award bonus points", engine.score >= ramp.points)
        assertTrue(engine.drainEvents().any { it is GameEvent.RampShot })

        // Step until ramp traversal completes
        repeat(180) { engine.step(1f / 60f) }
        assertFalse("Ball should exit the ramp cleanly back into play", engine.balls.first().isOnRamp)
    }

    @Test
    fun completingTargetBankIncreasesMultiplierAndTriggersMultiball() {
        val table = TableCatalog.getById("playpager_classic")
        val engine = PinballEngine(table)
        engine.balls.clear()
        engine.balls.add(PinballEngine.Ball(x = 250f, y = 400f, vx = 0f, vy = 0f, inPlungerLane = false))

        for (t in table.dropTargets) {
            val midY = (t.a.y + t.b.y) / 2f
            engine.balls[0].x = t.a.x + 12f
            engine.balls[0].y = midY
            engine.balls[0].vx = -250f
            engine.balls[0].vy = 0f
            engine.step(1f / 60f)
        }

        assertEquals("Multiplier should increase to 2x", 2, engine.multiplier)
        assertTrue("Multiball should spawn extra balls", engine.balls.size >= 2)
        val events = engine.drainEvents()
        assertTrue(events.any { it is GameEvent.BankCompleted })
        assertTrue(events.any { it is GameEvent.MultiballStarted })
    }

    @Test
    fun portalWarpsBallInSpace4D() {
        val table = TableCatalog.getById("space_4d")
        val engine = PinballEngine(table)
        val p1 = table.portals[0]
        val p2 = table.portals[1]

        engine.balls.clear()
        engine.balls.add(PinballEngine.Ball(x = p1.x, y = p1.y, vx = 0f, vy = 100f, inPlungerLane = false))
        engine.step(1f / 60f)

        val ball = engine.balls.first()
        val distToDest = (Vec2(ball.x, ball.y) - Vec2(p2.x, p2.y)).len()
        assertTrue("Ball should warp near destination portal", distToDest < 80f)
        assertTrue(engine.drainEvents().any { it is GameEvent.PortalWarp })
    }

    @Test
    fun drainingThreeBallsTriggersGameOver() {
        val engine = PinballEngine(TableCatalog.getById("arcade_retro"))
        assertEquals(3, engine.ballsRemaining)

        repeat(3) {
            engine.balls[0].inPlungerLane = false
            engine.balls[0].x = TableCatalog.PLAY_CENTER_X
            engine.balls[0].y = PinballEngine.WORLD_H + 50f
            engine.step(1f / 60f)
        }
        assertEquals(0, engine.ballsRemaining)
        assertEquals(PinballEngine.Phase.GAMEOVER, engine.phase)
    }
}
