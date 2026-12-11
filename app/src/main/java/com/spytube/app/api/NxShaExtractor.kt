package com.spytube.app.api

import android.util.Log
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.spytube.app.models.HiCineDownloadLink
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object NxShaExtractor {

    private const val TAG = "NxShaExtractor"
    private const val DEFAULT_KEY = "38c8cd65d781936f4b9fe1fd985234fd7335699855051abf76ea3493bcfc0120"
    @Volatile
    private var activeKey: String = DEFAULT_KEY

    /** Bumped on every successful key refresh; guards double-checked refresh. */
    private val keyGeneration = AtomicInteger(0)
    private val keyRefreshMutex = Mutex()
    @Volatile
    private var lastKeyRefreshAtMs = 0L
    private const val KEY_REFRESH_COOLDOWN_MS = 60_000L

    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private val TOP_FAST_SCRAPERS = listOf(
        "k4khdhub",
        "k4khdhub-direct",
        "hdhub4u-direct",
        "streamflix",
        "castle",
        "nitro",
        "watchout"
    )

    data class Subtitle(
        val url: String,
        val lang: String,
        val label: String
    )

    data class StreamSource(
        val id: String,
        val url: String,
        val quality: String, // "2160p (4K)", "1080p", "720p", "480p", "360p", "Auto"
        val language: String, // "Hindi", "English", "Tamil", "Telugu", etc.
        val rawLabel: String,
        val isHls: Boolean,
        val isDash: Boolean = false,
        val headers: Map<String, String> = emptyMap()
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

    /**
     * Executes an OkHttp call as a cancellable coroutine: cancelling the
     * coroutine cancels the underlying call instead of blocking a thread
     * until the socket times out. Returns (HTTP code, body text).
     */
    private suspend fun executeCancellable(request: Request): Pair<Int, String> =
        suspendCancellableCoroutine { cont ->
            val call = DohTunnel.client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        Pair(response.code, response.body?.string() ?: "")
                    } catch (e: Exception) {
                        response.close()
                        if (cont.isActive) cont.resumeWithException(e)
                        return
                    }
                    response.close()
                    if (cont.isActive) cont.resume(result)
                }
            })
        }

    // ---- Gson safe accessors: one malformed element must never kill a list ----

    private fun JsonElement?.asObjectOrNull(): JsonObject? =
        try {
            if (this != null && isJsonObject) asJsonObject else null
        } catch (_: Exception) {
            null
        }

    private fun JsonObject?.str(key: String): String? =
        try {
            val el = this?.get(key)
            if (el != null && el.isJsonPrimitive) el.asString else null
        } catch (_: Exception) {
            null
        }

    private fun JsonObject?.bool(key: String, default: Boolean = false): Boolean =
        try {
            val el = this?.get(key)
            if (el != null && el.isJsonPrimitive) el.asBoolean else default
        } catch (_: Exception) {
            default
        }

    private fun parseJsonObject(text: String): JsonObject? =
        try {
            JsonParser.parseString(text).asObjectOrNull()
        } catch (_: Exception) {
            null
        }

    /** Merges late-arriving sources/subtitles into an existing cache entry. */
    private fun mergeIntoCache(
        cacheKey: String,
        newSources: List<StreamSource>,
        newSubtitles: List<Subtitle>
    ) {
        if (newSources.isEmpty() && newSubtitles.isEmpty()) return
        val existing = memoryCache[cacheKey] ?: return
        val mergedSources = PlaybackSourcePolicy.mergeAndDeduplicateSources(existing.first.allSources + newSources)
        val mergedSubs = (existing.first.subtitles + newSubtitles).distinctBy { it.url }
        if (mergedSources != existing.first.allSources || mergedSubs.size != existing.first.subtitles.size) {
            memoryCache[cacheKey] = Pair(
                existing.first.copy(allSources = mergedSources, subtitles = mergedSubs),
                existing.second
            )
        }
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

    private fun encrypt(plainText: String, keyStr: String = activeKey): String {
        val salt = ByteArray(8)
        SecureRandom().nextBytes(salt)
        val (key, iv) = evpBytesToKey(keyStr.toByteArray(Charsets.UTF_8), salt, 32, 16)

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

        val prefix = "Salted__".toByteArray(Charsets.UTF_8)
        val full = ByteArray(prefix.size + salt.size + encrypted.size)
        System.arraycopy(prefix, 0, full, 0, prefix.size)
        System.arraycopy(salt, 0, full, prefix.size, salt.size)
        System.arraycopy(encrypted, 0, full, prefix.size + salt.size, encrypted.size)

        return Base64.getEncoder().encodeToString(full)
    }

    private fun decrypt(base64Str: String, keyStr: String = activeKey): String {
        var b64 = base64Str.replace('-', '+').replace('_', '/').replace("\n", "").replace("\r", "")
        while (b64.length % 4 != 0) b64 += "="
        val full = Base64.getDecoder().decode(b64)

        val salt = full.copyOfRange(8, 16)
        val ciphertext = full.copyOfRange(16, full.size)

        val (key, iv) = evpBytesToKey(keyStr.toByteArray(Charsets.UTF_8), salt, 32, 16)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val decrypted = cipher.doFinal(ciphertext)

        return String(decrypted, Charsets.UTF_8)
    }

    /**
     * Double-checked key refresh: callers pass the generation they observed
     * before failing. If another coroutine already refreshed (generation
     * moved), or a refresh ran within the cooldown, this returns the current
     * key without touching the network — no stampede behind the mutex.
     * A candidate key is committed only after it trial-decrypts a live
     * `_hash` payload (the failing one when available, else a probe request).
     */
    private suspend fun refreshKeyIfStale(observedGeneration: Int, knownHash: String? = null): String {
        if (keyGeneration.get() != observedGeneration) return activeKey
        return keyRefreshMutex.withLock {
            if (keyGeneration.get() != observedGeneration) return@withLock activeKey
            val now = System.currentTimeMillis()
            if (now - lastKeyRefreshAtMs < KEY_REFRESH_COOLDOWN_MS) return@withLock activeKey
            lastKeyRefreshAtMs = now

            val candidate = discoverCandidateKey() ?: return@withLock activeKey
            if (candidate == activeKey) return@withLock activeKey
            if (!validateCandidateKey(candidate, knownHash)) {
                Log.w(TAG, "Discovered candidate key failed validation; keeping current key")
                return@withLock activeKey
            }
            activeKey = candidate
            keyGeneration.incrementAndGet()
            Log.i(TAG, "Rotated NxSha key validated and committed (generation ${keyGeneration.get()})")
            activeKey
        }
    }

    /** Scrapes the embed page chunks for a 64-hex candidate key. */
    private suspend fun discoverCandidateKey(): String? {
        return try {
            val req = Request.Builder()
                .url("https://nxsha.space/embed/movie/533535")
                .header("User-Agent", USER_AGENT)
                .build()
            val (code, html) = executeCancellable(req)
            if (code !in 200..299) return null
            val scriptPaths = Regex("""src="(/\_next/static/chunks/[^"]+\.js)"""").findAll(html)
                .map { it.groupValues[1] }
                .toList()
            val subChunks = mutableSetOf<String>()
            val hexRegex = Regex("""["']([0-9a-f]{64})["']""", RegexOption.IGNORE_CASE)
            val subChunkRegex = Regex("""["']([0-9a-z_-]{8,}\.js)["']""", RegexOption.IGNORE_CASE)

            for (s in scriptPaths) {
                try {
                    val cReq = Request.Builder().url("https://nxsha.space$s").header("User-Agent", USER_AGENT).build()
                    val (cCode, code) = executeCancellable(cReq)
                    if (cCode !in 200..299) continue
                    if (code.contains("Salted__")) {
                        hexRegex.find(code)?.let { return it.groupValues[1] }
                    }
                    subChunkRegex.findAll(code).forEach { subChunks.add("/_next/static/chunks/${it.groupValues[1]}") }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {}
            }

            for (sc in subChunks) {
                try {
                    val scReq = Request.Builder().url("https://nxsha.space$sc").header("User-Agent", USER_AGENT).build()
                    val (scCode, scBody) = executeCancellable(scReq)
                    if (scCode !in 200..299) continue
                    if (scBody.contains("Salted__")) {
                        hexRegex.find(scBody)?.let { return it.groupValues[1] }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {}
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to auto-discover key: ${e.message}")
            null
        }
    }

    /**
     * A candidate key is real only if it decrypts a live `_hash` into JSON
     * carrying a sources array. Uses the caller's failing hash when given;
     * otherwise probes the sources endpoint with a throwaway payload.
     */
    private suspend fun validateCandidateKey(candidate: String, knownHash: String?): Boolean {
        if (!knownHash.isNullOrBlank()) {
            return try {
                val decrypted = decrypt(knownHash, candidate)
                parseJsonObject(decrypted)?.has("sources") == true
            } catch (_: Exception) {
                false
            }
        }
        return try {
            val payload = JsonObject().apply {
                addProperty("provider", "castle")
                addProperty("tmdbId", "533535")
                addProperty("type", "movie")
                addProperty("ex_lang", true)
                addProperty("_req_ts", System.currentTimeMillis())
                addProperty("_req_salt", SecureRandom().nextInt(1000000).toString())
            }
            val encryptedQ = URLEncoder.encode(encrypt(payload.toString(), candidate), "UTF-8")
            val req = Request.Builder()
                .url("https://nxsha.space/api/sources?q=$encryptedQ")
                .header("User-Agent", USER_AGENT)
                .header("Referer", "https://nxsha.space/embed/movie/533535?lang=hi")
                .header("Origin", "https://nxsha.space")
                .build()
            val (code, body) = executeCancellable(req)
            if (code != 200) return false
            val hash = parseJsonObject(body)?.str("_hash") ?: return false
            val decrypted = decrypt(hash, candidate)
            parseJsonObject(decrypted)?.has("sources") == true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun resolveHubCdn(inputUrl: String): String? {
        return try {
            val req = Request.Builder()
                .url(inputUrl)
                .header("User-Agent", USER_AGENT)
                .build()
            val (code, html) = executeCancellable(req)
            if (code !in 200..299) return null
            val rMatch = Regex("""[?&]r=([A-Za-z0-9+/=_-]+)""").find(html) ?: return null
            val decodedBytes = try {
                android.util.Base64.decode(rMatch.groupValues[1], android.util.Base64.DEFAULT)
            } catch (_: Throwable) {
                Base64.getDecoder().decode(rMatch.groupValues[1])
            }
            val decoded = String(decodedBytes, Charsets.UTF_8)
            val linkMatch = Regex("""[?&]link=([^&"'\s]+)""").find(decoded) ?: return null
            java.net.URLDecoder.decode(linkMatch.groupValues[1], "UTF-8")
        } catch (_: Exception) {
            null
        }
    }

    suspend fun extractMovie(
        tmdbId: String,
        lang: String = "hi",
        title: String? = null,
        onMoreSources: ((List<StreamSource>) -> Unit)? = null,
        onSubtitles: ((List<Subtitle>) -> Unit)? = null,
        context: android.content.Context? = null,
        year: String? = null,
    ): StreamResult? = withContext(Dispatchers.IO) {
        val cacheKey = "movie:$tmdbId:$lang"
        val cached = memoryCache[cacheKey]
        if (cached != null && (System.currentTimeMillis() - cached.second) < CACHE_TTL_MS) {
            Log.i(TAG, "Cache hit for $cacheKey (instant load)")
            // A cache hit must still drive the callbacks: callers use them
            // to swap in late sources and to attach subtitles.
            if (cached.first.allSources.isNotEmpty()) onMoreSources?.invoke(cached.first.allSources)
            if (cached.first.subtitles.isNotEmpty()) onSubtitles?.invoke(cached.first.subtitles)
            return@withContext cached.first
        }

        val embedUrl = "https://nxsha.space/embed/movie/$tmdbId?lang=$lang"
        val result = raceParallelExtract(
            tmdbId = tmdbId,
            type = "movie",
            season = null,
            episode = null,
            embedUrl = embedUrl,
            title = title,
            onMoreSources = onMoreSources,
            onSubtitles = onSubtitles,
            cacheKey = cacheKey,
            context = context,
            year = year,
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
        title: String? = null,
        onMoreSources: ((List<StreamSource>) -> Unit)? = null,
        onSubtitles: ((List<Subtitle>) -> Unit)? = null,
        context: android.content.Context? = null,
        year: String? = null,
    ): StreamResult? = withContext(Dispatchers.IO) {
        val cacheKey = "tv:$tmdbId:$season:$episode:$lang"
        val cached = memoryCache[cacheKey]
        if (cached != null && (System.currentTimeMillis() - cached.second) < CACHE_TTL_MS) {
            Log.i(TAG, "Cache hit for $cacheKey (instant load)")
            if (cached.first.allSources.isNotEmpty()) onMoreSources?.invoke(cached.first.allSources)
            if (cached.first.subtitles.isNotEmpty()) onSubtitles?.invoke(cached.first.subtitles)
            return@withContext cached.first
        }

        val embedUrl = "https://nxsha.space/embed/tv/$tmdbId/$season/$episode?lang=$lang"
        val result = raceParallelExtract(
            tmdbId = tmdbId,
            type = "tv",
            season = season,
            episode = episode,
            embedUrl = embedUrl,
            title = title,
            onMoreSources = onMoreSources,
            onSubtitles = onSubtitles,
            cacheKey = cacheKey,
            context = context,
            year = year,
        )
        if (result != null) {
            memoryCache[cacheKey] = Pair(result, System.currentTimeMillis())
        }
        result
    }

    private suspend fun raceParallelExtract(
        tmdbId: String,
        type: String,
        season: Int?,
        episode: Int?,
        embedUrl: String,
        title: String? = null,
        onMoreSources: ((List<StreamSource>) -> Unit)? = null,
        onSubtitles: ((List<Subtitle>) -> Unit)? = null,
        cacheKey: String? = null,
        context: android.content.Context? = null,
        year: String? = null,
    ): StreamResult? = supervisorScope {
        // Scraper/4K jobs run in a detached scope so the fast HLS result can
        // return without joining them; late arrivals still reach the player
        // through onMoreSources and are merged into the cache entry.
        val detachedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val resultChannel = Channel<StreamResult>(Channel.UNLIMITED)
        val triedScrapers = ConcurrentHashMap.newKeySet<String>()
        val allSourcesCollected = java.util.concurrent.ConcurrentLinkedQueue<StreamSource>()
        val allSubtitlesCollected = java.util.concurrent.ConcurrentLinkedQueue<Subtitle>()
        val hasDispatchedPrimary = java.util.concurrent.atomic.AtomicBoolean(false)

        val subtitleDeferred = detachedScope.async {
            fetchSubtitles(tmdbId, isTv = type == "tv", season = season ?: 1, episode = episode ?: 1)
        }

        detachedScope.launch {
            try {
                val subs = subtitleDeferred.await()
                if (subs.isNotEmpty()) {
                    allSubtitlesCollected.addAll(subs)
                    if (cacheKey != null) mergeIntoCache(cacheKey, emptyList(), subs)
                    onSubtitles?.invoke(subs)
                }
            } catch (ignored: Exception) {}
        }

        fun launchScraperJob(scraper: String): Job = detachedScope.launch {
            if (!triedScrapers.add(scraper)) return@launch
            try {
                val queryResult = querySourcesForScraper(scraper, tmdbId, type, season, episode, embedUrl)
                val validSources = mutableListOf<StreamSource>()

                for (source in queryResult.sources) {
                    val url = source.first
                    val rawLabel = source.second

                    if (PlaybackSourcePolicy.isUnplayablePackOrProxy(url, rawLabel, isTvEpisode = type == "tv" && episode != null)) {
                        continue
                    }

                    val (q, lang) = parseSourceQualityAndLang(rawLabel, url, scraper)
                    val isDirectFile = PlaybackSourcePolicy.isDirectCloudOrigin(url) ||
                        url.contains("hubcloud", ignoreCase = true) ||
                        url.contains("gpdl.", ignoreCase = true) ||
                        url.contains("fsl.", ignoreCase = true) ||
                        url.contains("fuckingfast.", ignoreCase = true) ||
                        url.contains("hub.pyramid.", ignoreCase = true) ||
                        url.contains("bzzhr.", ignoreCase = true) ||
                        url.contains("pixeldrain.", ignoreCase = true) ||
                        url.contains(".mkv", ignoreCase = true) ||
                        url.contains(".mp4", ignoreCase = true) ||
                        (url.contains(".workers.dev/", ignoreCase = true) && !url.contains("catflix.nxstreamhub.workers.dev", ignoreCase = true))

                    val isHls = !isDirectFile && (
                        url.contains(".m3u8", ignoreCase = true) ||
                        url.contains("hls", ignoreCase = true) ||
                        url.contains("catflix.nxstreamhub.workers.dev", ignoreCase = true) ||
                        url.contains("/pitro/", ignoreCase = true)
                    )

                    val finalQuality = if (!isHls && isDirectFile) {
                        val sizeToken = PlaybackSourcePolicy.extractSizeToken(rawLabel)
                        when {
                            sizeToken != null && q != "Auto" -> "$q • $sizeToken"
                            sizeToken != null -> sizeToken
                            q != "Auto" -> "$q (Direct)"
                            else -> q
                        }
                    } else {
                        q
                    }

                    validSources.add(
                        StreamSource(
                            id = "$scraper-${validSources.size}",
                            url = url,
                            quality = finalQuality,
                            language = lang,
                            rawLabel = rawLabel,
                            isHls = isHls
                        )
                    )
                }

                if (validSources.isNotEmpty()) {
                    allSourcesCollected.addAll(validSources)
                    allSubtitlesCollected.addAll(queryResult.subtitles)
                    if (cacheKey != null) mergeIntoCache(cacheKey, validSources, queryResult.subtitles)

                    if (subtitleDeferred.isCompleted) {
                        try {
                            val readySubs = subtitleDeferred.getCompleted()
                            allSubtitlesCollected.addAll(readySubs)
                        } catch (ignored: Exception) {}
                    }

                    val hindiSources = validSources.filter { it.language == "Hindi" || it.rawLabel.contains("hindi", ignoreCase = true) }
                    val bestSource = hindiSources.firstOrNull { it.quality == "1080p" && it.isHls }
                        ?: hindiSources.firstOrNull { it.isHls }
                        ?: hindiSources.firstOrNull { it.quality == "1080p" }
                        ?: hindiSources.firstOrNull { it.quality == "720p" }
                        ?: hindiSources.firstOrNull()
                        ?: validSources.firstOrNull { it.quality == "1080p" && it.isHls }
                        ?: validSources.firstOrNull { it.isHls }
                        ?: validSources.firstOrNull { it.quality == "1080p" }
                        ?: validSources.firstOrNull { it.quality == "720p" }
                        ?: validSources.first()

                    val streamResult = StreamResult(
                        primarySource = bestSource,
                        allSources = PlaybackSourcePolicy.mergeAndDeduplicateSources(allSourcesCollected.toList()),
                        headers = mapOf(
                            "User-Agent" to USER_AGENT,
                            "Referer" to embedUrl,
                            "Origin" to "https://nxsha.space"
                        ),
                        subtitles = allSubtitlesCollected.toList().distinctBy { it.url }
                    )

                    val hasHls = validSources.any { it.isHls }
                    if (hasHls && hasDispatchedPrimary.compareAndSet(false, true)) {
                        resultChannel.trySend(streamResult)
                    } else if (!hasHls && !hasDispatchedPrimary.get()) {
                        onMoreSources?.invoke(validSources)
                        // Give fast HLS scrapers a brief head start so Auto plays HLS instead of slow gpdl/hubcloud files
                        delay(2200L)
                        if (hasDispatchedPrimary.compareAndSet(false, true)) {
                            val refreshed = streamResult.copy(
                                allSources = PlaybackSourcePolicy.mergeAndDeduplicateSources(allSourcesCollected.toList())
                            )
                            resultChannel.trySend(refreshed)
                        }
                    } else {
                        onMoreSources?.invoke(validSources)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {}
        }

        val topJobs = TOP_FAST_SCRAPERS.map { scraper ->
            launchScraperJob(scraper)
        }

        // MovieBox provider: signed BFF search + play-info (DASH/MP4 with
        // per-source CDN headers). Races alongside the scrapers; its sources
        // merge into the quality list and can win the primary slot when the
        // scrapers have not dispatched yet.
        val movieBoxJob = detachedScope.launch {
            if (context == null || title.isNullOrBlank()) return@launch
            if (!ProviderSettings.isEnabled(context, ProviderSettings.MOVIEBOX)) return@launch
            withTimeoutOrNull(15_000L) {
                try {
                    val mbStreams = MovieBoxClient.fetchStreams(
                        context = context,
                        title = title,
                        year = year,
                        isTv = type == "tv",
                        season = season,
                        episode = episode,
                        preferHindi = true
                    )
                    if (mbStreams.isEmpty()) return@withTimeoutOrNull
                    val mbSources = mbStreams.mapIndexed { idx, mb ->
                        StreamSource(
                            id = "moviebox-$idx",
                            url = mb.url,
                            quality = mb.quality,
                            language = mb.language,
                            rawLabel = "MovieBox ${mb.quality} ${mb.language}",
                            isHls = false,
                            isDash = mb.isDash,
                            headers = mb.headers
                        )
                    }
                    allSourcesCollected.addAll(mbSources)
                    if (cacheKey != null) mergeIntoCache(cacheKey, mbSources, emptyList())
                    onMoreSources?.invoke(mbSources)
                    if (hasDispatchedPrimary.compareAndSet(false, true)) {
                        val best = mbSources.firstOrNull { it.language == "Hindi" && it.quality == "1080p" }
                            ?: mbSources.firstOrNull { it.language == "Hindi" }
                            ?: mbSources.firstOrNull { it.quality == "1080p" }
                            ?: mbSources.first()
                        resultChannel.trySend(
                            StreamResult(
                                primarySource = best,
                                allSources = PlaybackSourcePolicy.mergeAndDeduplicateSources(allSourcesCollected.toList()),
                                headers = best.headers,
                                subtitles = allSubtitlesCollected.toList().distinctBy { it.url }
                            )
                        )
                    }
                    // Captions ride along when the subject exposes them.
                    try {
                        val caps = MovieBoxClient.fetchCaptions(
                            context = context,
                            title = title,
                            year = year,
                            isTv = type == "tv",
                            season = season,
                            episode = episode
                        )
                        if (caps.isNotEmpty()) {
                            allSubtitlesCollected.addAll(caps)
                            if (cacheKey != null) mergeIntoCache(cacheKey, emptyList(), caps)
                            onSubtitles?.invoke(caps)
                        }
                    } catch (ignored: Exception) {}
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "MovieBox extraction failed: ${e.message}")
                }
            }
        }

        // Parallel 4KHDHub direct download streams extraction (matches webapp behavior 1-to-1)
        val direct4kJob = detachedScope.launch {
            // Hard deadline: the 4K path must never hold the player hostage.
            withTimeoutOrNull(12_000L) {
            try {
                val dlLinks = mutableListOf<HiCineDownloadLink>()

                // 1. Fetch directly from 4KHDHub scraper using title (the primary source for 4K releases)
                if (!title.isNullOrBlank() &&
                    (context == null || ProviderSettings.isEnabled(context, ProviderSettings.FOURKHDHUB))
                ) {
                    try {
                        val scraped4k = FourKHDHubClient.fetchLinks(
                            searchTitle = title,
                            tmdbId = tmdbId,
                            isTv = type == "tv",
                            season = season,
                            episode = episode
                        )
                        if (scraped4k.isNotEmpty()) {
                            dlLinks.addAll(scraped4k)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Direct 4KHDHub scraping failed: ${e.message}")
                    }
                }

                // 2. Fetch from direct download API
                try {
                    val apiLinks = fetchDirectDownloadLinks(tmdbId, isTv = type == "tv", season = season, episode = episode, title = title, context = context, year = year)
                    if (apiLinks.isNotEmpty()) {
                        dlLinks.addAll(apiLinks)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "fetchDirectDownloadLinks failed: ${e.message}")
                }

                val uniqueDl = dlLinks
                    .distinctBy { it.workerUrl.trim() }

                if (uniqueDl.isNotEmpty()) {
                    val dlSources = uniqueDl.mapIndexed { idx, dl ->
                        val normQ = when {
                            dl.quality.contains("4k", ignoreCase = true) || dl.quality.contains("2160", ignoreCase = true) -> "2160p (4K)"
                            dl.quality.contains("1440", ignoreCase = true) -> "1440p"
                            dl.quality.contains("1080", ignoreCase = true) -> "1080p"
                            dl.quality.contains("720", ignoreCase = true) -> "720p"
                            dl.quality.contains("480", ignoreCase = true) -> "480p"
                            else -> dl.quality
                        }
                        val label = if (dl.size.isNotBlank() && (dl.size.contains("GB", ignoreCase = true) || dl.size.contains("MB", ignoreCase = true))) {
                            "$normQ • ${dl.size}"
                        } else {
                            "$normQ (Direct)"
                        }
                        val lang = when {
                            dl.description.contains("Hindi", ignoreCase = true) && dl.description.contains("English", ignoreCase = true) -> "Hindi, English"
                            dl.description.contains("Hindi", ignoreCase = true) -> "Hindi"
                            dl.description.contains("English", ignoreCase = true) -> "English"
                            dl.description.contains("Tamil", ignoreCase = true) -> "Tamil"
                            dl.description.contains("Telugu", ignoreCase = true) -> "Telugu"
                            else -> "Hindi"
                        }
                        StreamSource(
                            id = "4khdhub-$idx-${dl.quality}",
                            url = dl.workerUrl,
                            quality = label,
                            language = lang,
                            rawLabel = dl.description,
                            isHls = false
                        )
                    }.sortedWith(PlaybackSourcePolicy.directSourceComparator)
                    allSourcesCollected.addAll(dlSources)
                    if (cacheKey != null) mergeIntoCache(cacheKey, dlSources, emptyList())
                    onMoreSources?.invoke(dlSources)
                    Log.i(TAG, "Parallel 4KHDHub: extracted and merged ${dlSources.size} direct download streams into player")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Parallel 4KHDHub extraction failed: ${e.message}")
            }
            }
        }

        val allJobs = topJobs + direct4kJob

        // Bound the detached scope's lifetime even if a provider hangs.
        detachedScope.launch {
            delay(20_000L)
            allJobs.forEach { it.cancel() }
        }

        val fastResult = withTimeoutOrNull(9500L) {
            resultChannel.receive()
        }

        if (onMoreSources == null) {
            // No late-delivery channel: give the 4K job a bounded chance to
            // contribute, then stop everything.
            try {
                withTimeoutOrNull(6500L) {
                    direct4kJob.join()
                }
            } catch (_: Exception) {}
            allJobs.forEach { it.cancel() }
            subtitleDeferred.cancel()
        }
        // Otherwise the fast result returns now; detached jobs keep running
        // and deliver through onMoreSources / the cache merge.

        if (fastResult != null) {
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
            val combinedSources = PlaybackSourcePolicy.mergeAndDeduplicateSources(
                fastResult.allSources + allSourcesCollected.toList()
            )
            fastResult.copy(allSources = combinedSources, subtitles = combinedSubs)
        } else {
            // Fallback to spytube.in API if direct extraction failed on user's ISP
            fetchFromSpyTubeWebApi(tmdbId, type, season, episode)
        }
    }

    private suspend fun fetchFromSpyTubeWebApi(
        tmdbId: String,
        type: String,
        season: Int?,
        episode: Int?
    ): StreamResult? {
        return try {
            val sb = StringBuilder("https://spytube.in/api/streams?tmdbId=$tmdbId&type=$type&lang=hi")
            if (season != null) sb.append("&season=$season")
            if (episode != null) sb.append("&episode=$episode")
            val req = Request.Builder().url(sb.toString()).header("User-Agent", USER_AGENT).build()
            val (code, body) = executeCancellable(req)
            if (code !in 200..299) return null
            val json = parseJsonObject(body) ?: return null
            if (json.get("sources")?.isJsonArray != true) return null
            val arr = json.getAsJsonArray("sources")
            val sources = mutableListOf<StreamSource>()
            for (i in 0 until arr.size()) {
                try {
                    val obj = arr.get(i).asObjectOrNull() ?: continue
                    var url = obj.str("downloadUrl") ?: obj.str("url") ?: continue
                    if (url.startsWith("/")) url = "https://spytube.in$url"
                    val qRaw = obj.str("quality") ?: "1080p"
                    val sz = obj.str("size")?.trim().orEmpty()
                    val normQ = if (qRaw.contains("4K", ignoreCase = true) || qRaw.contains("2160")) "2160p (4K)" else qRaw
                    val isHls = obj.bool("isHls")
                    val q = if (!isHls && (sz.contains("GB", ignoreCase = true) || sz.contains("MB", ignoreCase = true)) && !normQ.contains("•")) {
                        "$normQ • $sz"
                    } else {
                        normQ
                    }
                    val lang = obj.str("language") ?: "Hindi"
                    val rawLabel = obj.str("rawLabel") ?: listOf(q, obj.str("format") ?: "", lang).filter { it.isNotBlank() }.joinToString(" ")
                    sources.add(StreamSource("web-$i", url, q, lang, rawLabel, isHls))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    continue
                }
            }
            val dlSb = StringBuilder("https://spytube.in/api/downloads?tmdbId=$tmdbId&type=$type&lang=hi")
            if (season != null) dlSb.append("&season=$season")
            if (episode != null) dlSb.append("&episode=$episode")
            try {
                val dlReq = Request.Builder().url(dlSb.toString()).header("User-Agent", USER_AGENT).build()
                val (dlCode, dlBody) = executeCancellable(dlReq)
                if (dlCode in 200..299 && dlBody.isNotBlank()) {
                    val dlJson = parseJsonObject(dlBody)
                    if (dlJson?.get("downloads")?.isJsonArray == true) {
                        val dlArr = dlJson.getAsJsonArray("downloads")
                        for (i in 0 until dlArr.size()) {
                            try {
                                val d = dlArr.get(i).asObjectOrNull() ?: continue
                                val dlUrl = d.str("downloadUrl") ?: continue
                                val qRaw = d.str("quality") ?: "1080p"
                                val sz = d.str("size") ?: ""
                                val fmt = d.str("format") ?: "Hindi, English"
                                val normQ = when {
                                    qRaw.contains("4k", ignoreCase = true) || qRaw.contains("2160") -> "2160p (4K)"
                                    qRaw.contains("1440") -> "1440p"
                                    qRaw.contains("1080") -> "1080p"
                                    qRaw.contains("720") -> "720p"
                                    qRaw.contains("480") -> "480p"
                                    else -> qRaw
                                }
                                val displayLabel = if (sz.isNotBlank() && (sz.contains("GB") || sz.contains("MB"))) "$normQ • $sz" else "$normQ (Direct)"
                                sources.add(StreamSource("web-dl-$i", dlUrl, displayLabel, fmt, fmt, false))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                continue
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}

            if (sources.isEmpty()) return null
            val mergedSources = PlaybackSourcePolicy.mergeAndDeduplicateSources(sources)
            val subs = mutableListOf<Subtitle>()
            if (json.get("subtitles")?.isJsonArray == true) {
                val sArr = json.getAsJsonArray("subtitles")
                for (i in 0 until sArr.size()) {
                    try {
                        val sObj = sArr.get(i).asObjectOrNull() ?: continue
                        val sUrl = sObj.str("url") ?: continue
                        val sLang = sObj.str("lang") ?: "en"
                        val sLabel = sObj.str("label") ?: sLang.uppercase()
                        subs.add(Subtitle(sUrl, sLang, sLabel))
                    } catch (_: Exception) {
                        continue
                    }
                }
            }
            StreamResult(
                primarySource = mergedSources.first(),
                allSources = mergedSources,
                headers = mapOf("User-Agent" to USER_AGENT, "Referer" to "https://nxsha.space/"),
                subtitles = subs
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Fallback to spytube.in/api/streams failed", e)
            null
        }
    }

    private fun parseSourceQualityAndLang(rawQuality: String, url: String = "", scraper: String = ""): Pair<String, String> {
        val clean = rawQuality
            .replace(Regex("""4k[\-_]?hdhub""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""k4khdhub""", RegexOption.IGNORE_CASE), "")
        val qLower = clean.lowercase()
        val uLower = url.lowercase()
        val quality = when {
            qLower.contains("2160") || Regex("""\b4k\b""").containsMatchIn(qLower) || uLower.contains("/2160/") -> "2160p (4K)"
            qLower.contains("1440") || Regex("""\b2k\b""").containsMatchIn(qLower) -> "1440p"
            qLower.contains("1080") || qLower.contains("fhd") || uLower.contains("/1080/") -> "1080p"
            qLower.contains("uhd") -> "2160p (4K)"
            qLower.contains("720") || uLower.contains("/720/") || (qLower.contains("hd") && !qLower.contains("fhd") && !qLower.contains("hdhub")) -> "720p"
            qLower.contains("480") || qLower.contains("sd") || uLower.contains("/480/") -> "480p"
            qLower.contains("360") -> "360p"
            scraper == "streamflix" || scraper == "castle" || scraper == "nitro" || scraper == "watchout" -> "1080p"
            else -> "Auto"
        }

        val detected = mutableListOf<String>()
        if (qLower.contains("hindi") || qLower.contains("hin") || qLower.contains("हिन्दी")) detected.add("Hindi")
        if (qLower.contains("english") || qLower.contains("eng")) detected.add("English")
        if (qLower.contains("tamil") || qLower.contains("tam")) detected.add("Tamil")
        if (qLower.contains("telugu") || qLower.contains("tel")) detected.add("Telugu")
        if (qLower.contains("bengali") || qLower.contains("ben")) detected.add("Bengali")
        if (qLower.contains("malayalam") || qLower.contains("mal")) detected.add("Malayalam")
        if (qLower.contains("kannada") || qLower.contains("kan")) detected.add("Kannada")
        if (qLower.contains("marathi") || qLower.contains("mar")) detected.add("Marathi")
        if (qLower.contains("gujarati") || qLower.contains("guj")) detected.add("Gujarati")
        if (qLower.contains("punjabi") || qLower.contains("pan")) detected.add("Punjabi")
        if (qLower.contains("spanish") || qLower.contains("spa")) detected.add("Spanish")
        if (qLower.contains("french") || qLower.contains("fre") || qLower.contains("fra")) detected.add("French")
        if (qLower.contains("german") || qLower.contains("ger") || qLower.contains("deu")) detected.add("German")
        if (qLower.contains("japanese") || qLower.contains("jap") || qLower.contains("jpn")) detected.add("Japanese")
        if (qLower.contains("korean") || qLower.contains("kor")) detected.add("Korean")

        val language = if (detected.isNotEmpty()) detected.joinToString(", ") else "Hindi"

        return Pair(quality, language)
    }

    suspend fun fetchSubtitles(tmdbId: String, isTv: Boolean, season: Int = 1, episode: Int = 1): List<Subtitle> = withContext(Dispatchers.IO) {
        try {
            val type = if (isTv) "tv" else "movie"
            val tmdbUrl = "https://api.themoviedb.org/3/$type/$tmdbId/external_ids?api_key=5a4235e50596bd715288dd2ccecc5082"
            val tmdbReq = Request.Builder().url(tmdbUrl).header("User-Agent", USER_AGENT).build()
            val (tmdbCode, tmdbBody) = executeCancellable(tmdbReq)
            if (tmdbCode !in 200..299) return@withContext emptyList()
            val tmdbJson = parseJsonObject(tmdbBody) ?: return@withContext emptyList()
            val imdbId = tmdbJson.str("imdb_id")

            if (imdbId.isNullOrBlank()) return@withContext emptyList()

            val subUrl = if (isTv) {
                "https://opensubtitles-v3.strem.io/subtitles/series/$imdbId:$season:$episode.json"
            } else {
                "https://opensubtitles-v3.strem.io/subtitles/movie/$imdbId.json"
            }
            val subReq = Request.Builder().url(subUrl).header("User-Agent", USER_AGENT).build()
            val (subCode, subBody) = executeCancellable(subReq)
            if (subCode !in 200..299) return@withContext emptyList()
            val subJson = parseJsonObject(subBody) ?: return@withContext emptyList()
            if (subJson.get("subtitles")?.isJsonArray != true) return@withContext emptyList()

            val subsArray = subJson.getAsJsonArray("subtitles")
            val resultList = mutableListOf<Subtitle>()
            val seenLangs = mutableSetOf<String>()

            for (i in 0 until subsArray.size()) {
                try {
                val item = subsArray.get(i).asObjectOrNull() ?: continue
                val url = item.str("url") ?: continue
                val langCode = item.str("lang") ?: "eng"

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
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    continue
                }
            }
            resultList.sortBy { if (it.lang == "eng") "0" else if (it.lang == "hin") "1" else it.label }
            resultList
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "fetchSubtitles error: ${e.message}", e)
            emptyList()
        }
    }

    private data class ScraperQueryResult(
        val sources: List<Pair<String, String>>,
        val subtitles: List<Subtitle>
    )

    private suspend fun querySourcesForScraper(
        scraper: String,
        tmdbId: String,
        type: String,
        season: Int?,
        episode: Int?,
        embedUrl: String,
        isRetry: Boolean = false
    ): ScraperQueryResult {
        val observedGeneration = keyGeneration.get()
        val currentKey = activeKey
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

        val encryptedQ = URLEncoder.encode(encrypt(payload.toString(), currentKey), "UTF-8")
        val endpoint = "https://nxsha.space/api/sources?q=$encryptedQ"

        val req = Request.Builder()
            .url(endpoint)
            .header("User-Agent", USER_AGENT)
            .header("Referer", embedUrl)
            .header("Origin", "https://nxsha.space")
            .build()

        val (code, responseText) = executeCancellable(req)
        currentCoroutineContext().ensureActive()

        if (code != 200) {
            if ((code == 400 || code == 403) && !isRetry) {
                refreshKeyIfStale(observedGeneration)
                return querySourcesForScraper(scraper, tmdbId, type, season, episode, embedUrl, true)
            }
            return ScraperQueryResult(emptyList(), emptyList())
        }

        if (!responseText.trimStart().startsWith("{")) return ScraperQueryResult(emptyList(), emptyList())
        val json = parseJsonObject(responseText) ?: return ScraperQueryResult(emptyList(), emptyList())
        val hash = json.str("_hash") ?: return ScraperQueryResult(emptyList(), emptyList())

        // A decrypt/parse failure almost always means the key rotated:
        // refresh (validated against this very hash) and retry once.
        val decryptedJson: JsonObject = try {
            val decryptedJsonStr = decrypt(hash, currentKey)
            parseJsonObject(decryptedJsonStr) ?: throw IllegalStateException("Decrypted payload is not a JSON object")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isRetry) {
                Log.w(TAG, "Decrypt/parse failed for $scraper (${e.message}); refreshing key and retrying once")
                refreshKeyIfStale(observedGeneration, knownHash = hash)
                return querySourcesForScraper(scraper, tmdbId, type, season, episode, embedUrl, true)
            }
            return ScraperQueryResult(emptyList(), emptyList())
        }
        currentCoroutineContext().ensureActive()

        val sourcesList = mutableListOf<Pair<String, String>>()
        if (decryptedJson.get("sources")?.isJsonArray == true) {
            val sourcesArray = decryptedJson.getAsJsonArray("sources")
            for (i in 0 until sourcesArray.size()) {
                try {
                    val src = sourcesArray.get(i).asObjectOrNull() ?: continue
                    var url = src.str("url") ?: continue
                    if (src.bool("isEmbed")) continue

                    // Unwrap workers.dev/?url= wrapper if present
                    if (url.contains("workers.dev/?url=", ignoreCase = true)) {
                        val m = Regex("""workers\.dev/\?url=([^&]+)""", RegexOption.IGNORE_CASE).find(url)
                        if (m != null) {
                            url = java.net.URLDecoder.decode(m.groupValues[1], "UTF-8")
                        }
                    }

                    if (
                        url.contains("hubdrive", ignoreCase = true) ||
                        url.contains("pixel.hubcloud", ignoreCase = true) ||
                        url.contains("negn6f", ignoreCase = true) ||
                        url.contains("hubcloud.pw/drive/", ignoreCase = true) ||
                        url.contains("hubcloud.ist/drive/", ignoreCase = true) ||
                        url.contains("pixeldrain.dev/u/", ignoreCase = true)
                    ) {
                        continue
                    }

                    if (url.contains("hubcdn.", ignoreCase = true)) {
                        val resolvedCdn = resolveHubCdn(url) ?: continue
                        url = resolvedCdn
                    }

                    val quality = src.str("quality") ?: src.str("resolution") ?: ""
                    val title = src.str("title") ?: src.str("name") ?: ""
                    val lang = src.str("language") ?: src.str("lang") ?: ""
                    val label = src.str("label") ?: ""
                    val combinedRaw = listOf(quality, title, lang, label).filter { it.isNotBlank() }.joinToString(" ")
                    val cleanLabel = combinedRaw
                        .replace(Regex("""\b(?:4khdhub|k4khdhub|hdhub4u|hubcloud|hubdrive|hubcdn|moviesdrive|zipdisk|fsl|pixel|nxsha|castle|nitro|watchout|mahalala|streamflix)(?:\.[a-z]+)?\b""", RegexOption.IGNORE_CASE), "")
                        .replace("[NX]", "", ignoreCase = true)
                        .replace(Regex("""\s+\|\s+"""), " ")
                        .replace(Regex("""\s+"""), " ")
                        .trim()
                    sourcesList.add(Pair(url, cleanLabel.ifBlank { combinedRaw }))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    continue
                }
            }
        }

        val subtitlesList = mutableListOf<Subtitle>()
        if (decryptedJson.get("subtitles")?.isJsonArray == true) {
            val subArray = decryptedJson.getAsJsonArray("subtitles")
            for (i in 0 until subArray.size()) {
                try {
                    val s = subArray.get(i).asObjectOrNull() ?: continue
                    val url = s.str("url") ?: s.str("file") ?: continue
                    val lang = s.str("lang") ?: "en"
                    val label = s.str("label") ?: lang.uppercase()
                    subtitlesList.add(Subtitle(url = url, lang = lang, label = label))
                } catch (_: Exception) {
                    continue
                }
            }
        }

        return ScraperQueryResult(sourcesList, subtitlesList)
    }

    data class DownloadInfo(
        val quality: String,
        val height: Int,
        val size: String,
        val format: String,
        val language: String,
        val description: String
    )

    fun parseDownloadInfo(rawText: String): DownloadInfo {
        val clean = rawText
            .replace(Regex("""4k[\-_]?hdhub""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""k4khdhub(?:[\-_]?direct)?""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""moviesdrive""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\b(?:hubcloud|hubdrive|hubcdn|zipdisk|fsl|pixel|nxsha)\b""", RegexOption.IGNORE_CASE), "")
        val fullText = clean.lowercase()

        val allSizes = Regex("""(\d+(?:\.\d+)?\s*(?:GB|MB))""", RegexOption.IGNORE_CASE).findAll(clean).toList()
        val size = if (allSizes.isNotEmpty()) {
            allSizes.last().groupValues[1].uppercase().replace(Regex("""\s+"""), " ")
        } else ""

        val quality = when {
            fullText.contains("2160") || Regex("""\b4k\b""").containsMatchIn(fullText) -> "4K"
            fullText.contains("1440") || Regex("""\b2k\b""").containsMatchIn(fullText) -> "1440p"
            fullText.contains("1080") || fullText.contains("fhd") -> "1080p"
            fullText.contains("uhd") -> "4K"
            fullText.contains("720") || (fullText.contains("hd") && !fullText.contains("hdhub")) -> "720p"
            fullText.contains("480") || fullText.contains("sd") -> "480p"
            else -> "1080p"
        }
        val height = when (quality) {
            "4K" -> 2160
            "1440p" -> 1440
            "1080p" -> 1080
            "720p" -> 720
            "480p" -> 480
            else -> 1080
        }

        val tags = mutableListOf<String>()
        if (fullText.contains("dovi") || fullText.contains("dolbyvision") || fullText.contains("dolby vision")) tags.add("DoVi")
        if (fullText.contains("hdr")) tags.add("HDR")
        if (fullText.contains("10bit") || fullText.contains("10-bit")) tags.add("10-bit")
        if (fullText.contains("hevc") || fullText.contains("x265") || fullText.contains("h.265") || fullText.contains("h265")) tags.add("HEVC")
        if (fullText.contains("remux")) tags.add("REMUX")
        if (fullText.contains("bluray") || fullText.contains("blu-ray")) tags.add("BluRay")
        if (fullText.contains("web-dl") || fullText.contains("webrip")) tags.add("WEB-DL")

        val detectedLangs = mutableListOf<String>()
        if (fullText.contains("hindi") || fullText.contains("hin") || fullText.contains("हिन्दी")) detectedLangs.add("Hindi")
        if (fullText.contains("english") || fullText.contains("eng")) detectedLangs.add("English")
        if (fullText.contains("tamil") || fullText.contains("tam")) detectedLangs.add("Tamil")
        if (fullText.contains("telugu") || fullText.contains("tel")) detectedLangs.add("Telugu")
        if (fullText.contains("malayalam") || fullText.contains("mal")) detectedLangs.add("Malayalam")
        if (fullText.contains("kannada") || fullText.contains("kan")) detectedLangs.add("Kannada")
        if (fullText.contains("bengali") || fullText.contains("ben")) detectedLangs.add("Bengali")
        if (fullText.contains("marathi") || fullText.contains("mar")) detectedLangs.add("Marathi")
        if (fullText.contains("punjabi") || fullText.contains("pan")) detectedLangs.add("Punjabi")
        if (fullText.contains("gujarati") || fullText.contains("guj")) detectedLangs.add("Gujarati")
        if (fullText.contains("korean") || fullText.contains("kor")) detectedLangs.add("Korean")
        if (fullText.contains("japanese") || fullText.contains("jpn") || fullText.contains("jap")) detectedLangs.add("Japanese")
        if (fullText.contains("spanish") || fullText.contains("spa")) detectedLangs.add("Spanish")
        if (fullText.contains("french") || fullText.contains("fre") || fullText.contains("fra")) detectedLangs.add("French")
        if (fullText.contains("german") || fullText.contains("ger") || fullText.contains("deu")) detectedLangs.add("German")

        if (detectedLangs.isEmpty()) {
            if (fullText.contains("dual audio") || fullText.contains("dualaudio")) detectedLangs.add("Dual Audio (Hindi + English)")
            else if (fullText.contains("multi audio") || fullText.contains("multiaudio")) detectedLangs.add("Multi Audio")
            else detectedLangs.add("Hindi, English")
        }
        val language = detectedLangs.joinToString(", ")

        if (!tags.contains(language)) {
            tags.add(language)
        }

        val format = if (tags.isNotEmpty()) tags.joinToString(" • ") else "BluRay • Hindi, English"
        return DownloadInfo(
            quality = quality,
            height = height,
            size = size.ifBlank { "Fast Download" },
            format = format,
            language = language,
            description = format
        )
    }

    /**
     * Fetches direct 4K/1080p/720p/480p download links for Android Download Manager via
     * k4khdhub, moviesdrive, and hdhub4u-direct (plus spytube.in/api/downloads fallback).
     */
    // In-flight + short-lived memo for direct download links: the player
    // race and the downloads sheet often ask for the same title within one
    // extraction; they should share one network round-trip.
    private val directLinksInFlight = ConcurrentHashMap<String, Deferred<List<HiCineDownloadLink>>>()
    private val directLinksCache = ConcurrentHashMap<String, Pair<List<HiCineDownloadLink>, Long>>()
    private const val DIRECT_LINKS_CACHE_TTL_MS = 10 * 60 * 1000L

    suspend fun fetchDirectDownloadLinks(
        tmdbId: String,
        isTv: Boolean,
        season: Int?,
        episode: Int?,
        title: String? = null,
        context: android.content.Context? = null,
        year: String? = null
    ): List<HiCineDownloadLink> {
        if (tmdbId.isBlank()) return emptyList()
        val memoKey = "$tmdbId|$isTv|${season ?: -1}|${episode ?: -1}"
        directLinksCache[memoKey]?.let { (cached, at) ->
            if (System.currentTimeMillis() - at < DIRECT_LINKS_CACHE_TTL_MS) return cached
        }
        val deferred = directLinksInFlight.computeIfAbsent(memoKey) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).async {
                fetchDirectDownloadLinksInternal(tmdbId, isTv, season, episode, title, context, year)
            }
        }
        return try {
            val result = deferred.await()
            if (result.isNotEmpty()) {
                directLinksCache[memoKey] = Pair(result, System.currentTimeMillis())
            }
            result
        } finally {
            directLinksInFlight.remove(memoKey, deferred)
        }
    }

    private suspend fun fetchDirectDownloadLinksInternal(
        tmdbId: String,
        isTv: Boolean,
        season: Int?,
        episode: Int?,
        title: String? = null,
        context: android.content.Context? = null,
        year: String? = null
    ): List<HiCineDownloadLink> = withContext(Dispatchers.IO) {
        if (tmdbId.isBlank()) return@withContext emptyList()
        val type = if (isTv) "tv" else "movie"
        val embedUrl = if (isTv) {
            "https://nxsha.space/embed/tv/$tmdbId/${season ?: 1}/${episode ?: 1}?lang=hi"
        } else {
            "https://nxsha.space/embed/movie/$tmdbId?lang=hi"
        }

        val links = mutableListOf<HiCineDownloadLink>()

        // 1. Fetch from spytube.in/api/downloads (same authoritative API the web app uses)
        try {
            val sb = StringBuilder("https://spytube.in/api/downloads?tmdbId=$tmdbId&type=$type&lang=hi")
            if (season != null) sb.append("&season=$season")
            if (episode != null) sb.append("&episode=$episode")
            if (!title.isNullOrBlank()) sb.append("&title=${URLEncoder.encode(title, "UTF-8")}")
            val req = Request.Builder().url(sb.toString()).header("User-Agent", USER_AGENT).build()
            val (dlCode, body) = executeCancellable(req)
            if (dlCode in 200..299 && body.isNotBlank()) {
                val json = parseJsonObject(body)
                if (json?.get("downloads")?.isJsonArray == true) {
                    val arr = json.getAsJsonArray("downloads")
                    for (i in 0 until arr.size()) {
                        try {
                            val d = arr.get(i).asObjectOrNull() ?: continue
                            val dlUrl = d.str("downloadUrl") ?: d.str("directUrl") ?: continue
                            val q = d.str("quality") ?: "1080p"
                            val sz = d.str("size") ?: "Direct Download"
                            val fmt = d.str("format") ?: d.str("description") ?: ""
                            val lang = d.str("language") ?: ""
                            val rawText = listOf(q, sz, fmt, lang).filter { it.isNotBlank() }.joinToString(" ")
                            val parsed = parseDownloadInfo(rawText)
                            links.add(
                                HiCineDownloadLink(
                                    workerUrl = dlUrl,
                                    vcloudUrl = "",
                                    quality = q,
                                    size = sz,
                                    description = parsed.format,
                                    episodeNumber = episode,
                                    source = "SPYTube"
                                )
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            continue
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "spytube.in/api/downloads request failed: ${e.message}")
        }

        // 2. Query direct providers (k4khdhub, k4khdhub-direct, hdhub4u-direct) if empty or missing 4K
        val has4kInDownloads = links.any { it.quality.contains("4k", ignoreCase = true) || it.quality.contains("2160") }
        if (links.isEmpty() || !has4kInDownloads) {
            val providers = listOf("k4khdhub", "k4khdhub-direct", "hdhub4u-direct")
            val deferred = providers.map { prov ->
                async(Dispatchers.IO) {
                    try {
                        querySourcesForScraper(prov, tmdbId, type, season, episode, embedUrl).sources
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }

            val rawPairs = deferred.awaitAll().flatten()
            for ((url, rawLabel) in rawPairs) {
                val info = parseDownloadInfo(rawLabel)
                links.add(
                    HiCineDownloadLink(
                        workerUrl = url,
                        vcloudUrl = "",
                        quality = info.quality,
                        size = info.size,
                        description = info.format,
                        episodeNumber = episode,
                        source = "SPYTube"
                    )
                )
            }
        }

        // MovieBox direct files join the same quality picker.
        if (context != null && !title.isNullOrBlank() &&
            ProviderSettings.isEnabled(context, ProviderSettings.MOVIEBOX)
        ) {
            try {
                val mbLinks = withTimeoutOrNull(15_000L) {
                    MovieBoxClient.fetchDownloadLinks(
                        context = context,
                        title = title,
                        year = year,
                        isTv = isTv,
                        season = season,
                        episode = episode,
                        preferHindi = true
                    )
                } ?: emptyList()
                links.addAll(mbLinks)
            } catch (e: Exception) {
                Log.w(TAG, "MovieBox download links failed: ${e.message}")
            }
        }

        // Prefer Cloudflare R2 and Google Video Downloads before Workers, then deduplicate by quality + size
        val sorted = links.sortedByDescending {
            it.workerUrl.contains("cloudflarestorage", ignoreCase = true) ||
                it.workerUrl.contains("googleusercontent", ignoreCase = true)
        }
        val unique = mutableListOf<HiCineDownloadLink>()
        val seen = mutableSetOf<String>()
        for (l in sorted) {
            val k = if (l.size.contains("GB") || l.size.contains("MB")) "${l.quality}-${l.size}" else l.workerUrl
            if (seen.add(k)) {
                unique.add(l)
            }
        }
        unique
    }
}
