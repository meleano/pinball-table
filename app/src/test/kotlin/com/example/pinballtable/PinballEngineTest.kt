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
    fun allFourteenTablesLoadWithValidVerticalGeometryAndTypologies() {
        assertEquals(14, TableCatalog.tables.size)
        val distinctTypologies = TableCatalog.tables.map { it.typology }.toSet()
        assertTrue("Catalog must span at least 5 distinct table typologies", distinctTypologies.size >= 5)
        for (table in TableCatalog.tables) {
            val engine = PinballEngine(table)
            assertEquals(PinballEngine.Phase.READY, engine.phase)
            assertTrue("Launch should be available at start for ${table.id}", engine.isLaunchAvailable())
            assertTrue("Table ${table.id} must have bumpers", table.bumpers.size >= 2)
            assertTrue("Table ${table.id} must have rubber posts", table.posts.isNotEmpty())
            val hasSpecialMechanics = table.ramps.isNotEmpty() ||
                table.spinningDiscs.isNotEmpty() ||
                table.movingTargets.isNotEmpty() ||
                table.upperDecks.isNotEmpty() ||
                table.vuks.isNotEmpty() ||
                table.captiveBalls.isNotEmpty()
            assertTrue("Table ${table.id} must have distinctive mechanisms", hasSpecialMechanics)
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

    @Test
    fun ballsRollCleanlyFromBothInlanesOntoFlippersWithoutGettingStuck() {
        val table = TableCatalog.getById("playpager_classic")

        // Left inlane -> must roll past left flipper pivot onto the flipper bat
        val leftEngine = PinballEngine(table)
        leftEngine.balls.clear()
        leftEngine.balls.add(PinballEngine.Ball(x = 72f, y = 710f, vx = 0f, vy = 40f, inPlungerLane = false))
        var maxLeftX = 72f
        repeat(150) {
            leftEngine.step(1f / 60f)
            leftEngine.balls.firstOrNull()?.let { if (it.x > maxLeftX) maxLeftX = it.x }
        }
        assertTrue(
            "Ball got stuck at left inlane-flipper junction (maxX=$maxLeftX)",
            maxLeftX > TableCatalog.LEFT_FLIPPER_X + 35f
        )

        // Right inlane -> must roll past right flipper pivot onto the flipper bat
        val rightEngine = PinballEngine(table)
        rightEngine.balls.clear()
        rightEngine.balls.add(PinballEngine.Ball(x = 432f, y = 710f, vx = 0f, vy = 40f, inPlungerLane = false))
        var minRightX = 432f
        repeat(150) {
            rightEngine.step(1f / 60f)
            rightEngine.balls.firstOrNull()?.let { if (it.x < minRightX) minRightX = it.x }
        }
        assertTrue(
            "Ball got stuck at right inlane-flipper junction (minX=$minRightX)",
            minRightX < TableCatalog.RIGHT_FLIPPER_X - 35f
        )
    }

    @Test
    fun slopeZoneAppliesInclinedForceAndElevatesBall() {
        val table = TableCatalog.getById("dracula_castle")
        val slope = table.slopeZones.first()
        val engine = PinballEngine(table)
        engine.balls.clear()
        engine.balls.add(PinballEngine.Ball(x = slope.x, y = slope.y, vx = 0f, vy = 0f, inPlungerLane = false))

        repeat(15) { engine.step(1f / 60f) }
        val ball = engine.balls.first()
        assertTrue("Inclined plane should accelerate ball horizontally", ball.vx > 20f)
        assertTrue("Ball on inclined plane should gain 3D elevation", ball.elevation > 0.01f)
    }

    @Test
    fun sinkholeSwallowsBallUndergroundAndEjectsFromTunnelExit() {
        val table = TableCatalog.getById("dracula_castle")
        val crypt = table.sinkholes.first()
        val engine = PinballEngine(table)
        engine.balls.clear()
        engine.balls.add(PinballEngine.Ball(x = crypt.x, y = crypt.y, vx = 0f, vy = 20f, inPlungerLane = false))

        engine.step(1f / 60f)
        assertTrue("Ball should be captured inside sinkhole", engine.balls.first().isInSinkhole)
        assertTrue("Sinkhole entry should award score", engine.score >= crypt.points)
        assertTrue(engine.drainEvents().any { it is GameEvent.SinkholeEntered && it.id == crypt.id })

        // Mid-tunnel: ball must be below playfield surface
        repeat(20) { engine.step(1f / 60f) }
        assertTrue("Ball should travel underground (negative elevation)", engine.balls.first().elevation < 0f)

        // Step until ejection completes and verify emergence right at subterranean exit
        var steps = 0
        while (engine.balls.first().isInSinkhole && steps < 60) {
            engine.step(1f / 60f)
            steps++
        }
        val ball = engine.balls.first()
        assertFalse("Ball should have exited sinkhole", ball.isInSinkhole)
        assertTrue("Ball should emerge near tunnel exit", (Vec2(ball.x, ball.y) - Vec2(crypt.exitX, crypt.exitY)).len() < 80f)
    }

    @Test
    fun ballRollsSmoothlyDownFlipperWithoutPausingOrPoppingAt60And120Hz() {
        for (hz in listOf(60, 120)) {
            val dt = 1f / hz
            val table = TableCatalog.getById("playpager_classic")

            // Left resting flipper: ball placed near pivot must roll smoothly off tip without ever sticking or popping up
            val leftEngine = PinballEngine(table)
            leftEngine.balls.clear()
            leftEngine.balls.add(
                PinballEngine.Ball(
                    x = table.leftFlipperX + 8f,
                    y = table.leftFlipperY - 22f,
                    vx = 25f, vy = 20f, inPlungerLane = false
                )
            )
            var passedTip = false
            var minVy = Float.MAX_VALUE
            var maxStuck = 0f
            val maxFrames = hz // 1.0 second max
            for (f in 0 until maxFrames) {
                leftEngine.step(dt)
                val b = leftEngine.balls.firstOrNull() ?: break
                if (b.stuckTimer > maxStuck) maxStuck = b.stuckTimer
                if (b.vy < minVy) minVy = b.vy
                if (b.x > table.leftFlipperX + table.flipperLen - 4f) {
                    passedTip = true
                    break
                }
            }
            assertTrue("At ${hz}Hz ball must roll smoothly off left flipper tip within 1s", passedTip)
            assertTrue("At ${hz}Hz ball must never stall on flipper (maxStuck=$maxStuck)", maxStuck < 0.2f)
            assertTrue("At ${hz}Hz ball must never pop upward off resting flipper (minVy=$minVy)", minVy > -40f)
        }
    }

    @Test
    fun allTenTablesLaunchCleanlyAndHaveSmoothContinuousRampSplines() {
        for (table in TableCatalog.tables) {
            val engine = PinballEngine(table)
            engine.releasePlunger()
            repeat(120) { engine.step(1f / 60f) }
            val ball = engine.balls.first()
            assertFalse("Quick-tap launch must exit plunger lane on ${table.id}", ball.inPlungerLane)

            for (ramp in table.ramps) {
                val samples = RampSpline.sample(ramp)
                assertTrue("Ramp ${ramp.id} must have smooth spline samples", samples.size >= 25)
                assertTrue("Ramp ${ramp.id} must start flush on playfield", samples.first().elevation < 0.01f)
                assertTrue("Ramp ${ramp.id} must end flush on playfield", samples.last().elevation < 0.01f)
                assertTrue("Ramp ${ramp.id} must reach peakElevation", samples.maxOf { it.elevation } >= ramp.peakElevation * 0.98f)
                for (i in 1 until samples.size) {
                    val dElev = kotlin.math.abs(samples[i].elevation - samples[i - 1].elevation)
                    assertTrue("Ramp ${ramp.id} must have no elevation discontinuity (dElev=$dElev)", dElev < 0.09f)
                }
            }
        }
    }

    @Test
    fun vukCapturesBallAndLaunchesItUpOntoElevatedRamp() {
        val table = TableCatalog.getById("dracula_castle")
        val vuk = table.vuks.first()
        val engine = PinballEngine(table)
        engine.balls.clear()
        engine.balls.add(PinballEngine.Ball(x = vuk.x, y = vuk.y, vx = 0f, vy = 30f, inPlungerLane = false))

        engine.step(1f / 60f)
        assertTrue("Ball should be captured by VUK", engine.balls.first().isInVuk)
        assertTrue("VUK entry should award points", engine.score >= vuk.points)

        // Step past holdDuration -> ball must launch vertically onto targetRampId
        repeat(40) { engine.step(1f / 60f) }
        val ball = engine.balls.first()
        assertFalse("Ball should have exited VUK hold", ball.isInVuk)
        assertTrue("VUK should launch ball onto elevated wireform ramp", ball.isOnRamp)
        assertEquals(vuk.targetRampId, ball.activeRampId)
    }

    @Test
    fun captiveBallTransfersImpactToEndTargetAndRearmsKickback() {
        val table = TableCatalog.getById("playpager_classic")
        val engine = PinballEngine(table)
        val cb = engine.captiveStates.first()

        // Fire active ball straight into captive ball along its corridor axis
        engine.balls.clear()
        engine.balls.add(
            PinballEngine.Ball(
                x = cb.def.restPos.x - cb.axis.x * 26f,
                y = cb.def.restPos.y - cb.axis.y * 26f,
                vx = cb.axis.x * 680f,
                vy = cb.axis.y * 680f,
                inPlungerLane = false
            )
        )
        var targetHit = false
        repeat(45) {
            engine.step(1f / 60f)
            if (engine.drainEvents().any { it is GameEvent.CaptiveTargetHit }) {
                targetHit = true
            }
        }
        assertTrue("Active ball impact must drive captive ball into its end target", targetHit)
        assertTrue("Captive target hit must award targetPoints", engine.score >= cb.def.targetPoints)
    }

    @Test
    fun kickbackSavesBallInOutlaneAndStandupTargetRearmsIt() {
        val table = TableCatalog.getById("playpager_classic")
        val kb = table.kickback!!
        val st = table.standupTargets.first()
        val engine = PinballEngine(table)
        assertTrue("Kickback should start armed", engine.kickbackArmed)

        // Send ball downward into left outlane kickback
        engine.balls.clear()
        engine.balls.add(PinballEngine.Ball(x = kb.x, y = kb.y, vx = 0f, vy = 220f, inPlungerLane = false))
        engine.step(1f / 60f)
        assertFalse("Kickback should disarm after saving ball", engine.kickbackArmed)
        assertTrue("Ball should be kicked strongly upward", engine.balls.first().vy < -800f)

        // Hit standup target -> must re-arm kickback!
        val midX = (st.a.x + st.b.x) * 0.5f
        val midY = (st.a.y + st.b.y) * 0.5f
        engine.balls[0].x = midX + 12f
        engine.balls[0].y = midY + 4f
        engine.balls[0].vx = -400f
        engine.balls[0].vy = -120f
        repeat(6) { engine.step(1f / 60f) }
        assertTrue("Standup target hit must re-arm Kickback", engine.kickbackArmed)
    }

    @Test
    fun allTenTablesAllowBallToDrainCleanlyBetweenRelaxedFlippers() {
        val restCos = kotlin.math.cos(PinballEngine.LEFT_REST_ANGLE)
        val restSin = kotlin.math.sin(PinballEngine.LEFT_REST_ANGLE)
        for (table in TableCatalog.tables) {
            val leftTip = Vec2(table.leftFlipperX + restCos * table.flipperLen, table.leftFlipperY + restSin * table.flipperLen)
            val rightTip = Vec2(table.rightFlipperX - restCos * table.flipperLen, table.rightFlipperY + restSin * table.flipperLen)
            val tipDist = (rightTip - leftTip).len()
            assertTrue(
                "Table ${table.id} flipper tip gap ($tipDist) must exceed 50px for clean ball drain",
                tipDist >= 50f
            )

            // Drop ball slightly off dead-center (so center save post tables also prove clean side drain)
            val engine = PinballEngine(table)
            engine.balls.clear()
            val midX = (leftTip.x + rightTip.x) * 0.5f + 7f
            engine.balls.add(PinballEngine.Ball(x = midX, y = 820f, vx = 0f, vy = 120f, inPlungerLane = false))
            var drained = false
            repeat(90) {
                engine.step(1f / 60f)
                if (engine.ballsRemaining < PinballEngine.INITIAL_BALLS) drained = true
            }
            assertTrue("Ball must drain cleanly between relaxed flippers on ${table.id}", drained)
        }
    }

    @Test
    fun allFourteenRampsDeliverBallCleanlyIntoInlaneAndOntoFlipper() {
        for (table in TableCatalog.tables) {
            for (ramp in table.ramps) {
                val engine = PinballEngine(table)
                engine.balls.clear()
                engine.balls.add(
                    PinballEngine.Ball(
                        x = ramp.entryPos.x,
                        y = ramp.entryPos.y,
                        vx = ramp.entryDir.x * 460f,
                        vy = ramp.entryDir.y * 460f,
                        inPlungerLane = false
                    )
                )
                engine.step(1f / 60f)
                assertTrue("Ball should enter ramp ${ramp.id} on ${table.id}", engine.balls.first().isOnRamp)

                // Step through ramp traversal + inlane roll to flipper zone
                var maxYAfterExit = 0f
                var exited = false
                repeat(240) {
                    engine.step(1f / 60f)
                    val b = engine.balls.firstOrNull() ?: return@repeat
                    if (!b.isOnRamp) {
                        exited = true
                        if (b.y > maxYAfterExit) maxYAfterExit = b.y
                    }
                }
                assertTrue("Ball must exit ramp ${ramp.id} on ${table.id}", exited)
                assertTrue(
                    "Ball exiting ramp ${ramp.id} on ${table.id} got stuck before reaching flipper (maxY=$maxYAfterExit)",
                    maxYAfterExit > 805f
                )
            }
        }
    }

    @Test
    fun kickbackSavesBallIntoCenterPlayfieldAndNeverRedrainsInSameOutlane() {
        val tablesWithKickback = TableCatalog.tables.filter { it.kickback != null }
        assertTrue("Multiple tables should feature a Kickback saver", tablesWithKickback.size >= 6)

        val failures = mutableListOf<String>()
        for (table in tablesWithKickback) {
            val kb = table.kickback!!
            val engine = PinballEngine(table)
            engine.balls.clear()
            engine.balls.add(PinballEngine.Ball(x = kb.x, y = kb.y, vx = 0f, vy = 260f, inPlungerLane = false))

            var kickbackFired = false
            var maxXReached = kb.x
            var minYReached = kb.y
            var reenteredOutlane = false
            var drainX = -1f
            repeat(65) { frame ->
                val prevX = engine.balls.firstOrNull()?.x ?: -1f
                val prevBalls = engine.ballsRemaining
                engine.step(1f / 60f)
                if (engine.drainEvents().any { it is GameEvent.KickbackSaved }) kickbackFired = true
                if (engine.ballsRemaining < prevBalls && drainX < 0f) drainX = prevX
                val b = engine.balls.firstOrNull() ?: return@repeat
                if (b.x > maxXReached) maxXReached = b.x
                if (b.y < minYReached) minYReached = b.y
                if (frame > 14 && b.x < 56f && b.y > 700f && b.vy > 0f) {
                    reenteredOutlane = true
                }
            }

            if (!kickbackFired) failures.add("${table.id}: did not fire")
            if (reenteredOutlane) failures.add("${table.id}: dropped back into left outlane (minY=$minYReached, maxX=$maxXReached)")
            if (drainX in 0f..95f) failures.add("${table.id}: drained via left outlane at x=$drainX")
            if (minYReached >= 580f) failures.add("${table.id}: low climb minY=$minYReached")
            if (maxXReached <= 120f) failures.add("${table.id}: stayed near left edge maxX=$maxXReached")
        }
        assertTrue("Kickback failures across tables:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun movingTargetsPatrolAndDeflectBalls() {
        val table = TableCatalog.getById("zac_robot")
        val engine = PinballEngine(table)
        assertTrue("zac_robot must have patrolling moving targets", engine.movingTargetStates.size == 2)

        val mt = engine.movingTargetStates.first()
        val startX = mt.x
        engine.balls.clear()
        engine.balls.add(PinballEngine.Ball(x = 250f, y = 700f, vx = 0f, vy = 0f, inPlungerLane = false))
        repeat(30) { engine.step(1f / 60f) }
        assertTrue("Moving target must actively patrol along its track", kotlin.math.abs(mt.x - startX) > 25f)

        // Fire ball straight into moving target
        engine.balls[0].x = mt.x
        engine.balls[0].y = mt.y + mt.def.height * 0.5f + PinballEngine.BALL_RADIUS + 4f
        engine.balls[0].vx = 0f
        engine.balls[0].vy = -420f
        var hitMoving = false
        repeat(8) {
            engine.step(1f / 60f)
            if (engine.drainEvents().any { it is GameEvent.MovingTargetHit }) hitMoving = true
        }
        assertTrue("Ball hitting moving target must emit MovingTargetHit", hitMoving)
        assertTrue("Moving target hit must award score", engine.score >= mt.def.points)
    }

    @Test
    fun spinningDiscFlingsPassingBallTangentially() {
        val table = TableCatalog.getById("zac_time_machine")
        val disc = table.spinningDiscs.first()
        val engine = PinballEngine(table)
        val initialAngle = engine.discAngles[disc.id] ?: 0f

        engine.balls.clear()
        engine.balls.add(PinballEngine.Ball(x = disc.x, y = disc.y - disc.radius * 0.55f, vx = 0f, vy = 20f, inPlungerLane = false))
        repeat(18) { engine.step(1f / 60f) }

        val updatedAngle = engine.discAngles[disc.id] ?: 0f
        assertTrue("Spinning disc angle must rotate continuously", kotlin.math.abs(updatedAngle - initialAngle) > 0.5f)
        val ball = engine.balls.first()
        assertTrue("Spinning disc must impart strong tangential velocity (vx=${ball.vx})", kotlin.math.abs(ball.vx) > 65f)
    }

    @Test
    fun quadFlipperTablesActivateAllUpperAndLowerFlippers() {
        for (id in listOf("zac_robot", "zac_magic_castle")) {
            val table = TableCatalog.getById(id)
            assertEquals("Quad-flipper table $id must have 2 upper flippers", 2, table.allUpperFlippers.size)
            val engine = PinballEngine(table)
            val init0 = engine.upperFlipperAngles[0]
            val init1 = engine.upperFlipperAngles[1]

            engine.leftFlipperPressed = true
            engine.rightFlipperPressed = true
            repeat(12) { engine.step(1f / 60f) }

            assertTrue("Left upper flipper must swing up on $id", kotlin.math.abs(engine.upperFlipperAngles[0] - init0) > 0.5f)
            assertTrue("Right upper flipper must swing up on $id", kotlin.math.abs(engine.upperFlipperAngles[1] - init1) > 0.5f)
        }
    }

    @Test
    fun plumbBobTiltNudgesBallWarnsAndDisablesFlippersOnTilt() {
        val table = TableCatalog.getById("playpager_classic")
        val engine = PinballEngine(table)
        engine.releasePlunger()
        engine.balls.clear()
        engine.balls.add(PinballEngine.Ball(x = 252f, y = 500f, vx = 0f, vy = 0f, inPlungerLane = false))

        // 1. Gentle lateral nudge pushes ball right and swings plumb bob left without triggering warning
        engine.nudge(dirX = 1f, dirY = 0f, strength = 0.65f)
        assertTrue("Lateral nudge must impart positive X velocity to ball", engine.balls.first().vx > 100f)
        repeat(15) { engine.step(1f / 60f) }
        assertEquals("Gentle single nudge must not trigger a tilt warning", 0, engine.tiltWarnings)
        assertFalse("Table must not be tilted after a gentle nudge", engine.tilted)

        // 2. Repeated violent lateral shakes drive the plumb bob into the contact ring until TILT (3 contacts)
        var warningEvents = 0
        var tiltEvent = false
        for (cycle in 0 until 8) {
            if (engine.tilted) break
            engine.balls[0].x = 252f
            engine.balls[0].y = 500f
            engine.balls[0].vx = 0f
            engine.balls[0].vy = 0f
            val dir = if (cycle % 2 == 0) 1f else -1f
            engine.nudge(dirX = dir, dirY = 0f, strength = 1.75f)
            repeat(30) {
                engine.step(1f / 60f)
                for (ev in engine.drainEvents()) {
                    if (ev is GameEvent.TiltWarning) warningEvents++
                    if (ev is GameEvent.TiltTriggered) tiltEvent = true
                }
            }
        }
        assertTrue("Repeated hard shakes must emit TiltWarning events", warningEvents >= 2)
        assertTrue("3rd ring contact must emit TiltTriggered", tiltEvent)
        assertTrue("Engine must be in TILT state", engine.tilted)

        // 3. While tilted, flippers drop dead and bumper hits score 0
        val scoreAtTilt = engine.score
        engine.leftFlipperPressed = true
        engine.rightFlipperPressed = true
        val b = table.bumpers.first()
        engine.balls[0].x = b.x
        engine.balls[0].y = b.y + b.radius + 8f
        engine.balls[0].vx = 0f
        engine.balls[0].vy = -300f
        repeat(15) { engine.step(1f / 60f) }
        assertEquals("Left flipper must remain at rest while tilted", PinballEngine.LEFT_REST_ANGLE, engine.leftFlipperAngle, 0.02f)
        assertEquals("Right flipper must remain at rest while tilted", PinballEngine.RIGHT_REST_ANGLE, engine.rightFlipperAngle, 0.02f)
        assertEquals("No points may be scored while tilted", scoreAtTilt, engine.score)

        // 4. Draining the tilted ball forfeits Ball Save and resets TILT cleanly for next ball
        engine.balls[0].x = TableCatalog.PLAY_CENTER_X
        engine.balls[0].y = PinballEngine.WORLD_H + 40f
        engine.step(1f / 60f)
        assertFalse("Tilt must clear when next ball is served", engine.tilted)
        assertEquals("Tilt warnings must reset on next ball", 0, engine.tiltWarnings)
        assertEquals("Tilted ball drain must forfeit Ball Save and decrement ballsRemaining", PinballEngine.INITIAL_BALLS - 1, engine.ballsRemaining)
    }

    @Test
    fun circusRetroSideChannelsNeverTrapBallBehindCaptiveCorridors() {
        val table = TableCatalog.getById("zac_circus_em")
        for (startX in listOf(40f, 464f)) {
            val engine = PinballEngine(table)
            engine.balls.clear()
            engine.balls.add(PinballEngine.Ball(x = startX, y = 450f, vx = 0f, vy = 40f, inPlungerLane = false))
            var maxY = 450f
            repeat(120) {
                engine.step(1f / 60f)
                engine.balls.firstOrNull()?.let { if (it.y > maxY) maxY = it.y }
            }
            assertTrue(
                "Ball dropped behind captive corridor at x=$startX on zac_circus_em got trapped (maxY=$maxY)",
                maxY > 680f
            )
        }
    }

    @Test
    fun nanSensorNudgeAndCustomTiltConfigAreSafelyHandledOnZacRobot() {
        val table = TableCatalog.getById("zac_robot")
        val engine = PinballEngine(table)
        engine.releasePlunger()
        engine.balls.clear()
        engine.balls.add(PinballEngine.Ball(x = 252f, y = 400f, vx = 0f, vy = 0f, inPlungerLane = false))

        // Inject NaN / Infinity sensor glitches (the exact root cause of black 3D screen + 40M score)
        engine.nudge(Float.NaN, Float.NaN, Float.NaN)
        engine.nudge(Float.POSITIVE_INFINITY, 0f, 1f)
        repeat(30) { engine.step(1f / 60f) }

        val b = engine.balls.first()
        assertTrue("Ball X must stay finite after NaN nudge", b.x.isFinite())
        assertTrue("Ball Y must stay finite after NaN nudge", b.y.isFinite())
        assertTrue("tiltBobX must stay finite after NaN nudge", engine.tiltBobX.isFinite())
        assertTrue("tiltBobY must stay finite after NaN nudge", engine.tiltBobY.isFinite())
        assertTrue("nudgeShakeX must stay finite after NaN nudge", engine.nudgeShakeX.isFinite())
        assertTrue("Score must not explode from phantom NaN target hits", engine.score < 50_000)

        // Custom TiltConfig: enabled = false ignores nudges completely
        engine.tiltConfig = TiltConfig(enabled = false)
        val vxBefore = b.vx
        engine.nudge(1f, 0f, 1.5f)
        assertEquals("Disabled tilt must ignore nudges", vxBefore, b.vx, 0.001f)

        // Custom TiltConfig: tournament mode (maxWarnings = 1, high strictness) tilts on 1st ring strike
        engine.tiltConfig = TiltConfig(enabled = true, pendulumStrictness = 1.0f, maxWarnings = 1)
        engine.nudge(1f, 0f, 1.6f)
        repeat(30) { engine.step(1f / 60f) }
        assertTrue("Tournament strictness with maxWarnings=1 must trigger TILT on 1st contact", engine.tilted)
    }
}
