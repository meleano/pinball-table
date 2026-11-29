package com.example.pinballtable

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-precision 2D sub-stepped Pinball physics & arcade rules engine.
 * Features realistic material elasticity & tangential friction, velocity restitution threshold
 * (eliminating micro-bounce chatter and allowing true flipper ball cradling/trapping),
 * solenoid cooldowns on pop bumpers & slingshots, rubber posts, elevated wireform ramps,
 * optional upper mini-flippers, multiball, portals, saucers, spinners, and kickbacks.
 */
class PinballEngine(var table: TableDefinition = TableCatalog.tables.first()) {

    companion object {
        const val WORLD_W = TableCatalog.WORLD_W
        const val WORLD_H = TableCatalog.WORLD_H
        const val BALL_RADIUS = 12f

        // Realistic ~6.5-degree pinball playfield slope gravity & rolling resistance
        const val GRAVITY = 920f
        const val ROLLING_DRAG = 0.9985f
        const val MAX_BALL_SPEED = 1500f
        const val SUBSTEPS = 10

        /** Normal impact speed below which restitution smoothly drops to 0 (clean rolling, no micro-bounce chatter). */
        const val RESTITUTION_THRESHOLD = 72f

        /** Mechanical solenoid reset cooldown (seconds) so bumpers/slingshots never machine-gun fire. */
        const val SOLENOID_COOLDOWN = 0.095f

        // Flipper kinematics (radians)
        const val LEFT_REST_ANGLE = 0.46f
        const val LEFT_ACTIVE_ANGLE = -0.50f
        const val RIGHT_REST_ANGLE = (PI - 0.46).toFloat()
        const val RIGHT_ACTIVE_ANGLE = (PI + 0.50).toFloat()
        const val FLIPPER_UP_SPEED = 19.5f
        const val FLIPPER_DOWN_SPEED = 13.0f
        const val FLIPPER_RADIUS = 8.5f

        const val INITIAL_BALLS = 3
        const val MAX_MULTIPLIER = 5
        const val MAX_ACTIVE_BALLS = 3
    }

    data class Ball(
        var x: Float,
        var y: Float,
        var vx: Float = 0f,
        var vy: Float = 0f,
        var inPlungerLane: Boolean = true,
        var portalCooldown: Float = 0f,
        var saucerHoldTimer: Float = 0f,
        var heldSaucerId: String? = null,
        var activeRampId: String? = null,
        var rampSegIdx: Int = 0,
        var rampSegT: Float = 0f,
        var rampCooldown: Float = 0f,
        var stuckTimer: Float = 0f,
        val trail: ArrayDeque<Vec2> = ArrayDeque(12)
    ) {
        val isOnRamp: Boolean get() = activeRampId != null
    }

    enum class Phase { READY, PLAYING, PAUSED, GAMEOVER }

    val balls = mutableListOf<Ball>()
    var phase: Phase = Phase.READY
        private set

    var score: Int = 0
        private set
    var ballsRemaining: Int = INITIAL_BALLS
        private set
    var multiplier: Int = 1
        private set
    var extraBallAwarded: Boolean = false
        private set
    var kickbackArmed: Boolean = true
        private set

    /** 8-second Ball Saver after launching each ball (like real Williams/Stern machines!). */
    var ballSaveTimer: Float = 0f
        private set

    /** Bash Toy progress & hit flash. */
    var bashToyHits: Int = 0
        private set
    var bashToyFlash: Float = 0f
        private set

    /** Precomputed island polygon edges for fast substep collision. */
    private var islandEdges: List<WallSegment> = emptyList()

    // Controls
    var leftFlipperPressed: Boolean = false
    var rightFlipperPressed: Boolean = false
    var plungerHeld: Boolean = false
    var plungerCharge: Float = 0f
        private set

    // Flipper kinematics
    var leftFlipperAngle: Float = LEFT_REST_ANGLE
        private set
    var rightFlipperAngle: Float = RIGHT_REST_ANGLE
        private set
    var upperFlipperAngle: Float = RIGHT_REST_ANGLE
        private set
    private var leftFlipperOmega: Float = 0f
    private var rightFlipperOmega: Float = 0f
    private var upperFlipperOmega: Float = 0f
    private var prevLeftPressed = false
    private var prevRightPressed = false

    // Interactive states & mechanical solenoid cooldowns
    val bumperFlash = mutableMapOf<String, Float>()
    val slingshotFlash = mutableMapOf<String, Float>()
    private val solenoidCooldowns = mutableMapOf<String, Float>()
    val rolloverLit = mutableMapOf<String, Boolean>()
    val targetDropped = mutableMapOf<String, Boolean>()
    val spinnerAngle = mutableMapOf<String, Float>()
    val spinnerSpeed = mutableMapOf<String, Float>()
    private val rolloverInside = mutableMapOf<String, Boolean>()
    private val spinnerInside = mutableMapOf<String, Boolean>()

    var bannerText: String? = null
        private set
    var bannerTimer: Float = 0f
        private set

    private val pendingEvents = mutableListOf<GameEvent>()
    private var rngSeed = 1337

    init {
        resetGame(table)
    }

