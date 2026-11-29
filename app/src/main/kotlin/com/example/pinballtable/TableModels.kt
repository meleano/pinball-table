package com.example.pinballtable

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
    val theme: TableTheme,
    val walls: List<WallSegment>,
    val islands: List<PlayfieldIslandDef> = emptyList(),
    val posts: List<RubberPostDef> = emptyList(),
    val ramps: List<RampDef> = emptyList(),
    val upperFlipper: UpperFlipperDef? = null,
    val bashToy: BashToyDef? = null,
    val magnet: MagnetDef? = null,
    val bumpers: List<PopBumperDef>,
    val slingshots: List<SlingshotDef>,
    val dropTargets: List<DropTargetDef>,
    val rollovers: List<RolloverDef>,
    val portals: List<PortalDef> = emptyList(),
    val saucers: List<SaucerDef> = emptyList(),
    val spinners: List<SpinnerDef> = emptyList(),
    val kickback: KickbackDef? = null,
    val extraBallScore: Int = 25000
)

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
    data class SpinnerTick(val x: Float, val y: Float, val points: Int) : GameEvent()
    data class KickbackSaved(val x: Float, val y: Float) : GameEvent()
    data class PlungerRelease(val power: Float) : GameEvent()
    data class BallDrained(val ballsRemaining: Int) : GameEvent()
    data class MultiballStarted(val activeBalls: Int) : GameEvent()
    object ExtraBallAwarded : GameEvent()
    data class GameOver(val finalScore: Int) : GameEvent()
}
