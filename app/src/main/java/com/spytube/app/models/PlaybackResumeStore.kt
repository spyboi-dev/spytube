package com.spytube.app.models

import android.content.Context
import android.content.SharedPreferences

/**
 * PlaybackResumeStore — Manages video playback resume positions.
 *
 * Entries are keyed by media identity (mediaType + TMDB id + season +
 * episode), never by title: remakes share titles, and episodes of one show
 * must not inherit each other's position. The stored duration lets the
 * Continue Watching card render a real progress fraction.
 */
object PlaybackResumeStore {
    private const val PREFS_RESUME = "SPYTubeResume"
    private const val LEGACY_PREFS_RESUME = "CinefyResume"

    private fun resumePrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_RESUME, Context.MODE_PRIVATE)

    private fun legacyPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(LEGACY_PREFS_RESUME, Context.MODE_PRIVATE)

    private fun key(mediaType: String, tmdbId: String, season: Int?, episode: Int?): String =
        if (mediaType.equals("tv", ignoreCase = true)) {
            "tv:$tmdbId:${season ?: 1}:${episode ?: 1}"
        } else {
            "movie:$tmdbId"
        }

    @JvmStatic
    fun savePosition(
        context: Context,
        mediaType: String,
        tmdbId: String,
        season: Int?,
        episode: Int?,
        positionSec: Double,
        durationSec: Double
    ) {
        if (tmdbId.isBlank()) return
        val k = key(mediaType, tmdbId, season, episode)
        resumePrefs(context).edit()
            .putFloat(k, positionSec.toFloat())
            .putFloat("$k:dur", durationSec.toFloat())
            .apply()
    }

    @JvmStatic
    fun getPosition(
        context: Context,
        mediaType: String,
        tmdbId: String,
        season: Int?,
        episode: Int?
    ): Float {
        if (tmdbId.isBlank()) return 0f
        return resumePrefs(context).getFloat(key(mediaType, tmdbId, season, episode), 0f)
    }

    /** Stored media duration in seconds, or 0 when unknown. */
    @JvmStatic
    fun getDuration(
        context: Context,
        mediaType: String,
        tmdbId: String,
        season: Int?,
        episode: Int?
    ): Float {
        if (tmdbId.isBlank()) return 0f
        return resumePrefs(context).getFloat("${key(mediaType, tmdbId, season, episode)}:dur", 0f)
    }

    @JvmStatic
    fun clear(
        context: Context,
        mediaType: String,
        tmdbId: String,
        season: Int?,
        episode: Int?
    ) {
        if (tmdbId.isBlank()) return
        val k = key(mediaType, tmdbId, season, episode)
        resumePrefs(context).edit().remove(k).remove("$k:dur").apply()
    }

    /**
     * Legacy title-keyed accessors, retained only so existing callers keep
     * compiling until they move to the identity-keyed API above. New code
     * must not use these: titles collide across remakes and episodes.
     */
    @Deprecated("Use the mediaType/tmdbId/season/episode API")
    @JvmStatic
    fun savePosition(context: Context, title: String, position: Double) {
        val key = title.lowercase().trim()
        resumePrefs(context).edit().putFloat(key, position.toFloat()).apply()
    }

    @Deprecated("Use the mediaType/tmdbId/season/episode API")
    @JvmStatic
    fun getPosition(context: Context, title: String): Float {
        val key = title.lowercase().trim()
        val pos = resumePrefs(context).getFloat(key, -1f)
        if (pos >= 0f) return pos
        return legacyPrefs(context).getFloat(key, 0f)
    }
}

typealias CinefyCache = PlaybackResumeStore