    fun resetGame(newTable: TableDefinition = this.table) {
        table = newTable
        score = 0
        ballsRemaining = INITIAL_BALLS
        multiplier = 1
        extraBallAwarded = false
        kickbackArmed = table.kickback != null
        ballSaveTimer = 0f
        bashToyHits = 0
        bashToyFlash = 0f
        islandEdges = table.islands.flatMap { isl ->
            val pts = isl.points
            if (pts.size < 2) emptyList()
            else pts.indices.map { i -> WallSegment(pts[i], pts[(i + 1) % pts.size], isl.material) }
        }
        leftFlipperPressed = false
        rightFlipperPressed = false
        prevLeftPressed = false
        prevRightPressed = false
        plungerHeld = false
        plungerCharge = 0f
        leftFlipperAngle = LEFT_REST_ANGLE
        rightFlipperAngle = RIGHT_REST_ANGLE
        upperFlipperAngle = if (table.upperFlipper?.isRightSide == false) LEFT_REST_ANGLE else RIGHT_REST_ANGLE
        leftFlipperOmega = 0f
        rightFlipperOmega = 0f
        upperFlipperOmega = 0f
        bannerText = null
        bannerTimer = 0f

        resetTableElements()
        balls.clear()
        spawnBallInPlunger()
        phase = Phase.READY
    }

    private fun resetTableElements() {
        bumperFlash.clear()
        slingshotFlash.clear()
        solenoidCooldowns.clear()
        rolloverLit.clear()
        targetDropped.clear()
        spinnerAngle.clear()
        spinnerSpeed.clear()
        rolloverInside.clear()
        spinnerInside.clear()
        table.rollovers.forEach { rolloverLit[it.id] = false }
        table.dropTargets.forEach { targetDropped[it.id] = false }
        table.spinners.forEach {
            spinnerAngle[it.id] = 0f
            spinnerSpeed[it.id] = 0f
        }
    }

    private fun spawnBallInPlunger() {
        balls.add(Ball(TableCatalog.PLUNGER_X, TableCatalog.PLUNGER_REST_Y, 0f, 0f, inPlungerLane = true))
    }

    fun isLaunchAvailable(): Boolean {
        if (phase == Phase.GAMEOVER || phase == Phase.PAUSED) return false
        return balls.any { it.inPlungerLane && it.y > 760f && abs(it.vy) < 120f }
    }

    fun togglePause() {
        phase = when (phase) {
            Phase.PLAYING -> Phase.PAUSED
            Phase.PAUSED -> if (isLaunchAvailable() && balls.size == 1) Phase.READY else Phase.PLAYING
            else -> phase
        }
    }

    fun setPaused(paused: Boolean) {
        if (paused && phase == Phase.PLAYING) phase = Phase.PAUSED
        else if (!paused && phase == Phase.PAUSED) {
            phase = if (isLaunchAvailable() && balls.size == 1) Phase.READY else Phase.PLAYING
        }
    }

    fun releasePlunger() {
        if (!isLaunchAvailable()) {
            plungerHeld = false
            plungerCharge = 0f
            return
        }
        val power = plungerCharge.coerceIn(0.30f, 1.0f)
        val jitter = (nextRandUnit() - 0.5f) * 55f
        // Tuned for GRAVITY=920: even a quick tap (~1468) cleanly clears the top arch and enters play!
        val launchSpeed = 1360f + power * 360f + jitter

        for (ball in balls) {
            if (ball.inPlungerLane && ball.y > 760f) {
                ball.vy = -launchSpeed
                ball.vx = -5f
            }
        }
        plungerHeld = false
        plungerCharge = 0f
        phase = Phase.PLAYING
        // Activate 8-second Ball Saver when launching a single ball!
        if (balls.size == 1 && ballSaveTimer <= 0f) {
            ballSaveTimer = 8.0f
        }
        pendingEvents.add(GameEvent.PlungerRelease(power))
    }

    fun drainEvents(): List<GameEvent> {
        if (pendingEvents.isEmpty()) return emptyList()
        val copy = pendingEvents.toList()
        pendingEvents.clear()
        return copy
    }

    private fun nextRandUnit(): Float {
        rngSeed = (rngSeed * 1103515245 + 12345) and 0x7fffffff
        return (rngSeed % 1000) / 1000f
    }

    fun step(dtSec: Float) {
        val clampedDt = dtSec.coerceIn(0.001f, 0.033f)
        if (phase == Phase.PAUSED || phase == Phase.GAMEOVER) return

        decayTimers(clampedDt)

        if (leftFlipperPressed && !prevLeftPressed) pendingEvents.add(GameEvent.FlipperUp)
        else if (!leftFlipperPressed && prevLeftPressed) pendingEvents.add(GameEvent.FlipperDown)
        if (rightFlipperPressed && !prevRightPressed) pendingEvents.add(GameEvent.FlipperUp)
        else if (!rightFlipperPressed && prevRightPressed) pendingEvents.add(GameEvent.FlipperDown)
        prevLeftPressed = leftFlipperPressed
        prevRightPressed = rightFlipperPressed

        if (plungerHeld && isLaunchAvailable()) {
            plungerCharge = (plungerCharge + clampedDt * 1.15f).coerceAtMost(1f)
        } else if (!plungerHeld) {
            plungerCharge = (plungerCharge - clampedDt * 4f).coerceAtLeast(0f)
        }

        val subDt = clampedDt / SUBSTEPS
        for (stepIdx in 0 until SUBSTEPS) {
            updateFlippers(subDt)
            updateBallsSubstep(subDt)
            resolveBallToBallCollisions()
        }

        val drained = mutableListOf<Ball>()
        for (ball in balls) {
            if (!ball.inPlungerLane || abs(ball.vy) > 40f) {
                if (ball.trail.size >= 10) ball.trail.removeFirst()
                ball.trail.addLast(Vec2(ball.x, ball.y))
            }
            if (!ball.isOnRamp && ball.y - BALL_RADIUS > WORLD_H + 14f) {
                drained.add(ball)
            }
        }
        if (drained.isNotEmpty()) {
            balls.removeAll(drained)
            handleBallDrained()
        }
    }

