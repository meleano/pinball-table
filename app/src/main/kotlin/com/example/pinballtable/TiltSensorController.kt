package com.example.pinballtable

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Hardware motion-sensor driver for the Plumb-Bob Tilt mechanism.
 * Listens to linear acceleration (or high-pass filtered accelerometer fallback) plus gyroscope
 * to detect deliberate lateral & forward cabinet nudges on a portrait Android phone while
 * filtering out normal flipper taps and resting hand tilt.
 */
class TiltSensorController(
    context: Context,
    private val onNudge: (dirX: Float, dirY: Float, strength: Float) -> Unit
) : SensorEventListener {

    companion object {
        /** Minimum linear acceleration spike (m/s^2) to register a table nudge (~0.43g). */
        private const val ACCEL_THRESHOLD = 4.2f
        /** Minimum angular velocity spike (rad/s) for a sharp lateral wrist flick via gyroscope. */
        private const val GYRO_THRESHOLD = 3.2f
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
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastNudgeMs < COOLDOWN_MS) return

        when (event.sensor.type) {
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                handleLinearAcceleration(event.values[0], event.values[1], nowMs)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                if (!gravityInitialized) {
                    gravity[0] = ax
                    gravity[1] = ay
                    gravity[2] = az
                    gravityInitialized = true
                    return
                }
                gravity[0] = GRAVITY_ALPHA * gravity[0] + (1f - GRAVITY_ALPHA) * ax
                gravity[1] = GRAVITY_ALPHA * gravity[1] + (1f - GRAVITY_ALPHA) * ay
                gravity[2] = GRAVITY_ALPHA * gravity[2] + (1f - GRAVITY_ALPHA) * az
                handleLinearAcceleration(ax - gravity[0], ay - gravity[1], nowMs)
            }
            Sensor.TYPE_GYROSCOPE -> {
                // Sharp lateral wrist snap around Z (in-plane twist) or Y (roll flick)
                val wz = event.values[2]
                val wy = event.values[1]
                val lateralRate = if (abs(wz) >= abs(wy)) -wz else wy
                val rateMag = abs(lateralRate)
                if (rateMag >= GYRO_THRESHOLD) {
                    lastNudgeMs = nowMs
                    val dirX = if (lateralRate >= 0f) 1f else -1f
                    val strength = (((rateMag - GYRO_THRESHOLD) / 4.8f) + 0.58f).coerceIn(0.55f, 1.55f)
                    onNudge(dirX, -0.15f, strength)
                }
            }
        }
    }

    private fun handleLinearAcceleration(lx: Float, ly: Float, nowMs: Long) {
        // In Android portrait coordinates: +X is right, +Y is up the screen (world -Y is up-table).
        val mag = hypot(lx.toDouble(), ly.toDouble()).toFloat()
        if (mag < ACCEL_THRESHOLD) return

        lastNudgeMs = nowMs
        // Emphasize lateral nudges while allowing slight forward/up-table bumps
        val dirX = (lx / mag).coerceIn(-1f, 1f)
        val dirY = (-ly / mag * 0.65f).coerceIn(-0.85f, 0.55f)
        val strength = (((mag - ACCEL_THRESHOLD) / 6.5f) + 0.58f).coerceIn(0.55f, 1.65f)
        onNudge(dirX, dirY, strength)
    }
}
