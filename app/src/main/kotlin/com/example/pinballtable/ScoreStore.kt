package com.example.pinballtable

import android.content.Context

/** Persists per-table high scores, last selected table, and audio/haptics preferences. */
class ScoreStore(context: Context) {
    private val prefs = context.getSharedPreferences("pinball_table_prefs", Context.MODE_PRIVATE)

    fun getHighScore(tableId: String): Int = prefs.getInt("hs_$tableId", 0)

    fun submitScore(tableId: String, score: Int): Boolean {
        val current = getHighScore(tableId)
        if (score > current) {
            prefs.edit().putInt("hs_$tableId", score).apply()
            return true
        }
        return false
    }

    fun getLastTableId(): String = prefs.getString("last_table_id", TableCatalog.tables.first().id)
        ?: TableCatalog.tables.first().id

    fun setLastTableId(tableId: String) {
        prefs.edit().putString("last_table_id", tableId).apply()
    }

    fun isSoundEnabled(): Boolean = prefs.getBoolean("sound_enabled", true)

    fun setSoundEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("sound_enabled", enabled).apply()
    }

    fun isHapticsEnabled(): Boolean = prefs.getBoolean("haptics_enabled", true)

    fun setHapticsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("haptics_enabled", enabled).apply()
    }

    fun getTiltConfig(): TiltConfig = TiltConfig(
        enabled = prefs.getBoolean("tilt_enabled", true),
        lateralEnabled = prefs.getBoolean("tilt_lateral", true),
        forwardEnabled = prefs.getBoolean("tilt_forward", true),
        zAxisEnabled = prefs.getBoolean("tilt_z_axis", false),
        gyroVerticalAxisEnabled = prefs.getBoolean("tilt_gyro_y", true),
        gyroScreenNormalEnabled = prefs.getBoolean("tilt_gyro_z", true),
        sensitivity = prefs.getFloat("tilt_sensitivity", 0.50f).coerceIn(0f, 1f),
        pendulumStrictness = prefs.getFloat("tilt_strictness", 0.50f).coerceIn(0f, 1f),
        nudgePower = prefs.getFloat("tilt_nudge_power", 0.55f).coerceIn(0f, 1f),
        maxWarnings = prefs.getInt("tilt_max_warnings", 3).coerceIn(1, 5)
    )

    fun setTiltConfig(cfg: TiltConfig) {
        prefs.edit()
            .putBoolean("tilt_enabled", cfg.enabled)
            .putBoolean("tilt_lateral", cfg.lateralEnabled)
            .putBoolean("tilt_forward", cfg.forwardEnabled)
            .putBoolean("tilt_z_axis", cfg.zAxisEnabled)
            .putBoolean("tilt_gyro_y", cfg.gyroVerticalAxisEnabled)
            .putBoolean("tilt_gyro_z", cfg.gyroScreenNormalEnabled)
            .putFloat("tilt_sensitivity", cfg.sensitivity.coerceIn(0f, 1f))
            .putFloat("tilt_strictness", cfg.pendulumStrictness.coerceIn(0f, 1f))
            .putFloat("tilt_nudge_power", cfg.nudgePower.coerceIn(0f, 1f))
            .putInt("tilt_max_warnings", cfg.maxWarnings.coerceIn(1, 5))
            .apply()
    }
}