    private fun decayTimers(dt: Float) {
        val bIter = bumperFlash.entries.iterator()
        while (bIter.hasNext()) {
            val e = bIter.next()
            val v = e.value - dt * 5.0f
            if (v <= 0f) bIter.remove() else e.setValue(v)
        }
        val sIter = slingshotFlash.entries.iterator()
        while (sIter.hasNext()) {
            val e = sIter.next()
            val v = e.value - dt * 5.5f
            if (v <= 0f) sIter.remove() else e.setValue(v)
        }
        val cIter = solenoidCooldowns.entries.iterator()
        while (cIter.hasNext()) {
            val e = cIter.next()
            val v = e.value - dt
            if (v <= 0f) cIter.remove() else e.setValue(v)
        }
        for (sp in table.spinners) {
            val spd = spinnerSpeed[sp.id] ?: 0f
            if (spd > 0.2f) {
                val prevAngle = spinnerAngle[sp.id] ?: 0f
                val newAngle = prevAngle + spd * dt
                if ((prevAngle / PI).toInt() != (newAngle / PI).toInt()) {
                    val pts = addScore(sp.pointsPerSpin)
                    pendingEvents.add(GameEvent.SpinnerTick(sp.x, sp.y, pts))
                }
                spinnerAngle[sp.id] = newAngle
                spinnerSpeed[sp.id] = (spd * (1f - dt * 2.1f)).coerceAtLeast(0f)
            }
        }
        if (bannerTimer > 0f) {
            bannerTimer = (bannerTimer - dt).coerceAtLeast(0f)
            if (bannerTimer <= 0f) bannerText = null
        }
        if (ballSaveTimer > 0f && phase == Phase.PLAYING && balls.any { !it.inPlungerLane }) {
            ballSaveTimer = (ballSaveTimer - dt).coerceAtLeast(0f)
        }
        if (bashToyFlash > 0f) {
            bashToyFlash = (bashToyFlash - dt * 5f).coerceAtLeast(0f)
        }
    }

    private fun stepAngle(current: Float, target: Float, upSpeed: Float, downSpeed: Float, isPressing: Boolean, dt: Float): Pair<Float, Float> {
        val diff = target - current
        val maxStep = (if (isPressing) upSpeed else downSpeed) * dt
        val next = when {
            abs(diff) <= maxStep -> target
            diff > 0f -> current + maxStep
            else -> current - maxStep
        }
        return next to ((next - current) / dt)
    }

    private fun updateFlippers(dt: Float) {
        val (lNext, lOm) = stepAngle(
            leftFlipperAngle,
            if (leftFlipperPressed) LEFT_ACTIVE_ANGLE else LEFT_REST_ANGLE,
            FLIPPER_UP_SPEED, FLIPPER_DOWN_SPEED, leftFlipperPressed, dt
        )
        leftFlipperAngle = lNext
        leftFlipperOmega = lOm

        val (rNext, rOm) = stepAngle(
            rightFlipperAngle,
            if (rightFlipperPressed) RIGHT_ACTIVE_ANGLE else RIGHT_REST_ANGLE,
            FLIPPER_UP_SPEED, FLIPPER_DOWN_SPEED, rightFlipperPressed, dt
        )
        rightFlipperAngle = rNext
        rightFlipperOmega = rOm

        table.upperFlipper?.let { uf ->
            val pressed = if (uf.isRightSide) rightFlipperPressed else leftFlipperPressed
            val target = if (uf.isRightSide) {
                if (pressed) RIGHT_ACTIVE_ANGLE else RIGHT_REST_ANGLE
            } else {
                if (pressed) LEFT_ACTIVE_ANGLE else LEFT_REST_ANGLE
            }
            val (uNext, uOm) = stepAngle(upperFlipperAngle, target, FLIPPER_UP_SPEED * 1.05f, FLIPPER_DOWN_SPEED, pressed, dt)
            upperFlipperAngle = uNext
            upperFlipperOmega = uOm
        }
    }

