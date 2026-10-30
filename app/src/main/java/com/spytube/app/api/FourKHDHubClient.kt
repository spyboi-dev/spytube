package com.spytube.app.api

import android.util.Log
import com.google.gson.JsonParser
import com.spytube.app.models.HiCineDownloadLink
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object FourKHDHubClient {
    private const val TAG = "FourKHDHubClient"
    private const val BASE_URL = "https://4khdhub.one/"

    var lastError: String = ""

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.5")
                .build()
            chain.proceed(request)
        }
        .build()

    suspend fun fetchLinks(
        searchTitle: String,
        tmdbId: String,
        isTv: Boolean,
        season: Int?,
        episode: Int?
    ): List<HiCineDownloadLink> = withContext(Dispatchers.IO) {
        lastError = ""
        val links = mutableListOf<HiCineDownloadLink>()
        try {
            val cleanTitle = searchTitle.replace(Regex("\\(\\d{4}\\)"), "")
                .replace(Regex("[:\\-]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            val query = URLEncoder.encode(cleanTitle, "UTF-8")
            val searchUrl = "${BASE_URL}?s=$query"

            Log.d(TAG, "Searching 4KHDHub: $searchUrl (original: '$searchTitle')")
            val searchResponse = fetchHtml(searchUrl)
            if (searchResponse.isNullOrBlank()) {
                lastError = "Unable to connect to download servers. Please check your internet connection."
                return@withContext emptyList()
            }

            val doc = Jsoup.parse(searchResponse)
            val results = doc.select("a.movie-card")
            if (results.isEmpty()) {
                lastError = "'$searchTitle' is currently not available for download."
                return@withContext emptyList()
            }

            fun normalize(t: String): String {
                return t.lowercase().replace(Regex("[^a-z0-9]"), "").trim()
            }

            val normSearch = normalize(searchTitle)
            var matchUrl: String? = null

            // Helper to check if a search result card is TV series
            fun isCardTv(result: org.jsoup.nodes.Element): Boolean {
                val formats = result.select(".movie-card-format").map { it.text().lowercase() }
                val href = result.attr("href").lowercase()
                return formats.any { it.contains("series") || it.contains("season") } || href.contains("-series-") || href.contains("-season-")
            }

            // 1. Try exact normalized match matching TV format
            for (result in results) {
                val titleElem = result.selectFirst(".movie-card-title")
                val title = titleElem?.text() ?: ""
                val isResultTv = isCardTv(result)

                if (isTv == isResultTv && normalize(title) == normSearch) {
                    matchUrl = result.attr("href")
                    break
                }
            }

            // 2. Try containment match matching TV format
            if (matchUrl == null) {
                for (result in results) {
                    val titleElem = result.selectFirst(".movie-card-title")
                    val title = titleElem?.text() ?: ""
                    val isResultTv = isCardTv(result)

                    val normTitle = normalize(title)
                    if (isTv == isResultTv && (normTitle.contains(normSearch) || normSearch.contains(normTitle))) {
                        matchUrl = result.attr("href")
                        break
                    }
                }
            }

            // 3. Fallback: match title regardless of TV/Movie tag
            if (matchUrl == null) {
                for (result in results) {
                    val titleElem = result.selectFirst(".movie-card-title")
                    val title = titleElem?.text() ?: ""
                    val normTitle = normalize(title)
                    if (normTitle == normSearch || normTitle.contains(normSearch) || normSearch.contains(normTitle)) {
                        matchUrl = result.attr("href")
                        break
                    }
                }
            }

            // 4. Fallback to first result if only 1 result returned
            if (matchUrl == null && results.size == 1) {
                matchUrl = results[0].attr("href")
            }

            if (matchUrl == null) {
                lastError = "'$searchTitle' is currently not available for download."
                Log.d(TAG, lastError)
                return@withContext emptyList()
            }

            if (!matchUrl.startsWith("http")) {
                matchUrl = "https://4khdhub.one$matchUrl"
            }

            Log.d(TAG, "Found match URL on 4KHDHub: $matchUrl")
            val movieHtml = fetchHtml(matchUrl)
            if (movieHtml.isNullOrBlank()) {
                lastError = "Could not load download details."
                return@withContext emptyList()
            }

            val movieDoc = Jsoup.parse(movieHtml)
            val downloadHeaders = movieDoc.select(".download-header")
            if (downloadHeaders.isEmpty()) {
                lastError = "No download releases found for '$searchTitle'."
                return@withContext emptyList()
            }

            data class Candidate(
                val fileId: String,
                val rawTitle: String,
                val quality: String,
                val size: String,
                val description: String,
                val buttonUrl: String
            )

            val candidates = mutableListOf<Candidate>()

            for (header in downloadHeaders) {
                val fileId = header.attr("data-file-id")
                val titleElem = header.selectFirst(".file-title") ?: header.selectFirst(".flex-1.text-left")
                val rawTitle = titleElem?.text() ?: ""

                // For TV Series, filter by requested season
                if (isTv && season != null) {
                    val fullHeaderText = (rawTitle + " " + header.text()).lowercase()
                    val sNum = Regex("s0?(\\d+)").find(fullHeaderText)?.groupValues?.get(1)?.toIntOrNull()
                        ?: Regex("season\\s*(\\d+)").find(fullHeaderText)?.groupValues?.get(1)?.toIntOrNull()
                    if (sNum != null && sNum != season) {
                        continue
                    }
                }

                // Extract quality
                val quality = when {
                    rawTitle.contains("2160p") || rawTitle.contains("4k", ignoreCase = true) -> "4K"
                    rawTitle.contains("1080p") -> "1080p"
                    rawTitle.contains("720p") -> "720p"
                    rawTitle.contains("480p") -> "480p"
                    else -> "HD"
                }

                // Extract size
                var size = ""
                for (badge in header.select(".badge")) {
                    val bText = badge.text().trim()
                    if (bText.contains("GB", ignoreCase = true) || bText.contains("MB", ignoreCase = true)) {
                        size = bText
                        break
                    }
                }

                val badges = header.select(".badge").map { it.text().trim() }
                    .filter { !it.contains("4kHDHub", ignoreCase = true) }
                    .joinToString(" • ")

                val desc = if (badges.isNotBlank()) badges else rawTitle

                val contentDiv = movieDoc.selectFirst("#content-$fileId") ?: continue
                val buttonUrl = contentDiv.select("a[href*='greenmotors'], a[href*='hubcloud'], a[href*='hubdrive']").firstOrNull()?.attr("href")
                    ?: contentDiv.select("a").firstOrNull { it.text().contains("Download", ignoreCase = true) }?.attr("href")

                if (!buttonUrl.isNullOrBlank()) {
                    candidates.add(
                        Candidate(
                            fileId = fileId,
                            rawTitle = rawTitle,
                            quality = quality,
                            size = size,
                            description = desc,
                            buttonUrl = buttonUrl
                        )
                    )
                }
            }

            if (candidates.isEmpty()) {
                lastError = if (isTv && season != null) {
                    "Season $season of '$searchTitle' is not available for download."
                } else {
                    "No download releases found for '$searchTitle'."
                }
                return@withContext emptyList()
            }

            // Pick up to 2 distinct releases per quality for fast parallel resolution
            val selected = candidates.groupBy { it.quality }
                .flatMap { (_, list) -> list.take(2) }

            // Concurrently bypass and resolve all download links
            val deferred = selected.map { cand ->
                async(Dispatchers.IO) {
                    val directUrl = bypassDownloadLink(cand.buttonUrl, matchUrl)
                    if (!directUrl.isNullOrBlank()) {
                        HiCineDownloadLink(
                            workerUrl = directUrl,
                            vcloudUrl = "",
                            quality = cand.quality,
                            size = cand.size.ifBlank { "Direct" },
                            description = cand.description,
                            episodeNumber = episode,
                            source = "4KHDHub"
                        )
                    } else null
                }
            }

            val resolved = deferred.awaitAll().filterNotNull()
            links.addAll(resolved)

            if (links.isEmpty()) {
                lastError = "Could not resolve download links. Please try again."
            }

        } catch (e: Exception) {
            lastError = "Error: ${e.message}"
            Log.e(TAG, "Error fetching from 4KHDHub", e)
        }

        return@withContext links
    }

    private fun rot13(input: String): String {
        val sb = StringBuilder()
        for (c in input) {
            when (c) {
                in 'a'..'z' -> sb.append(((c - 'a' + 13) % 26 + 'a'.code).toChar())
                in 'A'..'Z' -> sb.append(((c - 'A' + 13) % 26 + 'A'.code).toChar())
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun decodeBase64(str: String): ByteArray {
        val clean = str.replace("\n", "").replace("\r", "").trim()
        return try {
            android.util.Base64.decode(clean, android.util.Base64.DEFAULT)
        } catch (_: Throwable) {
            java.util.Base64.getDecoder().decode(clean)
        }
    }

    private fun decodeGreenMotorsToken(token: String): String? {
        return try {
            val s1 = String(decodeBase64(token), Charsets.UTF_8)
            val s2 = String(decodeBase64(s1), Charsets.UTF_8)
            val s3 = rot13(s2)
            val s4 = String(decodeBase64(s3), Charsets.UTF_8)
            val json = JsonParser.parseString(s4).asJsonObject
            val encodedO = json.get("o")?.asString ?: return null
            String(decodeBase64(encodedO), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode greenmotors token", e)
            null
        }
    }

    fun bypassDownloadLink(buttonUrl: String, pageUrl: String): String? {
        try {
            var hubCloudUrl: String? = null
            if (buttonUrl.contains("greenmotors")) {
                val greenmotorsHtml = fetchHtml(buttonUrl, referer = pageUrl) ?: return null
                val tokenMatch = Regex("""s\(\s*['"]o['"]\s*,\s*['"]([^'"]+)['"]""").find(greenmotorsHtml)
                if (tokenMatch != null) {
                    val token = tokenMatch.groupValues[1]
                    hubCloudUrl = decodeGreenMotorsToken(token)
                }
            } else if (buttonUrl.contains("hubcloud") || buttonUrl.contains("hubdrive")) {
                hubCloudUrl = buttonUrl
            }

            if (hubCloudUrl.isNullOrBlank()) {
                Log.d(TAG, "Could not resolve HubCloud URL from $buttonUrl")
                return null
            }

            val hubCloudHtml = fetchHtml(hubCloudUrl, referer = "https://greenmotors.cc/") ?: return null

            val gamerxytMatch = Regex("""href=["'](https://gamerxyt\.com/hubcloud\.php\?[^"']+)["']""").find(hubCloudHtml)
            val gamerxytUrl = gamerxytMatch?.groupValues?.get(1)?.replace("&amp;", "&")

            val finalHtml = if (!gamerxytUrl.isNullOrBlank()) {
                fetchHtml(gamerxytUrl, referer = hubCloudUrl) ?: hubCloudHtml
            } else {
                hubCloudHtml
            }

            fun cleanDirectUrl(u: String): String {
                return u.replace("&amp;", "&").replace(" ", "%20")
            }

            // Extract direct download link
            // 1. Cloudflare R2
            val r2Match = Regex("""href=["'](https://[^"']*\.cloudflarestorage\.com[^"']+)["']""").find(finalHtml)
            if (r2Match != null) {
                return cleanDirectUrl(r2Match.groupValues[1])
            }

            // 2. Google Cloud Storage
            val gcsMatch = Regex("""href=["'](https://storage\.googleapis\.com/[^"']+)["']""").find(finalHtml)
            if (gcsMatch != null) {
                return cleanDirectUrl(gcsMatch.groupValues[1])
            }

            // 3. Cloudflare Workers
            val workersMatch = Regex("""href=["'](https://[^"']*\.workers\.dev/[^"']+)["']""").find(finalHtml)
            if (workersMatch != null) {
                return cleanDirectUrl(workersMatch.groupValues[1])
            }

            // 4. GPDL HubCloud
            val gpdlMatch = Regex("""href=["'](https://gpdl\.hubcloud\.[^/]+/[^"']+)["']""").find(finalHtml)
            if (gpdlMatch != null) {
                return cleanDirectUrl(gpdlMatch.groupValues[1])
            }

            // 5. FuckingFast
            val ffMatch = Regex("""href=["'](https://fuckingfast\.[^/]+/[^"']+)["']""").find(finalHtml)
            if (ffMatch != null) {
                return cleanDirectUrl(ffMatch.groupValues[1])
            }

            // 6. Pyramid
            val pyramidMatch = Regex("""href=["'](https://hub\.pyramid\.surf/[^"']+)["']""").find(finalHtml)
            if (pyramidMatch != null) {
                return cleanDirectUrl(pyramidMatch.groupValues[1])
            }

            // 7. Buzz / Pixeldrain
            val buzzMatch = Regex("""href=["'](https://bzzhr\.co/[^"']+)["']""").find(finalHtml)
            if (buzzMatch != null) {
                return cleanDirectUrl(buzzMatch.groupValues[1])
            }

            val pixelMatch = Regex("""href=["'](https://pixeldrain\.com/[^"']+)["']""").find(finalHtml)
            if (pixelMatch != null) {
                return cleanDirectUrl(pixelMatch.groupValues[1])
            }

            // 8. Any direct button link on gamerxyt/hubcloud containing 'Download'
            val buttonRegex = Regex("""<a[^>]+href=["'](https://[^"']+)["'][^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
            for (m in buttonRegex.findAll(finalHtml)) {
                val href = cleanDirectUrl(m.groupValues[1])
                val btnText = m.groupValues[2].lowercase()
                if (btnText.contains("download") &&
                    !href.contains("snvhost") &&
                    !href.contains("google.com") &&
                    !href.contains("tinyurl") &&
                    !href.contains("t.me") &&
                    !href.contains("hubcloud.ist/drive/admin") &&
                    !href.contains("snvhost.com")
                ) {
                    return href
                }
            }

            // 9. Generic link fallback
            val genericMatch = Regex("""href=["'](https://[^"']+)["']""").findAll(finalHtml)
                .map { cleanDirectUrl(it.groupValues[1]) }
                .firstOrNull { u ->
                    (u.contains("download") || u.contains("token") || u.contains("drive") || u.contains("file")) &&
                    !u.contains("fontawesome") && !u.contains("bootstrap") && !u.contains("google") && !u.contains("t.me") && !u.contains("snvhost")
                }
            if (genericMatch != null) {
                return genericMatch
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error in bypassDownloadLink", e)
        }
        return null
    }

    private fun fetchHtml(url: String, referer: String? = null): String? {
        return try {
            val builder = Request.Builder().url(url).get()
            if (!referer.isNullOrBlank()) {
                builder.header("Referer", referer)
            }
            okHttp.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) null else response.body?.string()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch $url", e)
            null
        }
    }
}
