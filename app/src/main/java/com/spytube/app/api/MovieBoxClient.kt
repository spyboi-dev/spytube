package com.spytube.app.api

import android.content.Context
import android.util.Base64
import android.util.Log
import com.spytube.app.models.HiCineDownloadLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

/**
 * MovieBox (oneroom) provider: signed mobile-BFF client with host failover.
 * Ported from the MovieBox-Tui provider implementation (MIT/Apache-2.0):
 * visitor session, HMAC-MD5 request signing, CloudFront policy DASH
 * resolution, and the resource-position failover for deprecation notices.
 */
object MovieBoxClient {
    private const val TAG = "MovieBoxClient"
    private const val PREFS = "moviebox_session"
    private const val STREAM_REFERER = "https://sportslive.wine"

    private val HOST_POOL = listOf(
        "https://api6.aoneroom.com",
        "https://api5.aoneroom.com",
        "https://api4.aoneroom.com",
        "https://api4sg.aoneroom.com",
        "https://api3.aoneroom.com",
        "https://api6sg.aoneroom.com",
        "https://api.inmoviebox.com"
    )
    private val RETRY_STATUS = setOf(403, 406, 407, 429, 500, 502, 503, 504)

    private val SECRET = byteArrayOf(
        0xEF.toByte(), 0xA8.toByte(), 0x91.toByte(), 0x97.toByte(), 0x4E, 0xEC.toByte(),
        0xD3.toByte(), 0x14, 0x8D.toByte(), 0xF6.toByte(), 0x3A, 0xA6.toByte(), 0x11, 0x60,
        0x2D, 0xEF.toByte(), 0xD1.toByte(), 0x01, 0x25, 0x9B.toByte(), 0xA5.toByte(), 0x21,
        0x02, 0x2C, 0x57, 0xAE.toByte(), 0x05, 0x66, 0xBD.toByte(), 0x8E.toByte()
    )
    private const val STOCK_CERT_SHA256 =
        "03d4b741632d136bc23e2de4c6adcdb7712f1980b619c183221801730bbd0410"
    private const val BUILD_TAG_SALT = "oneroom"

    data class Subject(
        val id: String,
        val title: String,
        val isSeries: Boolean,
        val year: String?,
        val audios: String?
    )

    data class MbStream(
        val url: String,
        val isDash: Boolean,
        val quality: String,
        val language: String,
        val headers: Map<String, String>,
        val sizeBytes: Long?,
        val resourceId: String?
    )

    @Volatile private var sessionToken: String? = null
    @Volatile private var sessionExpiresAtSec: Long = 0L
    private val sessionMutex = Mutex()
    @Volatile private var activeHostIdx: Int = 0

    private val deviceProfile by lazy { generateDeviceProfile() }

    private data class DeviceProfile(val userAgent: String, val clientInfoBase: String, val spoofedIp: String)

    // ------------------------------------------------------------------ API

    suspend fun fetchStreams(
        context: Context,
        title: String,
        year: String?,
        isTv: Boolean,
        season: Int?,
        episode: Int?,
        preferHindi: Boolean
    ): List<MbStream> = withContext(Dispatchers.IO) {
        runCatching {
            val subjects = searchSubjects(context, title)
            if (subjects.isEmpty()) return@withContext emptyList()
            val matched = matchSubjects(subjects, title, year, isTv, preferHindi)
            val out = mutableListOf<MbStream>()
            for (subject in matched.take(2)) {
                // Upstream joins three sources concurrently: play-info
                // (DASH/MP4, often restricted to placeholder clips now),
                // subject detector links, and resource files with
                // resource-position recovery.
                val se = season ?: 0
                val ep = episode ?: 0
                val joined = kotlinx.coroutines.coroutineScope {
                    val playInfo = async { playInfoStreams(context, subject, se, ep) }
                    val detector = async { detectorStreams(context, subject, se, ep) }
                    val resources = async { resourceStreams(context, subject, se, ep) }
                    Triple(playInfo.await(), detector.await(), resources.await())
                }
                out.addAll(joined.first)
                out.addAll(joined.second)
                out.addAll(joined.third)
                if (out.isNotEmpty() && subject === matched.first()) {
                    // First (preferred-language) subject wins; second subject
                    // only fills gaps when the first returns nothing.
                    break
                }
            }
            out.distinctBy { it.url.substringBefore('?') }
        }.onFailure { Log.w(TAG, "fetchStreams failed: ${it.message}") }
            .getOrDefault(emptyList())
    }