    private fun updateBallsSubstep(dt: Float) {
        val count = balls.size
        for (idx in 0 until count) {
            val ball = balls[idx]
            if (ball.portalCooldown > 0f) ball.portalCooldown = (ball.portalCooldown - dt).coerceAtLeast(0f)
            if (ball.rampCooldown > 0f) ball.rampCooldown = (ball.rampCooldown - dt).coerceAtLeast(0f)

            // 1. Elevated wireform ramp traversal
            if (ball.activeRampId != null) {
                stepBallOnRamp(ball, dt)
                continue
            }

            // 2. Smooth damped capture & solenoid eject inside bonus saucer
            if (ball.saucerHoldTimer > 0f) {
                val saucer = table.saucers.firstOrNull { it.id == ball.heldSaucerId }
                if (saucer != null) {
                    // Gently pull ball to pocket center
                    ball.x += (saucer.x - ball.x) * min(1f, dt * 18f)
                    ball.y += (saucer.y - ball.y) * min(1f, dt * 18f)
                }
                ball.saucerHoldTimer -= dt
                if (ball.saucerHoldTimer <= 0f) {
                    ball.heldSaucerId = null
                    if (saucer != null) {
                        val dir = saucer.kickDir.normalized()
                        ball.vx = dir.x * saucer.kickSpeed
                        ball.vy = dir.y * saucer.kickSpeed
                        ball.x = saucer.x + dir.x * (saucer.radius + BALL_RADIUS + 4f)
                        ball.y = saucer.y + dir.y * (saucer.radius + BALL_RADIUS + 4f)
                        if (saucer.triggersMultiball) maybeTriggerMultiball()
                    }
                }
                continue
            }

            // 3. Integrate 6.5° slope gravity & gentle rolling drag
            ball.vy += GRAVITY * dt
            ball.vx *= ROLLING_DRAG
            ball.vy *= ROLLING_DRAG

            val speedSq = ball.vx * ball.vx + ball.vy * ball.vy
            if (speedSq > MAX_BALL_SPEED * MAX_BALL_SPEED) {
                val scale = MAX_BALL_SPEED / sqrt(speedSq)
                ball.vx *= scale
                ball.vy *= scale
            }

            ball.x += ball.vx * dt
            ball.y += ball.vy * dt

            if (ball.inPlungerLane && ball.x < TableCatalog.PLAY_RIGHT - BALL_RADIUS) {
                ball.inPlungerLane = false
            }

            // Plunger resting contact
            if (ball.inPlungerLane && ball.y > TableCatalog.PLUNGER_REST_Y) {
                val plungerTop = TableCatalog.PLUNGER_REST_Y + plungerCharge * 18f
                if (ball.y > plungerTop) {
                    ball.y = plungerTop
                    if (ball.vy > 0f) ball.vy = 0f
                    ball.vx *= 0.7f
                }
            }

            // 4. Physical collisions with material restitution & tangential friction
            for (wall in table.walls) {
                collideBallWithSegment(ball, wall)
            }
            for (edge in islandEdges) {
                collideBallWithSegment(ball, edge)
            }
            for (post in table.posts) {
                collideBallWithPost(ball, post)
            }
            table.bashToy?.let { bt -> collideBallWithBashToy(ball, bt) }
            table.magnet?.let { mag -> applyMagnetForce(ball, mag, dt) }

            // 5. Flippers (main left/right + optional upper mini-flipper)
            collideBallWithFlipper(
                ball, Vec2(TableCatalog.LEFT_FLIPPER_X, TableCatalog.FLIPPER_Y),
                TableCatalog.FLIPPER_LEN, leftFlipperAngle, leftFlipperOmega
            )
            collideBallWithFlipper(
                ball, Vec2(TableCatalog.RIGHT_FLIPPER_X, TableCatalog.FLIPPER_Y),
                TableCatalog.FLIPPER_LEN, rightFlipperAngle, rightFlipperOmega
            )
            table.upperFlipper?.let { uf ->
                collideBallWithFlipper(ball, uf.pivot, uf.length, upperFlipperAngle, upperFlipperOmega)
            }

            // 6. Active mechanical playfield elements
            for (bumper in table.bumpers) collideBallWithBumper(ball, bumper)
            for (sling in table.slingshots) collideBallWithSlingshot(ball, sling)
            for (target in table.dropTargets) {
                if (targetDropped[target.id] != true) collideBallWithDropTarget(ball, target)
            }
            for (rollover in table.rollovers) checkRollover(ball, rollover)
            for (ramp in table.ramps) {
                if (checkRampEntry(ball, ramp)) break
            }
            if (ball.isOnRamp) continue
            for (portal in table.portals) checkPortal(ball, portal)
            for (saucer in table.saucers) checkSaucer(ball, saucer)
            for (spinner in table.spinners) checkSpinner(ball, spinner)

            // 7. Kickback saver in left outlane (launches cleanly up-and-right back into the upper playfield!)
            table.kickback?.let { kb ->
                if (kickbackArmed) {
                    val dx = ball.x - kb.x
                    val dy = ball.y - kb.y
                    if (dx * dx + dy * dy < (kb.radius + BALL_RADIUS) * (kb.radius + BALL_RADIUS) && ball.vy > 0f) {
                        ball.vy = -max(kb.kickSpeed, 1080f)
                        ball.vx = 210f
                        kickbackArmed = false
                        showBanner("¡KICKBACK SALVADO!")
                        pendingEvents.add(GameEvent.KickbackSaved(kb.x, kb.y))
                    }
                }
            }

            // Gentle anti-stuck safeguard (never interrupts intentional ball cradling on a held flipper!)
            val holdingAnyFlipper = leftFlipperPressed || rightFlipperPressed
            if (!ball.inPlungerLane && !holdingAnyFlipper) {
                if (ball.vx * ball.vx + ball.vy * ball.vy < 14f * 14f) {
                    ball.stuckTimer += dt
                    if (ball.stuckTimer > 1.4f) {
                        ball.vx += if (ball.x < TableCatalog.PLAY_CENTER_X) 150f else -150f
                        ball.vy -= 210f
                        ball.stuckTimer = 0f
                    }
                } else {
                    ball.stuckTimer = 0f
                }
            } else {
                ball.stuckTimer = 0f
            }
        }
    }

    private fun effectiveRestitution(baseRestitution: Float, impactSpeed: Float): Float {
        if (impactSpeed <= RESTITUTION_THRESHOLD) return 0f
        val ramp = ((impactSpeed - RESTITUTION_THRESHOLD) / 90f).coerceIn(0f, 1f)
        return baseRestitution * ramp
    }

