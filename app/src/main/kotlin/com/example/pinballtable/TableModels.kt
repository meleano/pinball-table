package com.example.pinballtable

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(s: Float) = Vec2(x * s, y * s)
    fun dot(o: Vec2): Float = x * o.x + y * o.y
    fun lenSq(): Float = x * x + y * y
    fun len(): Float = sqrt(lenSq())
    fun normalized(): Vec2 {
        val l = len()
        return if (l > 1e-6f) Vec2(x / l, y / l) else Vec2(0f, 0f)
    }
}

/** Physical surface materials with realistic pinball restitution & tangential friction. */
enum class SurfaceMaterial(val restitution: Float, val friction: Float) {
    STEEL_RAIL(0.28f, 0.03f),     // Smooth metal guides, inlanes, aprons (balls roll cleanly, minimal chatter)
    WOOD_CABINET(0.40f, 0.07f),   // Outer wooden walls & upper arch
    RUBBER_BAND(0.78f, 0.16f),    // Elastic rubber rings, posts & slingshot cushions
    PLASTIC_TARGET(0.44f, 0.08f)  // Rigid acrylic / drop targets
}

data class WallSegment(
    val a: Vec2,
    val b: Vec2,
    val material: SurfaceMaterial = SurfaceMaterial.STEEL_RAIL,
    val isOneWayGate: Boolean = false,
    /** For one-way gates, ball may pass if velocity dot allowedDir > 0. */
    val allowedDir: Vec2 = Vec2(-1f, 0f)
)

/** Cylindrical rubber-ringed post placed at lane mouths, dividers & rebound corners. */
data class RubberPostDef(
    val x: Float,
    val y: Float,
    val radius: Float = 8f,
    val color: Int = 0xFFECEFF1.toInt()
)

/**
 * Physical elevated wireform ramp.
 * When the ball enters [entryPos] with velocity aligned with [entryDir] above [minSpeed],
 * it rides smoothly along [path] above the playfield, awards [points], and exits cleanly onto an inlane.
 */
data class RampDef(
    val id: String,
    val label: String,
    val entryPos: Vec2,
    val entryRadius: Float = 24f,
    val entryDir: Vec2,
    val minSpeed: Float = 280f,
    val path: List<Vec2>,
    val exitVel: Vec2,
    val points: Int = 1500,
    val color: Int,
    /** Peak height above playfield in 3D GL units (0.35 = mid-deck, 0.62 = high sky-bridge). */
    val peakElevation: Float = 0.42f
)

/** Single pre-sampled point along a smooth Catmull-Rom 3D ramp centerline. */
data class RampSample(
    val x: Float,
    val y: Float,
    val elevation: Float,
    val tx: Float,
    val ty: Float,
    val arcDist: Float
)

/**
 * Shared Catmull-Rom spline sampler used identically by physics ([PinballEngine]),
 * 2D projection ([PinballView]), and 3D continuous mesh generation ([Pinball3DRenderer]).
 */
object RampSpline {
    private val cache = HashMap<String, List<RampSample>>()

