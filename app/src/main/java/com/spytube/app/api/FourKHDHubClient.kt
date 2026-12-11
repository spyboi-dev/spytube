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

    private val okHttp: OkHttpClient by lazy {
        DohTunnel.client.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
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
    }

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
            if (tmdbId.isNotBlank()) {
                val directLinks = NxShaExtractor.fetchDirectDownloadLinks(tmdbId, isTv, season, episode, searchTitle)
                if (directLinks.isNotEmpty()) {
                    links.addAll(directLinks)
                }
            }

            val cleanTitle = searchTitle.replace(Regex("\\(\\d{4}\\)"), "")
                .replace(Regex("[:\\-]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            val query = URLEncoder.encode(cleanTitle, "UTF-8")
            var searchUrl = "${BASE_URL}?s=$query"

            Log.d(TAG, "Searching 4KHDHub: $searchUrl (original: '$searchTitle')")
            var searchResponse = fetchHtml(searchUrl)

            // If empty search response or 0 results, try subtitle or main title fallback
            var doc = if (!searchResponse.isNullOrBlank()) Jsoup.parse(searchResponse) else null
            var results = doc?.select("a.movie-card") ?: emptyList()

            if (results.isEmpty() && (searchTitle.contains(":") || searchTitle.contains("-"))) {
                val subTitle = searchTitle.substringAfter(":").substringAfter("-").replace(Regex("\\(\\d{4}\\)"), "").trim()
                if (subTitle.length > 2) {
                    val subQuery = URLEncoder.encode(subTitle, "UTF-8")
                    val subSearchUrl = "${BASE_URL}?s=$subQuery"
                    val subResp = fetchHtml(subSearchUrl)
                    if (!subResp.isNullOrBlank()) {
                        val subDoc = Jsoup.parse(subResp)
                        val subResults = subDoc.select("a.movie-card")
                        if (subResults.isNotEmpty()) {
                            results = subResults
                            doc = subDoc
                        }
                    }
                }
                if (results.isEmpty()) {
                    val mainTitle = searchTitle.substringBefore(":").substringBefore("-").replace(Regex("\\(\\d{4}\\)"), "").trim()
                    if (mainTitle.length > 2) {
                        val mainQuery = URLEncoder.encode(mainTitle, "UTF-8")
                        val mainSearchUrl = "${BASE_URL}?s=$mainQuery"
                        val mainResp = fetchHtml(mainSearchUrl)
                        if (!mainResp.isNullOrBlank()) {
                            val mainDoc = Jsoup.parse(mainResp)
                            val mainResults = mainDoc.select("a.movie-card")
                            if (mainResults.isNotEmpty()) {
                                results = mainResults
                                doc = mainDoc
                            }
                        }
                    }
                }
            }

            if (results.isEmpty()) {
                if (links.isNotEmpty()) {
                    return@withContext links.sortedWith(compareByDescending { parseQualityRank(it.quality) })
                }
                lastError = "'$searchTitle' is currently not available for download."
                return@withContext emptyList()
            }

            // Tokenize the ORIGINAL titles (split on non-alphanumerics before
            // any joining): joining first would collapse every title into one
            // token and make word overlap meaningless. Stopwords and release
            // years carry no identity and are dropped from both sides.
            val stopwords = setOf("the", "a", "an", "of", "and", "in", "on", "to")
            fun tokenize(t: String): List<String> =
                t.lowercase()
                    .split(Regex("[^a-z0-9]+"))
                    .filter { it.length > 1 && it !in stopwords && !it.matches(Regex("(19|20)\\d{2}")) }

            val searchTokens = tokenize(searchTitle)
            val searchTokenSet = searchTokens.toSet()
            var matchUrl: String? = null

            // Helper to check if a search result card is TV series
            fun isCardTv(result: org.jsoup.nodes.Element): Boolean {
                val formats = result.select(".movie-card-format").map { it.text().lowercase() }
                val href = result.attr("href").lowercase()
                return formats.any { it.contains("series") || it.contains("season") } || href.contains("-series-") || href.contains("-season-")
            }

            fun cardTokens(result: org.jsoup.nodes.Element): List<String> =
                tokenize(result.selectFirst(".movie-card-title")?.text() ?: "")

            if (searchTokens.isNotEmpty()) {
                // 1. Exact token-sequence match with matching TV format
                for (result in results) {
                    if (isTv == isCardTv(result) && cardTokens(result) == searchTokens) {
                        matchUrl = result.attr("href")
                        break
                    }
                }

                // 2. Token containment either way, still requiring at least
                //    half of the search tokens to be present on the card
                if (matchUrl == null) {
                    for (result in results) {
                        val tokens = cardTokens(result)
                        if (tokens.isEmpty() || isTv != isCardTv(result)) continue
                        val tokenSet = tokens.toSet()
                        val overlap = searchTokenSet.count { it in tokenSet }
                        val contained = tokenSet.containsAll(searchTokenSet) || searchTokenSet.containsAll(tokenSet)
                        if (contained && overlap >= 1 && overlap.toDouble() / searchTokenSet.size >= 0.5) {
                            matchUrl = result.attr("href")
                            break
                        }
                    }
                }

                // 3. Best real token overlap: >= 1 shared token AND >= 50% of
                //    search tokens. Type match and 4K format only break ties.
                if (matchUrl == null) {
                    var bestCard: org.jsoup.nodes.Element? = null
                    var bestRatio = 0.0
                    var bestOverlap = 0
                    var bestTypeMatch = false
                    var bestIs4k = false
                    for (result in results) {
                        val tokenSet = cardTokens(result).toSet()
                        if (tokenSet.isEmpty()) continue
                        val overlap = searchTokenSet.count { it in tokenSet }
                        if (overlap < 1) continue
                        val ratio = overlap.toDouble() / searchTokenSet.size
                        if (ratio < 0.5) continue
                        val typeMatch = isTv == isCardTv(result)
                        val formats = result.select(".movie-card-format").map { it.text().lowercase() }
                        val is4k = formats.any { it.contains("2160") || it.contains("4k") }
                        val better = when {
                            ratio != bestRatio -> ratio > bestRatio
                            overlap != bestOverlap -> overlap > bestOverlap
                            typeMatch != bestTypeMatch -> typeMatch
                            else -> is4k && !bestIs4k
                        }
                        if (better) {
                            bestCard = result
                            bestRatio = ratio
                            bestOverlap = overlap
                            bestTypeMatch = typeMatch
                            bestIs4k = is4k
                        }
                    }
                    if (bestCard != null) {
                        matchUrl = bestCard.attr("href")
                    }
                }

                // 4. Single result: accept only under the same overlap rule
                if (matchUrl == null && results.size == 1) {
                    val tokenSet = cardTokens(results[0]).toSet()
                    val overlap = searchTokenSet.count { it in tokenSet }
                    if (overlap >= 1 && overlap.toDouble() / searchTokenSet.size >= 0.5) {
                        matchUrl = results[0].attr("href")
                    }
                }
            }

            if (matchUrl == null) {
                if (links.isNotEmpty()) {
                    return@withContext links.sortedWith(compareByDescending { parseQualityRank(it.quality) })
                }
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
                if (links.isNotEmpty()) return@withContext links
                lastError = "Could not load download details."
                return@withContext emptyList()
            }

            val movieDoc = Jsoup.parse(movieHtml)
            val downloadHeaders = movieDoc.select(".download-header")
            if (downloadHeaders.isEmpty()) {
                if (links.isNotEmpty()) return@withContext links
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

                val contentDiv = movieDoc.selectFirst("#content-$fileId") ?: continue
                val buttonUrl = contentDiv.select("a[href*='greenmotors'], a[href*='hubcloud'], a[href*='hubdrive']").firstOrNull()?.attr("href")
                    ?: contentDiv.select("a").firstOrNull { it.text().contains("Download", ignoreCase = true) }?.attr("href")

                if (buttonUrl.isNullOrBlank()) continue

                // Extract quality, size, format, and language matching the web app (including contentDiv details)
                val pageContext = (movieDoc.title() + " " + (movieDoc.selectFirst("h1")?.text() ?: "")).replace(Regex("""4k[\-_]?hdhub""", RegexOption.IGNORE_CASE), "")
                val fullHeaderText = (rawTitle + " " + header.text() + " " + contentDiv.text() + " " + pageContext).replace(Regex("""4k[\-_]?hdhub""", RegexOption.IGNORE_CASE), "")
                if (PlaybackSourcePolicy.isUnplayablePackOrProxy(buttonUrl, fullHeaderText, isTvEpisode = isTv && episode != null)) {
                    Log.d(TAG, "Skipping season pack/archive candidate for episode=$episode: $rawTitle")
                    continue
                }
                val info = NxShaExtractor.parseDownloadInfo(fullHeaderText)
                val quality = info.quality
                val size = info.size
                val desc = info.format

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

            if (candidates.isEmpty()) {
                if (links.isNotEmpty()) return@withContext links
                lastError = if (isTv && season != null) {
                    "Season $season of '$searchTitle' is not available for download."
                } else {
                    "No download releases found for '$searchTitle'."
                }
                return@withContext emptyList()
            }

            // Pick all distinct releases per quality without artificial limits
            val selected = candidates.groupBy { it.quality }
                .flatMap { (_, list) -> list }

            // Concurrently bypass and resolve direct media URLs; skip unresolved HTML/pack pages
            val deferred = selected.map { cand ->
                async(Dispatchers.IO) {
                    val directUrl = bypassDownloadLink(cand.buttonUrl, matchUrl)
                    if (directUrl.isNullOrBlank()) {
                        Log.d(TAG, "Dropping unresolved 4KHDHub candidate (${cand.quality} ${cand.size}): ${cand.buttonUrl}")
                        return@async null
                    }
                    if (PlaybackSourcePolicy.isUnplayablePackOrProxy(directUrl, cand.rawTitle, isTvEpisode = isTv && episode != null)) {
                        return@async null
                    }
                    HiCineDownloadLink(
                        workerUrl = directUrl,
                        vcloudUrl = "",
                        quality = cand.quality,
                        size = cand.size.ifBlank { "Direct" },
                        description = cand.description,
                        episodeNumber = episode,
                        source = "4KHDHub"
                    )
                }
            }

            val resolved = deferred.awaitAll().filterNotNull()
            links.addAll(resolved)

            val uniqueLinks = links.distinctBy {
                if (it.size.contains("GB") || it.size.contains("MB")) "${it.quality}-${it.size}" else it.workerUrl
            }.sortedWith(compareByDescending { parseQualityRank(it.quality) })

            if (uniqueLinks.isNotEmpty()) {
                return@withContext uniqueLinks
            }

            if (links.isEmpty()) {
                lastError = "Could not resolve download links. Please try again."
            }

        } catch (e: Exception) {
            lastError = "Error: ${e.message}"
            Log.e(TAG, "Error fetching from 4KHDHub", e)
        }

        return@withContext links.sortedWith(compareByDescending { parseQualityRank(it.quality) })
    }

    fun parseQualityRank(q: String): Int {
        val qLower = q.lowercase()
        return when {
            qLower.contains("4k") || qLower.contains("2160") -> 2160
            qLower.contains("1440") || qLower.contains("2k") -> 1440
            qLower.contains("1080") -> 1080
            qLower.contains("720") -> 720
            qLower.contains("480") -> 480
            qLower.contains("360") -> 360
            else -> 0
        }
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

            var hubCloudHtml = fetchHtml(hubCloudUrl, referer = "https://greenmotors.cc/")
            if (hubCloudHtml == null && hubCloudUrl.contains("hubcloud.pw")) {
                for (mirror in listOf("hubcloud.ist", "hubcloud.one", "hubcloud.foo", "hubcloud.club", "hubcloud.co")) {
                    val mirrorUrl = hubCloudUrl.replace("hubcloud.pw", mirror)
                    hubCloudHtml = fetchHtml(mirrorUrl, referer = "https://greenmotors.cc/")
                    if (hubCloudHtml != null) break
                }
            }
            if (hubCloudHtml == null) return null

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
