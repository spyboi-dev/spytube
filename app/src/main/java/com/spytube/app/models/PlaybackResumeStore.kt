package com.spytube.app.models

import android.content.Context
import android.content.SharedPreferences

/**
 * PlaybackResumeStore — Manages video playback resume positions.
 */
object PlaybackResumeStore {
    private const val PREFS_RESUME = "SPYTubeResume"
    private const val LEGACY_PREFS_RESUME = "CinefyResume"

    private fun resumePrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_RESUME, Context.MODE_PRIVATE)

    private fun legacyPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(LEGACY_PREFS_RESUME, Context.MODE_PRIVATE)

    @JvmStatic
    fun savePosition(context: Context, title: String, position: Double) {
        val key = title.lowercase().trim()
        resumePrefs(context).edit().putFloat(key, position.toFloat()).apply()
    }

    @JvmStatic
    fun getPosition(context: Context, title: String): Float {
        val key = title.lowercase().trim()
        val pos = resumePrefs(context).getFloat(key, -1f)
        if (pos >= 0f) return pos
        return legacyPrefs(context).getFloat(key, 0f)
    }
}

typealias CinefyCache = PlaybackResumeStore
