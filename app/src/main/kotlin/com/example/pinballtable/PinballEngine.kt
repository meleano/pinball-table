package com.example.pinballtable

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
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

        // Realistic ~6.5-degree pinball playfield slope gravity & frame-rate-independent rolling resistance
        const val GRAVITY = 920f
        const val ROLLING_DRAG_RATE = 0.14f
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

        // Authentic mechanical Plumb-Bob Tilt pendulum constants (brass cone hanging inside contact ring)
        const val TILT_MAX_WARNINGS = 3
        const val TILT_RING_RADIUS = 1.0f
        const val TILT_SPRING_K = 26.0f
        const val TILT_DAMPING = 2.1f
        const val TILT_BOB_KICK_GAIN = 4.5f
        const val TILT_CONTACT_COOLDOWN = 0.42f
        const val NUDGE_BALL_IMPULSE = 235f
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
        var sinkholeHoldTimer: Float = 0f,
        var heldSinkholeId: String? = null,
        var sinkholeCooldown: Float = 0f,
        var vukHoldTimer: Float = 0f,
        var heldVukId: String? = null,
        var vukCooldown: Float = 0f,
        /** Active inward deflection guide after an outlane Kickback fires so the ball arcs into center playfield. */
        var kickbackDeflectDir: Float = 0f,
        var kickbackDeflectTimer: Float = 0f,
        var activeRampId: String? = null,
        var rampArcDist: Float = 0f,
        var rampCooldown: Float = 0f,
        /** Current vertical elevation in 3D GL units (0 = playfield, >0 = elevated ramp/slope, <0 = underground sinkhole). */
        var elevation: Float = 0f,
        var stuckTimer: Float = 0f,
        val trail: ArrayDeque<Vec2> = ArrayDeque(12)
    ) {
        val isOnRamp: Boolean get() = activeRampId != null
        val isInSinkhole: Boolean get() = sinkholeHoldTimer > 0f
        val isInVuk: Boolean get() = vukHoldTimer > 0f
    }

    data class CaptiveBallState(
        val def: CaptiveBallDef,
        val axis: Vec2,
        val laneLen: Float,
        var s: Float = 0f,
        var vel: Float = 0f,
        var targetFlash: Float = 0f,
        var targetCooldown: Float = 0f
    ) {
        val x: Float get() = def.restPos.x + axis.x * s
        val y: Float get() = def.restPos.y + axis.y * s
    }

    data class MovingTargetState(
        val def: MovingTargetDef,
        var t: Float = 0.5f,
        var dir: Float = 1f,
        var flash: Float = 0f
    ) {
        val x: Float get() = def.pointA.x + (def.pointB.x - def.pointA.x) * t
        val y: Float get() = def.pointA.y + (def.pointB.y - def.pointA.y) * t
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
    var kickbackFlash: Float = 0f
        private set

    val captiveStates = mutableListOf<CaptiveBallState>()
    val movingTargetStates = mutableListOf<MovingTargetState>()
    val discAngles = mutableMapOf<String, Float>()
    val upperFlipperAngles = mutableListOf<Float>()
    private val upperFlipperOmegas = mutableListOf<Float>()
    val vukFlash = mutableMapOf<String, Float>()
    val standupFlash = mutableMapOf<String, Float>()

    /** 8-second Ball Saver after launching each ball (like real Williams/Stern machines!). */
    var ballSaveTimer: Float = 0f
        private set

    /** Bash Toy progress & hit flash. */
    var bashToyHits: Int = 0
        private set
    var bashToyFlash: Float = 0f
        private set

    /** User-customizable Plumb-Bob Tilt physics settings. */
    var tiltConfig: TiltConfig = TiltConfig()

    /** Mechanical Plumb-Bob Tilt pendulum state (normalized inside contact ring radius = 1.0). */
    var tiltBobX: Float = 0f
        private set
    var tiltBobY: Float = 0f
        private set
    private var tiltBobVx: Float = 0f
    private var tiltBobVy: Float = 0f
    var tiltWarnings: Int = 0
        private set
    var tilted: Boolean = false
        private set
    var tiltContactFlash: Float = 0f
        private set
    private var tiltContactCooldown: Float = 0f
    /** Visual cabinet jolt offset (world px) after a player nudge. */
    var nudgeShakeX: Float = 0f
        private set
    var nudgeShakeY: Float = 0f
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
        kickbackFlash = 0f
        ballSaveTimer = 0f
        bashToyHits = 0
        bashToyFlash = 0f
        resetTiltState()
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
        upperFlipperAngles.clear()
        upperFlipperOmegas.clear()
        for (uf in table.allUpperFlippers) {
            upperFlipperAngles.add(if (uf.isRightSide) RIGHT_REST_ANGLE else LEFT_REST_ANGLE)
            upperFlipperOmegas.add(0f)
        }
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
        vukFlash.clear()
        standupFlash.clear()
        solenoidCooldowns.clear()
        rolloverLit.clear()
        targetDropped.clear()
        spinnerAngle.clear()
        spinnerSpeed.clear()
        rolloverInside.clear()
        spinnerInside.clear()
        captiveStates.clear()
        for (cb in table.captiveBalls) {
            val diff = cb.targetPos - cb.restPos
            val len = diff.len().coerceAtLeast(18f)
            captiveStates.add(CaptiveBallState(cb, diff.normalized(), len))
        }
        movingTargetStates.clear()
        for ((idx, mt) in table.movingTargets.withIndex()) {
            movingTargetStates.add(MovingTargetState(mt, t = if (idx % 2 == 0) 0.25f else 0.75f, dir = if (idx % 2 == 0) 1f else -1f))
        }
        discAngles.clear()
        for (d in table.spinningDiscs) discAngles[d.id] = 0f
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
            Phase.READY, Phase.PLAYING -> Phase.PAUSED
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

    private fun resetTiltState() {
        tiltBobX = 0f
        tiltBobY = 0f
        tiltBobVx = 0f
        tiltBobVy = 0f
        tiltWarnings = 0
        tilted = false
        tiltContactFlash = 0f
        tiltContactCooldown = 0f
        nudgeShakeX = 0f
        nudgeShakeY = 0f
    }

    /**
     * Applies a physical lateral/forward table nudge from phone motion sensors (accelerometer / gyroscope).
     * Impulses active in-play balls AND swings the hanging plumb-bob pendulum in the opposite inertial direction;
     * excessive or rapid nudges cause the plumb bob to strike the conductive tilt ring (warnings -> TILT).
     */
    fun nudge(dirX: Float, dirY: Float = 0f, strength: Float = 1f) {
        if (!tiltConfig.enabled || phase != Phase.PLAYING) return
        if (!dirX.isFinite() || !dirY.isFinite() || !strength.isFinite()) return
        val activeInPlay = balls.any { !it.inPlungerLane }
        if (!activeInPlay) return

        val clampedStrength = strength.coerceIn(0.15f, 1.8f)
        val rawLen = sqrt(dirX * dirX + dirY * dirY)
        if (!rawLen.isFinite() || !(rawLen >= 1e-4f)) return
        val nx = (dirX / rawLen) * clampedStrength
        val ny = (dirY / rawLen) * clampedStrength
        if (!nx.isFinite() || !ny.isFinite()) return

        // Brief visual cabinet jolt
        nudgeShakeX = (nudgeShakeX + nx * 9f).coerceIn(-16f, 16f)
        nudgeShakeY = (nudgeShakeY + ny * 7f).coerceIn(-12f, 12f)

        // Inertial swing impulse on the hanging plumb-bob pendulum (lags opposite to cabinet shove)
        val bobGain = tiltConfig.effectiveBobKickGain()
        tiltBobVx -= nx * bobGain
        tiltBobVy -= ny * bobGain

        // Physical impulse to free-rolling balls in play (while not locked inside ramps/holes/tilted)
        if (!tilted) {
            val ballImpulse = tiltConfig.effectiveBallImpulse()
            for (ball in balls) {
                if (ball.inPlungerLane || ball.isOnRamp || ball.isInSinkhole || ball.isInVuk || ball.saucerHoldTimer > 0f) continue
                ball.vx += nx * ballImpulse
                ball.vy += ny * ballImpulse * 0.72f
            }
        }
        pendingEvents.add(GameEvent.TableNudge(nx, ny))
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

        val effLeft = leftFlipperPressed && !tilted
        val effRight = rightFlipperPressed && !tilted
        if (effLeft && !prevLeftPressed) pendingEvents.add(GameEvent.FlipperUp)
        else if (!effLeft && prevLeftPressed) pendingEvents.add(GameEvent.FlipperDown)
        if (effRight && !prevRightPressed) pendingEvents.add(GameEvent.FlipperUp)
        else if (!effRight && prevRightPressed) pendingEvents.add(GameEvent.FlipperDown)
        prevLeftPressed = effLeft
        prevRightPressed = effRight

        if (plungerHeld && isLaunchAvailable()) {
            plungerCharge = (plungerCharge + clampedDt * 1.15f).coerceAtMost(1f)
        } else if (!plungerHeld) {
            plungerCharge = (plungerCharge - clampedDt * 4f).coerceAtLeast(0f)
        }

        val subDt = clampedDt / SUBSTEPS
        for (stepIdx in 0 until SUBSTEPS) {
            updatePlumbBobSubstep(subDt)
            updateFlippers(subDt)
            updateCaptiveBallsSubstep(subDt)
            updateMovingTargetsSubstep(subDt)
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
        val vIter = vukFlash.entries.iterator()
        while (vIter.hasNext()) {
            val e = vIter.next()
            val v = e.value - dt * 3.5f
            if (v <= 0f) vIter.remove() else e.setValue(v)
        }
        val stIter = standupFlash.entries.iterator()
        while (stIter.hasNext()) {
            val e = stIter.next()
            val v = e.value - dt * 4.5f
            if (v <= 0f) stIter.remove() else e.setValue(v)
        }
        if (kickbackFlash > 0f) {
            kickbackFlash = (kickbackFlash - dt * 3.2f).coerceAtLeast(0f)
        }
        for (cb in captiveStates) {
            if (cb.targetFlash > 0f) cb.targetFlash = (cb.targetFlash - dt * 4.5f).coerceAtLeast(0f)
            if (cb.targetCooldown > 0f) cb.targetCooldown = (cb.targetCooldown - dt).coerceAtLeast(0f)
        }
        for (mt in movingTargetStates) {
            if (mt.flash > 0f) mt.flash = (mt.flash - dt * 4.5f).coerceAtLeast(0f)
        }
        for (d in table.spinningDiscs) {
            discAngles[d.id] = ((discAngles[d.id] ?: 0f) + d.angularSpeed * dt) % (2.0 * PI).toFloat()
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
        if (tiltContactFlash > 0f) {
            tiltContactFlash = (tiltContactFlash - dt * 3.0f).coerceAtLeast(0f)
        }
        if (tiltContactCooldown > 0f) {
            tiltContactCooldown = (tiltContactCooldown - dt).coerceAtLeast(0f)
        }
        val shakeDecay = exp(-14f * dt)
        nudgeShakeX = if (nudgeShakeX.isFinite()) nudgeShakeX * shakeDecay else 0f
        nudgeShakeY = if (nudgeShakeY.isFinite()) nudgeShakeY * shakeDecay else 0f
        if (abs(nudgeShakeX) < 0.08f) nudgeShakeX = 0f
        if (abs(nudgeShakeY) < 0.08f) nudgeShakeY = 0f
    }

    private fun updatePlumbBobSubstep(dt: Float) {
        if (!tiltBobX.isFinite() || !tiltBobY.isFinite() || !tiltBobVx.isFinite() || !tiltBobVy.isFinite()) {
            tiltBobX = 0f; tiltBobY = 0f; tiltBobVx = 0f; tiltBobVy = 0f
        }
        val ax = -TILT_SPRING_K * tiltBobX - TILT_DAMPING * tiltBobVx
        val ay = -TILT_SPRING_K * tiltBobY - TILT_DAMPING * tiltBobVy
        tiltBobVx += ax * dt
        tiltBobVy += ay * dt
        tiltBobX += tiltBobVx * dt
        tiltBobY += tiltBobVy * dt

        val dist = sqrt(tiltBobX * tiltBobX + tiltBobY * tiltBobY)
        if (!dist.isFinite()) {
            tiltBobX = 0f; tiltBobY = 0f; tiltBobVx = 0f; tiltBobVy = 0f
            return
        }
        if (dist >= TILT_RING_RADIUS && dist > 1e-5f) {
            val nx = tiltBobX / dist
            val ny = tiltBobY / dist
            tiltBobX = nx * TILT_RING_RADIUS
            tiltBobY = ny * TILT_RING_RADIUS
            val vn = tiltBobVx * nx + tiltBobVy * ny
            if (vn > 0f) {
                tiltBobVx -= 1.38f * vn * nx
                tiltBobVy -= 1.38f * vn * ny
            }
            if (!tilted && tiltContactCooldown <= 0f) {
                tiltContactCooldown = TILT_CONTACT_COOLDOWN
                tiltContactFlash = 1f
                tiltWarnings++
                val maxW = tiltConfig.effectiveMaxWarnings()
                if (tiltWarnings >= maxW) {
                    tilted = true
                    showBanner("¡TILT! MESA BLOQUEADA")
                    bannerTimer = 3.2f
                    pendingEvents.add(GameEvent.TiltTriggered)
                } else {
                    showBanner("¡AVISO TILT $tiltWarnings/$maxW!")
                    pendingEvents.add(GameEvent.TiltWarning(tiltWarnings, maxW))
                }
            }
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
        val leftActive = leftFlipperPressed && !tilted
        val rightActive = rightFlipperPressed && !tilted
        val (lNext, lOm) = stepAngle(
            leftFlipperAngle,
            if (leftActive) LEFT_ACTIVE_ANGLE else LEFT_REST_ANGLE,
            FLIPPER_UP_SPEED, FLIPPER_DOWN_SPEED, leftActive, dt
        )
        leftFlipperAngle = lNext
        leftFlipperOmega = lOm

        val (rNext, rOm) = stepAngle(
            rightFlipperAngle,
            if (rightActive) RIGHT_ACTIVE_ANGLE else RIGHT_REST_ANGLE,
            FLIPPER_UP_SPEED, FLIPPER_DOWN_SPEED, rightActive, dt
        )
        rightFlipperAngle = rNext
        rightFlipperOmega = rOm

        val ufs = table.allUpperFlippers
        for (i in ufs.indices) {
            val uf = ufs[i]
            val pressed = if (uf.isRightSide) rightActive else leftActive
            val target = if (uf.isRightSide) {
                if (pressed) RIGHT_ACTIVE_ANGLE else RIGHT_REST_ANGLE
            } else {
                if (pressed) LEFT_ACTIVE_ANGLE else LEFT_REST_ANGLE
            }
            val (uNext, uOm) = stepAngle(upperFlipperAngles[i], target, FLIPPER_UP_SPEED * 1.05f, FLIPPER_DOWN_SPEED, pressed, dt)
            upperFlipperAngles[i] = uNext
            upperFlipperOmegas[i] = uOm
            if (i == 0) {
                upperFlipperAngle = uNext
                upperFlipperOmega = uOm
            }
        }
    }

    private fun updateBallsSubstep(dt: Float) {
        val count = balls.size
        for (idx in 0 until count) {
            val ball = balls[idx]
            sanitizeBall(ball)
            if (ball.portalCooldown > 0f) ball.portalCooldown = (ball.portalCooldown - dt).coerceAtLeast(0f)
            if (ball.rampCooldown > 0f) ball.rampCooldown = (ball.rampCooldown - dt).coerceAtLeast(0f)
            if (ball.sinkholeCooldown > 0f) ball.sinkholeCooldown = (ball.sinkholeCooldown - dt).coerceAtLeast(0f)
            if (ball.vukCooldown > 0f) ball.vukCooldown = (ball.vukCooldown - dt).coerceAtLeast(0f)

            // 1. Elevated wireform ramp traversal
            if (ball.activeRampId != null) {
                stepBallOnRamp(ball, dt)
                continue
            }

            // 1a. Vertical Up-Kicker (VUK) scoop capture & launch (onto playfield OR up onto elevated ramp!)
            if (ball.vukHoldTimer > 0f) {
                val vuk = table.vuks.firstOrNull { it.id == ball.heldVukId }
                if (vuk != null) {
                    val progress = 1f - (ball.vukHoldTimer / vuk.holdDuration).coerceIn(0f, 1f)
                    ball.x += (vuk.x - ball.x) * min(1f, dt * 20f)
                    ball.y += (vuk.y - ball.y) * min(1f, dt * 20f)
                    vukFlash[vuk.id] = 0.55f + 0.45f * progress
                    val targetRamp = vuk.targetRampId?.let { rid -> table.ramps.firstOrNull { it.id == rid } }
                    ball.elevation = if (progress < 0.72f) {
                        -0.14f * (progress / 0.72f)
                    } else if (targetRamp != null) {
                        val popT = (progress - 0.72f) / 0.28f
                        -0.14f + (targetRamp.peakElevation * 0.45f + 0.14f) * popT
                    } else {
                        -0.14f * (1f - (progress - 0.72f) / 0.28f)
                    }
                }
                ball.vukHoldTimer -= dt
                if (ball.vukHoldTimer <= 0f) {
                    ball.heldVukId = null
                    if (vuk != null) {
                        vukFlash[vuk.id] = 1f
                        if (vuk.rearmsKickback && table.kickback != null) kickbackArmed = true
                        val targetRamp = vuk.targetRampId?.let { rid -> table.ramps.firstOrNull { it.id == rid } }
                        if (targetRamp != null) {
                            // Launch ball vertically UP onto the elevated wireform ramp!
                            ball.activeRampId = targetRamp.id
                            ball.rampArcDist = 0f
                            ball.vukCooldown = 1.1f
                            ball.trail.clear()
                            showBanner("¡VUK → ${targetRamp.label}!")
                            pendingEvents.add(GameEvent.VukLaunched(vuk.id, vuk.label, vuk.x, vuk.y, 0, toRamp = true))
                        } else {
                            val dir = vuk.ejectDir.normalized()
                            ball.vx = dir.x * vuk.ejectSpeed
                            ball.vy = dir.y * vuk.ejectSpeed
                            ball.x = vuk.x + dir.x * (vuk.radius + BALL_RADIUS + 4f)
                            ball.y = vuk.y + dir.y * (vuk.radius + BALL_RADIUS + 4f)
                            ball.elevation = 0f
                            ball.vukCooldown = 0.90f
                            ball.trail.clear()
                            pendingEvents.add(GameEvent.VukLaunched(vuk.id, vuk.label, vuk.x, vuk.y, 0, toRamp = false))
                        }
                        if (vuk.triggersMultiball) maybeTriggerMultiball()
                    }
                }
                continue
            }

            // 1b. Underground sinkhole / subway tunnel capture & eject
            if (ball.sinkholeHoldTimer > 0f) {
                val hole = table.sinkholes.firstOrNull { it.id == ball.heldSinkholeId }
                if (hole != null) {
                    val progress = 1f - (ball.sinkholeHoldTimer / hole.holdDuration).coerceIn(0f, 1f)
                    if (progress < 0.35f) {
                        // Drop down into pit
                        ball.x += (hole.x - ball.x) * min(1f, dt * 20f)
                        ball.y += (hole.y - ball.y) * min(1f, dt * 20f)
                        ball.elevation = -0.32f * (progress / 0.35f)
                    } else if (progress < 0.75f) {
                        // Travel underground to exit coordinates
                        val t = (progress - 0.35f) / 0.40f
                        ball.x = hole.x + (hole.exitX - hole.x) * t
                        ball.y = hole.y + (hole.exitY - hole.y) * t
                        ball.elevation = -0.32f
                    } else {
                        // Rise up toward exit hole
                        val t = (progress - 0.75f) / 0.25f
                        ball.x = hole.exitX
                        ball.y = hole.exitY
                        ball.elevation = -0.32f * (1f - t)
                    }
                }
                ball.sinkholeHoldTimer -= dt
                if (ball.sinkholeHoldTimer <= 0f) {
                    ball.heldSinkholeId = null
                    ball.elevation = 0f
                    if (hole != null) {
                        val dir = hole.exitDir.normalized()
                        ball.vx = dir.x * hole.exitSpeed
                        ball.vy = dir.y * hole.exitSpeed
                        ball.x = hole.exitX + dir.x * (hole.radius + BALL_RADIUS + 4f)
                        ball.y = hole.exitY + dir.y * (hole.radius + BALL_RADIUS + 4f)
                        ball.sinkholeCooldown = 0.90f
                        ball.trail.clear()
                        if (hole.triggersMultiball) maybeTriggerMultiball()
                    }
                }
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

            // 3. Integrate 6.5° slope gravity, inclined plane zones, & frame-rate-independent rolling drag
            ball.vy += GRAVITY * dt
            var targetElev = 0f
            if (!ball.inPlungerLane) {
                for (sz in table.slopeZones) {
                    val halfW = sz.width * 0.5f
                    val halfH = sz.height * 0.5f
                    if (ball.x in (sz.x - halfW)..(sz.x + halfW) && ball.y in (sz.y - halfH)..(sz.y + halfH)) {
                        ball.vx += sz.forceX * dt
                        ball.vy += sz.forceY * dt
                        // Smoothly compute height along the inclined plane (higher on the uphill side opposite the slope force)
                        val fLen = sqrt(sz.forceX * sz.forceX + sz.forceY * sz.forceY).coerceAtLeast(1f)
                        val ux = -sz.forceX / fLen
                        val uy = -sz.forceY / fLen
                        val relX = (ball.x - sz.x) / halfW.coerceAtLeast(1f)
                        val relY = (ball.y - sz.y) / halfH.coerceAtLeast(1f)
                        val frac = ((relX * ux + relY * uy) * 0.5f + 0.5f).coerceIn(0f, 1f)
                        targetElev = max(targetElev, sz.peakHeight * frac)
                    }
                }
            }
            ball.elevation += (targetElev - ball.elevation) * min(1f, dt * 18f)
            val drag = exp(-ROLLING_DRAG_RATE * dt)
            ball.vx *= drag
            ball.vy *= drag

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
            for (disc in table.spinningDiscs) applySpinningDiscForce(ball, disc, dt)
            for (mt in movingTargetStates) collideBallWithMovingTarget(ball, mt)

            // Smooth inward kickback exit guide: once a saved ball clears the top of the outlane
            // divider (y < 640) inside the outlane mouth, curve it cleanly ~35° inward into the
            // center playfield (clearing any low side drop targets and NEVER falling back into the same outlane!).
            if (ball.kickbackDeflectTimer > 0f) {
                ball.kickbackDeflectTimer = (ball.kickbackDeflectTimer - dt).coerceAtLeast(0f)
                val inOutlaneExit = if (ball.kickbackDeflectDir > 0f) ball.x < 68f else ball.x > 436f
                if (inOutlaneExit && ball.y < 636f && ball.y > 580f && ball.vy < 0f) {
                    ball.vx = ball.kickbackDeflectDir * 820f
                    ball.vy = -760f
                    ball.kickbackDeflectTimer = 0f
                    ball.kickbackDeflectDir = 0f
                }
            }

            // 5. Flippers (per-table main left/right geometry + ALL upper/mid mini-flippers for 3- or 4-flipper layouts!)
            collideBallWithFlipper(
                ball, Vec2(table.leftFlipperX, table.leftFlipperY),
                table.flipperLen, leftFlipperAngle, leftFlipperOmega
            )
            collideBallWithFlipper(
                ball, Vec2(table.rightFlipperX, table.rightFlipperY),
                table.flipperLen, rightFlipperAngle, rightFlipperOmega
            )
            val ufs = table.allUpperFlippers
            for (i in ufs.indices) {
                val uf = ufs[i]
                collideBallWithFlipper(ball, uf.pivot, uf.length, upperFlipperAngles[i], upperFlipperOmegas[i])
            }

            // 6. Active mechanical playfield elements
            for (bumper in table.bumpers) collideBallWithBumper(ball, bumper)
            for (sling in table.slingshots) collideBallWithSlingshot(ball, sling)
            for (target in table.dropTargets) {
                if (targetDropped[target.id] != true) collideBallWithDropTarget(ball, target)
            }
            for (st in table.standupTargets) collideBallWithStandupTarget(ball, st)
            for (cb in captiveStates) collideBallWithCaptiveBall(ball, cb)
            for (rollover in table.rollovers) checkRollover(ball, rollover)
            for (ramp in table.ramps) {
                if (checkRampEntry(ball, ramp)) break
            }
            if (ball.isOnRamp) continue
            for (vuk in table.vuks) {
                if (checkVuk(ball, vuk)) break
            }
            if (ball.isInVuk) continue
            for (portal in table.portals) checkPortal(ball, portal)
            for (hole in table.sinkholes) {
                if (checkSinkhole(ball, hole)) break
            }
            if (ball.isInSinkhole) continue
            for (saucer in table.saucers) checkSaucer(ball, saucer)
            for (spinner in table.spinners) checkSpinner(ball, spinner)

            // 7. Kickback saver in outlane:
            //    Fires cleanly straight up the outlane chute (vx = 0 so it never ricochets off the divider!)
            //    and arms kickbackDeflectDir so the instant it clears the divider top (y < 645), it curves
            //    decisively into the central playfield instead of dropping straight back into the same outlane!
            table.kickback?.let { kb ->
                if (kickbackArmed && !tilted) {
                    val dx = ball.x - kb.x
                    val dy = ball.y - kb.y
                    if (dx * dx + dy * dy < (kb.radius + BALL_RADIUS) * (kb.radius + BALL_RADIUS) && ball.vy > 0f) {
                        val safeX = if (kb.x < TableCatalog.PLAY_CENTER_X) 32f else 472f
                        ball.x = (ball.x + safeX) * 0.5f
                        ball.vy = -max(kb.kickSpeed, 1440f)
                        ball.vx = 0f
                        ball.kickbackDeflectDir = if (kb.x < TableCatalog.PLAY_CENTER_X) 1f else -1f
                        ball.kickbackDeflectTimer = 0.45f
                        kickbackArmed = false
                        kickbackFlash = 1f
                        showBanner("¡KICKBACK SALVADO!")
                        pendingEvents.add(GameEvent.KickbackSaved(kb.x, kb.y))
                    }
                }
            }

            // Anti-stuck safeguard (never interrupts intentional ball cradling on a held flipper!)
            val holdingAnyFlipper = (leftFlipperPressed || rightFlipperPressed) && !tilted
            if (!ball.inPlungerLane && !holdingAnyFlipper) {
                if (ball.vx * ball.vx + ball.vy * ball.vy < 18f * 18f) {
                    ball.stuckTimer += dt
                    if (ball.stuckTimer > 1.4f) {
                        ball.vx += if (ball.x < TableCatalog.PLAY_CENTER_X) 240f else -240f
                        ball.vy -= 360f
                        ball.stuckTimer = 0f
                    }
                } else {
                    ball.stuckTimer = 0f
                }
            } else {
                ball.stuckTimer = 0f
            }
            sanitizeBall(ball)
        }
    }

    private fun sanitizeBall(ball: Ball) {
        if (!ball.x.isFinite() || !ball.y.isFinite() || !ball.vx.isFinite() || !ball.vy.isFinite()) {
            ball.x = TableCatalog.PLAY_CENTER_X
            ball.y = 240f
            ball.vx = 0f
            ball.vy = 140f
            ball.inPlungerLane = false
            ball.activeRampId = null
            ball.elevation = 0f
            ball.trail.clear()
        }
        if (!ball.elevation.isFinite()) ball.elevation = 0f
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
        if (!(distSq < BALL_RADIUS * BALL_RADIUS && distSq > 1e-8f)) return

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
        if (!(distSq < BALL_RADIUS * BALL_RADIUS && distSq > 1e-8f)) return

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

    private fun applySpinningDiscForce(ball: Ball, disc: SpinningDiscDef, dt: Float) {
        if (ball.inPlungerLane) return
        val rx = ball.x - disc.x
        val ry = ball.y - disc.y
        val distSq = rx * rx + ry * ry
        if (distSq > disc.radius * disc.radius || distSq < 4f) return
        val dist = sqrt(distSq)
        val radialFrac = (dist / disc.radius).coerceIn(0.25f, 1f)
        val spinSign = if (disc.angularSpeed >= 0f) 1f else -1f
        // Tangential direction of clockwise/CCW disc rotation + slight outward centrifugal throw
        val tx = (-ry / dist) * spinSign
        val ty = (rx / dist) * spinSign
        val nx = rx / dist
        val ny = ry / dist
        ball.vx += (tx * disc.flingStrength + nx * 240f) * radialFrac * dt
        ball.vy += (ty * disc.flingStrength + ny * 240f) * radialFrac * dt
    }

    private fun updateMovingTargetsSubstep(dt: Float) {
        for (mt in movingTargetStates) {
            val trackLen = (mt.def.pointB - mt.def.pointA).len().coerceAtLeast(10f)
            mt.t += (mt.def.speed / trackLen) * mt.dir * dt
            if (mt.t >= 1f) {
                mt.t = 1f
                mt.dir = -1f
            } else if (mt.t <= 0f) {
                mt.t = 0f
                mt.dir = 1f
            }
        }
    }

    private fun collideBallWithMovingTarget(ball: Ball, mt: MovingTargetState) {
        val halfW = mt.def.width * 0.5f
        val halfH = mt.def.height * 0.5f
        val mtx = mt.x
        val mty = mt.y
        val cx = ball.x.coerceIn(mtx - halfW, mtx + halfW)
        val cy = ball.y.coerceIn(mty - halfH, mty + halfH)
        val dx = ball.x - cx
        val dy = ball.y - cy
        val distSq = dx * dx + dy * dy
        if (!(distSq < BALL_RADIUS * BALL_RADIUS && distSq > 1e-8f)) return

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist
        ball.x = cx + nx * (BALL_RADIUS + 1.0f)
        ball.y = cy + ny * (BALL_RADIUS + 1.0f)

        val trackDir = (mt.def.pointB - mt.def.pointA).normalized()
        val targetVx = trackDir.x * mt.def.speed * mt.dir
        val targetVy = trackDir.y * mt.def.speed * mt.dir
        val relVn = (ball.vx - targetVx) * nx + (ball.vy - targetVy) * ny
        if (relVn < 0f) {
            val e = effectiveRestitution(SurfaceMaterial.RUBBER_BAND.restitution, -relVn)
            val imp = -(1f + e) * relVn
            ball.vx += nx * imp + targetVx * 0.35f
            ball.vy += ny * imp + targetVy * 0.35f

            val cdKey = "mt_${mt.def.id}"
            if ((solenoidCooldowns[cdKey] ?: 0f) <= 0f && relVn < -45f) {
                solenoidCooldowns[cdKey] = 0.24f
                mt.flash = 1f
                val pts = addScore(mt.def.points)
                showBanner("¡${mt.def.label}! +$pts")
                pendingEvents.add(GameEvent.MovingTargetHit(mt.def.id, mt.def.label, mtx, mty, pts))
            }
        }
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
        if (!(distSq < minDist * minDist && distSq > 1e-8f)) return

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

            // True Coulomb tangential friction proportional to normal impulse (frame-rate independent!).
            // Allows crisp rubber spin on swings while letting balls roll smoothly down resting flippers
            // without ever pausing or sticking at 60/90/120Hz.
            val tx = -ny
            val ty = nx
            val relVt = relVx * tx + relVy * ty
            val mu = if (swinging) 0.12f else 0.05f
            val fric = (mu * abs(j)).coerceAtMost(abs(relVt) * 0.30f)
            if (abs(relVt) > 1e-3f) {
                val sign = if (relVt > 0f) 1f else -1f
                ball.vx -= tx * sign * fric
                ball.vy -= ty * sign * fric
            }
        }
    }

    private fun collideBallWithBumper(ball: Ball, bumper: PopBumperDef) {
        val dx = ball.x - bumper.x
        val dy = ball.y - bumper.y
        val minDist = BALL_RADIUS + bumper.radius
        val distSq = dx * dx + dy * dy
        if (!(distSq < minDist * minDist && distSq > 1e-8f)) return

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist
        ball.x = bumper.x + nx * (minDist + 0.8f)
        ball.y = bumper.y + ny * (minDist + 0.8f)

        val vn = ball.vx * nx + ball.vy * ny
        val onCooldown = (solenoidCooldowns[bumper.id] ?: 0f) > 0f

        if (!tilted && !onCooldown && vn < -35f) {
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
        if (!(distSq < BALL_RADIUS * BALL_RADIUS && distSq > 1e-8f)) return false

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist
        ball.x = closest.x + nx * (BALL_RADIUS + 0.8f)
        ball.y = closest.y + ny * (BALL_RADIUS + 0.8f)

        val vn = ball.vx * nx + ball.vy * ny
        val onCooldown = (solenoidCooldowns[sling.id] ?: 0f) > 0f
        // Only fire solenoid on a firm hit (t in middle 75% of face, inward speed > 85) and lift upward to prevent ping-ponging into outlanes!
        if (!tilted && !onCooldown && vn < -85f && t in 0.12f..0.88f) {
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
        if (!(dx * dx + dy * dy <= ramp.entryRadius * ramp.entryRadius)) return false

        val speed = sqrt(ball.vx * ball.vx + ball.vy * ball.vy)
        if (!(speed >= ramp.minSpeed)) return false
        val dir = ramp.entryDir.normalized()
        val align = (ball.vx * dir.x + ball.vy * dir.y) / speed
        if (align < 0.45f) return false

        ball.activeRampId = ramp.id
        ball.rampArcDist = 0f
        val pts = addScore(ramp.points)
        showBanner("¡${ramp.label}! +$pts")
        pendingEvents.add(GameEvent.RampShot(ramp.id, ramp.label, ramp.entryPos.x, ramp.entryPos.y, pts))
        return true
    }

    private fun stepBallOnRamp(ball: Ball, dt: Float) {
        val ramp = table.ramps.firstOrNull { it.id == ball.activeRampId }
        val samples = if (ramp != null) RampSpline.sample(ramp) else emptyList()
        if (ramp == null || samples.size < 2) {
            ball.activeRampId = null
            ball.elevation = 0f
            return
        }
        val totalLen = samples.last().arcDist.coerceAtLeast(1f)
        // Slight natural speed variation: climbs slightly slower uphill, accelerates smoothly downhill!
        val frac = (ball.rampArcDist / totalLen).coerceIn(0f, 1f)
        val travelSpeed = when {
            frac < 0.25f -> 560f
            frac > 0.75f -> 690f
            else -> 620f
        }
        ball.rampArcDist += travelSpeed * dt
        if (ball.rampArcDist >= totalLen) {
            val end = samples.last()
            ball.x = end.x
            ball.y = end.y
            ball.vx = ramp.exitVel.x
            ball.vy = ramp.exitVel.y
            ball.activeRampId = null
            ball.elevation = 0f
            ball.rampCooldown = 1.0f
            return
        }

        // Interpolate smoothly along the exact Catmull-Rom spline samples
        var idx = 0
        while (idx < samples.size - 2 && samples[idx + 1].arcDist < ball.rampArcDist) {
            idx++
        }
        val s0 = samples[idx]
        val s1 = samples[idx + 1]
        val span = (s1.arcDist - s0.arcDist).coerceAtLeast(0.001f)
        val t = ((ball.rampArcDist - s0.arcDist) / span).coerceIn(0f, 1f)
        ball.x = s0.x + (s1.x - s0.x) * t
        ball.y = s0.y + (s1.y - s0.y) * t
        ball.elevation = s0.elevation + (s1.elevation - s0.elevation) * t
    }

    private fun collideBallWithDropTarget(ball: Ball, target: DropTargetDef) {
        if (!ball.x.isFinite() || !ball.y.isFinite()) return
        val cdKey = "dt_${target.id}"
        if ((solenoidCooldowns[cdKey] ?: 0f) > 0f) return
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
        if (!(distSq < minDist * minDist && distSq > 1e-8f)) return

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

        solenoidCooldowns[cdKey] = 0.14f
        targetDropped[target.id] = true
        val midX = (target.a.x + target.b.x) / 2f
        val midY = (target.a.y + target.b.y) / 2f
        val pts = addScore(target.points)
        pendingEvents.add(GameEvent.TargetHit(target.id, midX, midY, pts))

        val bankTargets = table.dropTargets.filter { it.bankId == target.bankId }
        if (bankTargets.all { targetDropped[it.id] == true }) {
            bankTargets.forEach {
                targetDropped[it.id] = false
                solenoidCooldowns["dt_${it.id}"] = 0.25f
            }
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

    private fun updateCaptiveBallsSubstep(dt: Float) {
        val drag = exp(-0.18f * dt)
        for (cb in captiveStates) {
            // Natural gravity projection along corridor axis (pulls captive ball back toward restPos)
            cb.vel += (GRAVITY * cb.axis.y) * dt
            cb.vel *= drag
            cb.s += cb.vel * dt

            if (cb.s >= cb.laneLen) {
                val impactSpd = cb.vel
                cb.s = cb.laneLen
                cb.vel = -abs(impactSpd) * 0.55f
                if (impactSpd > 80f && cb.targetCooldown <= 0f) {
                    cb.targetCooldown = 0.30f
                    cb.targetFlash = 1f
                    val pts = addScore(cb.def.targetPoints)
                    if (cb.def.rearmsKickback && table.kickback != null) kickbackArmed = true
                    showBanner("¡${cb.def.label}! +$pts")
                    pendingEvents.add(GameEvent.CaptiveTargetHit(cb.def.id, cb.def.label, cb.def.targetPos.x, cb.def.targetPos.y, pts))
                }
            } else if (cb.s <= 0f) {
                cb.s = 0f
                if (cb.vel < 0f) {
                    cb.vel = if (abs(cb.vel) > 55f) abs(cb.vel) * 0.25f else 0f
                }
            }
        }
    }

    private fun collideBallWithCaptiveBall(ball: Ball, cb: CaptiveBallState) {
        val cbx = cb.x
        val cby = cb.y
        val dx = ball.x - cbx
        val dy = ball.y - cby
        val minDist = BALL_RADIUS * 2f
        val distSq = dx * dx + dy * dy
        if (distSq >= minDist * minDist || distSq < 1e-6f) return

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist
        val pen = minDist - dist
        ball.x += nx * pen
        ball.y += ny * pen

        val cbVx = cb.axis.x * cb.vel
        val cbVy = cb.axis.y * cb.vel
        val relVx = ball.vx - cbVx
        val relVy = ball.vy - cbVy
        val relVn = relVx * nx + relVy * ny
        if (relVn < 0f) {
            val e = 0.88f
            val j = -(1f + e) * relVn * 0.5f
            ball.vx += nx * j
            ball.vy += ny * j
            // Transfer elastic steel-on-steel impulse straight along the captive corridor axis!
            val impAlongAxis = -(nx * cb.axis.x + ny * cb.axis.y) * j * 1.25f
            cb.vel = (cb.vel + impAlongAxis).coerceIn(-1100f, 1100f)

            val cdKey = "cb_${cb.def.id}"
            if ((solenoidCooldowns[cdKey] ?: 0f) <= 0f && relVn < -70f) {
                solenoidCooldowns[cdKey] = 0.16f
                val pts = addScore(cb.def.hitPoints)
                pendingEvents.add(GameEvent.TargetHit(cb.def.id, cbx, cby, pts))
            }
        }
    }

    private fun collideBallWithStandupTarget(ball: Ball, st: StandupTargetDef) {
        val ab = st.b - st.a
        val abLenSq = ab.lenSq()
        if (abLenSq < 1e-6f) return
        val ap = Vec2(ball.x - st.a.x, ball.y - st.a.y)
        val t = (ap.dot(ab) / abLenSq).coerceIn(0f, 1f)
        val closest = st.a + ab * t
        val dx = ball.x - closest.x
        val dy = ball.y - closest.y
        val minDist = BALL_RADIUS + 5.5f
        val distSq = dx * dx + dy * dy
        if (distSq >= minDist * minDist || distSq < 1e-8f) return

        val dist = sqrt(distSq)
        val nx = dx / dist
        val ny = dy / dist
        ball.x += nx * (minDist - dist)
        ball.y += ny * (minDist - dist)

        val vn = ball.vx * nx + ball.vy * ny
        if (vn < 0f) {
            val e = effectiveRestitution(SurfaceMaterial.RUBBER_BAND.restitution, -vn)
            val impulse = -(1f + e) * vn
            ball.vx += nx * impulse
            ball.vy += ny * impulse

            val cdKey = "st_${st.id}"
            if ((solenoidCooldowns[cdKey] ?: 0f) <= 0f && vn < -55f) {
                solenoidCooldowns[cdKey] = 0.22f
                standupFlash[st.id] = 1f
                val midX = (st.a.x + st.b.x) * 0.5f
                val midY = (st.a.y + st.b.y) * 0.5f
                val pts = addScore(st.points)
                val rearmed = st.rearmsKickback && table.kickback != null && !kickbackArmed
                if (st.rearmsKickback && table.kickback != null) kickbackArmed = true
                if (rearmed) showBanner("¡KICKBACK REARMADO!")
                pendingEvents.add(GameEvent.StandupHit(st.id, st.label, midX, midY, pts, rearmed))
            }
        }
    }

    private fun checkVuk(ball: Ball, vuk: VukDef): Boolean {
        if (ball.vukHoldTimer > 0f || ball.vukCooldown > 0f || ball.inPlungerLane) return false
        val dx = ball.x - vuk.x
        val dy = ball.y - vuk.y
        if (dx * dx + dy * dy < (vuk.radius * 0.90f) * (vuk.radius * 0.90f)) {
            ball.vx = 0f
            ball.vy = 0f
            ball.vukHoldTimer = vuk.holdDuration
            ball.heldVukId = vuk.id
            vukFlash[vuk.id] = 1f
            ball.trail.clear()
            val pts = addScore(vuk.points)
            showBanner("¡${vuk.label}! +$pts")
            pendingEvents.add(GameEvent.VukLaunched(vuk.id, vuk.label, vuk.x, vuk.y, pts, vuk.targetRampId != null))
            return true
        }
        return false
    }

    private fun checkSinkhole(ball: Ball, hole: SinkholeDef): Boolean {
        if (ball.sinkholeHoldTimer > 0f || ball.sinkholeCooldown > 0f || ball.inPlungerLane) return false
        val dx = ball.x - hole.x
        val dy = ball.y - hole.y
        if (dx * dx + dy * dy < (hole.radius * 0.90f) * (hole.radius * 0.90f)) {
            ball.vx = 0f
            ball.vy = 0f
            ball.sinkholeHoldTimer = hole.holdDuration
            ball.heldSinkholeId = hole.id
            ball.trail.clear()
            val pts = addScore(hole.points)
            showBanner("¡${hole.label}! +$pts")
            pendingEvents.add(GameEvent.SinkholeEntered(hole.id, hole.label, hole.x, hole.y, hole.exitX, hole.exitY, pts))
            return true
        }
        return false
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
                if (a.saucerHoldTimer > 0f || b.saucerHoldTimer > 0f || a.isInSinkhole || b.isInSinkhole || a.isInVuk || b.isInVuk || a.isOnRamp || b.isOnRamp) continue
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

        // Ball Saver active! Rescue the ball cleanly instead of losing a life (forfeited on TILT)
        if (ballSaveTimer > 0f && !tilted) {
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
            resetTiltState()
            spawnBallInPlunger()
            phase = Phase.READY
        }
    }

    private fun addScore(basePoints: Int): Int {
        if (tilted) return 0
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