    private fun collideBallWithSegment(ball: Ball, wall: WallSegment) {
        if (wall.isOneWayGate) {
            val vDot = ball.vx * wall.allowedDir.x + ball.vy * wall.allowedDir.y
            if (vDot > 0f) return
        }
        val ab = wall.b - wall.a
        val abLenSq = ab.lenSq()
        if (abLenSq < 1e-6f) return
        val ap = Vec2(ball.x - wall.a.x, ball.y - wall.a.y)
        val t = (ap.dot(ab) / abLenSq).coerceIn(0f, 1f)
        val closest = wall.a + ab * t
        val dx = ball.x - closest.x
        val dy = ball.y - closest.y
        val distSq = dx * dx + dy * dy
        if (distSq >= BALL_RADIUS * BALL_RADIUS || distSq < 1e-8f) return

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist
        val pen = BALL_RADIUS - dist
        ball.x += nx * pen
        ball.y += ny * pen

        val vn = ball.vx * nx + ball.vy * ny
        if (vn < 0f) {
            val e = effectiveRestitution(wall.material.restitution, -vn)
            val impulse = -(1f + e) * vn
            ball.vx += nx * impulse
            ball.vy += ny * impulse

            // Tangential surface friction (realistic rolling along steel/wood/rubber)
            val tx = -ny
            val ty = nx
            val vt = ball.vx * tx + ball.vy * ty
            val fric = (wall.material.friction * abs(vn)).coerceAtMost(abs(vt) * 0.35f)
            if (abs(vt) > 1e-3f) {
                val sign = if (vt > 0f) 1f else -1f
                ball.vx -= tx * sign * fric
                ball.vy -= ty * sign * fric
            }
        }
    }

    private fun collideBallWithBashToy(ball: Ball, bt: BashToyDef) {
        val halfW = bt.width / 2f
        val halfH = bt.height / 2f
        val cx = ball.x.coerceIn(bt.x - halfW, bt.x + halfW)
        val cy = ball.y.coerceIn(bt.y - halfH, bt.y + halfH)
        val dx = ball.x - cx
        val dy = ball.y - cy
        val distSq = dx * dx + dy * dy
        if (distSq >= BALL_RADIUS * BALL_RADIUS || distSq < 1e-8f) return

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist
        ball.x = cx + nx * (BALL_RADIUS + 0.8f)
        ball.y = cy + ny * (BALL_RADIUS + 0.8f)

        val vn = ball.vx * nx + ball.vy * ny
        if (vn < 0f) {
            val onCooldown = (solenoidCooldowns[bt.id] ?: 0f) > 0f
            val e = effectiveRestitution(SurfaceMaterial.RUBBER_BAND.restitution, -vn)
            val imp = -(1f + e) * vn
            ball.vx += nx * imp
            ball.vy += ny * imp

            if (!onCooldown && vn < -55f) {
                solenoidCooldowns[bt.id] = 0.25f
                bashToyFlash = 1f
                bashToyHits++
                if (bashToyHits >= bt.hitsToDestroy) {
                    bashToyHits = 0
                    val bonus = addScore(bt.destroyBonus)
                    multiplier = (multiplier + 1).coerceAtMost(MAX_MULTIPLIER)
                    showBanner("¡${bt.label} DESTRUIDO! +$bonus")
                    pendingEvents.add(GameEvent.BashToyDestroyed(bt.id, bt.label, bt.x, bt.y, bonus))
                    maybeTriggerMultiball()
                } else {
                    val pts = addScore(bt.hitPoints)
                    pendingEvents.add(GameEvent.BashToyHit(bt.id, bt.x, bt.y, bashToyHits, bt.hitsToDestroy, pts))
                }
            }
        }
    }

    private fun applyMagnetForce(ball: Ball, mag: MagnetDef, dt: Float) {
        if (ball.inPlungerLane) return
        val dx = mag.x - ball.x
        val dy = mag.y - ball.y
        val distSq = dx * dx + dy * dy
        if (distSq > mag.radius * mag.radius || distSq < 16f) return
        val dist = sqrt(distSq)
        val factor = 1f - (dist / mag.radius)
        val nx = dx / dist
        val ny = dy / dist
        // Tangential swirl + gentle centering pull
        val tx = -ny
        val ty = nx
        ball.vx += (tx * mag.swirlStrength + nx * 180f) * factor * dt
        ball.vy += (ty * mag.swirlStrength + ny * 180f) * factor * dt
    }

    private fun collideBallWithPost(ball: Ball, post: RubberPostDef) {
        val dx = ball.x - post.x
        val dy = ball.y - post.y
        val minDist = BALL_RADIUS + post.radius
        val distSq = dx * dx + dy * dy
        if (distSq >= minDist * minDist || distSq < 1e-8f) return

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist
        ball.x = post.x + nx * minDist
        ball.y = post.y + ny * minDist

        val vn = ball.vx * nx + ball.vy * ny
        if (vn < 0f) {
            val e = effectiveRestitution(SurfaceMaterial.RUBBER_BAND.restitution, -vn)
            val impulse = -(1f + e) * vn
            ball.vx += nx * impulse
            ball.vy += ny * impulse
        }
    }

    private fun collideBallWithFlipper(ball: Ball, pivot: Vec2, length: Float, angle: Float, omega: Float) {
        val dir = Vec2(cos(angle), sin(angle))
        val tip = pivot + dir * length
        val ab = tip - pivot
        val abLenSq = ab.lenSq()
        val ap = Vec2(ball.x - pivot.x, ball.y - pivot.y)
        val t = (ap.dot(ab) / abLenSq).coerceIn(0f, 1f)
        val closest = pivot + ab * t

        val dx = ball.x - closest.x
        val dy = ball.y - closest.y
        val minDist = BALL_RADIUS + FLIPPER_RADIUS
        val distSq = dx * dx + dy * dy
        if (distSq >= minDist * minDist || distSq < 1e-8f) return

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist

        // Depenetrate
        val pen = minDist - dist
        ball.x += nx * pen
        ball.y += ny * pen

        // True rigid-body surface velocity at contact lever arm r = t * length
        val rFromPivot = t * length
        val surfVx = -sin(angle) * omega * rFromPivot
        val surfVy = cos(angle) * omega * rFromPivot

        val relVx = ball.vx - surfVx
        val relVy = ball.vy - surfVy
        val relVn = relVx * nx + relVy * ny

        if (relVn < 0f) {
            val swinging = abs(omega) > 1.5f
            // Low restitution when resting/holding allows authentic ball cradling & trapping!
            val baseE = if (swinging) 0.58f else 0.26f
            val e = effectiveRestitution(baseE, -relVn)
            val j = -(1f + e) * relVn
            ball.vx += nx * j
            ball.vy += ny * j

            // Rubber sleeve tangential grip transfers controlled directional spin
            val tx = -ny
            val ty = nx
            val relVt = relVx * tx + relVy * ty
            val grip = if (swinging) 0.14f else 0.18f
            ball.vx -= tx * relVt * grip
            ball.vy -= ty * relVt * grip
        }
    }

