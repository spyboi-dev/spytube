package com.spytube.app.api

import android.util.Log
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object NxShaExtractor {

    private const val TAG = "NxShaExtractor"
    private const val KEY = "f4488ab4da401203d23baa129fc546153898162524635d6776826d0c867ccaa3"
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private val TOP_FAST_SCRAPERS = listOf(
        "nitro",
        "watchout",
        "awsind",
        "rive-citadel",
        "castle",
        "streamflix",
        "bdxs",
        "stvv",
        "filmyfly-direct",
        "rive-hindicast",
        "em-8",
        "hdhub4u-direct",
        "purstream",
        "mbox",
        "k4khdhub-direct",
        "showbox-online"
    )

    data class Subtitle(
        val url: String,
        val lang: String,
        val label: String
    )

    data class StreamSource(
        val id: String,
        val url: String,
        val quality: String, // "1080p", "720p", "480p", "360p", "Auto"
        val language: String, // "Hindi", "English", "Tamil", "Telugu", etc.
        val rawLabel: String,
        val isHls: Boolean
    )

    data class StreamResult(
        val primarySource: StreamSource,
        val allSources: List<StreamSource>,
        val headers: Map<String, String>,
        val subtitles: List<Subtitle> = emptyList()
    )

    // In-memory instant cache
    private val memoryCache = ConcurrentHashMap<String, Pair<StreamResult, Long>>()
    private const val CACHE_TTL_MS = 25 * 60 * 1000L // 25 minutes

    fun clearCache() {
        memoryCache.clear()
    }

    private fun evpBytesToKey(password: ByteArray, salt: ByteArray, keyLen: Int, ivLen: Int): Pair<ByteArray, ByteArray> {
        val md = MessageDigest.getInstance("MD5")
        val total = keyLen + ivLen
        val result = ByteArray(total)
        var offset = 0
        var prevDigest = ByteArray(0)

        while (offset < total) {
            md.reset()
            if (prevDigest.isNotEmpty()) {
                md.update(prevDigest)
            }
            md.update(password)
            md.update(salt)
            prevDigest = md.digest()

            val toCopy = minOf(prevDigest.size, total - offset)
            System.arraycopy(prevDigest, 0, result, offset, toCopy)
            offset += toCopy
        }

        return Pair(result.copyOfRange(0, keyLen), result.copyOfRange(keyLen, total))
    }

    private fun encrypt(plainText: String): String {
        val salt = ByteArray(8)
        SecureRandom().nextBytes(salt)
        val (key, iv) = evpBytesToKey(KEY.toByteArray(Charsets.UTF_8), salt, 32, 16)

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

        val prefix = "Salted__".toByteArray(Charsets.UTF_8)
        val full = ByteArray(prefix.size + salt.size + encrypted.size)
        System.arraycopy(prefix, 0, full, 0, prefix.size)
        System.arraycopy(salt, 0, full, prefix.size, salt.size)
        System.arraycopy(encrypted, 0, full, prefix.size + salt.size, encrypted.size)

        return Base64.getUrlEncoder().withoutPadding().encodeToString(full)
    }

    private fun decrypt(base64Url: String): String {
        var b64 = base64Url.replace('-', '+').replace('_', '/')
        while (b64.length % 4 != 0) b64 += "="
        val full = Base64.getDecoder().decode(b64)

        val salt = full.copyOfRange(8, 16)
        val ciphertext = full.copyOfRange(16, full.size)

        val (key, iv) = evpBytesToKey(KEY.toByteArray(Charsets.UTF_8), salt, 32, 16)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val decrypted = cipher.doFinal(ciphertext)

        return String(decrypted, Charsets.UTF_8)
    }

    suspend fun extractMovie(
        tmdbId: String,
        lang: String = "hi",
        onMoreSources: ((List<StreamSource>) -> Unit)? = null,
        onSubtitles: ((List<Subtitle>) -> Unit)? = null
    ): StreamResult? = withContext(Dispatchers.IO) {
        val cacheKey = "movie:$tmdbId:$lang"
        val cached = memoryCache[cacheKey]
        if (cached != null && (System.currentTimeMillis() - cached.second) < CACHE_TTL_MS) {
            Log.d(TAG, "Cache hit for $cacheKey (instant load)")
            return@withContext cached.first
        }

        val embedUrl = "https://nxsha.space/embed/movie/$tmdbId?lang=$lang"
        val result = raceParallelExtract(
            tmdbId = tmdbId,
            type = "movie",
            season = null,
            episode = null,
            embedUrl = embedUrl,
            onMoreSources = onMoreSources,
            onSubtitles = onSubtitles
        )
        if (result != null) {
            memoryCache[cacheKey] = Pair(result, System.currentTimeMillis())
        }
        result
    }

    suspend fun extractTv(
        tmdbId: String,
        season: Int,
        episode: Int,
        lang: String = "hi",
        onMoreSources: ((List<StreamSource>) -> Unit)? = null,
        onSubtitles: ((List<Subtitle>) -> Unit)? = null
    ): StreamResult? = withContext(Dispatchers.IO) {
        val cacheKey = "tv:$tmdbId:$season:$episode:$lang"
        val cached = memoryCache[cacheKey]
        if (cached != null && (System.currentTimeMillis() - cached.second) < CACHE_TTL_MS) {
            Log.d(TAG, "Cache hit for $cacheKey (instant load)")
            return@withContext cached.first
        }

        val embedUrl = "https://nxsha.space/embed/tv/$tmdbId/$season/$episode?lang=$lang"
        val result = raceParallelExtract(
            tmdbId = tmdbId,
            type = "tv",
            season = season,
            episode = episode,
            embedUrl = embedUrl,
            onMoreSources = onMoreSources,
            onSubtitles = onSubtitles
        )
        if (result != null) {
            memoryCache[cacheKey] = Pair(result, System.currentTimeMillis())
        }
        result
    }

    /**
     * Ultra-fast concurrent extraction:
     * Discovers all working quality renditions and audio streams across top scrapers,
     * defaulting to Hindi audio, while fetching global multilingual subtitles.
     */
    private suspend fun raceParallelExtract(
        tmdbId: String,
        type: String,
        season: Int?,
        episode: Int?,
        embedUrl: String,
        onMoreSources: ((List<StreamSource>) -> Unit)? = null,
        onSubtitles: ((List<Subtitle>) -> Unit)? = null
    ): StreamResult? = coroutineScope {
        val resultChannel = Channel<StreamResult>(Channel.UNLIMITED)
        val triedScrapers = ConcurrentHashMap.newKeySet<String>()
        val allSourcesCollected = java.util.concurrent.ConcurrentLinkedQueue<StreamSource>()
        val allSubtitlesCollected = java.util.concurrent.ConcurrentLinkedQueue<Subtitle>()
        val hasDispatchedPrimary = java.util.concurrent.atomic.AtomicBoolean(false)

        // Concurrently fetch comprehensive subtitles
        val subtitleDeferred = async(Dispatchers.IO) {
            fetchSubtitles(tmdbId, isTv = type == "tv", season = season ?: 1, episode = episode ?: 1)
        }

        launch(Dispatchers.IO) {
            try {
                val subs = subtitleDeferred.await()
                if (subs.isNotEmpty()) {
                    allSubtitlesCollected.addAll(subs)
                    onSubtitles?.invoke(subs)
                }
            } catch (ignored: Exception) {}
        }

        fun launchScraperJob(scraper: String): Job = launch(Dispatchers.IO) {
            if (!triedScrapers.add(scraper)) return@launch
            try {
                val queryResult = querySourcesForScraper(scraper, tmdbId, type, season, episode, embedUrl)
                val validSources = mutableListOf<StreamSource>()

                for (source in queryResult.sources) {
                    val url = source.first
                    val rawLabel = source.second

                    val (q, lang) = parseSourceQualityAndLang(rawLabel)
                    validSources.add(
                        StreamSource(
                            id = "$scraper-${validSources.size}",
                            url = url,
                            quality = q,
                            language = lang,
                            rawLabel = rawLabel,
                            isHls = url.contains(".m3u8") || url.contains("hls", ignoreCase = true)
                        )
                    )
                }

                if (validSources.isNotEmpty()) {
                    allSourcesCollected.addAll(validSources)
                    allSubtitlesCollected.addAll(queryResult.subtitles)

                    if (subtitleDeferred.isCompleted) {
                        try {
                            val readySubs = subtitleDeferred.getCompleted()
                            allSubtitlesCollected.addAll(readySubs)
                        } catch (ignored: Exception) {}
                    }

                    // Pick the best default source: prioritize Hindi audio, then highest resolution
                    val hindiSources = validSources.filter { it.language == "Hindi" || it.rawLabel.contains("hindi", ignoreCase = true) }
                    val bestSource = hindiSources.firstOrNull { it.quality == "1080p" }
                        ?: hindiSources.firstOrNull { it.quality == "720p" }
                        ?: hindiSources.firstOrNull()
                        ?: validSources.firstOrNull { it.quality == "1080p" }
                        ?: validSources.firstOrNull { it.quality == "720p" }
                        ?: validSources.first()

                    val streamResult = StreamResult(
                        primarySource = bestSource,
                        allSources = allSourcesCollected.toList().distinctBy { it.url },
                        headers = mapOf(
                            "User-Agent" to USER_AGENT,
                            "Referer" to embedUrl,
                            "Origin" to "https://nxsha.space"
                        ),
                        subtitles = allSubtitlesCollected.toList().distinctBy { it.url }
                    )

                    if (hasDispatchedPrimary.compareAndSet(false, true)) {
                        resultChannel.trySend(streamResult)
                    } else {
                        onMoreSources?.invoke(validSources)
                    }
                }
            } catch (ignored: Exception) {}
        }

        val topJobs = TOP_FAST_SCRAPERS.map { scraper ->
            launchScraperJob(scraper)
        }

        val serverDiscoveryJob = launch(Dispatchers.IO) {
            try {
                val onlineServers = fetchOnlineServers(tmdbId, type, season, episode, embedUrl)
                for (server in onlineServers) {
                    if (!isActive) break
                    if (!triedScrapers.contains(server)) {
                        launchScraperJob(server)
                    }
                }
            } catch (ignored: Exception) {}
        }

        val fastResult = withTimeoutOrNull(8500L) {
            resultChannel.receive()
        }

        if (onMoreSources == null) {
            topJobs.forEach { it.cancel() }
            serverDiscoveryJob.cancel()
        } else {
            // Let scrapers finish in background up to 15s to discover and deliver all qualities/audios
            launch(Dispatchers.IO) {
                withTimeoutOrNull(15000L) {
                    topJobs.joinAll()
                    serverDiscoveryJob.join()
                }
            }
        }

        if (fastResult != null) {
            // Ensure subtitles are populated, giving subtitleDeferred up to 4.5s to complete if needed
            val subs = try {
                if (subtitleDeferred.isCompleted) {
                    subtitleDeferred.getCompleted()
                } else {
                    withTimeoutOrNull(4500L) { subtitleDeferred.await() } ?: emptyList()
                }
            } catch (e: Exception) {
                emptyList()
            }
            val combinedSubs = (fastResult.subtitles + subs).distinctBy { it.url }
            fastResult.copy(subtitles = combinedSubs)
        } else {
            null
        }
    }

    private fun parseSourceQualityAndLang(rawQuality: String): Pair<String, String> {
        val qLower = rawQuality.lowercase()
        val quality = when {
            qLower.contains("2160") || qLower.contains("4k") -> "2160p (4K)"
            qLower.contains("1440") || qLower.contains("2k") -> "1440p"
            qLower.contains("1080") || qLower.contains("fhd") -> "1080p"
            qLower.contains("720") || (qLower.contains("hd") && !qLower.contains("fhd") && !qLower.contains("hdhub")) -> "720p"
            qLower.contains("480") || qLower.contains("sd") -> "480p"
            qLower.contains("360") -> "360p"
            else -> "Auto"
        }

        val language = when {
            qLower.contains("hindi") || qLower.contains("hin") || qLower.contains("हिन्दी") -> "Hindi"
            qLower.contains("english") || qLower.contains("eng") -> "English"
            qLower.contains("tamil") || qLower.contains("tam") -> "Tamil"
            qLower.contains("telugu") || qLower.contains("tel") -> "Telugu"
            qLower.contains("bengali") || qLower.contains("ben") -> "Bengali"
            qLower.contains("malayalam") || qLower.contains("mal") -> "Malayalam"
            qLower.contains("kannada") || qLower.contains("kan") -> "Kannada"
            qLower.contains("marathi") || qLower.contains("mar") -> "Marathi"
            qLower.contains("gujarati") || qLower.contains("guj") -> "Gujarati"
            qLower.contains("punjabi") || qLower.contains("pan") -> "Punjabi"
            qLower.contains("spanish") || qLower.contains("spa") -> "Spanish"
            qLower.contains("french") || qLower.contains("fre") || qLower.contains("fra") -> "French"
            qLower.contains("german") || qLower.contains("ger") || qLower.contains("deu") -> "German"
            qLower.contains("japanese") || qLower.contains("jap") || qLower.contains("jpn") -> "Japanese"
            qLower.contains("korean") || qLower.contains("kor") -> "Korean"
            else -> "Default"
        }

        return Pair(quality, language)
    }

    suspend fun fetchSubtitles(tmdbId: String, isTv: Boolean, season: Int = 1, episode: Int = 1): List<Subtitle> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "fetchSubtitles started for tmdbId=$tmdbId, isTv=$isTv, S$season:E$episode")
            // 1. Get IMDB ID from TMDB
            val type = if (isTv) "tv" else "movie"
            val tmdbUrl = "https://api.themoviedb.org/3/$type/$tmdbId/external_ids?api_key=5a4235e50596bd715288dd2ccecc5082"
            val conn = (URL(tmdbUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
            }
            val tmdbCode = conn.responseCode
            Log.d(TAG, "TMDB external_ids responseCode=$tmdbCode for tmdbId=$tmdbId")
            if (tmdbCode != 200) return@withContext emptyList()
            val tmdbJson = JsonParser.parseString(conn.inputStream.bufferedReader().use { it.readText() }).asJsonObject
            val imdbId = if (tmdbJson.has("imdb_id") && !tmdbJson.get("imdb_id").isJsonNull) {
                tmdbJson.get("imdb_id").asString
            } else null

            Log.d(TAG, "Resolved imdbId=$imdbId for tmdbId=$tmdbId")
            if (imdbId.isNullOrBlank()) return@withContext emptyList()

            // 2. Query Stremio OpenSubtitles addon
            val subUrl = if (isTv) {
                "https://opensubtitles-v3.strem.io/subtitles/series/$imdbId:$season:$episode.json"
            } else {
                "https://opensubtitles-v3.strem.io/subtitles/movie/$imdbId.json"
            }
            Log.d(TAG, "Querying Stremio subtitles from: $subUrl")
            val subConn = (URL(subUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0")
                connectTimeout = 6000
                readTimeout = 6000
            }
            val subCode = subConn.responseCode
            Log.d(TAG, "Stremio responseCode=$subCode for imdbId=$imdbId")
            if (subCode != 200) return@withContext emptyList()
            val subJson = JsonParser.parseString(subConn.inputStream.bufferedReader().use { it.readText() }).asJsonObject
            if (!subJson.has("subtitles") || subJson.get("subtitles").isJsonNull) return@withContext emptyList()

            val subsArray = subJson.getAsJsonArray("subtitles")
            val resultList = mutableListOf<Subtitle>()
            val seenLangs = mutableSetOf<String>()

            for (i in 0 until subsArray.size()) {
                val item = subsArray.get(i).asJsonObject
                val url = item.get("url")?.asString ?: continue
                val langCode = item.get("lang")?.asString ?: "eng"

                if (seenLangs.add(langCode)) {
                    val displayName = when (langCode.lowercase()) {
                        "eng" -> "English"
                        "hin" -> "Hindi"
                        "spa" -> "Spanish"
                        "fre" -> "French"
                        "ara" -> "Arabic"
                        "ben" -> "Bengali"
                        "ger", "deu" -> "German"
                        "ita" -> "Italian"
                        "por", "pob" -> "Portuguese"
                        "rus" -> "Russian"
                        "jpn" -> "Japanese"
                        "kor" -> "Korean"
                        "zho", "zhc", "zht" -> "Chinese"
                        else -> langCode.uppercase()
                    }
                    resultList.add(Subtitle(url = url, lang = langCode, label = displayName))
                }
            }
            resultList.sortBy { if (it.lang == "eng") "0" else if (it.lang == "hin") "1" else it.label }
            Log.d(TAG, "fetchSubtitles successfully fetched ${resultList.size} subtitles for $imdbId")
            resultList
        } catch (e: Exception) {
            Log.e(TAG, "fetchSubtitles error: ${e.message}", e)
            emptyList()
        }
    }

    private fun fetchOnlineServers(
        tmdbId: String,
        type: String,
        season: Int?,
        episode: Int?,
        embedUrl: String
    ): List<String> {
        return try {
            val payload = com.google.gson.JsonObject().apply {
                addProperty("tmdbId", tmdbId)
                addProperty("type", type)
                if (season != null) addProperty("season", season)
                if (episode != null) addProperty("episode", episode)
                addProperty("_req_ts", System.currentTimeMillis())
                addProperty("_req_salt", SecureRandom().nextInt(1000000).toString())
            }

            val encryptedQ = URLEncoder.encode(encrypt(payload.toString()), "UTF-8")
            val endpoint = "https://nxsha.space/api/servers?q=$encryptedQ"

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Referer", embedUrl)
                connectTimeout = 4000
                readTimeout = 4000
            }

            if (conn.responseCode != 200) return emptyList()

            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JsonParser.parseString(text).asJsonObject
            if (!json.has("_hash")) return emptyList()

            val decrypted = decrypt(json.get("_hash").asString)
            val parsed = JsonParser.parseString(decrypted).asJsonObject
            if (!parsed.has("servers") || parsed.get("servers").isJsonNull) return emptyList()

            val serversArray = parsed.getAsJsonArray("servers")
            val list = mutableListOf<String>()
            for (i in 0 until serversArray.size()) {
                val s = serversArray.get(i).asJsonObject
                s.get("scraper")?.asString?.let { list.add(it) }
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    private data class ScraperQueryResult(
        val sources: List<Pair<String, String>>,
        val subtitles: List<Subtitle>
    )

    private fun querySourcesForScraper(
        scraper: String,
        tmdbId: String,
        type: String,
        season: Int?,
        episode: Int?,
        embedUrl: String
    ): ScraperQueryResult {
        val payload = com.google.gson.JsonObject().apply {
            addProperty("provider", scraper)
            addProperty("tmdbId", tmdbId)
            addProperty("type", type)
            if (season != null) addProperty("season", season)
            if (episode != null) addProperty("episode", episode)
            addProperty("ex_lang", true)
            addProperty("_req_ts", System.currentTimeMillis())
            addProperty("_req_salt", SecureRandom().nextInt(1000000).toString())
        }

        val encryptedQ = URLEncoder.encode(encrypt(payload.toString()), "UTF-8")
        val endpoint = "https://nxsha.space/api/sources?q=$encryptedQ"

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Referer", embedUrl)
            setRequestProperty("Origin", "https://nxsha.space")
            connectTimeout = 3000
            readTimeout = 4000
        }

        if (conn.responseCode != 200) return ScraperQueryResult(emptyList(), emptyList())

        val responseText = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JsonParser.parseString(responseText).asJsonObject
        if (!json.has("_hash")) return ScraperQueryResult(emptyList(), emptyList())

        val hash = json.get("_hash").asString
        val decryptedJsonStr = decrypt(hash)
        val decryptedJson = JsonParser.parseString(decryptedJsonStr).asJsonObject

        val sourcesList = mutableListOf<Pair<String, String>>()
        if (decryptedJson.has("sources") && !decryptedJson.get("sources").isJsonNull) {
            val sourcesElement = decryptedJson.get("sources")
            if (sourcesElement.isJsonArray) {
                val sourcesArray = sourcesElement.asJsonArray
                for (i in 0 until sourcesArray.size()) {
                    val src = sourcesArray.get(i).asJsonObject
                    val url = src.get("url")?.asString ?: continue
                    val isEmbed = src.has("isEmbed") && src.get("isEmbed").asBoolean
                    if (isEmbed) continue
                    if (url.contains("workers.dev", ignoreCase = true)) continue

                    val quality = src.get("quality")?.asString ?: src.get("resolution")?.asString ?: ""
                    val title = src.get("title")?.asString ?: src.get("name")?.asString ?: ""
                    val lang = src.get("language")?.asString ?: src.get("lang")?.asString ?: ""
                    val label = src.get("label")?.asString ?: ""
                    val combinedLabel = listOf(quality, title, lang, label, scraper).filter { it.isNotBlank() }.joinToString(" ")
                    sourcesList.add(Pair(url, combinedLabel))
                }
            }
        }

        val subtitlesList = mutableListOf<Subtitle>()
        if (decryptedJson.has("subtitles") && !decryptedJson.get("subtitles").isJsonNull) {
            val subElement = decryptedJson.get("subtitles")
            if (subElement.isJsonArray) {
                val subArray = subElement.asJsonArray
                for (i in 0 until subArray.size()) {
                    val s = subArray.get(i).asJsonObject
                    val url = s.get("url")?.asString ?: s.get("file")?.asString ?: continue
                    val lang = s.get("lang")?.asString ?: "en"
                    val label = s.get("label")?.asString ?: lang.uppercase()
                    subtitlesList.add(Subtitle(url = url, lang = lang, label = label))
                }
            }
        }

        return ScraperQueryResult(sourcesList, subtitlesList)
    }

    private fun verifyStreamUrl(streamUrl: String, embedUrl: String): Boolean {
        if (streamUrl.contains("workers.dev", ignoreCase = true)) return false
        return try {
            val conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Referer", embedUrl)
                setRequestProperty("Origin", "https://nxsha.space")
                setRequestProperty("Range", "bytes=0-10")
                connectTimeout = 3000
                readTimeout = 3000
                instanceFollowRedirects = true
            }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..399
        } catch (e: Exception) {
            false
        }
    }
}
