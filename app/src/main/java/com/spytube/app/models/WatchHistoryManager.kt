package com.spytube.app.models

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken


object WatchHistoryManager {
    private const val TAG = "WatchHistoryManager"
    private const val PREFS_NAME = "SPYTubeHistory"
    private const val KEY_HISTORY = "watch_history"
    private const val KEY_HISTORY_BACKUP = "watch_history_backup"
    private const val MAX_HISTORY = 50
    private val gson = Gson()

    // In-memory cache to avoid re-parsing JSON on every read (mirrors FavoritesManager)
    @Volatile
    private var cachedList: List<MediaItem>? = null

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * Stored JSON already carries media_type/first_air_date, so entries
     * saved before composite keys parse unchanged and are matched by
     * mediaKey from now on — nothing is wiped or re-keyed on disk.
     * A parse failure backs the raw JSON up before returning empty, so
     * a later save can never silently destroy recoverable data.
     */
    @JvmStatic
    fun getHistory(context: Context): List<MediaItem> {
        cachedList?.let { return it }
        val prefs = getPrefs(context)
        val json = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<MediaItem>>() {}.type
            val list: List<MediaItem> = gson.fromJson(json, type) ?: emptyList()
            val deduped = list.distinctBy { it.mediaKey }
            cachedList = deduped
            deduped
        } catch (e: Exception) {
            Log.e(TAG, "History JSON unreadable; raw copy backed up", e)
            if (prefs.getString(KEY_HISTORY_BACKUP, null) != json) {
                prefs.edit().putString(KEY_HISTORY_BACKUP, json).apply()
            }
            emptyList()
        }
    }


    @JvmStatic
    fun addToHistory(context: Context, item: MediaItem) {
        val list = getHistory(context).toMutableList()
        // Remove if already exists (will re-add to front). Composite key:
        // a movie and a TV show with the same TMDB id are distinct.
        list.removeAll { it.mediaKey == item.mediaKey }
        list.add(0, item) // Most recent first
        // Cap history size
        val capped = if (list.size > MAX_HISTORY) list.take(MAX_HISTORY) else list
        saveHistory(context, capped)
    }

    @JvmStatic
    fun removeFromHistory(context: Context, item: MediaItem) {
        val list = getHistory(context).toMutableList()
        list.removeAll { it.mediaKey == item.mediaKey }
        saveHistory(context, list)
    }

    @JvmStatic
    fun clearHistory(context: Context) {
        cachedList = null
        getPrefs(context).edit().remove(KEY_HISTORY).apply()
    }

    private fun saveHistory(context: Context, list: List<MediaItem>) {
        val prefs = getPrefs(context)
        // Never overwrite an unreadable stored list without keeping the
        // raw bytes: they are the only copy of the user's history.
        val existing = prefs.getString(KEY_HISTORY, null)
        if (!existing.isNullOrBlank() && prefs.getString(KEY_HISTORY_BACKUP, null) != existing) {
            val readable = try {
                val type = object : TypeToken<List<MediaItem>>() {}.type
                gson.fromJson<List<MediaItem>>(existing, type) != null
            } catch (e: Exception) {
                false
            }
            if (!readable) {
                prefs.edit().putString(KEY_HISTORY_BACKUP, existing).apply()
            }
        }
        cachedList = list
        val json = gson.toJson(list)
        prefs.edit().putString(KEY_HISTORY, json).apply()
    }
}