    private fun collideBallWithBumper(ball: Ball, bumper: PopBumperDef) {
        val dx = ball.x - bumper.x
        val dy = ball.y - bumper.y
        val minDist = BALL_RADIUS + bumper.radius
        val distSq = dx * dx + dy * dy
        if (distSq >= minDist * minDist || distSq < 1e-8f) return

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist
        ball.x = bumper.x + nx * (minDist + 0.8f)
        ball.y = bumper.y + ny * (minDist + 0.8f)

        val vn = ball.vx * nx + ball.vy * ny
        val onCooldown = (solenoidCooldowns[bumper.id] ?: 0f) > 0f

        if (!onCooldown && vn < -35f) {
            // Fire mechanical pop-bumper solenoid with slight natural scatter to avoid dead loops
            val scatter = (nextRandUnit() - 0.5f) * 0.16f
            val ca = cos(scatter)
            val sa = sin(scatter)
            val kx = nx * ca - ny * sa
            val ky = nx * sa + ny * ca
            val outSpeed = max(bumper.kickSpeed, (-vn) * 0.9f + 220f)
            ball.vx = kx * outSpeed
            ball.vy = ky * outSpeed

            solenoidCooldowns[bumper.id] = SOLENOID_COOLDOWN
            bumperFlash[bumper.id] = 1f
            val pts = addScore(bumper.points)
            pendingEvents.add(GameEvent.BumperHit(bumper.id, bumper.x, bumper.y, pts))
        } else if (vn < 0f) {
            // Passive rubber skirt rebound while solenoid is resetting
            val e = effectiveRestitution(SurfaceMaterial.RUBBER_BAND.restitution, -vn)
            val imp = -(1f + e) * vn
            ball.vx += nx * imp
            ball.vy += ny * imp
        }
    }

    private fun collideBallWithSlingshot(ball: Ball, sling: SlingshotDef) {
        val kicked = collideWithSlingshotFace(ball, sling)
        if (kicked) {
            solenoidCooldowns[sling.id] = 0.22f
            slingshotFlash[sling.id] = 1f
            val midX = (sling.a.x + sling.c.x) / 2f
            val midY = (sling.a.y + sling.c.y) / 2f
            val pts = addScore(sling.points)
            pendingEvents.add(GameEvent.SlingshotHit(sling.id, midX, midY, pts))
        }
        // Passive outer/bottom sides use smooth low-bounce material so inlane balls roll cleanly onto flippers
        collideBallWithSegment(ball, WallSegment(sling.a, sling.b, SurfaceMaterial.STEEL_RAIL))
        collideBallWithSegment(ball, WallSegment(sling.b, sling.c, SurfaceMaterial.STEEL_RAIL))
    }

    private fun collideWithSlingshotFace(ball: Ball, sling: SlingshotDef): Boolean {
        val a = sling.a
        val b = sling.c
        val ab = b - a
        val abLenSq = ab.lenSq()
        if (abLenSq < 1e-6f) return false
        val ap = Vec2(ball.x - a.x, ball.y - a.y)
        val t = (ap.dot(ab) / abLenSq).coerceIn(0f, 1f)
        val closest = a + ab * t
        val dx = ball.x - closest.x
        val dy = ball.y - closest.y
        val distSq = dx * dx + dy * dy
        if (distSq >= BALL_RADIUS * BALL_RADIUS || distSq < 1e-8f) return false

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist
        ball.x = closest.x + nx * (BALL_RADIUS + 0.8f)
        ball.y = closest.y + ny * (BALL_RADIUS + 0.8f)

        val vn = ball.vx * nx + ball.vy * ny
        val onCooldown = (solenoidCooldowns[sling.id] ?: 0f) > 0f
        // Only fire solenoid on a firm hit (t in middle 75% of face, inward speed > 85) and lift upward to prevent ping-ponging into outlanes!
        if (!onCooldown && vn < -85f && t in 0.12f..0.88f) {
            val liftDir = Vec2(nx * 0.62f, (ny - 0.65f)).normalized()
            val scatter = (nextRandUnit() - 0.5f) * 0.18f
            val ca = cos(scatter)
            val sa = sin(scatter)
            val kx = liftDir.x * ca - liftDir.y * sa
            val ky = liftDir.x * sa + liftDir.y * ca
            val speed = (sling.kickSpeed * 0.82f).coerceIn(360f, 470f)
            ball.vx = kx * speed
            ball.vy = ky * speed
            return true
        } else if (vn < 0f) {
            val e = effectiveRestitution(0.45f, -vn)
            val imp = -(1f + e) * vn
            ball.vx += nx * imp
            ball.vy += ny * imp
        }
        return false
    }

