package com.spytube.app.models

import com.spytube.app.api.DohTunnel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit


object IptvRepository {
    private const val BASE = "https://iptv-org.github.io/iptv"
    private const val INDEX_URL = "$BASE/index.m3u"

    // Category-specific playlist URLs
    private fun categoryUrl(cat: String) = "$BASE/categories/$cat.m3u"
    private fun countryUrl(code: String) = "$BASE/countries/${code.lowercase()}.m3u"

    // Predefined categories
    val CATEGORIES = listOf(
        IptvCategory("all", "All"),
        IptvCategory("indian", "Indian"),
        IptvCategory("cricket", "Cricket"),
        IptvCategory("sports", "Sports"),
        IptvCategory("news", "News"),
        IptvCategory("entertainment", "Entertainment"),
        IptvCategory("music", "Music"),
        IptvCategory("movies", "Movies"),
        IptvCategory("kids", "Kids"),
        IptvCategory("education", "Education"),
        IptvCategory("comedy", "Comedy"),
        IptvCategory("cooking", "Cooking"),
        IptvCategory("documentary", "Documentary"),
        IptvCategory("lifestyle", "Lifestyle"),
        IptvCategory("religious", "Religious"),
        IptvCategory("science", "Science"),
        IptvCategory("shop", "Shopping"),
        IptvCategory("travel", "Travel"),
        IptvCategory("weather", "Weather"),
        IptvCategory("animation", "Animation"),
        IptvCategory("auto", "Auto"),
        IptvCategory("business", "Business"),
        IptvCategory("classic", "Classic"),
        IptvCategory("culture", "Culture"),
        IptvCategory("family", "Family"),
        IptvCategory("general", "General"),
        IptvCategory("legislative", "Legislative"),
        IptvCategory("outdoor", "Outdoor"),
        IptvCategory("relax", "Relax"),
        IptvCategory("series", "Series")
    )

    // Per-category cache (thread-safe for Dispatchers.IO pool)
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private const val CACHE_DURATION_MS = 30 * 60 * 1000L

    private data class CacheEntry(
        val channels: List<IptvChannel>,
        val timestamp: Long
    )

    // Same DoH-aware client as the rest of the app (ISP DNS bypass),
    // with playlist-sized timeouts.
    private val client = DohTunnel.client.newBuilder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    
    suspend fun loadChannels(categoryId: String, forceRefresh: Boolean = false): Result<List<IptvChannel>> =
        withContext(Dispatchers.IO) {
            // Check cache
            if (!forceRefresh) {
                val cached = cache[categoryId]
                if (cached != null && (System.currentTimeMillis() - cached.timestamp) < CACHE_DURATION_MS) {
                    return@withContext Result.success(cached.channels)
                }
            }

            try {
                val url = when (categoryId) {
                    "all" -> INDEX_URL
                    "indian" -> countryUrl("in")
                    "cricket" -> countryUrl("in") // Fetch Indian channels, then filter
                    else -> categoryUrl(categoryId)
                }

                val m3uContent = fetchText(url)
                var channels = parseM3U(m3uContent)

                // For cricket tab, filter to only sports/cricket channels
                if (categoryId == "cricket") {
                    val cricketKeywords = listOf(
                        "star sports", "sony sports", "dd sports",
                        "cricket", "sports ten", "sports 1", "sports 2", "sports 3",
                        "sports select", "jio cinema sport", "fancode",
                        "sports tamil", "sports telugu", "sports hindi",
                        "willow", "supersport"
                    )
                    channels = channels.filter { ch ->
                        val nameLower = ch.name.lowercase()
                        val isSportsCategory = ch.categories.any { it.lowercase() == "sports" }
                        isSportsCategory || cricketKeywords.any { kw -> nameLower.contains(kw) }
                    }
                }

                cache[categoryId] = CacheEntry(channels, System.currentTimeMillis())
                Result.success(channels)
            } catch (e: Exception) {
                // A failed refresh keeps the last good list instead of
                // blanking the screen; only a cold load reports failure.
                val stale = cache[categoryId]
                if (stale != null) Result.success(stale.channels) else Result.failure(e)
            }
        }

    
    suspend fun searchAll(query: String): Result<List<IptvChannel>> = withContext(Dispatchers.IO) {
        val q = query.lowercase().trim()
        if (q.isEmpty()) return@withContext Result.success(emptyList())

        try {
            // Ensure the full index is loaded
            val cached = cache["all"]
            val allChannels = if (cached != null && (System.currentTimeMillis() - cached.timestamp) < CACHE_DURATION_MS) {
                cached.channels
            } else {
                val m3uContent = fetchText(INDEX_URL)
                val channels = parseM3U(m3uContent)
                cache["all"] = CacheEntry(channels, System.currentTimeMillis())
                channels
            }

            val results = allChannels.filter { ch ->
                ch.name.lowercase().contains(q) ||
                ch.country.lowercase().contains(q) ||
                ch.categories.any { it.lowercase().contains(q) }
            }
            Result.success(results)
        } catch (e: Exception) {
            val stale = cache["all"]
            if (stale != null) {
                Result.success(stale.channels.filter { ch ->
                    ch.name.lowercase().contains(q) ||
                    ch.country.lowercase().contains(q) ||
                    ch.categories.any { it.lowercase().contains(q) }
                })
            } else {
                Result.failure(e)
            }
        }
    }