    suspend fun fetchDownloadLinks(
        context: Context,
        title: String,
        year: String?,
        isTv: Boolean,
        season: Int?,
        episode: Int?,
        preferHindi: Boolean
    ): List<HiCineDownloadLink> = withContext(Dispatchers.IO) {
        runCatching {
            val subjects = searchSubjects(context, title)
            val subject = matchSubjects(subjects, title, year, isTv, preferHindi).firstOrNull()
                ?: return@withContext emptyList()
            val out = mutableListOf<HiCineDownloadLink>()
            val items = resourceItems(context, subject.id, season ?: 0, episode ?: 0)
            for (item in items) {
                val usable = usableResourceItem(context, subject.id, item, season ?: 0, episode ?: 0)
                    ?: continue
                resourceItemToLink(usable, subject, season ?: 0, episode ?: 0)?.let { out.add(it) }
            }
            // Detector links carry signed MP4s for movies whose resource
            // listing only holds placeholder clips.
            for (item in detectorItems(context, subject, season ?: 0, episode ?: 0)) {
                resourceItemToLink(item, subject, season ?: 0, episode ?: 0)?.let { out.add(it) }
            }
            out.distinctBy { it.workerUrl.substringBefore('?') }
        }.onFailure { Log.w(TAG, "fetchDownloadLinks failed: ${it.message}") }
            .getOrDefault(emptyList())
    }

    suspend fun fetchCaptions(
        context: Context,
        title: String,
        year: String?,
        isTv: Boolean,
        season: Int?,
        episode: Int?
    ): List<NxShaExtractor.Subtitle> = withContext(Dispatchers.IO) {
        runCatching {
            val subjects = searchSubjects(context, title)
            val subject = matchSubjects(subjects, title, year, isTv, preferHindi = true).firstOrNull()
                ?: return@withContext emptyList()
            val streams = playInfoStreams(context, subject, season ?: 0, episode ?: 0)
            val resourceId = streams.firstOrNull()?.resourceId ?: return@withContext emptyList()
            val path = "/wefeed-mobile-bff/subject-api/get-ext-captions?subjectId=${subject.id}&resourceId=$resourceId"
            val payload = request(context, "GET", path, null) ?: return@withContext emptyList()
            parseCaptions(payload)
        }.getOrDefault(emptyList())
    }

    // ------------------------------------------------------------- matching

    private fun matchSubjects(
        subjects: List<Subject>,
        title: String,
        year: String?,
        isTv: Boolean,
        preferHindi: Boolean
    ): List<Subject> {
        val wantTokens = titleTokens(cleanTitle(title))
        if (wantTokens.isEmpty()) return emptyList()
        val scored = subjects.mapNotNull { s ->
            if (s.isSeries != isTv) return@mapNotNull null
            val haveTokens = titleTokens(cleanTitle(s.title))
            if (haveTokens.isEmpty()) return@mapNotNull null
            val overlap = wantTokens.intersect(haveTokens).size
            if (overlap == 0) return@mapNotNull null
            val ratio = overlap.toDouble() / maxOf(wantTokens.size, haveTokens.size)
            if (ratio < 0.5) return@mapNotNull null
            var score = ratio * 100
            if (year != null && s.year == year) score += 25
            if (year != null && s.year != null && s.year != year) score -= 40
            val langTag = languageTagOf(s)
            if (preferHindi && langTag == "Hindi") score += 30
            if (preferHindi && langTag != null && langTag != "Hindi" && langTag != "English") score -= 10
            s to score
        }.sortedByDescending { it.second }
        return scored.map { it.first }
    }

    private fun languageTagOf(s: Subject): String? {
        val hay = (s.title + " " + (s.audios ?: "")).lowercase(Locale.ROOT)
        return when {
            "hindi" in hay -> "Hindi"
            "tamil" in hay -> "Tamil"
            "telugu" in hay -> "Telugu"
            "kannada" in hay -> "Kannada"
            "malayalam" in hay -> "Malayalam"
            "bengali" in hay -> "Bengali"
            "english" in hay -> "English"
            else -> null
        }
    }

    private fun cleanTitle(raw: String): String {
        var t = raw.trim()
        while (t.startsWith("[")) {
            val close = t.indexOf(']')
            if (close < 0) break
            val rest = t.substring(close + 1).trim()
            if (rest.isEmpty()) break
            t = rest
        }
        val bracket = t.indexOf('[')
        if (bracket > 0) t = t.substring(0, bracket).trim()
        val paren = t.indexOf('(')
        if (paren > 0) {
            val inside = t.substring(paren + 1).substringBefore(')').trim()
            val isYear = inside.length == 4 && inside.all { it.isDigit() }
            if (!isYear) t = t.substring(0, paren).trim()
        }
        val dash = t.lastIndexOf(" - ")
        if (dash > 0) {
            val suffix = t.substring(dash + 3).lowercase(Locale.ROOT)
            val langs = listOf(
                "hindi", "tamil", "telugu", "kannada", "malayalam", "bengali",
                "marathi", "punjabi", "urdu", "english", "spanish", "french"
            )
            if (langs.any { it in suffix }) t = t.substring(0, dash).trim()
        }
        return t
    }

