package com.spytube.app.api

import android.content.Context

/**
 * Streaming-source toggles (MovieBox-Tui's Content Modes > Streaming
 * Sources, adapted). Providers default on; the user can disable any of
 * them from Settings.
 */
object ProviderSettings {
    const val MOVIEBOX = "moviebox"
    const val FOURKHDHUB = "4khdhub"
    const val NXSHA = "nxsha"

    private const val PREFS = "provider_settings"

    fun isEnabled(context: Context, provider: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(provider, true)

    fun setEnabled(context: Context, provider: String, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(provider, enabled).apply()
    }
}
