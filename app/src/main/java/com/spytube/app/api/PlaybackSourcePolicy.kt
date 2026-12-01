package com.spytube.app.api

import java.net.URI
import java.util.Locale

/**
 * Pure playback source selection, sanitization, and retry policy matching the webapp's 4K handling:
 * - Bounded-range detection for proxy hosts that reject open-ended requests with HTTP 403
 * - Referer/Origin stripping for direct cloud/worker storage origins
 * - Direct-stream ranking prioritizing fast cloud edges and non-REMUX SDR/HDR10 over DoVi REMUX
 * - Strict no-downgrade fallback cycling across untried 4K / explicit-resolution candidates
 */
object PlaybackSourcePolicy {

    private val SIZE_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(GB|MB)""", RegexOption.IGNORE_CASE)
    private val REMUX_REGEX = Regex("""\bremux\b""", RegexOption.IGNORE_CASE)
    private val DOVI_REGEX = Regex("""\b(?:dovi|dolby[\s._-]*vision|dvhe|dvh1)\b""", RegexOption.IGNORE_CASE)
    private val NUM_QUALITY_REGEX = Regex("""(\d{3,4})p?""")
    private val SEASON_MARKER_REGEX = Regex("""\b(?:s0?\d+|season\s*\d+|complete\s*season|full\s*season|season\s*pack)\b""", RegexOption.IGNORE_CASE)
    private val EPISODE_MARKER_REGEX = Regex("""\b(?:s0?\d+e0?\d+|e0?\d+|ep\.?\s*0?\d+|episode\s*0?\d+)\b""", RegexOption.IGNORE_CASE)
    private val ARCHIVE_EXT_REGEX = Regex("""\.(?:zip|rar|7z|tar)(?:$|[?#&])""", RegexOption.IGNORE_CASE)

    private const val MB_PER_GB = 1024.0

    /**
     * Escapes literal unsafe path/query characters (spaces, square brackets, braces, pipes)
     * without double-encoding existing `%XX` escape sequences.
     */
    fun sanitizeStreamUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return trimmed

        val fragIdx = trimmed.indexOf('#')
        val withoutFrag = if (fragIdx >= 0) trimmed.substring(0, fragIdx) else trimmed
        val fragment = if (fragIdx >= 0) trimmed.substring(fragIdx) else ""

        val queryIdx = withoutFrag.indexOf('?')
        val base = if (queryIdx >= 0) withoutFrag.substring(0, queryIdx) else withoutFrag
        val query = if (queryIdx >= 0) withoutFrag.substring(queryIdx) else ""

        val encodedBase = encodeUnsafeChars(base)
        val encodedQuery = if (query.isNotEmpty()) encodeUnsafeChars(query) else ""
        return encodedBase + encodedQuery + fragment
    }

    private fun encodeUnsafeChars(input: String): String {
        val sb = StringBuilder(input.length + 16)
        for (ch in input) {
            when (ch) {
                ' ' -> sb.append("%20")
                '[' -> sb.append("%5B")
                ']' -> sb.append("%5D")
                '{' -> sb.append("%7B")
                '}' -> sb.append("%7D")
                '|' -> sb.append("%7C")
                '"' -> sb.append("%22")
                '<' -> sb.append("%3C")
                '>' -> sb.append("%3E")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * If [url] is a wrapper of the form `https://spytube.in/api/stream-proxy?url=<X>` (or the
     * relative `/api/stream-proxy?url=<X>`) and X is a plain video file on direct cloud storage
     * (signed R2 / GCS URL, no Referer needed, not HLS), returns X so the player talks to storage
     * directly. This skips the proxy round trip (the server would only answer with a 302 to X) and
     * keeps playback off the proxy's per-IP rate limit.
     *
     * Everything else is returned unchanged: HLS playlists (the proxy rewrites their segment URLs),
     * `cors=1` / `resolve=1` wrappers, hosts that need special headers, and landing pages the proxy
     * has to resolve (hubcloud / greenmotors / drive).
     */
    fun unwrapStreamProxyUrl(url: String): String {
        val trimmed = url.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        val marker = "/api/stream-proxy?"
        val idx = lower.indexOf(marker)
        if (idx < 0) return url
        val prefix = trimmed.substring(0, idx)
        if (prefix.isNotEmpty() && !prefix.lowercase(Locale.ROOT).let { it == "https://spytube.in" || it == "https://www.spytube.in" }) {
            return url
        }
        val params = trimmed.substring(idx + marker.length).substringBefore('#')
            .split('&')
            .mapNotNull { kv ->
                val i = kv.indexOf('=')
                if (i <= 0) null else kv.substring(0, i) to kv.substring(i + 1)
            }
            .toMap()
        if (params.containsKey("cors") || params.containsKey("resolve")) return url
        val target = try {
            java.net.URLDecoder.decode(params["url"] ?: return url, "UTF-8")
        } catch (_: Exception) {
            return url
        }
        val lt = target.lowercase(Locale.ROOT)
        if (!(lt.startsWith("https://") || lt.startsWith("http://"))) return url
        if (!isDirectCloudOrigin(lt) || isM3u8Url(lt)) return url
        return target
    }

    fun isDirectCloudOrigin(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains("cloudflarestorage.com") ||
            lower.contains(".r2.dev") ||
            lower.contains("storage.googleapis.com") ||
            lower.contains("video-downloads.googleusercontent.com")
    }

    fun shouldStripRefererAndOrigin(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return isDirectCloudOrigin(lower) ||
            (lower.contains(".workers.dev") && !lower.contains("catflix.nxstreamhub.workers.dev")) ||
            lower.contains("streamflixserver.site")
    }

    /**
     * Cloudflare Workers Google Drive proxies return HTTP 403 (`downloadQuotaExceeded`) on
     * unbounded GET or open-ended `Range: bytes=0-`, but succeed with HTTP 206 on bounded ranges.
     */
    fun requiresBoundedRange(url: String, isHls: Boolean = false): Boolean {
        if (isHls) return false
        val lower = url.lowercase(Locale.ROOT)
        if (lower.contains(".m3u8") || lower.contains("catflix.nxstreamhub.workers.dev")) {
            return false
        }
        return lower.contains(".workers.dev") ||
            lower.contains("hubcloud") ||
            lower.contains("gpdl.") ||
            lower.contains("fsl.")
    }

    fun isM3u8Url(url: String): Boolean = url.lowercase(Locale.ROOT).contains(".m3u8")

    fun rankQuality(quality: String): Int {
        val lower = quality.lowercase(Locale.ROOT)
        return when {
            lower.contains("2160") || lower.contains("4k") || lower.contains("uhd") -> 2160
            lower.contains("1440") || lower.contains("2k") -> 1440
            lower.contains("1080") || lower.contains("fhd") -> 1080
            lower.contains("720") || (lower.contains("hd") && !lower.contains("fhd") && !lower.contains("hdhub")) -> 720
            lower.contains("480") || lower.contains("sd") -> 480
            lower.contains("360") -> 360
            else -> NUM_QUALITY_REGEX.find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }
    }

    fun parseSizeMB(label: String): Double {
        val m = SIZE_REGEX.find(label) ?: return 0.0
        val value = m.groupValues[1].toDoubleOrNull() ?: 0.0
        return if (m.groupValues[2].equals("GB", ignoreCase = true)) value * MB_PER_GB else value
    }

    fun extractSizeToken(label: String): String? {
        val m = SIZE_REGEX.find(label) ?: return null
        return m.groupValues[0].uppercase(Locale.ROOT).replace(Regex("""\s+"""), " ").trim()
    }

    fun isRemuxSource(source: NxShaExtractor.StreamSource): Boolean {
        val hay = "${source.quality} ${source.rawLabel}"
        return REMUX_REGEX.containsMatchIn(hay)
    }

    fun isDolbyVisionSource(source: NxShaExtractor.StreamSource): Boolean {
        val hay = "${source.quality} ${source.rawLabel}"
        return DOVI_REGEX.containsMatchIn(hay)
    }

    fun is4kQualityLabel(label: String?): Boolean {
        if (label.isNullOrBlank()) return false
        val lower = label.lowercase(Locale.ROOT)
        return lower.contains("2160") || lower.contains("4k") || lower.contains("uhd")
    }

    fun is4kSource(source: NxShaExtractor.StreamSource?): Boolean {
        if (source == null) return false
        return is4kQualityLabel(source.quality) || is4kQualityLabel(source.rawLabel)
    }

    /**
     * Filters out non-streamable archives (`.zip`/`.rar`), unresolved redirector pages wrapped in
     * `stream-proxy`, and un-split full-season packs when playing a single TV episode.
     */
    fun isUnplayablePackOrProxy(
        url: String,
        labelText: String = "",
        isTvEpisode: Boolean = false
    ): Boolean {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return true
        val lowerUrl = cleanUrl.lowercase(Locale.ROOT)
        if (ARCHIVE_EXT_REGEX.containsMatchIn(lowerUrl)) return true
        if (lowerUrl.contains("/api/stream-proxy") &&
            (lowerUrl.contains("greenmotors") || lowerUrl.contains("hubdrive"))
        ) {
            return true
        }
        val combined = "$labelText $cleanUrl"
        if (ARCHIVE_EXT_REGEX.containsMatchIn(combined)) return true
        if (isTvEpisode) {
            val hasEpisode = EPISODE_MARKER_REGEX.containsMatchIn(combined)
            val hasSeason = SEASON_MARKER_REGEX.containsMatchIn(combined)
            val sizeMb = parseSizeMB(combined)
            if (!hasEpisode && (hasSeason || combined.contains("pack", ignoreCase = true) || sizeMb > 35.0 * MB_PER_GB)) {
                return true
            }
        }
        return false
    }

    fun matchesExplicitQualityOption(
        option: String,
        source: NxShaExtractor.StreamSource
    ): Boolean {
        if (option.equals("Auto", ignoreCase = true) || option.startsWith("Auto", ignoreCase = true)) {
            return false
        }
        if (source.quality.equals(option, ignoreCase = true)) return true
        val targetRank = rankQuality(option)
        if (targetRank <= 0 || rankQuality(source.quality) != targetRank) return false

        val optSize = extractSizeToken(option)
        if (optSize != null) {
            return extractSizeToken(source.quality).equals(optSize, ignoreCase = true)
        }
        if (option.contains("Direct", ignoreCase = true)) {
            return !source.isHls
        }
        return true
    }

    val directSourceComparator: Comparator<NxShaExtractor.StreamSource> = Comparator { a, b ->
        // 1. Direct cloud storage edges first (fastest, reliable HTTP 200/206)
        val cloudDiff = (if (isDirectCloudOrigin(b.url)) 1 else 0) - (if (isDirectCloudOrigin(a.url)) 1 else 0)
        if (cloudDiff != 0) return@Comparator cloudDiff

        // 2. Non-REMUX before REMUX (avoids massive multi-layer/DoVi remux bottlenecks)
        val remuxDiff = (if (isRemuxSource(a)) 1 else 0) - (if (isRemuxSource(b)) 1 else 0)
        if (remuxDiff != 0) return@Comparator remuxDiff

        // 3. SDR / HDR10 HEVC before Dolby Vision (avoids codec incompatibility on mid-tier hardware)
        val doviDiff = (if (isDolbyVisionSource(a)) 1 else 0) - (if (isDolbyVisionSource(b)) 1 else 0)
        if (doviDiff != 0) return@Comparator doviDiff

        // 4. Higher resolution descending
        val rankDiff = rankQuality(b.quality) - rankQuality(a.quality)
        if (rankDiff != 0) return@Comparator rankDiff

        // 5. Larger file size descending
        parseSizeMB(b.quality).compareTo(parseSizeMB(a.quality))
    }

    /**
     * Merges and deduplicates stream sources by URL, retaining richer metadata (e.g. size label and
     * raw release name from 4KHDHub) when multiple extractors discover the same mirror URL.
     */
    fun mergeAndDeduplicateSources(sources: List<NxShaExtractor.StreamSource>): List<NxShaExtractor.StreamSource> {
        val byUrl = LinkedHashMap<String, NxShaExtractor.StreamSource>()
        for (src in sources) {
            val cleanUrl = src.url.trim()
            if (cleanUrl.isEmpty()) continue
            if (isUnplayablePackOrProxy(cleanUrl, "${src.quality} ${src.rawLabel}")) continue
            val normalized = if (cleanUrl == src.url) src else src.copy(url = cleanUrl)
            val existing = byUrl[cleanUrl]
            if (existing == null || metadataRichness(normalized) > metadataRichness(existing)) {
                byUrl[cleanUrl] = normalized
            }
        }
        return byUrl.values.toList()
    }

    private fun metadataRichness(src: NxShaExtractor.StreamSource): Int {
        var score = 0
        if (extractSizeToken(src.quality) != null) score += 4
        if (src.rawLabel.isNotBlank()) score += 2
        if (src.quality.contains("•")) score += 2
        if (isDirectCloudOrigin(src.url)) score += 1
        return score
    }

    fun selectBestSourceForQuality(
        option: String,
        sources: List<NxShaExtractor.StreamSource>,
        excludedUrls: Set<String> = emptySet(),
        strictExactOnly: Boolean = false
    ): NxShaExtractor.StreamSource? {
        if (option.isBlank() || option == "Auto" || option.startsWith("Auto")) return null
        val available = sources.filter { it.url !in excludedUrls }
        if (available.isEmpty()) return null

        val exactMatches = available.filter { it.quality.equals(option, ignoreCase = true) }
        if (exactMatches.isNotEmpty()) {
            return exactMatches.sortedWith(directSourceComparator).firstOrNull()
        }

        val targetRank = rankQuality(option)
        val optSize = extractSizeToken(option)
        if (optSize != null && targetRank > 0) {
            val sizeAndRankMatches = available.filter {
                rankQuality(it.quality) == targetRank &&
                    extractSizeToken(it.quality).equals(optSize, ignoreCase = true)
            }
            if (sizeAndRankMatches.isNotEmpty()) {
                return sizeAndRankMatches.sortedWith(directSourceComparator).firstOrNull()
            }
            if (strictExactOnly) return null
        }

        if (is4kQualityLabel(option) && optSize == null) {
            val fourK = available.filter { is4kSource(it) }
            if (fourK.isNotEmpty()) {
                return fourK.sortedWith(directSourceComparator).firstOrNull()
            }
        }

        if (targetRank > 0) {
            val rankMatches = available.filter { rankQuality(it.quality) == targetRank }
            if (rankMatches.isNotEmpty()) {
                // Prefer direct file downloads if user clicked a size/direct item; keep fast ordering
                val preferDirect = option.contains("•") || option.contains("Direct", ignoreCase = true)
                return rankMatches.sortedWith { a, b ->
                    if (preferDirect) {
                        val directDiff = (if (!b.isHls) 1 else 0) - (if (!a.isHls) 1 else 0)
                        if (directDiff != 0) return@sortedWith directDiff
                    }
                    directSourceComparator.compare(a, b)
                }.firstOrNull()
            }
        }

        return null
    }

    /**
     * Picks the next untried source on playback error.
     * - When the user explicitly selected a quality (non-Auto), NEVER switches to a lower resolution
     *   or a different file size/release; only returns an untried mirror of that EXACT quality.
     * - When in Auto mode (`Auto` or blank), prefers fast HLS streams over direct downloads.
     */
    fun nextFallbackSource(
        selectedQuality: String,
        currentSource: NxShaExtractor.StreamSource?,
        allSources: List<NxShaExtractor.StreamSource>,
        triedUrls: Set<String>
    ): NxShaExtractor.StreamSource? {
        val currentUrl = currentSource?.url
        val untried = allSources.filter { it.url != currentUrl && it.url !in triedUrls }
        if (untried.isEmpty()) return null

        val isAutoMode = selectedQuality.isBlank() ||
            selectedQuality.equals("Auto", ignoreCase = true) ||
            selectedQuality.startsWith("Auto", ignoreCase = true)

        if (!isAutoMode) {
            return untried.filter { matchesExplicitQualityOption(selectedQuality, it) }
                .sortedWith(directSourceComparator)
                .firstOrNull()
        }

        // Auto / HLS mode: prefer HLS Hindi -> other HLS -> non-4K fast sources
        return untried.sortedWith(
            compareByDescending<NxShaExtractor.StreamSource> { it.isHls }
                .thenByDescending { it.language.contains("Hindi", ignoreCase = true) }
                .thenByDescending { rankQuality(it.quality) }
        ).firstOrNull()
    }

    /**
     * Builds the ordered quality menu list shown to the user.
     * Preserves individual direct release sizes (`2160p (4K) • 21.55 GB`, etc.) and suppresses
     * duplicate bare resolution rows emitted by ExoPlayer video tracks when already covered by direct releases.
     */
    fun buildQualityMenuOptions(
        sources: List<NxShaExtractor.StreamSource>,
        trackHeights: List<Int>,
        playingIsDirect: Boolean
    ): List<String> {
        val distinct = linkedSetOf<String>()

        for (src in sources) {
            val q = src.quality.trim()
            if (q.isNotBlank() && q != "Auto") {
                distinct.add(q)
            }
        }

        if (!playingIsDirect) {
            for (h in trackHeights) {
                if (h <= 0) continue
                val normQ = when (h) {
                    in 1900..2300 -> "2160p (4K)"
                    in 1350..1550 -> "1440p"
                    in 1000..1150 -> "1080p"
                    in 680..760 -> "720p"
                    in 450..520 -> "480p"
                    in 330..400 -> "360p"
                    else -> "${h}p"
                }
                distinct.add(normQ)
            }
        }

        // If 4K direct size-labeled releases exist and no separate HLS 2160p source exists, drop redundant bare "2160p (4K)"
        val hasSized4k = distinct.any { is4kQualityLabel(it) && it.contains("•") }
        val hasBareHls4k = sources.any { is4kSource(it) && it.isHls }
        val filtered = if (hasSized4k && !hasBareHls4k) {
            distinct.filterNot { is4kQualityLabel(it) && !it.contains("•") }
        } else {
            distinct.toList()
        }

        val sorted = filtered.sortedWith(
            compareByDescending<String> { rankQuality(it) }
                .thenByDescending { parseSizeMB(it) }
        )

        return listOf("Auto") + sorted
    }

    /**
     * Resolves a potentially relative redirect `Location` header cleanly against the current request URL.
     */
    fun resolveRedirectUrl(currentUrl: String, locationHeader: String): String {
        val loc = sanitizeStreamUrl(locationHeader)
        return try {
            val base = URI(sanitizeStreamUrl(currentUrl))
            sanitizeStreamUrl(base.resolve(loc).toString())
        } catch (_: Exception) {
            loc
        }
    }
}