    private fun checkRampEntry(ball: Ball, ramp: RampDef): Boolean {
        if (ball.rampCooldown > 0f || ball.inPlungerLane) return false
        val dx = ball.x - ramp.entryPos.x
        val dy = ball.y - ramp.entryPos.y
        if (dx * dx + dy * dy > ramp.entryRadius * ramp.entryRadius) return false

        val speed = sqrt(ball.vx * ball.vx + ball.vy * ball.vy)
        if (speed < ramp.minSpeed) return false
        val dir = ramp.entryDir.normalized()
        val align = (ball.vx * dir.x + ball.vy * dir.y) / speed
        if (align < 0.45f) return false

        ball.activeRampId = ramp.id
        ball.rampSegIdx = 0
        ball.rampSegT = 0f
        val pts = addScore(ramp.points)
        showBanner("¡${ramp.label}! +$pts")
        pendingEvents.add(GameEvent.RampShot(ramp.id, ramp.label, ramp.entryPos.x, ramp.entryPos.y, pts))
        return true
    }

    private fun stepBallOnRamp(ball: Ball, dt: Float) {
        val ramp = table.ramps.firstOrNull { it.id == ball.activeRampId }
        if (ramp == null || ramp.path.size < 2) {
            ball.activeRampId = null
            return
        }
        val travelSpeed = 620f
        var remaining = travelSpeed * dt
        while (remaining > 0f && ball.rampSegIdx < ramp.path.size - 1) {
            val p0 = ramp.path[ball.rampSegIdx]
            val p1 = ramp.path[ball.rampSegIdx + 1]
            val segLen = (p1 - p0).len().coerceAtLeast(1f)
            val distLeftInSeg = segLen * (1f - ball.rampSegT)
            if (remaining < distLeftInSeg) {
                ball.rampSegT += remaining / segLen
                remaining = 0f
            } else {
                remaining -= distLeftInSeg
                ball.rampSegIdx++
                ball.rampSegT = 0f
            }
        }
        if (ball.rampSegIdx >= ramp.path.size - 1) {
            val end = ramp.path.last()
            ball.x = end.x
            ball.y = end.y
            ball.vx = ramp.exitVel.x
            ball.vy = ramp.exitVel.y
            ball.activeRampId = null
            ball.rampCooldown = 1.0f
        } else {
            val p0 = ramp.path[ball.rampSegIdx]
            val p1 = ramp.path[ball.rampSegIdx + 1]
            ball.x = p0.x + (p1.x - p0.x) * ball.rampSegT
            ball.y = p0.y + (p1.y - p0.y) * ball.rampSegT
        }
    }

    private fun collideBallWithDropTarget(ball: Ball, target: DropTargetDef) {
        val ab = target.b - target.a
        val abLenSq = ab.lenSq()
        if (abLenSq < 1e-6f) return
        val ap = Vec2(ball.x - target.a.x, ball.y - target.a.y)
        val t = (ap.dot(ab) / abLenSq).coerceIn(0f, 1f)
        val closest = target.a + ab * t
        val dx = ball.x - closest.x
        val dy = ball.y - closest.y
        val minDist = BALL_RADIUS + 5f
        val distSq = dx * dx + dy * dy
        if (distSq >= minDist * minDist || distSq < 1e-8f) return

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist
        ball.x += nx * (minDist - dist)
        ball.y += ny * (minDist - dist)

        val vn = ball.vx * nx + ball.vy * ny
        if (vn < 0f) {
            val e = effectiveRestitution(SurfaceMaterial.PLASTIC_TARGET.restitution, -vn)
            val impulse = -(1f + e) * vn
            ball.vx += nx * impulse
            ball.vy += ny * impulse
        }

        targetDropped[target.id] = true
        val midX = (target.a.x + target.b.x) / 2f
        val midY = (target.a.y + target.b.y) / 2f
        val pts = addScore(target.points)
        pendingEvents.add(GameEvent.TargetHit(target.id, midX, midY, pts))

        val bankTargets = table.dropTargets.filter { it.bankId == target.bankId }
        if (bankTargets.all { targetDropped[it.id] == true }) {
            bankTargets.forEach { targetDropped[it.id] = false }
            multiplier = (multiplier + 1).coerceAtMost(MAX_MULTIPLIER)
            if (table.kickback != null) kickbackArmed = true
            val bonus = addScore(1500)
            pendingEvents.add(GameEvent.BankCompleted(target.bankId, midX, midY, bonus, multiplier))
            showBanner("¡BANCO COMPLETO! ${multiplier}X")
            maybeTriggerMultiball()
        }
    }

    private fun checkRollover(ball: Ball, r: RolloverDef) {
        val dx = ball.x - r.x
        val dy = ball.y - r.y
        val inside = dx * dx + dy * dy < (r.radius + BALL_RADIUS * 0.6f) * (r.radius + BALL_RADIUS * 0.6f)
        val key = "${r.id}_${System.identityHashCode(ball)}"
        val wasInside = rolloverInside[key] == true
        rolloverInside[key] = inside

        if (inside && !wasInside) {
            rolloverLit[r.id] = true
            val pts = addScore(r.points)
            pendingEvents.add(GameEvent.RolloverLit(r.id, r.x, r.y, pts))
            if (table.rollovers.isNotEmpty() && table.rollovers.all { rolloverLit[it.id] == true }) {
                table.rollovers.forEach { rolloverLit[it.id] = false }
                multiplier = (multiplier + 1).coerceAtMost(MAX_MULTIPLIER)
                val bonus = addScore(1000)
                pendingEvents.add(GameEvent.AllRolloversLit(bonus, multiplier))
                showBanner("¡MULTIPLICADOR ${multiplier}X!")
            }
        }
    }