    fun sample(ramp: RampDef): List<RampSample> {
        val key = "${ramp.id}_${ramp.path.size}_${ramp.peakElevation}"
        cache[key]?.let { return it }
        val pts = ramp.path
        if (pts.size < 2) return emptyList()

        val raw = ArrayList<Vec2>(pts.size * 12)
        for (i in 0 until pts.size - 1) {
            val p0 = pts[(i - 1).coerceAtLeast(0)]
            val p1 = pts[i]
            val p2 = pts[i + 1]
            val p3 = pts[(i + 2).coerceAtMost(pts.size - 1)]
            val subPerSeg = ((p2 - p1).len() / 12f).toInt().coerceIn(8, 48)
            val steps = if (i == pts.size - 2) subPerSeg else subPerSeg - 1
            for (s in 0..steps) {
                val t = s.toFloat() / subPerSeg
                val t2 = t * t
                val t3 = t2 * t
                val x = 0.5f * ((2f * p1.x) + (-p0.x + p2.x) * t +
                    (2f * p0.x - 5f * p1.x + 4f * p2.x - p3.x) * t2 +
                    (-p0.x + 3f * p1.x - 3f * p2.x + p3.x) * t3)
                val y = 0.5f * ((2f * p1.y) + (-p0.y + p2.y) * t +
                    (2f * p0.y - 5f * p1.y + 4f * p2.y - p3.y) * t2 +
                    (-p0.y + 3f * p1.y - 3f * p2.y + p3.y) * t3)
                raw.add(Vec2(x, y))
            }
        }

        // Compute arc lengths
        val dists = FloatArray(raw.size)
        var total = 0f
        for (i in 1 until raw.size) {
            total += (raw[i] - raw[i - 1]).len()
            dists[i] = total
        }
        val safeTotal = total.coerceAtLeast(1f)

        // Smooth C1 cosine-bell elevation profile (flush entry/exit, zero slope discontinuities)
        val rampUpFrac = 0.22f
        val rampDownFrac = 0.22f
        val samples = ArrayList<RampSample>(raw.size)
        for (i in raw.indices) {
            val u = (dists[i] / safeTotal).coerceIn(0f, 1f)
            val profile = when {
                u < rampUpFrac -> (0.5 * (1.0 - cos(PI * (u / rampUpFrac)))).toFloat()
                u > 1f - rampDownFrac -> (0.5 * (1.0 - cos(PI * ((1f - u) / rampDownFrac)))).toFloat()
                else -> 1f
            }
            val prev = raw[(i - 1).coerceAtLeast(0)]
            val next = raw[(i + 1).coerceAtMost(raw.size - 1)]
            val tang = (next - prev).normalized()
            samples.add(
                RampSample(
                    x = raw[i].x,
                    y = raw[i].y,
                    elevation = ramp.peakElevation * profile,
                    tx = tang.x,
                    ty = tang.y,
                    arcDist = dists[i]
                )
            )
        }
        cache[key] = samples
        return samples
    }
}

/**
 * Inclined plane / banked ramp zone on the playfield that applies an extra directional gravity slope
 * (e.g. uphill speed-check altar, banked ship deck, or angled side ramp feeding an upper flipper).
 */
data class SlopeZoneDef(
    val id: String,
    val label: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    /** Extra acceleration (world px/s^2) applied while the ball rolls across this inclined plane. */
    val forceX: Float,
    val forceY: Float,
    /** Visual tilt elevation in 3D GL units at the high end of the slope. */
    val peakHeight: Float = 0.16f,
    val color: Int
)

/**
 * Deep recessed sinkhole / underground subway hole.
 * Swallows the ball below the playfield (negative elevation), awards bonus/multiball,
 * and ejects it either vertically from the same hole or out of a linked subterranean exit ([exitX], [exitY]).
 */
data class SinkholeDef(
    val id: String,
    val label: String,
    val x: Float,
    val y: Float,
    val radius: Float = 20f,
    val exitX: Float = x,
    val exitY: Float = y,
    val exitDir: Vec2,
    val exitSpeed: Float = 620f,
    val holdDuration: Float = 0.65f,
    val points: Int = 1200,
    val triggersMultiball: Boolean = false,
    val color: Int
)

/** Optional upper mini-flipper linked to the right or left flipper button for cross-table shots. */
data class UpperFlipperDef(
    val pivot: Vec2,
    val length: Float = 54f,
    val isRightSide: Boolean = true
)

/**
 * Sculpted acrylic playfield island / guide plastic (like Williams/Stern playfield dividers).
 * Automatically generates physical wall segments along its polygon edges + renders a glossy beveled plate with bolts.
 */
data class PlayfieldIslandDef(
    val id: String,
    val points: List<Vec2>,
    val material: SurfaceMaterial = SurfaceMaterial.RUBBER_BAND,
    val fillColor: Int,
    val strokeColor: Int
)

/**
 * Interactive central "Bash Toy" (e.g. Castle Gate in Medieval Madness, UFO Mothership in Attack from Mars).
 * Hitting it [hitsToDestroy] times awards a huge jackpot and triggers Multiball!
 */
data class BashToyDef(
    val id: String,
    val label: String,
    val x: Float,
    val y: Float,
    val width: Float = 66f,
    val height: Float = 32f,
    val hitsToDestroy: Int = 3,
    val hitPoints: Int = 600,
    val destroyBonus: Int = 4000,
    val color: Int
)

