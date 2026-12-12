package com.spytube.app.models

import java.io.Serializable

/**
 * Direct stream and download link model (4KHDHub / NxSha).
 */
data class HiCineDownloadLink(
    val workerUrl: String,    // Direct stream or download URL (4KHDHub or NxSha)
    val vcloudUrl: String,    // Cloud or resolver identifier
    val quality: String,      // e.g. "480p", "720p", "1080p", "2160p (4K)"
    val size: String,         // e.g. "340MB", "1.2GB", "8.5GB"
    val description: String,  // Full release title
    val episodeNumber: Int? = null, // For series episodes
    val source: String = "4KHDHub",  // "4KHDHub", "NxSha" or "MovieBox"
    // Provider headers the download worker must send (MovieBox UA).
    val headers: HashMap<String, String> = HashMap()
) : Serializable

typealias DownloadLink = HiCineDownloadLink
