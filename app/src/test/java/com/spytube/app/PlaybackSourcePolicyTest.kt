package com.spytube.app

import com.spytube.app.api.BoundedChunkHttpDataSource
import com.spytube.app.api.NxShaExtractor.StreamSource
import com.spytube.app.api.PlaybackSourcePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSourcePolicyTest {

    private val remuxDoVi4k = StreamSource(
        id = "4khdhub-0",
        url = "https://dawn-union-d36d.terapiyo365.workers.dev/id/0/Game of Thrones (2011) S01E01 2160p UHD BluRay REMUX DoVi HDR [Hindi].mkv",
        quality = "2160p (4K) • 26.82 GB",
        language = "Hindi, English",
        rawLabel = "DoVi • HDR • 10-bit • HEVC • REMUX • BluRay • Hindi, English",
        isHls = false
    )

    private val sdrNonRemux4k = StreamSource(
        id = "4khdhub-1",
        url = "https://floral-dawn-5cec.yisop513915769.workers.dev/id/0/Game of Thrones (2011) S01E01 (2160p UHD SDR BluRay x265 10bit HEVC [Hindi DD+ 5.1]).mkv",
        quality = "2160p (4K) • 21.55 GB",
        language = "Hindi, English",
        rawLabel = "10-bit • HEVC • BluRay • Hindi, English",
        isHls = false
    )

    private val r2FastEdge4k = StreamSource(
        id = "4khdhub-r2",
        url = "https://b4d59c62522ca804dbeb6ad6c6715e3c.r2.cloudflarestorage.com/hub/3858fcd42a40fe362695",
        quality = "2160p (4K) • 26.11 GB",
        language = "Hindi, English",
        rawLabel = "HDR • 10-bit • HEVC • BluRay • Hindi, English",
        isHls = false
    )

    private val hls1080p = StreamSource(
        id = "nitro-0",
        url = "https://catflix.nxstreamhub.workers.dev/stream/abc/0/master.m3u8",
        quality = "1080p",
        language = "Hindi",
        rawLabel = "[Hindi] 1080p",
        isHls = true
    )

    private val direct1080p = StreamSource(
        id = "4khdhub-1080",
        url = "https://download.amazonfilexcdn.workers.dev/c99443e848c71e2cac6e",
        quality = "1080p • 13.63 GB",
        language = "Hindi, English",
        rawLabel = "BluRay • REMUX • Hindi, English",
        isHls = false
    )

    @Test
    fun sanitizeStreamUrl_encodesSpacesAndBracketsPreservingQuery() {
        val raw = "https://floral-dawn-5cec.yisop513915769.workers.dev/id/0/Game of Thrones (2011) [Hindi 5.1].mkv?token=a%20b"
        val sanitized = PlaybackSourcePolicy.sanitizeStreamUrl(raw)
        assertEquals(
            "https://floral-dawn-5cec.yisop513915769.workers.dev/id/0/Game%20of%20Thrones%20(2011)%20%5BHindi%205.1%5D.mkv?token=a%20b",
            sanitized
        )
    }

    @Test
    fun headerAndBoundedRangeRules_matchWebappProxyRules() {
        assertTrue(PlaybackSourcePolicy.shouldStripRefererAndOrigin(r2FastEdge4k.url))
        assertTrue(PlaybackSourcePolicy.shouldStripRefererAndOrigin(sdrNonRemux4k.url))
        assertFalse(PlaybackSourcePolicy.shouldStripRefererAndOrigin(hls1080p.url))

        assertTrue(PlaybackSourcePolicy.requiresBoundedRange(sdrNonRemux4k.url, isHls = false))
        assertTrue(PlaybackSourcePolicy.requiresBoundedRange(direct1080p.url, isHls = false))
        assertFalse(PlaybackSourcePolicy.requiresBoundedRange(hls1080p.url, isHls = true))
        assertFalse(PlaybackSourcePolicy.requiresBoundedRange(r2FastEdge4k.url, isHls = false))
    }

    @Test
    fun directSorting_prefersFastCloudEdgeThenNonRemuxBeforeDoViRemux() {
        val sources = listOf(remuxDoVi4k, sdrNonRemux4k, direct1080p)
        val picked = PlaybackSourcePolicy.selectBestSourceForQuality("2160p (4K)", sources)
        assertNotNull(picked)
        assertEquals(sdrNonRemux4k.url, picked!!.url)

        val withR2 = listOf(remuxDoVi4k, sdrNonRemux4k, r2FastEdge4k)
        val pickedR2 = PlaybackSourcePolicy.selectBestSourceForQuality("2160p (4K)", withR2)
        assertEquals(r2FastEdge4k.url, pickedR2!!.url)
    }

    @Test
    fun exactSizeSelection_honorsUserChosen4kRelease() {
        val sources = listOf(sdrNonRemux4k, remuxDoVi4k, hls1080p)
        val pickedRemux = PlaybackSourcePolicy.selectBestSourceForQuality("2160p (4K) • 26.82 GB", sources)
        assertEquals(remuxDoVi4k.url, pickedRemux?.url)

        val pickedSdr = PlaybackSourcePolicy.selectBestSourceForQuality("2160p (4K) • 21.55 GB", sources)
        assertEquals(sdrNonRemux4k.url, pickedSdr?.url)
    }

    @Test
    fun explicitQualitySelection_neverSwitchesReleaseOrDowngrades() {
        val remuxMirror = remuxDoVi4k.copy(
            id = "4khdhub-0-mirror",
            url = "https://mirror.example.workers.dev/id/0/Game%20of%20Thrones%20S01E01%2026.82GB.mkv"
        )
        val sources = listOf(remuxDoVi4k, remuxMirror, sdrNonRemux4k, hls1080p, direct1080p)
        val tried = mutableSetOf(remuxDoVi4k.url)

        // Step 1: Identical untried mirror of "2160p (4K) • 26.82 GB" IS allowed
        val sameReleaseMirror = PlaybackSourcePolicy.nextFallbackSource(
            selectedQuality = "2160p (4K) • 26.82 GB",
            currentSource = remuxDoVi4k,
            allSources = sources,
            triedUrls = tried
        )
        assertNotNull(sameReleaseMirror)
        assertEquals(remuxMirror.url, sameReleaseMirror!!.url)

        // Step 2: Once mirrors of 26.82 GB are exhausted, NEVER switch to 21.55 GB or 1080p!
        tried.add(remuxMirror.url)
        val noCrossReleaseFallback = PlaybackSourcePolicy.nextFallbackSource(
            selectedQuality = "2160p (4K) • 26.82 GB",
            currentSource = remuxMirror,
            allSources = sources,
            triedUrls = tried
        )
        assertNull(noCrossReleaseFallback)

        // strictExactOnly rejects mismatched release sizes or lower qualities
        assertNull(
            PlaybackSourcePolicy.selectBestSourceForQuality(
                option = "2160p (4K) • 26.82 GB",
                sources = listOf(sdrNonRemux4k, hls1080p, direct1080p),
                strictExactOnly = true
            )
        )
        assertNull(
            PlaybackSourcePolicy.selectBestSourceForQuality(
                option = "1080p • 13.63 GB",
                sources = listOf(hls1080p, remuxDoVi4k),
                strictExactOnly = true
            )
        )

        // Auto mode prefers untried HLS / Auto streams cleanly
        val autoNext = PlaybackSourcePolicy.nextFallbackSource(
            selectedQuality = "Auto",
            currentSource = remuxDoVi4k,
            allSources = sources,
            triedUrls = tried
        )
        assertNotNull(autoNext)
        assertEquals(hls1080p.url, autoNext!!.url)
    }

    @Test
    fun unplayablePackOrProxy_filtersSeasonPacksArchivesAndHtmlProxies() {
        assertTrue(
            PlaybackSourcePolicy.isUnplayablePackOrProxy(
                url = "https://spytube.in/api/stream-proxy?url=https%3A%2F%2Fgreenmotors.club%2Ffile926&dl=1",
                labelText = "2160p (4K) • 199.68 GB",
                isTvEpisode = true
            )
        )
        assertTrue(
            PlaybackSourcePolicy.isUnplayablePackOrProxy(
                url = "https://cdn.example.com/Got.S01.Complete.2160p.zip",
                labelText = "Game of Thrones S01 Complete 2160p 199.68 GB",
                isTvEpisode = true
            )
        )
        assertTrue(
            PlaybackSourcePolicy.isUnplayablePackOrProxy(
                url = "https://cdn.example.com/Got_S01_Complete_2160p.mkv",
                labelText = "Game of Thrones Season 1 Complete Pack 199.68 GB",
                isTvEpisode = true
            )
        )
        assertFalse(
            PlaybackSourcePolicy.isUnplayablePackOrProxy(
                url = sdrNonRemux4k.url,
                labelText = "Game of Thrones (2011) S01E01 2160p 21.55 GB",
                isTvEpisode = true
            )
        )
    }

    @Test
    fun qualityMenuAndDeduplication_keepsIndividualSizesAndDropsBareDuplicate4k() {
        val bareDup = sdrNonRemux4k.copy(id = "k4k-0", quality = "2160p (4K)")
        val merged = PlaybackSourcePolicy.mergeAndDeduplicateSources(listOf(bareDup, sdrNonRemux4k, remuxDoVi4k, hls1080p))
        assertEquals(3, merged.size)
        assertTrue(merged.any { it.quality == "2160p (4K) • 21.55 GB" })

        val options = PlaybackSourcePolicy.buildQualityMenuOptions(
            sources = merged,
            trackHeights = listOf(2160),
            playingIsDirect = true
        )
        assertEquals(
            listOf("Auto", "2160p (4K) • 26.82 GB", "2160p (4K) • 21.55 GB", "1080p"),
            options
        )
    }

    @Test
    fun contentRangeParsing_handlesPartialAndTailHeaders() {
        val parsed = BoundedChunkHttpDataSource.parseContentRangeHeader("bytes 0-4194303/23135635681")
        assertNotNull(parsed)
        assertEquals(0L, parsed!!.start)
        assertEquals(4194303L, parsed.endInclusive)
        assertEquals(23135635681L, parsed.totalLength)

        val unsat = BoundedChunkHttpDataSource.parseTotalFromUnsatisfiableRange("bytes */23135635681")
        assertEquals(23135635681L, unsat)

        assertEquals("bytes=0-4194303", BoundedChunkHttpDataSource.buildRangeHeader(0L, 4194303L))
        assertEquals("bytes=1024-", BoundedChunkHttpDataSource.buildRangeHeader(1024L, null))
    }

    @Test
    fun unwrapStreamProxyUrl_unwrapsPlainCloudStorageFiles() {
        val r2 = "https://b4d59c62522ca804dbeb6ad6c6715e3c.r2.cloudflarestorage.com/hub/file.mkv?X-Amz-Signature=abc&X-Amz-Expires=3600"
        val enc = java.net.URLEncoder.encode(r2, "UTF-8")
        assertEquals(r2, PlaybackSourcePolicy.unwrapStreamProxyUrl("https://spytube.in/api/stream-proxy?url=$enc&ref=https%3A%2F%2Fnxsha.space%2F"))
        assertEquals(r2, PlaybackSourcePolicy.unwrapStreamProxyUrl("/api/stream-proxy?url=$enc"))
    }

    @Test
    fun unwrapStreamProxyUrl_keepsProxyForEverythingElse() {
        val r2 = java.net.URLEncoder.encode("https://x.r2.cloudflarestorage.com/a.mkv?sig=1", "UTF-8")
        val hls = java.net.URLEncoder.encode("https://x.r2.dev/master.m3u8", "UTF-8")
        val worker = java.net.URLEncoder.encode("https://a.workers.dev/file", "UTF-8")
        val landing = java.net.URLEncoder.encode("https://greenmotors.club/file926", "UTF-8")
        listOf(
            "https://spytube.in/api/stream-proxy?url=$r2&cors=1",
            "https://spytube.in/api/stream-proxy?url=$r2&resolve=1",
            "https://spytube.in/api/stream-proxy?url=$hls",
            "https://spytube.in/api/stream-proxy?url=$worker",
            "https://spytube.in/api/stream-proxy?url=$landing&dl=1",
            "https://evil.example/api/stream-proxy?url=$r2",
            "https://s1.streamflixserver.site/movies/a.mkv"
        ).forEach { assertEquals(it, PlaybackSourcePolicy.unwrapStreamProxyUrl(it)) }
    }
}