/** Spinning magnetic disc / gravity well embedded in the playfield that curves & energizes passing balls. */
data class MagnetDef(
    val id: String,
    val x: Float,
    val y: Float,
    val radius: Float = 48f,
    val swirlStrength: Float = 420f,
    val color: Int
)

data class PopBumperDef(
    val id: String,
    val x: Float,
    val y: Float,
    val radius: Float = 26f,
    val kickSpeed: Float = 560f,
    val points: Int = 250,
    val label: String = "250",
    val color: Int
)

data class SlingshotDef(
    val id: String,
    /** Triangle vertices: a->c is the active elastic kicker face. */
    val a: Vec2,
    val b: Vec2,
    val c: Vec2,
    val kickSpeed: Float = 540f,
    val points: Int = 150
)

data class DropTargetDef(
    val id: String,
    val bankId: String,
    val a: Vec2,
    val b: Vec2,
    val points: Int = 400,
    val color: Int
)

data class RolloverDef(
    val id: String,
    val x: Float,
    val y: Float,
    val radius: Float = 16f,
    val label: String,
    val points: Int = 200
)

data class PortalDef(
    val id: String,
    val targetId: String,
    val x: Float,
    val y: Float,
    val radius: Float = 22f,
    val exitDir: Vec2,
    val exitSpeed: Float = 540f,
    val points: Int = 600,
    val color: Int
)

data class SaucerDef(
    val id: String,
    val x: Float,
    val y: Float,
    val radius: Float = 20f,
    val kickDir: Vec2,
    val kickSpeed: Float = 560f,
    val points: Int = 750,
    val triggersMultiball: Boolean = false,
    val color: Int
)

data class SpinnerDef(
    val id: String,
    val x: Float,
    val y: Float,
    val width: Float = 36f,
    val pointsPerSpin: Int = 120
)

data class KickbackDef(
    val x: Float,
    val y: Float,
    val radius: Float = 18f,
    val kickSpeed: Float = 820f
)

/**
 * Vertical Up-Kicker (VUK) / Solenoid Kicker Scoop:
 * Briefly captures the ball, charges a solenoid pulse, and either pops it vertically UP onto
 * an elevated wireform ramp ([targetRampId]) or fires it back onto the playfield along [ejectDir].
 */
data class VukDef(
    val id: String,
    val label: String,
    val x: Float,
    val y: Float,
    val radius: Float = 19f,
    val holdDuration: Float = 0.50f,
    val targetRampId: String? = null,
    val ejectDir: Vec2 = Vec2(0f, 1f),
    val ejectSpeed: Float = 660f,
    val points: Int = 1000,
    val rearmsKickback: Boolean = false,
    val triggersMultiball: Boolean = false,
    val color: Int
)

/**
 * Captive Ball mechanism: a physical chrome ball trapped inside a short enclosed corridor
 * ([restPos] -> [targetPos]). Struck by the active ball, it transfers momentum along the corridor
 * to slam the end standup target, awarding bonus points and optionally re-arming the Kickback.
 */
data class CaptiveBallDef(
    val id: String,
    val label: String,
    val restPos: Vec2,
    val targetPos: Vec2,
    val hitPoints: Int = 350,
    val targetPoints: Int = 1500,
    val rearmsKickback: Boolean = true,
    val color: Int
)

/** Fixed illuminated standup target that rebounds crisply, flashes, and can re-arm the Kickback. */
data class StandupTargetDef(
    val id: String,
    val label: String,
    val a: Vec2,
    val b: Vec2,
    val points: Int = 450,
    val rearmsKickback: Boolean = true,
    val color: Int
)

/**
 * Patrolling moving target / mechanical guardian (inspired by Zaccaria Robot / Magic Castle).
 * Slides smoothly back and forth between [pointA] and [pointB], physically deflecting balls
 * and awarding high-value hits while guarding areas behind it.
 */
data class MovingTargetDef(
    val id: String,
    val label: String,
    val pointA: Vec2,
    val pointB: Vec2,
    val width: Float = 44f,
    val height: Float = 20f,
    val speed: Float = 115f,
    val points: Int = 900,
    val color: Int
)

/**
 * High-speed motorized spinning turntable disc embedded in the playfield
 * (inspired by Zaccaria Clown / Time Machine / Pinball Champ).
 * Physically grips and flings passing balls tangentially in the spin direction.
 */