    private fun titleTokens(title: String): Set<String> =
        title.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length > 1 }
            .toSet()

    // --------------------------------------------------------------- search

    private suspend fun searchSubjects(context: Context, query: String): List<Subject> {
        val payload = JSONObject()
            .put("keyword", query)
            .put("page", 1)
            .put("perPage", 15)
            .put("subjectType", 0)
        val resp = request(context, "POST", "/wefeed-mobile-bff/subject-api/search/v2", payload.toString())
            ?: return emptyList()
        val data = resp.optJSONObject("data") ?: resp
        val subjectsArr: JSONArray? =
            data.optJSONArray("results")?.optJSONObject(0)?.optJSONArray("subjects")
                ?: data.optJSONArray("list")
                ?: resp.optJSONArray("results")?.optJSONObject(0)?.optJSONArray("subjects")
        if (subjectsArr == null) return emptyList()
        val out = mutableListOf<Subject>()
        for (i in 0 until subjectsArr.length()) {
            val s = subjectsArr.optJSONObject(i) ?: continue
            val id = s.optString("subjectId").ifBlank { s.optString("id") }
            if (id.isBlank()) continue
            val stype = s.optInt("subjectType", s.optInt("stype", 1))
            val yearRaw = s.optString("releaseDate").ifBlank { s.optString("year") }
            out.add(
                Subject(
                    id = id,
                    title = s.optString("title").ifBlank { s.optString("name", "Unknown") },
                    isSeries = stype == 2,
                    year = Regex("(19|20)\\d{2}").find(yearRaw)?.value,
                    audios = s.optString("audios").ifBlank { null }
                )
            )
        }
        return out
    }

    // -------------------------------------------------------------- streams

    private suspend fun playInfoStreams(
        context: Context,
        subject: Subject,
        season: Int,
        episode: Int
    ): List<MbStream> {
        val path = if (season == 0 && episode == 0) {
            "/wefeed-mobile-bff/subject-api/play-info/v2?subjectId=${subject.id}"
        } else {
            "/wefeed-mobile-bff/subject-api/play-info/v2?subjectId=${subject.id}&se=$season&ep=$episode"
        }
        val resp = request(context, "GET", path, null) ?: return emptyList()
        val data = resp.optJSONObject("data") ?: resp
        val streams = data.optJSONArray("streams") ?: return emptyList()
        val language = languageTagOf(subject) ?: "English"
        val out = mutableListOf<MbStream>()
        for (i in 0 until streams.length()) {
            val st = streams.optJSONObject(i) ?: continue
            val signCookie = st.optString("signCookie")
            val streamUrl = st.optString("url")
            val manifest = resolveDashManifest(signCookie)
            val playable = manifest ?: streamUrl.takeIf {
                it.startsWith("http") && !isDeprecationNotice(it)
            } ?: continue
            val isDash = manifest != null || playable.contains(".mpd", ignoreCase = true)
            val headers = mutableMapOf(
                "Referer" to STREAM_REFERER,
                "User-Agent" to deviceProfile.userAgent
            )
            if (signCookie.isNotBlank()) {
                headers["Cookie"] = signCookie.trimEnd(';').split(';')
                    .map { it.trim() }.filter { it.isNotEmpty() }.joinToString("; ")
            }
            val resolutions = (st.optString("resolutions").ifBlank {
                data.optString("displayResolutions", "1080,720,480")
            }).split(',').mapNotNull { it.trim().toIntOrNull() }
                .distinct().sortedDescending()
            val sizeBytes = st.optLong("size", 0L).takeIf { it > 0 }
            val resourceId = st.optString("id").ifBlank { null }
            val resList = if (resolutions.isEmpty()) listOf(1080) else resolutions
            // DASH carries every rendition in one manifest: one source with
            // adaptive quality. Direct files get one source per resolution.
            if (isDash) {
                out.add(
                    MbStream(
                        url = playable,
                        isDash = true,
                        quality = "${resList.first()}p",
                        language = language,
                        headers = headers,
                        sizeBytes = sizeBytes,
                        resourceId = resourceId
                    )
                )
            } else {
                for (res in resList) {
                    out.add(
                        MbStream(
                            url = playable,
                            isDash = false,
                            quality = "${res}p",
                            language = language,
                            headers = headers,
                            sizeBytes = sizeBytes,
                            resourceId = resourceId
                        )
                    )
                }
            }
        }
        return out
    }

    private suspend fun resourceItems(
        context: Context,
        subjectId: String,
        season: Int,
        episode: Int
    ): List<JSONObject> {
        // Episodes use resource/v2 scoped to the exact episode; movies use
        // the plain resource listing (upstream episode_resource_path).
        val path = if (season == 0 && episode == 0) {
            "/wefeed-mobile-bff/subject-api/resource?subjectId=$subjectId&page=1&perPage=20"
        } else {
            "/wefeed-mobile-bff/subject-api/resource/v2?subjectId=$subjectId&page=1&perPage=20" +
                "&all=0&startPosition=1&endPosition=1&pagerMode=2&resolution=0" +
                "&se=$season&epFrom=$episode&epTo=$episode&isVip=true"
        }
        val resp = request(context, "GET", path, null) ?: return emptyList()
        val data = resp.optJSONObject("data") ?: resp
        val list = data.optJSONArray("list") ?: return emptyList()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
    }

    // ------------------------------------------- detector + recovery paths

    private suspend fun detectorItems(
        context: Context,
        subject: Subject,
        season: Int,
        episode: Int
    ): List<JSONObject> {
        val resp = request(
            context, "GET",
            "/wefeed-mobile-bff/subject-api/get?subjectId=${subject.id}", null
        ) ?: return emptyList()
        val data = resp.optJSONObject("data") ?: resp
        val detectors = data.optJSONArray("resourceDetectors") ?: return emptyList()
        val title = data.optString("title")
        val items = mutableListOf<JSONObject>()
        for (i in 0 until detectors.length()) {
            val detector = detectors.optJSONObject(i) ?: continue
            val list = detector.optJSONArray("resolutionList")
            if (list != null && list.length() > 0) {
                for (j in 0 until list.length()) {
                    list.optJSONObject(j)?.let { items.add(it) }
                }
                continue
            }
            val downloadUrl = detector.optString("downloadUrl")
            if (!downloadUrl.startsWith("http")) continue
            val item = JSONObject()
                .put("title", title)
                .put("resourceLink", downloadUrl)
                .put("se", 0)
                .put("ep", 0)
            for (key in listOf("codecName", "resourceId", "uploadBy")) {
                if (detector.has(key)) item.put(key, detector.opt(key))
            }
            if (detector.has("firstSize")) item.put("size", detector.opt("firstSize"))
            resolutionFromSourceLink(detector.optString("resourceLink"))?.let {
                item.put("resolution", it)
            }
            items.add(item)
        }
        return items.filter { item ->
            item.optInt("se", 0) == season && item.optInt("ep", 0) == episode
        }
    }

    private fun resolutionFromSourceLink(link: String): Int? {
        val upper = link.uppercase(Locale.ROOT)
        val match = Regex("(\\d{3,4})P").find(upper) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    private suspend fun detectorStreams(
        context: Context,
        subject: Subject,
        season: Int,
        episode: Int
    ): List<MbStream> = detectorItems(context, subject, season, episode)
        .mapNotNull { resourceItemToStream(it, subject) }

    private suspend fun resourceStreams(
        context: Context,
        subject: Subject,
        season: Int,
        episode: Int
    ): List<MbStream> {
        val out = mutableListOf<MbStream>()
        for (item in resourceItems(context, subject.id, season, episode)) {
            val usable = usableResourceItem(context, subject.id, item, season, episode)
                ?: continue
            resourceItemToStream(usable, subject)?.let { out.add(it) }
        }
        return out
    }

    /**
     * Returns the item with a playable link, recovering placeholder
     * (deprecation-notice) links through resource-position/v2 the way
     * upstream does: same resourceId and episode, genuine signed MP4.
     */
    private suspend fun usableResourceItem(
        context: Context,
        subjectId: String,
        item: JSONObject,
        season: Int,
        episode: Int
    ): JSONObject? {
        val se = item.optInt("se", 0)
        val ep = item.optInt("ep", 0)
        if ((season != 0 || episode != 0) && (se != season || ep != episode)) return null
        val url = item.optString("resourceLink").ifBlank { item.optString("url") }
        if (url.startsWith("http") && !isDeprecationNotice(url)) return item
        if (!isDeprecationNotice(url)) return null
        val resourceId = item.optString("resourceId").ifBlank { item.optString("id") }
        if (resourceId.isBlank()) return null
        return recoverResourceItem(context, subjectId, resourceId, url, se, ep)
    }

    private suspend fun recoverResourceItem(
        context: Context,
        subjectId: String,
        resourceId: String,
        failedUrl: String,
        season: Int,
        episode: Int
    ): JSONObject? {
        fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
        val path = "/wefeed-mobile-bff/subject-api/resource-position/v2" +
            "?subjectId=${enc(subjectId)}&resourceId=${enc(resourceId)}" +
            "&failUrl=${enc(failedUrl)}&failCode=404&resourceNum=0&isVip=true"
        val resp = request(context, "GET", path, null) ?: return null
        val data = resp.optJSONObject("data") ?: resp
        val list = data.optJSONArray("list") ?: return null
        for (i in 0 until list.length()) {
            val candidate = list.optJSONObject(i) ?: continue
            val candidateId = candidate.optString("resourceId")
                .ifBlank { candidate.optString("id") }
            if (candidateId != resourceId) continue
            if (candidate.optInt("se", 0) != season || candidate.optInt("ep", 0) != episode) continue
            val url = candidate.optString("resourceLink").ifBlank { candidate.optString("url") }
            if (!url.startsWith("http") || isDeprecationNotice(url)) continue
            return candidate
        }
        return null
    }

    private fun resourceItemToStream(item: JSONObject, subject: Subject): MbStream? {
        val url = item.optString("resourceLink").ifBlank { item.optString("url") }
        if (!url.startsWith("http") || isDeprecationNotice(url)) return null
        val resolution = item.optInt("resolution", 0)
        val quality = when {
            resolution >= 2160 -> "2160p (4K)"
            resolution >= 1440 -> "1440p"
            resolution >= 1080 -> "1080p"
            resolution >= 720 -> "720p"
            resolution >= 480 -> "480p"
            resolution > 0 -> "${resolution}p"
            else -> "1080p"
        }
        return MbStream(
            url = url,
            isDash = false,
            quality = quality,
            language = languageTagOf(subject) ?: "English",
            // Signed direct MP4: no DASH Referer (upstream strips it to
            // avoid CDN 429 throttling).
            headers = mapOf("User-Agent" to deviceProfile.userAgent),
            sizeBytes = item.optLong("size", 0L).takeIf { it > 0 },
            resourceId = item.optString("resourceId").ifBlank { item.optString("id") }
                .ifBlank { null }
        )
    }

    private suspend fun resourceItemToLink(
        item: JSONObject,
        subject: Subject,
        season: Int,
        episode: Int
    ): HiCineDownloadLink? {
        val se = item.optInt("se", 0)
        val ep = item.optInt("ep", 0)
        if ((season != 0 || episode != 0) && (se != season || ep != episode)) return null
        val url = item.optString("resourceLink").ifBlank { item.optString("url") }
        if (!url.startsWith("http") || isDeprecationNotice(url)) return null
        val resolution = item.optInt("resolution", 0)
        val quality = when {
            resolution >= 2160 -> "2160p (4K)"
            resolution >= 1440 -> "1440p"
            resolution >= 1080 -> "1080p"
            resolution >= 720 -> "720p"
            resolution >= 480 -> "480p"
            resolution > 0 -> "${resolution}p"
            else -> "1080p"
        }
        val size = item.optLong("size", 0L)
        val sizeLabel = when {
            size >= 1_073_741_824L -> String.format(Locale.US, "%.1fGB", size / 1_073_741_824.0)
            size > 0 -> String.format(Locale.US, "%.0fMB", size / 1_048_576.0)
            else -> ""
        }
        val language = languageTagOf(subject) ?: "English"
        return HiCineDownloadLink(
            workerUrl = url,
            vcloudUrl = item.optString("resourceId").ifBlank { item.optString("id") },
            quality = quality,
            size = sizeLabel,
            description = "${cleanTitle(subject.title)} • MovieBox $quality $language",
            episodeNumber = if (ep > 0) ep else null,
            source = "MovieBox",
            headers = hashMapOf("User-Agent" to deviceProfile.userAgent)
        )
    }

    private fun parseCaptions(payload: JSONObject): List<NxShaExtractor.Subtitle> {
        val data = payload.optJSONObject("data") ?: payload
        // Upstream reads extCaptions; the old captions/list keys never
        // matched, so MovieBox captions always came back empty.
        val arr = data.optJSONArray("extCaptions")
            ?: payload.optJSONArray("extCaptions")
            ?: data.optJSONArray("captions")
            ?: data.optJSONArray("list")
            ?: payload.optJSONArray("captions")
            ?: return emptyList()
        val out = mutableListOf<NxShaExtractor.Subtitle>()
        val seen = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val url = c.optString("url").ifBlank { c.optString("link") }
            if (!url.startsWith("http")) continue
            if (url.contains("aa348f2541d13ffe")) continue
            val size = c.optLong("size", 0L)
            if (size in 1..50) continue
            val lang = c.optString("lan").ifBlank { c.optString("language") }.ifBlank { "en" }
            val label = c.optString("lanName").ifBlank { c.optString("name") }.ifBlank { lang }
            if (label.equals("in", ignoreCase = true) && size <= 100) continue
            if (!seen.add(url)) continue
            out.add(NxShaExtractor.Subtitle(url = url, lang = lang, label = label))
        }
        return out
    }

    // -------------------------------------------------------- DASH manifest

    private fun isDeprecationNotice(url: String): Boolean {
        // Upstream placeholder detection: known notice hashes, /notice.mp4,
        // and macdn "other" clips. The old "deprecat"/"placeholder" wording
        // check missed real notice URLs, so placeholder clips could be
        // offered as playable streams.
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains("1c7de0bd3393702d9191801f15f88f8d") ||
            lower.contains("9a0461bc39da389663bf3dbb17091d3f") ||
            lower.contains("b164fbfb4347792950bdfbfb563d39d9") ||
            lower.contains("/notice.mp4") ||
            (lower.contains("macdn.aoneroom.com") && lower.contains("/other/")) ||
            lower.contains("deprecat")
    }

    private fun toDashMpd(raw: String): String? {
        val base = raw.trimEnd('*').trimEnd('/')
        return if (base.startsWith("http") && base.contains("/dash/")) "$base/index.mpd" else null
    }

    private fun resolveDashManifest(signCookie: String): String? {
        if (signCookie.isBlank()) return null
        for (part in signCookie.split(';')) {
            val trimmed = part.trim()
            val prefixIdx = trimmed.indexOf("urlprefix=")
            if (prefixIdx >= 0) {
                val token = trimmed.substring(prefixIdx + "urlprefix=".length)
                    .substringBefore('&').substringBefore(';')
                val normalized = token.map { c ->
                    when (c) { '-' -> '+'; '_' -> '/'; else -> c }
                }.joinToString("")
                decodeB64(normalized)?.let { bytes ->
                    toDashMpd(String(bytes, Charsets.UTF_8))?.let { return it }
                }
            }
            if (trimmed.startsWith("CloudFront-Policy=")) {
                val raw = trimmed.removePrefix("CloudFront-Policy=").trim()
                val normalized = raw.map { c ->
                    when (c) { '-' -> '+'; '_' -> '='; '~' -> '/'; else -> c }
                }.joinToString("")
                val bytes = decodeB64(normalized) ?: continue
                val json = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: continue
                val resource = json.optJSONArray("Statement")?.optJSONObject(0)?.optString("Resource")
                if (!resource.isNullOrBlank()) {
                    toDashMpd(resource)?.let { return it }
                }
            }
        }
        return null
    }

    private fun decodeB64(s: String): ByteArray? = runCatching {
        val padded = s + "=".repeat((4 - s.length % 4) % 4)
        Base64.decode(padded, Base64.DEFAULT)
    }.getOrNull()

    // -------------------------------------------------------------- session

    private suspend fun ensureSession(context: Context): String? {
        sessionToken?.let { if (System.currentTimeMillis() / 1000 + 60 < sessionExpiresAtSec) return it }
        sessionMutex.withLock {
            sessionToken?.let { if (System.currentTimeMillis() / 1000 + 60 < sessionExpiresAtSec) return it }
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val saved = prefs.getString("token", null)
            val savedExp = prefs.getLong("exp", 0L)
            if (!saved.isNullOrBlank() && System.currentTimeMillis() / 1000 + 60 < savedExp) {
                sessionToken = saved
                sessionExpiresAtSec = savedExp
                return saved
            }
            val resp = requestHosts(context, "POST", "/wefeed-mobile-bff/user-api/visitor-login", "{}", null)
                ?: return null
            val token = resp.optJSONObject("data")?.optString("token")
                ?.ifBlank { null } ?: resp.optString("token").ifBlank { null } ?: return null
            val exp = parseJwtExp(token) ?: (System.currentTimeMillis() / 1000 + 7 * 24 * 3600)
            sessionToken = token
            sessionExpiresAtSec = exp
            prefs.edit().putString("token", token).putLong("exp", exp).apply()
            return token
        }
    }

    private fun invalidateSession(context: Context) {
        sessionToken = null
        sessionExpiresAtSec = 0L
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun parseJwtExp(token: String): Long? {
        val parts = token.split('.')
        if (parts.size < 2) return null
        val payload = decodeB64(parts[1].replace('-', '+').replace('_', '/')) ?: return null
        return runCatching { JSONObject(String(payload, Charsets.UTF_8)).optLong("exp", 0L) }
            .getOrNull()?.takeIf { it > 0 }
    }

    // -------------------------------------------------------------- request

    private suspend fun request(
        context: Context,
        method: String,
        path: String,
        body: String?
    ): JSONObject? {
        val token = ensureSession(context) ?: return null
        val first = requestHosts(context, method, path, body, token)
        if (first != null) return first
        invalidateSession(context)
        val fresh = ensureSession(context) ?: return null
        return requestHosts(context, method, path, body, fresh)
    }

    private suspend fun requestHosts(
        context: Context,
        method: String,
        path: String,
        body: String?,
        token: String?
    ): JSONObject? {
        for (attempt in HOST_POOL.indices) {
            val idx = (activeHostIdx + attempt) % HOST_POOL.size
            val url = HOST_POOL[idx] + path
            val result = executeOnce(method, url, body, token)
            when (result) {
                is CallResult.Success -> {
                    activeHostIdx = idx
                    absorbXUser(context, result.xUser)
                    return result.json
                }
                is CallResult.HttpError -> {
                    if (result.code in RETRY_STATUS) continue
                    return null
                }
                CallResult.NetworkError -> continue
            }
        }
        return null
    }

    private sealed interface CallResult {
        data class Success(val json: JSONObject, val xUser: String?) : CallResult
        data class HttpError(val code: Int) : CallResult
        data object NetworkError : CallResult
    }

    private suspend fun executeOnce(
        method: String,
        url: String,
        body: String?,
        token: String?
    ): CallResult = suspendCancellableCoroutine { cont ->
        val builder = Request.Builder().url(url)
        for ((k, v) in buildSignedHeaders(method, url, body, token)) builder.header(k, v)
        if (method == "POST") {
            builder.post((body ?: "{}").toRequestBody("application/json".toMediaType()))
        } else {
            builder.get()
        }
        val call = DohTunnel.client.newCall(builder.build())
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(CallResult.NetworkError)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (!cont.isActive) return
                    val text = runCatching { it.body?.string() }.getOrNull().orEmpty()
                    if (!it.isSuccessful) {
                        cont.resume(CallResult.HttpError(it.code))
                        return
                    }
                    val json = runCatching { JSONObject(text) }.getOrNull()
                    if (json == null) {
                        cont.resume(CallResult.HttpError(it.code))
                    } else {
                        cont.resume(CallResult.Success(json, it.header("x-user")))
                    }
                }
            }
        })
    }

    private fun absorbXUser(context: Context, xUser: String?) {
        if (xUser.isNullOrBlank()) return
        val json = runCatching { JSONObject(xUser) }.getOrNull() ?: return
        val token = json.optString("token").ifBlank { return }
        val exp = parseJwtExp(token) ?: (System.currentTimeMillis() / 1000 + 7 * 24 * 3600)
        sessionToken = token
        sessionExpiresAtSec = exp
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("token", token).putLong("exp", exp).apply()
    }

    // -------------------------------------------------------------- signing

    private fun buildSignedHeaders(
        method: String,
        url: String,
        body: String?,
        token: String?
    ): Map<String, String> {
        val ts = System.currentTimeMillis()
        val accept = "application/json"
        val contentType = "application/json"
        val clientToken = "$ts,${md5Hex(ts.toString().reversed())}"
        val signature = generateSignature(method, accept, contentType, url, body, ts)
        val buildTag = generateBuildTag(ts)
        val clientInfo = clientInfoWithBuildTag(deviceProfile.clientInfoBase, buildTag)
        val headers = linkedMapOf(
            "User-Agent" to deviceProfile.userAgent,
            "Accept" to accept,
            "Content-Type" to contentType,
            "Connection" to "keep-alive",
            "x-client-token" to clientToken,
            "x-tr-signature" to signature,
            "x-client-build" to buildTag,
            "x-client-info" to clientInfo,
            "x-client-status" to "0",
            "x-forwarded-for" to deviceProfile.spoofedIp
        )
        if (!token.isNullOrBlank()) headers["Authorization"] = "Bearer $token"
        return headers
    }

    private fun generateSignature(
        method: String,
        accept: String,
        contentType: String,
        url: String,
        body: String?,
        ts: Long
    ): String {
        val canonical = buildCanonicalString(method, accept, contentType, url, body, ts)
        val mac = Mac.getInstance("HmacMD5")
        mac.init(SecretKeySpec(SECRET, "HmacMD5"))
        val sig = Base64.encodeToString(mac.doFinal(canonical.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        return "$ts|2|$sig"
    }

    private fun buildCanonicalString(
        method: String,
        accept: String,
        contentType: String,
        url: String,
        body: String?,
        ts: Long
    ): String {
        val parsed = runCatching { java.net.URI(url) }.getOrNull()
        val canonicalUrl = if (parsed != null) {
            val query = sortedQuery(parsed.rawQuery)
            if (query.isEmpty()) parsed.path else "${parsed.path}?$query"
        } else {
            url
        }
        val (bodyHash, bodyLength) = if (body != null) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val truncated = if (bytes.size > 102_400) bytes.copyOf(102_400) else bytes
            md5Hex(truncated) to bytes.size.toString()
        } else {
            "" to ""
        }
        return listOf(
            method.uppercase(Locale.ROOT), accept, contentType, bodyLength,
            ts.toString(), bodyHash, canonicalUrl
        ).joinToString("\n")
    }

    private fun sortedQuery(rawQuery: String?): String {
        if (rawQuery.isNullOrEmpty()) return ""
        val params = sortedMapOf<String, MutableList<String>>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val k = if (eq >= 0) pair.substring(0, eq) else pair
            val v = if (eq >= 0) pair.substring(eq + 1) else ""
            params.getOrPut(k) { mutableListOf() }.add(v)
        }
        return params.entries.flatMap { (k, vs) -> vs.map { "$k=$it" } }.joinToString("&")
    }

    private fun generateBuildTag(tsMs: Long): String {
        val stamp = "${tsMs / 1000}${String.format(Locale.US, "%03d", tsMs % 1000)}000${Random.nextInt(0, 1000)}"
        val hash = md5Hex("$STOCK_CERT_SHA256$BUILD_TAG_SALT$stamp")
        return "$stamp.$hash"
    }

    private fun clientInfoWithBuildTag(base: String, tag: String): String {
        val json = runCatching { JSONObject(base) }.getOrNull() ?: return base
        json.put("X-Client-Build", tag)
        return json.toString()
    }

    private fun md5Hex(text: String): String = md5Hex(text.toByteArray(Charsets.UTF_8))

    private fun md5Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun generateDeviceProfile(): DeviceProfile {
        val androidVersions = listOf(
            "9" to "PQ3A.190605.03081104", "10" to "QP1A.191005.007.A3",
            "11" to "RP1A.200720.011", "12" to "S1B.220414.015", "13" to "TQ2A.230405.003"
        )
        val devices = listOf(
            "23078RKD5C", "2201117TY", "2201117TG", "22101316G",
            "21121210G", "M2012K11AG", "M2007J20CG"
        )
        val versionCodes = listOf(50020117, 50020118, 50020119, 50020120, 50020121)
        val networks = listOf("NETWORK_WIFI", "NETWORK_MOBILE")
        val timezones = listOf("Asia/Kolkata", "Asia/Shanghai", "Asia/Tokyo", "America/New_York", "Europe/London")
        val android = androidVersions.random()
        val device = devices.random()
        val versionCode = versionCodes.random()
        val ua = "com.community.oneroom/$versionCode (Linux; U; Android ${android.first}; en_US; $device; Build/${android.second}; Cronet/135.0.7012.3)"
        val deviceId = (1..32).joinToString("") { "0123456789abcdef".random().toString() }
        val info = JSONObject()
            .put("package_name", "com.community.oneroom")
            .put("version_name", "4.0.01.0813.03")
            .put("version_code", versionCode)
            .put("os", "android")
            .put("os_version", android.first)
            .put("install_ch", "ps")
            .put("device_id", deviceId)
            .put("install_store", "ps")
            .put("gaid", UUID.randomUUID().toString())
            .put("brand", "Redmi")
            .put("model", device)
            .put("system_language", "en")
            .put("net", networks.random())
            .put("region", "US")
            .put("timezone", timezones.random())
            .put("sp_code", "40401")
            .put("X-Play-Mode", "2")
            .toString()
        val prefixes = listOf(
            "103.241", "49.36", "117.195", "106.198", "122.162",
            "157.32", "182.70", "103.58", "27.60", "59.90"
        )
        val ip = "${prefixes.random()}.${Random.nextInt(1, 254)}.${Random.nextInt(1, 254)}"
        return DeviceProfile(ua, info, ip)
    }
}
