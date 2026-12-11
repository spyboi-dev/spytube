package com.spytube.app.models

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken


object FavoritesManager {
    private const val TAG = "FavoritesManager"
    private const val PREFS_NAME = "SPYTubeFavorites"
    private const val KEY_FAVORITES = "favorites_list"
    private const val KEY_FAVORITES_BACKUP = "favorites_list_backup"
    private val gson = Gson()

    // In-memory cache to avoid re-parsing JSON on every isFavorite() check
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
    fun getList(context: Context): List<MediaItem> {
        cachedList?.let { return it }
        val prefs = getPrefs(context)
        val json = prefs.getString(KEY_FAVORITES, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<MediaItem>>() {}.type
            val list: List<MediaItem> = gson.fromJson(json, type) ?: emptyList()
            val deduped = list.distinctBy { it.mediaKey }
            cachedList = deduped
            deduped
        } catch (e: Exception) {
            Log.e(TAG, "Favorites JSON unreadable; raw copy backed up", e)
            if (prefs.getString(KEY_FAVORITES_BACKUP, null) != json) {
                prefs.edit().putString(KEY_FAVORITES_BACKUP, json).apply()
            }
            emptyList()
        }
    }

    fun addToList(context: Context, item: MediaItem) {
        val list = getList(context).toMutableList()
        // Don't add duplicates (movie and TV with the same TMDB id differ)
        if (list.none { it.mediaKey == item.mediaKey }) {
            list.add(0, item) // Add to front
            saveList(context, list)
        }
    }

    fun removeFromList(context: Context, item: MediaItem) {
        val list = getList(context).toMutableList()
        list.removeAll { it.mediaKey == item.mediaKey }
        saveList(context, list)
    }

    fun isFavorite(context: Context, item: MediaItem): Boolean {
        return getList(context).any { it.mediaKey == item.mediaKey }
    }

    fun toggleFavorite(context: Context, item: MediaItem): Boolean {
        return if (isFavorite(context, item)) {
            removeFromList(context, item)
            false
        } else {
            addToList(context, item)
            true
        }
    }

    private fun saveList(context: Context, list: List<MediaItem>) {
        val prefs = getPrefs(context)
        // Never overwrite an unreadable stored list without keeping the
        // raw bytes: they are the only copy of the user's favorites.
        val existing = prefs.getString(KEY_FAVORITES, null)
        if (!existing.isNullOrBlank() && prefs.getString(KEY_FAVORITES_BACKUP, null) != existing) {
            val readable = try {
                val type = object : TypeToken<List<MediaItem>>() {}.type
                gson.fromJson<List<MediaItem>>(existing, type) != null
            } catch (e: Exception) {
                false
            }
            if (!readable) {
                prefs.edit().putString(KEY_FAVORITES_BACKUP, existing).apply()
            }
        }
        cachedList = list
        val json = gson.toJson(list)
        prefs.edit().putString(KEY_FAVORITES, json).apply()
    }
}