data class SpinningDiscDef(
    val id: String,
    val x: Float,
    val y: Float,
    val radius: Float = 46f,
    /** Angular speed in rad/s (positive = clockwise, negative = counter-clockwise). */
    val angularSpeed: Float = 5.5f,
    /** Tangential fling acceleration applied to balls crossing the disc. */
    val flingStrength: Float = 980f,
    val color: Int
)

/**
 * Architectural elevated 2nd-floor balcony / upper mini-playfield deck (visual & height accent
 * inspired by Zaccaria Time Machine / Pinball Champ / Soccer Kings).
 */
data class UpperDeckDef(
    val id: String,
    val label: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val elevation: Float = 0.28f,
    val color: Int
)

data class TableTheme(
    val bgTop: Int,
    val bgBottom: Int,
    val cabinetOuter: Int,
    val railColor: Int,
    val railGlow: Int,
    val accentPrimary: Int,
    val accentSecondary: Int,
    val flipperColor: Int,
    val flipperActiveColor: Int,
    val slingshotFill: Int,
    val slingshotStroke: Int,
    val laneGuideColor: Int,
    val artworkTint: Int
)

data class TableDefinition(
    val id: String,
    val name: String,
    val subtitle: String,
    val inspiration: String,
    val description: String,
    val typology: String = "Clásica Arcade",
    val theme: TableTheme,
    val walls: List<WallSegment>,
    val islands: List<PlayfieldIslandDef> = emptyList(),
    val slopeZones: List<SlopeZoneDef> = emptyList(),
    val sinkholes: List<SinkholeDef> = emptyList(),
    val upperDecks: List<UpperDeckDef> = emptyList(),
    val spinningDiscs: List<SpinningDiscDef> = emptyList(),
    val movingTargets: List<MovingTargetDef> = emptyList(),
    val posts: List<RubberPostDef> = emptyList(),
    val ramps: List<RampDef> = emptyList(),
    val upperFlipper: UpperFlipperDef? = null,
    val extraUpperFlippers: List<UpperFlipperDef> = emptyList(),
    val bashToy: BashToyDef? = null,
    val magnet: MagnetDef? = null,
    val bumpers: List<PopBumperDef>,
    val slingshots: List<SlingshotDef>,
    val dropTargets: List<DropTargetDef>,
    val rollovers: List<RolloverDef>,
    val portals: List<PortalDef> = emptyList(),
    val saucers: List<SaucerDef> = emptyList(),
    val vuks: List<VukDef> = emptyList(),
    val captiveBalls: List<CaptiveBallDef> = emptyList(),
    val standupTargets: List<StandupTargetDef> = emptyList(),
    val spinners: List<SpinnerDef> = emptyList(),
    val kickback: KickbackDef? = null,
    val extraBallScore: Int = 25000,
    val leftFlipperX: Float = TableCatalog.LEFT_FLIPPER_X,
    val rightFlipperX: Float = TableCatalog.RIGHT_FLIPPER_X,
    val leftFlipperY: Float = TableCatalog.FLIPPER_Y,
    val rightFlipperY: Float = TableCatalog.FLIPPER_Y,
    val flipperLen: Float = TableCatalog.FLIPPER_LEN
) {
    /** Unified list of all upper/mid mini-flippers (supports single, dual, or quad-flipper layouts). */
    val allUpperFlippers: List<UpperFlipperDef>
        get() = if (upperFlipper != null) listOf(upperFlipper) + extraUpperFlippers else extraUpperFlippers
}