    fun getCategories(): List<IptvCategory> = CATEGORIES

    
    /**
     * State machine over playlist lines. One EXTINF is pending at a
     * time; #EXTVLCOPT / #EXTHTTP lines attach their referrer and
     * user-agent to it; the next URL line completes it. An EXTINF
     * that meets another EXTINF (or a non-URL line) before any URL is
     * an orphan and is dropped — it must never steal the next
     * entry's stream URL.
     */
    private fun parseM3U(content: String): List<IptvChannel> {
        val channels = mutableListOf<IptvChannel>()

        var pendingAttrs: Map<String, String>? = null
        var pendingReferrer: String? = null
        var pendingUserAgent: String? = null

        fun dropPending() {
            pendingAttrs = null
            pendingReferrer = null
            pendingUserAgent = null
        }

        for (rawLine in content.lines()) {
            val line = rawLine.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTINF:") -> {
                    dropPending() // previous entry never got a URL
                    pendingAttrs = parseExtInf(line)
                }
                line.startsWith("#EXTVLCOPT:") -> {
                    val opt = line.removePrefix("#EXTVLCOPT:").trim()
                    when {
                        opt.startsWith("http-referrer=", ignoreCase = true) ->
                            pendingReferrer = opt.substringAfter('=').trim().ifEmpty { null }
                        opt.startsWith("http-referer=", ignoreCase = true) ->
                            pendingReferrer = opt.substringAfter('=').trim().ifEmpty { null }
                        opt.startsWith("http-user-agent=", ignoreCase = true) ->
                            pendingUserAgent = opt.substringAfter('=').trim().ifEmpty { null }
                    }
                }
                line.startsWith("#EXTHTTP:") -> {
                    try {
                        val json = JSONObject(line.removePrefix("#EXTHTTP:").trim())
                        json.optString("Referer").ifEmpty { json.optString("Referrer") }
                            .takeIf { it.isNotEmpty() }?.let { pendingReferrer = it }
                        json.optString("User-Agent").takeIf { it.isNotEmpty() }
                            ?.let { pendingUserAgent = it }
                    } catch (_: Exception) { /* malformed header block: ignore */ }
                }
                line.startsWith("#") -> Unit // other tags/comments keep the pending entry
                line.startsWith("http") -> {
                    val attrs = pendingAttrs
                    if (attrs != null) {
                        val name = attrs["name"] ?: "Unknown Channel"
                        val group = attrs["group-title"] ?: ""
                        channels.add(
                            IptvChannel(
                                id = attrs["tvg-id"] ?: name.replace(" ", ""),
                                name = name,
                                country = attrs["tvg-country"] ?: "",
                                categories = if (group.isNotEmpty()) group.split(";").map { it.trim() } else emptyList(),
                                streamUrl = line,
                                quality = null,
                                referrer = pendingReferrer,
                                userAgent = pendingUserAgent,
                                logoUrl = attrs["tvg-logo"]
                            )
                        )
                    }
                    dropPending()
                }
                else -> dropPending() // junk where a URL belonged: orphan entry
            }
        }

        return channels
    }

    
    private fun parseExtInf(line: String): Map<String, String> {
        val attrs = mutableMapOf<String, String>()

        // Extract key="value" pairs
        val attrRegex = """(\w[\w-]*)="([^"]*?)"""".toRegex()
        attrRegex.findAll(line).forEach { match ->
            attrs[match.groupValues[1]] = match.groupValues[2]
        }

        // Channel name is after the last comma
        val commaIdx = line.lastIndexOf(',')
        if (commaIdx >= 0 && commaIdx < line.length - 1) {
            attrs["name"] = line.substring(commaIdx + 1).trim()
        }

        return attrs
    }

    private fun fetchText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw Exception("HTTP ${response.code}")
            return response.body?.string() ?: throw Exception("Empty body")
        }
    }
}
