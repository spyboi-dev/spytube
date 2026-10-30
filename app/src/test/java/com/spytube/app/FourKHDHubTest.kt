package com.spytube.app

import com.spytube.app.models.HiCineDownloadManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FourKHDHubTest {

    @Test
    fun testMovieSearchAndResolution() {
        println("=== Testing 4KHDHub Movie Search (Deadpool) ===")
        val links = HiCineDownloadManager.searchDownloadsBlocking(
            searchTitle = "Deadpool",
            tmdbId = "293660",
            isTv = false,
            season = null,
            episode = null
        )

        println("Found ${links.size} download links for Deadpool:")
        links.forEach { link ->
            println(" - Quality: ${link.quality} | Size: ${link.size} | Source: ${link.source} | URL: ${link.workerUrl}")
            assertTrue(link.source == "4KHDHub")
            assertTrue(link.workerUrl.startsWith("http"))
        }

        assertFalse("Should find at least one valid download link from 4KHDHub", links.isEmpty())
    }

    @Test
    fun testTvSearchAndResolution() {
        println("=== Testing 4KHDHub TV Search (Loki Season 1) ===")
        val links = HiCineDownloadManager.searchDownloadsBlocking(
            searchTitle = "Loki",
            tmdbId = "67178",
            isTv = true,
            season = 1,
            episode = 1
        )

        println("Found ${links.size} download links for Loki S01:")
        links.forEach { link ->
            println(" - Quality: ${link.quality} | Size: ${link.size} | Source: ${link.source} | URL: ${link.workerUrl}")
            assertTrue(link.source == "4KHDHub")
            assertTrue(link.workerUrl.startsWith("http"))
        }

        assertFalse("Should find at least one valid download link from 4KHDHub for Loki S01", links.isEmpty())
    }
}