sealed class GameEvent {
    data class BumperHit(val id: String, val x: Float, val y: Float, val points: Int) : GameEvent()
    data class SlingshotHit(val id: String, val x: Float, val y: Float, val points: Int) : GameEvent()
    object FlipperUp : GameEvent()
    object FlipperDown : GameEvent()
    data class TargetHit(val id: String, val x: Float, val y: Float, val points: Int) : GameEvent()
    data class BankCompleted(val bankId: String, val x: Float, val y: Float, val bonus: Int, val newMultiplier: Int) : GameEvent()
    data class RolloverLit(val id: String, val x: Float, val y: Float, val points: Int) : GameEvent()
    data class AllRolloversLit(val bonus: Int, val newMultiplier: Int) : GameEvent()
    data class RampShot(val id: String, val label: String, val x: Float, val y: Float, val points: Int) : GameEvent()
    data class BashToyHit(val id: String, val x: Float, val y: Float, val hits: Int, val maxHits: Int, val points: Int) : GameEvent()
    data class BashToyDestroyed(val id: String, val label: String, val x: Float, val y: Float, val bonus: Int) : GameEvent()
    object BallSaved : GameEvent()
    data class PortalWarp(val fromX: Float, val fromY: Float, val toX: Float, val toY: Float, val points: Int) : GameEvent()
    data class SaucerHit(val id: String, val x: Float, val y: Float, val points: Int) : GameEvent()
    data class SinkholeEntered(val id: String, val label: String, val fromX: Float, val fromY: Float, val toX: Float, val toY: Float, val points: Int) : GameEvent()
    data class VukLaunched(val id: String, val label: String, val x: Float, val y: Float, val points: Int, val toRamp: Boolean) : GameEvent()
    data class CaptiveTargetHit(val id: String, val label: String, val x: Float, val y: Float, val points: Int) : GameEvent()
    data class StandupHit(val id: String, val label: String, val x: Float, val y: Float, val points: Int, val rearmedKickback: Boolean) : GameEvent()
    data class MovingTargetHit(val id: String, val label: String, val x: Float, val y: Float, val points: Int) : GameEvent()
    data class SpinnerTick(val x: Float, val y: Float, val points: Int) : GameEvent()
    data class KickbackSaved(val x: Float, val y: Float) : GameEvent()
    data class PlungerRelease(val power: Float) : GameEvent()
    data class TableNudge(val dx: Float, val dy: Float) : GameEvent()
    data class TiltWarning(val warnings: Int, val maxWarnings: Int) : GameEvent()
    object TiltTriggered : GameEvent()
    data class BallDrained(val ballsRemaining: Int) : GameEvent()
    data class MultiballStarted(val activeBalls: Int) : GameEvent()
    object ExtraBallAwarded : GameEvent()
    data class GameOver(val finalScore: Int) : GameEvent()
}

/**
 * User-customizable configuration for the hardware motion sensors and physical Plumb-Bob Tilt pendulum.
 */
data class TiltConfig(
    val enabled: Boolean = true,
    /** Lateral sideways cabinet bump along screen X axis. */
    val lateralEnabled: Boolean = true,
    /** Forward/up-table push along screen Y axis. */
    val forwardEnabled: Boolean = true,
    /** Perpendicular tap/lift along screen Z axis (out of/into screen surface). */
    val zAxisEnabled: Boolean = false,
    /** Rotation around the screen's vertical axis (Gyroscope Y — yaw/roll flick). */
    val gyroVerticalAxisEnabled: Boolean = true,
    /** In-plane twist around the axis perpendicular to the screen (Gyroscope Z). */
    val gyroScreenNormalEnabled: Boolean = true,
    /** Sensor trigger sensitivity in [0f..1f] (higher = triggers on lighter movements). */
    val sensitivity: Float = 0.50f,
    /** Brass plumb-bob cone height / strictness in [0f..1f] (0 = forgiving, 1 = tournament strict). */
    val pendulumStrictness: Float = 0.50f,
    /** Physical nudge impulse delivered to the ball in [0f..1f]. */
    val nudgePower: Float = 0.55f,
    /** Number of plumb-bob ring contacts before full TILT locks the table (1..5). */
    val maxWarnings: Int = 3
) {
    fun effectiveBobKickGain(): Float = 2.8f + pendulumStrictness.coerceIn(0f, 1f) * 3.6f // 2.8 .. 6.4 (4.6 at 0.5)
    fun effectiveBallImpulse(): Float = 120f + nudgePower.coerceIn(0f, 1f) * 220f       // 120 .. 340 (241 at 0.55)
    fun effectiveMaxWarnings(): Int = maxWarnings.coerceIn(1, 5)
    fun effectiveAccelThreshold(): Float = 6.8f - sensitivity.coerceIn(0f, 1f) * 4.4f    // 6.8 .. 2.4 m/s^2 (4.6 at 0.5)
    fun effectiveGyroThreshold(): Float = 5.0f - sensitivity.coerceIn(0f, 1f) * 3.2f     // 5.0 .. 1.8 rad/s (3.4 at 0.5)
}