    private fun checkPortal(ball: Ball, portal: PortalDef) {
        if (ball.portalCooldown > 0f) return
        val dx = ball.x - portal.x
        val dy = ball.y - portal.y
        if (dx * dx + dy * dy < portal.radius * portal.radius) {
            val dest = table.portals.firstOrNull { it.id == portal.targetId } ?: return
            val dir = dest.exitDir.normalized()
            ball.x = dest.x + dir.x * (dest.radius + BALL_RADIUS + 4f)
            ball.y = dest.y + dir.y * (dest.radius + BALL_RADIUS + 4f)
            ball.vx = dir.x * dest.exitSpeed
            ball.vy = dir.y * dest.exitSpeed
            ball.portalCooldown = 0.65f
            ball.trail.clear()
            val pts = addScore(portal.points)
            pendingEvents.add(GameEvent.PortalWarp(portal.x, portal.y, dest.x, dest.y, pts))
            showBanner("¡PORTAL 4D! +$pts")
        }
    }

    private fun checkSaucer(ball: Ball, saucer: SaucerDef) {
        if (ball.saucerHoldTimer > 0f || ball.portalCooldown > 0f) return
        val dx = ball.x - saucer.x
        val dy = ball.y - saucer.y
        if (dx * dx + dy * dy < (saucer.radius * 0.85f) * (saucer.radius * 0.85f)) {
            ball.vx = 0f
            ball.vy = 0f
            ball.saucerHoldTimer = 0.42f
            ball.heldSaucerId = saucer.id
            ball.portalCooldown = 0.75f
            val pts = addScore(saucer.points)
            pendingEvents.add(GameEvent.SaucerHit(saucer.id, saucer.x, saucer.y, pts))
        }
    }

    private fun checkSpinner(ball: Ball, sp: SpinnerDef) {
        val inside = abs(ball.x - sp.x) < sp.width * 0.55f && abs(ball.y - sp.y) < BALL_RADIUS + 6f
        val key = "${sp.id}_${System.identityHashCode(ball)}"
        val wasInside = spinnerInside[key] == true
        spinnerInside[key] = inside
        if (inside && !wasInside) {
            val speed = sqrt(ball.vx * ball.vx + ball.vy * ball.vy)
            spinnerSpeed[sp.id] = max(spinnerSpeed[sp.id] ?: 0f, (speed / 26f).coerceIn(10f, 44f))
        }
    }

    private fun resolveBallToBallCollisions() {
        if (balls.size < 2) return
        val minDist = BALL_RADIUS * 2f
        val minDistSq = minDist * minDist
        for (i in 0 until balls.size) {
            for (j in i + 1 until balls.size) {
                val a = balls[i]
                val b = balls[j]
                if (a.saucerHoldTimer > 0f || b.saucerHoldTimer > 0f || a.isOnRamp || b.isOnRamp) continue
                val dx = b.x - a.x
                val dy = b.y - a.y
                val distSq = dx * dx + dy * dy
                if (distSq >= minDistSq || distSq < 1e-6f) continue
                val dist = sqrt(distSq)
                val nx = dx / dist
                val ny = dy / dist
                val overlap = (minDist - dist) * 0.5f
                a.x -= nx * overlap
                a.y -= ny * overlap
                b.x += nx * overlap
                b.y += ny * overlap

                val rvx = b.vx - a.vx
                val rvy = b.vy - a.vy
                val velAlongNormal = rvx * nx + rvy * ny
                if (velAlongNormal < 0f) {
                    val e = effectiveRestitution(0.55f, -velAlongNormal)
                    val jImp = -(1f + e) * velAlongNormal
                    a.vx -= nx * jImp
                    a.vy -= ny * jImp
                    b.vx += nx * jImp
                    b.vy += ny * jImp
                }
            }
        }
    }

    private fun maybeTriggerMultiball() {
        if (balls.size >= MAX_ACTIVE_BALLS) return
        val spawnCount = if (balls.size == 1) 2 else 1
        repeat(spawnCount) { idx ->
            if (balls.size < MAX_ACTIVE_BALLS) {
                val angle = -0.6f + idx * 1.2f
                balls.add(
                    Ball(
                        x = TableCatalog.PLAY_CENTER_X + (idx - 0.5f) * 32f,
                        y = 195f,
                        vx = sin(angle) * 280f,
                        vy = 200f,
                        inPlungerLane = false
                    )
                )
            }
        }
        showBanner("¡MULTIBOLA x${balls.size}!")
        pendingEvents.add(GameEvent.MultiballStarted(balls.size))
    }

    private fun handleBallDrained() {
        if (balls.isNotEmpty()) return

        // Ball Saver active! Rescue the ball cleanly instead of losing a life
        if (ballSaveTimer > 0f) {
            ballSaveTimer = 0f
            showBanner("¡BOLA SALVADA!")
            pendingEvents.add(GameEvent.BallSaved)
            spawnBallInPlunger()
            releasePlunger()
            return
        }

        ballsRemaining--
        pendingEvents.add(GameEvent.BallDrained(ballsRemaining))
        if (ballsRemaining <= 0) {
            phase = Phase.GAMEOVER
            showBanner("GAME OVER")
            pendingEvents.add(GameEvent.GameOver(score))
        } else {
            multiplier = 1
            if (table.kickback != null) kickbackArmed = true
            spawnBallInPlunger()
            phase = Phase.READY
        }
    }

    private fun addScore(basePoints: Int): Int {
        val total = basePoints * multiplier
        score += total
        if (!extraBallAwarded && score >= table.extraBallScore) {
            extraBallAwarded = true
            ballsRemaining++
            showBanner("¡BOLA EXTRA!")
            pendingEvents.add(GameEvent.ExtraBallAwarded)
        }
        return total
    }

    private fun showBanner(text: String) {
        bannerText = text
        bannerTimer = 2.0f
    }
}
