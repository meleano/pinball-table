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
}
