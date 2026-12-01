package com.example.pinballtable

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Hardware motion-sensor driver for the Plumb-Bob Tilt mechanism.
 * Supports user-customizable [TiltConfig] toggles for:
 *  - Lateral cabinet bump (linear accel X)
 *  - Forward/up-table bump (linear accel Y)
 *  - Perpendicular screen-surface tap/lift (linear accel Z)
 *  - Rotation around the screen's vertical axis (gyroscope Y)
 *  - In-plane twist around the screen normal axis (gyroscope Z)
 *
 * Strictly guards all sensor readings with isFinite() so hardware NaN/Infinity glitches
 * can NEVER poison the physics engine or 3D camera.
 */
class TiltSensorController(
    context: Context,
    @Volatile var config: TiltConfig = TiltConfig(),
    private val onNudge: (dirX: Float, dirY: Float, strength: Float) -> Unit
) : SensorEventListener {

    companion object {
        /** Minimum interval (ms) between distinct nudge impulses so physical rebound isn't double-counted. */
        private const val COOLDOWN_MS = 230L
        /** High-pass gravity filter constant used when falling back to raw TYPE_ACCELEROMETER. */
        private const val GRAVITY_ALPHA = 0.82f
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val linearAccelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val rawAccelSensor = if (linearAccelSensor == null) sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null
    private val gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private var active = false
    private var lastNudgeMs = 0L
    private var gravityInitialized = false
    private val gravity = FloatArray(3)

    val hasMotionSensors: Boolean
        get() = linearAccelSensor != null || rawAccelSensor != null || gyroSensor != null

    fun start() {
        if (active) return
        val sm = sensorManager ?: return
        gravityInitialized = false
        var registered = false
        linearAccelSensor?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            registered = true
        }
        if (linearAccelSensor == null) {
            rawAccelSensor?.let {
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
                registered = true
            }
        }
        gyroSensor?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            registered = true
        }
        active = registered
    }

    fun stop() {
        if (!active) return
        sensorManager?.unregisterListener(this)
        active = false
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Not required
    }

    override fun onSensorChanged(event: SensorEvent) {
        val cfg = config
        if (!cfg.enabled) return
        val values = event.values
        if (values.size < 3) return
        val v0 = values[0]
        val v1 = values[1]
        val v2 = values[2]
        if (!v0.isFinite() || !v1.isFinite() || !v2.isFinite()) return

        val nowMs = System.currentTimeMillis()
        if (nowMs - lastNudgeMs < COOLDOWN_MS) return

        when (event.sensor.type) {
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                handleLinearAcceleration(v0, v1, v2, cfg, nowMs)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                if (!gravityInitialized) {
                    gravity[0] = v0
                    gravity[1] = v1
                    gravity[2] = v2
                    gravityInitialized = true
                    return
                }
                gravity[0] = GRAVITY_ALPHA * gravity[0] + (1f - GRAVITY_ALPHA) * v0
                gravity[1] = GRAVITY_ALPHA * gravity[1] + (1f - GRAVITY_ALPHA) * v1
                gravity[2] = GRAVITY_ALPHA * gravity[2] + (1f - GRAVITY_ALPHA) * v2
                handleLinearAcceleration(v0 - gravity[0], v1 - gravity[1], v2 - gravity[2], cfg, nowMs)
            }
            Sensor.TYPE_GYROSCOPE -> {
                handleGyroscope(v1, v2, cfg, nowMs)
            }
        }
    }

    private fun handleLinearAcceleration(rawX: Float, rawY: Float, rawZ: Float, cfg: TiltConfig, nowMs: Long) {
        val lx = if (cfg.lateralEnabled) rawX else 0f
        val ly = if (cfg.forwardEnabled) rawY else 0f
        val lz = if (cfg.zAxisEnabled) rawZ else 0f
        val mag = sqrt(lx * lx + ly * ly + lz * lz)
        val threshold = cfg.effectiveAccelThreshold()
        if (!mag.isFinite() || !(mag >= threshold)) return

        lastNudgeMs = nowMs
        // Map portrait device axes to playfield nudge direction:
        // +X = lateral right, +Y = forward/up-table (world -Y), |Z| = upward-table jolt from tapping back/lifting
        var dx = lx
        var dy = -ly * 0.72f
        if (cfg.zAxisEnabled && abs(lz) >= threshold * 0.85f && abs(lz) > abs(lx) && abs(lz) > abs(ly)) {
            dy -= abs(lz) * 0.90f
            if (abs(dx) < 0.25f) dx += if (lz >= 0f) 0.30f else -0.30f
        }
        val dLen = sqrt(dx * dx + dy * dy)
        if (!dLen.isFinite() || !(dLen >= 1e-4f)) return
        val dirX = (dx / dLen).coerceIn(-1f, 1f)
        val dirY = (dy / dLen).coerceIn(-1f, 0.65f)
        val strength = (((mag - threshold) / 6.5f) + 0.58f).coerceIn(0.45f, 1.65f)
        if (dirX.isFinite() && dirY.isFinite() && strength.isFinite()) {
            onNudge(dirX, dirY, strength)
        }
    }

    private fun handleGyroscope(wy: Float, wz: Float, cfg: TiltConfig, nowMs: Long) {
        val rateY = if (cfg.gyroVerticalAxisEnabled) abs(wy) else 0f
        val rateZ = if (cfg.gyroScreenNormalEnabled) abs(wz) else 0f
        val rateMag = if (rateZ >= rateY) rateZ else rateY
        val threshold = cfg.effectiveGyroThreshold()
        if (!rateMag.isFinite() || !(rateMag >= threshold)) return

        lastNudgeMs = nowMs
        val signedRate = if (rateZ >= rateY) -wz else wy
        val dirX = if (signedRate >= 0f) 1f else -1f
        val strength = (((rateMag - threshold) / 4.8f) + 0.58f).coerceIn(0.45f, 1.55f)
        if (strength.isFinite()) {
            onNudge(dirX, -0.15f, strength)
        }
    }
}
