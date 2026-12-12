package com.spytube.app.models

import android.content.Context
import com.downloader.PRDownloader
import android.net.Uri
import android.os.Environment
import android.util.Log
import android.widget.Toast
import com.spytube.app.api.NxShaExtractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Collections


object HiCineDownloadManager {

    private const val TAG = "HiCineDownload"

    // Persisted download states (dl_<id>_status). Completion is written by
    // the PRDownloader callbacks, never guessed from file size in the UI.
    const val STATUS_RUNNING = "RUNNING"
    const val STATUS_COMPLETED = "COMPLETED"
    const val STATUS_FAILED = "FAILED"
    const val STATUS_PAUSED = "PAUSED"

    private val retryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Download ids with a retry already in flight (single owner per retry). */
    private val retriesInFlight: MutableSet<Long> = Collections.synchronizedSet(mutableSetOf())

    /** Last persisted real content length per download, to throttle prefs writes. */
    private val lastPersistedTotals = Collections.synchronizedMap(mutableMapOf<Long, Long>())

    // ── Storage (scoped-storage safe) ──────────────────────────────

    /**
     * App-specific external Downloads dir. Works at targetSdk 36 on
     * Android 11+ with no storage permission. Falls back to internal
     * storage when external storage is unavailable.
     */
    @JvmStatic
    fun downloadDir(context: Context): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    @Suppress("DEPRECATION")
    private fun legacyDownloadDir(): File =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    /** File name only — a stored name can never escape the download dirs. */
    private fun safeFileName(fileName: String): String = File(fileName).name

    /**
     * Resolve a download's file: new app-specific dir first, then the
     * legacy public Downloads dir so pre-fix downloads stay playable.
     */
    @JvmStatic
    fun resolveDownloadFile(context: Context, fileName: String): File? {
        if (fileName.isBlank()) return null
        val name = safeFileName(fileName)
        val current = File(downloadDir(context), name)
        if (current.exists()) return current
        val legacy = File(legacyDownloadDir(), name)
        return if (legacy.exists()) legacy else null
    }

    /** The .temp partial for [fileName], wherever it currently lives. */
    @JvmStatic
    fun resolveTempFile(context: Context, fileName: String): File? {
        if (fileName.isBlank()) return null
        val tempName = safeFileName(fileName) + ".temp"
        val current = File(downloadDir(context), tempName)
        if (current.exists()) return current
        val legacy = File(legacyDownloadDir(), tempName)
        return if (legacy.exists()) legacy else null
    }

    // ── Filenames ──────────────────────────────────────────────────

    /** Quality strings come from scrapers; keep only filename-safe chars. */
    fun sanitizeQuality(quality: String): String =
        quality.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '.', ' ')
            .take(24)
            .ifEmpty { "Unknown" }

    private fun sourceHash(link: HiCineDownloadLink): String {
        val input = "${link.source}|${link.workerUrl}|${link.vcloudUrl}"
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02x".format(it) }
    }

    /**
     * Unique per item: title + media type + TMDB id + S/E + quality +
     * source hash. Two items can never share a file, so deleting one
     * download cannot remove another's.
     */
    fun buildFileName(
        title: String,
        link: HiCineDownloadLink,
        tmdbId: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        ext: String
    ): String {
        val safeTitle = title.replace(Regex("[^a-zA-Z0-9()\\-_ ]"), "")
            .trim().replace(Regex("\\s+"), " ").take(60).trim().ifEmpty { "Download" }
        val mediaTag = if (isTv) "tv" else "movie"
        val idTag = tmdbId.filter { it.isDigit() }.ifEmpty { "0" }
        val episodeTag = if (isTv) "_S%02dE%02d".format(season, episode) else ""
        return "${safeTitle}_${mediaTag}${idTag}${episodeTag}_${sanitizeQuality(link.quality)}_${sourceHash(link)}.$ext"
    }

    /** Identity of one downloadable item at one quality, for dedupe. */
    private fun itemKey(tmdbId: String, isTv: Boolean, season: Int, episode: Int, quality: String): String =
        "${if (isTv) "tv" else "movie"}:${tmdbId.filter { it.isDigit() }}:$season:$episode:${sanitizeQuality(quality).lowercase()}"

    // ── Link Parsing ───────────────────────────────────────────────

    
    fun parseMovieLinks(rawLinks: String?): List<HiCineDownloadLink> {
        if (rawLinks.isNullOrBlank()) return emptyList()
        val results = mutableListOf<HiCineDownloadLink>()

        for (line in rawLinks.split("\n")) {
            val trimmed = line.trim()
            if (trimmed.isBlank()) continue

            try {
                val parts = trimmed.split(", ")
                if (parts.isEmpty()) continue

                val fullUrl = parts[0].trim()
                if (!fullUrl.startsWith("http")) continue

                // Extract worker base URL and vcloud parameter
                val uri = Uri.parse(fullUrl)
                val workerUrl = "${uri.scheme}://${uri.host}"
                val vcloudUrl = uri.getQueryParameter("vcloud") ?: continue

                // Last part is file size, second-to-last is description
                val size = parts.lastOrNull()?.trim() ?: ""
                val description = if (parts.size >= 2) parts[parts.size - 2].trim() else ""

                // Extract quality from description
                val quality = extractQuality(description)

                results.add(
                    HiCineDownloadLink(
                        workerUrl = workerUrl,
                        vcloudUrl = vcloudUrl,
                        quality = quality,
                        size = size,
                        description = description
                    )
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to parse link line: $trimmed", e)
            }
        }
        return results
    }

    
    fun parseSeriesSeasonLinks(seasonData: String?): List<HiCineDownloadLink> {
        if (seasonData.isNullOrBlank()) return emptyList()
        val results = mutableListOf<HiCineDownloadLink>()

        val lines = seasonData.split("\n")
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isBlank()) continue

            // Match "Episode N :" pattern
            val epMatch = Regex("Episode\\s+(\\d+)\\s*:", RegexOption.IGNORE_CASE).find(trimmed) ?: continue
            val episodeNum = epMatch.groupValues[1].toIntOrNull() ?: continue

            // Split on " : " to get quality variants (skip first which is "Episode N")
            val epContent = trimmed.substring(epMatch.range.last + 1)
            val qualityParts = epContent.split(" : ")

            for (part in qualityParts) {
                val pt = part.trim()
                if (!pt.startsWith("http")) continue

                try {
                    // Format: {url}, {size},{quality}
                    val commaIdx = pt.indexOf(",")
                    if (commaIdx < 0) continue
                    val fullUrl = pt.substring(0, commaIdx).trim()
                    val remainder = pt.substring(commaIdx + 1).trim()

                    val uri = Uri.parse(fullUrl)
                    val workerUrl = "${uri.scheme}://${uri.host}"
                    val vcloudUrl = uri.getQueryParameter("vcloud") ?: continue

                    // remainder is like "284.07 MB,720p" or "284.07 MB,Hindi,720p"
                    val remParts = remainder.split(",")
                    val size = remParts.getOrElse(0) { "" }.trim()
                    
                    var language = ""
                    val quality = if (remParts.size >= 3) {
                        language = remParts[1].trim()
                        remParts[2].trim().ifEmpty { "Unknown" }
                    } else {
                        remParts.getOrElse(1) { "" }.trim().ifEmpty { "Unknown" }
                    }

                    val desc = if (language.isNotEmpty()) {
                        language
                    } else {
                        "Episode $episodeNum - $quality"
                    }

                    results.add(
                        HiCineDownloadLink(
                            workerUrl = workerUrl,
                            vcloudUrl = vcloudUrl,
                            quality = quality,
                            size = size,
                            description = desc,
                            episodeNumber = episodeNum
                        )
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to parse series link: $pt", e)
                }
            }
        }
        return results
    }

    
    private fun extractQuality(text: String): String {
        return when {
            text.contains("1080p", true) -> "1080p"
            text.contains("720p", true) -> "720p"
            text.contains("480p", true) -> "480p"
            text.contains("2160p", true) || text.contains("4K", true) -> "4K"
            text.contains("HEVC", true) -> "720p HEVC"
            else -> "Unknown"
        }
    }

    // ── Android DownloadManager Integration ────────────────────────

    
    suspend fun startDownload(
        context: Context,
        link: HiCineDownloadLink,
        title: String,
        posterUrl: String? = null,
        searchTitle: String = "",
        tmdbId: String = "",
        isTv: Boolean = false,
        season: Int = 0,
        episode: Int = 0,
        replaceDownloadId: Long? = null
    ): Long? {
        val downloadUrl = link.workerUrl.replace(" ", "%20")
        if (downloadUrl.isBlank()) return null

        // Enqueue in Android DownloadManager
        return withContext(Dispatchers.Main) {
            try {
                val isM3u8 = downloadUrl.contains(".m3u8") || link.size.contains("HLS", ignoreCase = true)
                val isZip = downloadUrl.contains(".zip", ignoreCase = true) || link.description.contains(".zip", ignoreCase = true)
                val ext = when {
                    isM3u8 -> "m3u8"
                    isZip -> "zip"
                    else -> "mkv"
                }
                val fileName = buildFileName(title, link, tmdbId, isTv, season, episode, ext)

                // Dedupe: the same item at the same quality already active
                // (or already completed on disk) must not start twice.
                if (replaceDownloadId == null) {
                    findActiveDownload(context, tmdbId, isTv, season, episode, link.quality)?.let { existingId ->
                        Toast.makeText(context, "Already downloading: $title (${link.quality})", Toast.LENGTH_SHORT).show()
                        return@withContext existingId
                    }
                }

                val dirPath = downloadDir(context).absolutePath

                // A retry under a new name keeps the old partial bytes:
                // move the .temp next to the new name so PRDownloader
                // resumes instead of restarting from zero.
                if (replaceDownloadId != null) {
                    migratePartial(context, replaceDownloadId, fileName)
                }

                val downloadReq = PRDownloader.download(downloadUrl, dirPath, fileName)
                    .setHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")

                if (downloadUrl.contains("fuckingfast.co") || downloadUrl.contains("fuckingfast.net")) {
                    downloadReq.setHeader("Referer", "https://fuckingfast.net/")
                } else if (downloadUrl.contains("hubcloud") || downloadUrl.contains("gpdl")) {
                    downloadReq.setHeader("Referer", "https://hubcloud.ist/")
                } else if (downloadUrl.contains("nxsha.space") || link.source == "NxSha") {
                    val embedUrl = if (isTv) "https://nxsha.space/embed/tv/$tmdbId/$season/$episode?lang=hi"
                                  else "https://nxsha.space/embed/movie/$tmdbId?lang=hi"
                    downloadReq.setHeader("Referer", embedUrl)
                    downloadReq.setHeader("Origin", "https://nxsha.space")
                }
                // Provider headers (MovieBox signed UA) win over defaults.
                for ((name, value) in link.headers) {
                    downloadReq.setHeader(name, value)
                }

                var newDownloadId = -1L

                // Build first so the id exists, persist the record, then
                // start: a fast completion can never fire its callback
                // before the record (and its status) is on disk.
                val request = downloadReq.build()
                val downloadId = request.downloadId
                newDownloadId = downloadId.toLong()
                request.setOnProgressListener { progress ->
                    val id = newDownloadId
                    if (id > 0 && progress.totalBytes > 0 && lastPersistedTotals[id] != progress.totalBytes) {
                        lastPersistedTotals[id] = progress.totalBytes
                        updateDownloadProgress(context, id, progress.totalBytes)
                    }
                }
                val carriedTotalBytes = replaceDownloadId
                    ?.let { getDownloadMeta(context, it)["totalBytes"]?.toLongOrNull() } ?: 0L
                if (replaceDownloadId != null) {
                    removeDownload(context, replaceDownloadId)
                }
                saveDownloadInfo(context, newDownloadId, title, link.quality, link.size, fileName, posterUrl, searchTitle, tmdbId, isTv, season, episode, downloadUrl)
                if (carriedTotalBytes > 0) updateDownloadProgress(context, newDownloadId, carriedTotalBytes)

                request.start(object : com.downloader.OnDownloadListener {
                    override fun onDownloadComplete() {
                        Log.d(TAG, "Download completed: $fileName")
                        onDownloadFinished(context, newDownloadId, fileName)
                    }
                    override fun onError(error: com.downloader.Error?) {
                        Log.e(TAG, "Download error for $fileName: ${error?.connectionException?.message ?: "Unknown"}")
                        updateDownloadStatus(context, newDownloadId, STATUS_FAILED)
                        checkAndStopServiceIfIdle(context)
                    }
                })

                // Start ForegroundService with WakeLock to prevent downloads from stopping when screen turns off
                com.spytube.app.services.DownloadForegroundService.start(context, "$title (${link.quality})")

                Toast.makeText(context, "Download started: $title (${link.quality})", Toast.LENGTH_SHORT).show()
                Log.d(TAG, "Download enqueued: id=$downloadId file=$fileName")
                downloadId.toLong()
            } catch (e: Exception) {
                Log.e(TAG, "DownloadManager enqueue failed", e)
                Toast.makeText(context, "Download failed: ${e.message}", Toast.LENGTH_SHORT).show()
                null
            }
        }
    }

    
    @JvmStatic
    @JvmOverloads
    fun startDownloadBlocking(
        context: Context, link: HiCineDownloadLink, title: String, posterUrl: String? = null,
        searchTitle: String = "", tmdbId: String = "", isTv: Boolean = false, season: Int = 0, episode: Int = 0,
        replaceDownloadId: Long? = null
    ): Long? {
        return kotlinx.coroutines.runBlocking {
            startDownload(context, link, title, posterUrl, searchTitle, tmdbId, isTv, season, episode, replaceDownloadId)
        }
    }

    
    @JvmStatic
    fun searchDownloadsBlocking(
        searchTitle: String,
        tmdbId: String,
        isTv: Boolean,
        season: Int?,
        episode: Int?,
        context: android.content.Context? = null,
        year: String? = null
    ): List<HiCineDownloadLink> {
        return kotlinx.coroutines.runBlocking {
            val combined = mutableListOf<HiCineDownloadLink>()
            val fourKJob = async(Dispatchers.IO) {
                try {
                    if (context != null &&
                        !com.spytube.app.api.ProviderSettings.isEnabled(context, com.spytube.app.api.ProviderSettings.FOURKHDHUB)
                    ) {
                        emptyList<HiCineDownloadLink>()
                    } else com.spytube.app.api.FourKHDHubClient.fetchLinks(
                        searchTitle = searchTitle,
                        tmdbId = tmdbId,
                        isTv = isTv,
                        season = season,
                        episode = episode
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "4KHDHub download search failed", e)
                    emptyList<HiCineDownloadLink>()
                }
            }

            val directJob = async(Dispatchers.IO) {
                try {
                    com.spytube.app.api.NxShaExtractor.fetchDirectDownloadLinks(
                        tmdbId = tmdbId,
                        isTv = isTv,
                        season = season,
                        episode = episode,
                        title = searchTitle,
                        context = context,
                        year = year
                    )
                } catch (e: Exception) {
                    emptyList<HiCineDownloadLink>()
                }
            }

            val fourKLinks = fourKJob.await()
            val directLinks = directJob.await()

            combined.addAll(fourKLinks)
            // Add any additional qualities/releases from direct links not already covered
            for (dl in directLinks) {
                if (combined.none { it.quality.equals(dl.quality, ignoreCase = true) && it.size.equals(dl.size, ignoreCase = true) }) {
                    combined.add(dl)
                }
            }

            combined.sortedWith(compareByDescending<HiCineDownloadLink> { link ->
                when (link.quality.lowercase()) {
                    "4k", "2160p" -> 2160
                    "1440p" -> 1440
                    "1080p" -> 1080
                    "720p" -> 720
                    "480p" -> 480
                    "360p" -> 360
                    else -> 0
                }
            }.thenByDescending {
                val m = Regex("""(\d+(?:\.\d+)?)\s*(GB|MB)""", RegexOption.IGNORE_CASE).find(it.size)
                if (m != null) {
                    val num = m.groupValues[1].toDoubleOrNull() ?: 0.0
                    if (m.groupValues[2].equals("GB", ignoreCase = true)) (num * 1024).toLong() else num.toLong()
                } else 0L
            })
        }
    }

    // ── Download Tracking (SharedPreferences) ──────────────────────

    private const val PREFS_NAME = "hicine_downloads"

    private fun saveDownloadInfo(
        context: Context, downloadId: Long, title: String, quality: String,
        size: String, fileName: String, posterUrl: String?,
        searchTitle: String = "", tmdbId: String = "", isTv: Boolean = false, season: Int = 0, episode: Int = 0,
        downloadUrl: String = ""
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet("download_ids", mutableSetOf())?.toMutableSet() ?: mutableSetOf()
        ids.add(downloadId.toString())
        prefs.edit()
            .putStringSet("download_ids", ids)
            .putString("dl_${downloadId}_title", title)
            .putString("dl_${downloadId}_quality", quality)
            .putString("dl_${downloadId}_size", size)
            .putString("dl_${downloadId}_file", fileName)
            .putLong("dl_${downloadId}_time", System.currentTimeMillis())
            .putString("dl_${downloadId}_poster", posterUrl ?: "")
            .putString("dl_${downloadId}_searchTitle", searchTitle)
            .putString("dl_${downloadId}_tmdbId", tmdbId)
            .putBoolean("dl_${downloadId}_isTv", isTv)
            .putInt("dl_${downloadId}_season", season)
            .putInt("dl_${downloadId}_episode", episode)
            .putString("dl_${downloadId}_url", downloadUrl)
            .putString("dl_${downloadId}_status", STATUS_RUNNING)
            .putLong("dl_${downloadId}_totalBytes", 0L)
            .apply()
    }

    /** Persist the callback-driven status; the UI never guesses completion. */
    fun updateDownloadStatus(context: Context, downloadId: Long, status: String) {
        if (downloadId <= 0) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("dl_${downloadId}_status", status).apply()
    }

    /** Persist the real content length reported by PRDownloader. */
    fun updateDownloadProgress(context: Context, downloadId: Long, totalBytes: Long) {
        if (downloadId <= 0 || totalBytes <= 0) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong("dl_${downloadId}_totalBytes", totalBytes).apply()
    }

    /**
     * PRDownloader reports completion; verify it against the real content
     * length when one is known before persisting COMPLETED.
     */
    private fun onDownloadFinished(context: Context, downloadId: Long, fileName: String) {
        if (downloadId > 0) {
            val meta = getDownloadMeta(context, downloadId)
            val totalBytes = meta["totalBytes"]?.toLongOrNull() ?: 0L
            val file = resolveDownloadFile(context, fileName)
            val complete = file != null && file.length() > 0 &&
                (totalBytes <= 0 || file.length() >= totalBytes)
            updateDownloadStatus(context, downloadId, if (complete) STATUS_COMPLETED else STATUS_FAILED)
            if (file != null && totalBytes <= 0) updateDownloadProgress(context, downloadId, file.length())
        }
        checkAndStopServiceIfIdle(context)
    }

    /**
     * Display status for one download. Read-only: derives from the
     * persisted callback status, PRDownloader's live status, and the
     * files on disk. A finished PRDownloader download renames .temp to
     * the final name, so a final file with no .temp and no active
     * PRDownloader status is complete; when the real content length is
     * known the file must reach it.
     */
    @JvmStatic
    fun deriveStatus(context: Context, downloadId: Long): String {
        val meta = getDownloadMeta(context, downloadId)
        val fileName = meta["file"] ?: ""
        val persisted = meta["status"] ?: ""
        val totalBytes = meta["totalBytes"]?.toLongOrNull() ?: 0L
        val file = resolveDownloadFile(context, fileName)
        val temp = resolveTempFile(context, fileName)

        when (PRDownloader.getStatus(downloadId.toInt())) {
            com.downloader.Status.RUNNING, com.downloader.Status.QUEUED -> return STATUS_RUNNING
            com.downloader.Status.PAUSED -> return STATUS_PAUSED
            com.downloader.Status.COMPLETED -> {
                return if (file != null && file.length() > 0 &&
                    (totalBytes <= 0 || file.length() >= totalBytes)
                ) STATUS_COMPLETED else STATUS_FAILED
            }
            else -> Unit // FAILED / CANCELLED / UNKNOWN: fall through to persisted state
        }

        if (persisted == STATUS_COMPLETED) {
            return if (file != null && file.length() > 0 &&
                (totalBytes <= 0 || file.length() >= totalBytes)
            ) STATUS_COMPLETED else STATUS_FAILED
        }
        if (file != null && temp == null && file.length() > 0 &&
            (totalBytes <= 0 || file.length() >= totalBytes)
        ) {
            return STATUS_COMPLETED
        }
        if (temp != null) return STATUS_PAUSED
        return STATUS_FAILED
    }

    /** An already-active (or completed) download for the same item+quality. */
    private fun findActiveDownload(
        context: Context, tmdbId: String, isTv: Boolean,
        season: Int, episode: Int, quality: String
    ): Long? {
        if (tmdbId.isBlank()) return null
        val wanted = itemKey(tmdbId, isTv, season, episode, quality)
        for (id in getDownloadIds(context)) {
            val meta = getDownloadMeta(context, id)
            val existing = itemKey(
                meta["tmdbId"] ?: "",
                meta["isTv"].toBoolean(),
                meta["season"]?.toIntOrNull() ?: 0,
                meta["episode"]?.toIntOrNull() ?: 0,
                meta["quality"] ?: ""
            )
            if (existing != wanted) continue
            val status = deriveStatus(context, id)
            if (status == STATUS_RUNNING || status == STATUS_PAUSED || status == STATUS_COMPLETED) {
                return id
            }
        }
        return null
    }

    /**
     * Move an existing partial (.temp, or a legacy final file that never
     * completed) next to [newFileName] in the current download dir so a
     * retry resumes from those bytes instead of discarding them.
     */
    private fun migratePartial(context: Context, oldDownloadId: Long, newFileName: String) {
        try {
            val oldFileName = getDownloadMeta(context, oldDownloadId)["file"] ?: return
            if (oldFileName.isBlank()) return
            val targetTemp = File(downloadDir(context), safeFileName(newFileName) + ".temp")
            if (targetTemp.exists()) return
            val source = resolveTempFile(context, oldFileName) ?: return
            if (source.absolutePath == targetTemp.absolutePath) return
            if (!source.renameTo(targetTemp)) {
                source.copyTo(targetTemp, overwrite = false)
                source.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Partial migration failed", e)
        }
    }

    /** Get all tracked download IDs */
    fun getDownloadIds(context: Context): List<Long> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet("download_ids", emptySet())
            ?.mapNotNull { it.toLongOrNull() }
            ?.sortedDescending()
            ?: emptyList()
    }

    /** Get metadata for a specific download */
    fun getDownloadMeta(context: Context, downloadId: Long): Map<String, String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return mapOf(
            "title" to (prefs.getString("dl_${downloadId}_title", "") ?: ""),
            "quality" to (prefs.getString("dl_${downloadId}_quality", "") ?: ""),
            "size" to (prefs.getString("dl_${downloadId}_size", "") ?: ""),
            "file" to (prefs.getString("dl_${downloadId}_file", "") ?: ""),
            "time" to (prefs.getLong("dl_${downloadId}_time", 0).toString()),
            "poster" to (prefs.getString("dl_${downloadId}_poster", "") ?: ""),
            "searchTitle" to (prefs.getString("dl_${downloadId}_searchTitle", "") ?: ""),
            "tmdbId" to (prefs.getString("dl_${downloadId}_tmdbId", "") ?: ""),
            "isTv" to (prefs.getBoolean("dl_${downloadId}_isTv", false).toString()),
            "season" to (prefs.getInt("dl_${downloadId}_season", 0).toString()),
            "episode" to (prefs.getInt("dl_${downloadId}_episode", 0).toString()),
            "url" to (prefs.getString("dl_${downloadId}_url", "") ?: ""),
            "status" to (prefs.getString("dl_${downloadId}_status", "") ?: ""),
            "totalBytes" to (prefs.getLong("dl_${downloadId}_totalBytes", 0).toString())
        )
    }

    /** Remove a download record */
    fun removeDownload(context: Context, downloadId: Long) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet("download_ids", mutableSetOf())?.toMutableSet() ?: return
        ids.remove(downloadId.toString())
        prefs.edit()
            .putStringSet("download_ids", ids)
            .remove("dl_${downloadId}_title")
            .remove("dl_${downloadId}_quality")
            .remove("dl_${downloadId}_size")
            .remove("dl_${downloadId}_file")
            .remove("dl_${downloadId}_time")
            .remove("dl_${downloadId}_poster")
            .remove("dl_${downloadId}_searchTitle")
            .remove("dl_${downloadId}_tmdbId")
            .remove("dl_${downloadId}_isTv")
            .remove("dl_${downloadId}_season")
            .remove("dl_${downloadId}_episode")
            .remove("dl_${downloadId}_url")
            .remove("dl_${downloadId}_status")
            .remove("dl_${downloadId}_totalBytes")
            .apply()
        lastPersistedTotals.remove(downloadId)
    }

    /** Check if any active/queued downloads exist, and stop ForegroundService if idle */
    @JvmStatic
    fun checkAndStopServiceIfIdle(context: Context) {
        try {
            val ids = getDownloadIds(context)
            val hasActive = ids.any { id -> deriveStatus(context, id) == STATUS_RUNNING }
            if (!hasActive) {
                com.spytube.app.services.DownloadForegroundService.stop(context)
            }
        } catch (e: Exception) {
            Log.w(TAG, "checkAndStopServiceIfIdle error", e)
        }
    }

    /** Outcome of one retry attempt, owned end-to-end by [retryDownload]. */
    sealed interface RetryResult {
        /** The stored URL resumed under the same filename (.temp reused). */
        data class Resumed(val newDownloadId: Long) : RetryResult
        /** A refreshed link at the same quality restarted the download. */
        data class Refreshed(val newDownloadId: Long) : RetryResult
        /** No link at the original quality; nothing was silently switched. */
        data object QualityUnavailable : RetryResult
        /** A retry for this download is already running. */
        data object AlreadyInFlight : RetryResult
        data class Failed(val message: String) : RetryResult
    }

    /**
     * Single owner for retrying a failed/paused download:
     * 1. resume the stored URL under the SAME filename so PRDownloader
     *    reuses the .temp partial;
     * 2. only if that errors, refresh the source once and restart at the
     *    SAME quality (never a silent quality switch);
     * 3. at most one retry per download runs at a time.
     * Callers must not refresh again after this — the result says it all.
     */
    @JvmStatic
    fun retryDownload(context: Context, oldDownloadId: Long): Boolean {
        if (!retriesInFlight.add(oldDownloadId)) {
            Log.d(TAG, "Retry already in flight for $oldDownloadId")
            return false
        }
        retryScope.launch {
            try {
                when (val result = retryOnce(context, oldDownloadId)) {
                    is RetryResult.Resumed, is RetryResult.Refreshed -> Unit
                    RetryResult.QualityUnavailable -> withContext(Dispatchers.Main) {
                        Toast.makeText(context, "That quality is unavailable right now. Retry later.", Toast.LENGTH_LONG).show()
                    }
                    RetryResult.AlreadyInFlight -> Unit
                    is RetryResult.Failed -> withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Retry failed: ${result.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Retry failed for $oldDownloadId", e)
                updateDownloadStatus(context, oldDownloadId, STATUS_FAILED)
            } finally {
                retriesInFlight.remove(oldDownloadId)
            }
        }
        return true
    }

    private suspend fun retryOnce(context: Context, oldDownloadId: Long): RetryResult {
        val meta = getDownloadMeta(context, oldDownloadId)
        val oldUrl = meta["url"] ?: ""
        val fileName = meta["file"] ?: ""
        val title = meta["title"] ?: ""
        val quality = meta["quality"] ?: ""
        val size = meta["size"] ?: ""
        val posterUrl = meta["poster"] ?: ""
        val searchTitle = meta["searchTitle"] ?: ""
        val tmdbId = meta["tmdbId"] ?: ""
        val isTv = meta["isTv"].toBoolean()
        val season = meta["season"]?.toIntOrNull() ?: 0
        val episode = meta["episode"]?.toIntOrNull() ?: 0

        // Bring a legacy partial into the current dir under the same name
        // so the resume below picks its bytes up.
        if (fileName.isNotBlank()) migratePartial(context, oldDownloadId, fileName)

        if (oldUrl.isNotBlank() && fileName.isNotBlank()) {
            val resumedId = startResumedDownload(
                context, oldDownloadId, oldUrl, fileName, title, quality, size,
                posterUrl, searchTitle, tmdbId, isTv, season, episode
            )
            if (resumedId != null) return RetryResult.Resumed(resumedId)
        }

        // Stored URL missing or unusable: one refresh, same quality only.
        if (searchTitle.isBlank()) {
            updateDownloadStatus(context, oldDownloadId, STATUS_FAILED)
            return RetryResult.Failed("missing original title")
        }
        withContext(Dispatchers.Main) {
            Toast.makeText(context, "Reconnecting source for $title...", Toast.LENGTH_SHORT).show()
        }
        val links = searchDownloadsBlocking(
            searchTitle, tmdbId, isTv,
            if (season > 0) season else null,
            if (episode > 0) episode else null,
            context = context
        )
        val newLink = links.firstOrNull {
            sanitizeQuality(it.quality).equals(sanitizeQuality(quality), ignoreCase = true)
        }
        if (newLink == null) {
            updateDownloadStatus(context, oldDownloadId, STATUS_FAILED)
            return RetryResult.QualityUnavailable
        }
        val newId = startDownloadBlocking(
            context, newLink, title, posterUrl, searchTitle, tmdbId, isTv, season, episode, oldDownloadId
        )
        return if (newId != null) RetryResult.Refreshed(newId)
        else RetryResult.Failed("could not restart download")
    }

    /**
     * Restart the stored URL under the original filename. On error the
     * record is marked FAILED and nothing else fires — the caller
     * ([retryOnce]) decides whether a refresh follows, exactly once.
     */
    private fun startResumedDownload(
        context: Context, oldDownloadId: Long, oldUrl: String, fileName: String,
        title: String, quality: String, size: String, posterUrl: String,
        searchTitle: String, tmdbId: String, isTv: Boolean, season: Int, episode: Int
    ): Long? {
        return try {
            val dirPath = downloadDir(context).absolutePath
            val downloadReq = PRDownloader.download(oldUrl, dirPath, safeFileName(fileName))
                .setHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")

            if (oldUrl.contains("fuckingfast.co") || oldUrl.contains("fuckingfast.net")) {
                downloadReq.setHeader("Referer", "https://fuckingfast.net/")
            } else if (oldUrl.contains("hubcloud") || oldUrl.contains("gpdl")) {
                downloadReq.setHeader("Referer", "https://hubcloud.ist/")
            } else if (oldUrl.contains("nxsha.space")) {
                downloadReq.setHeader("Referer", "https://nxsha.space/")
                downloadReq.setHeader("Origin", "https://nxsha.space")
            }

            var newId = -1L
            var refreshTriggered = false
            // Persist the replacement record before starting, so callbacks
            // always find it (same ordering as startDownload).
            val request = downloadReq.build()
            newId = request.downloadId.toLong()
            request.setOnProgressListener { progress ->
                if (newId > 0 && progress.totalBytes > 0 && lastPersistedTotals[newId] != progress.totalBytes) {
                    lastPersistedTotals[newId] = progress.totalBytes
                    updateDownloadProgress(context, newId, progress.totalBytes)
                }
            }
            val carriedTotalBytes = getDownloadMeta(context, oldDownloadId)["totalBytes"]?.toLongOrNull() ?: 0L
            removeDownload(context, oldDownloadId)
            saveDownloadInfo(context, newId, title, quality, size, fileName, posterUrl, searchTitle, tmdbId, isTv, season, episode, oldUrl)
            if (carriedTotalBytes > 0) updateDownloadProgress(context, newId, carriedTotalBytes)

            request.start(object : com.downloader.OnDownloadListener {
                    override fun onDownloadComplete() {
                        Log.d(TAG, "Download completed (resumed): $fileName")
                        onDownloadFinished(context, newId, fileName)
                    }
                    override fun onError(error: com.downloader.Error?) {
                        Log.e(TAG, "Download error (resumed) for $fileName: ${error?.connectionException?.message ?: "Unknown"}")
                        if (newId > 0) updateDownloadStatus(context, newId, STATUS_FAILED)
                        checkAndStopServiceIfIdle(context)
                        // The stored URL is dead (403/expired): hand off to
                        // the single refresh path, once, under the same guard.
                        if (!refreshTriggered && searchTitle.isNotBlank()) {
                            refreshTriggered = true
                            refreshAfterResumeFailure(context, newId)
                        }
                    }
                })
            com.spytube.app.services.DownloadForegroundService.start(context, "$title ($quality)")
            newId
        } catch (e: Exception) {
            Log.e(TAG, "Failed to resume old link", e)
            null
        }
    }

    /** One guarded refresh after a resumed URL died; same quality only. */
    private fun refreshAfterResumeFailure(context: Context, downloadId: Long) {
        if (!retriesInFlight.add(downloadId)) return
        retryScope.launch {
            try {
                val meta = getDownloadMeta(context, downloadId)
                val searchTitle = meta["searchTitle"] ?: ""
                val tmdbId = meta["tmdbId"] ?: ""
                val isTv = meta["isTv"].toBoolean()
                val season = meta["season"]?.toIntOrNull() ?: 0
                val episode = meta["episode"]?.toIntOrNull() ?: 0
                val quality = meta["quality"] ?: ""
                val title = meta["title"] ?: ""
                val posterUrl = meta["poster"]
                if (searchTitle.isBlank()) return@launch

                val links = searchDownloadsBlocking(
                    searchTitle, tmdbId, isTv,
                    if (season > 0) season else null,
                    if (episode > 0) episode else null,
                    context = context
                )
                val newLink = links.firstOrNull {
                    sanitizeQuality(it.quality).equals(sanitizeQuality(quality), ignoreCase = true)
                }
                if (newLink != null) {
                    startDownloadBlocking(context, newLink, title, posterUrl, searchTitle, tmdbId, isTv, season, episode, downloadId)
                } else {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "That quality is unavailable right now. Retry later.", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Refresh after resume failure failed", e)
            } finally {
                retriesInFlight.remove(downloadId)
            }
        }
    }

    /** Kept for existing callers: now delegates to the single retry owner. */
    fun resumeOldLink(context: Context, oldDownloadId: Long): Boolean =
        retryDownload(context, oldDownloadId)

    /** Kept for existing callers: now delegates to the single retry owner. */
    fun refreshDownloadLink(context: Context, oldDownloadId: Long) {
        retryDownload(context, oldDownloadId)
    }
    private fun completedMeta(context: Context, downloadId: Long): Map<String, String>? {
        if (deriveStatus(context, downloadId) != STATUS_COMPLETED) return null
        val meta = getDownloadMeta(context, downloadId)
        val file = resolveDownloadFile(context, meta["file"] ?: "") ?: return null
        val result = meta.toMutableMap()
        result["downloadId"] = downloadId.toString()
        result["localUri"] = file.toURI().toString()
        return result
    }

    // Helper to find a completed download by title
    @JvmStatic
    fun getCompletedDownloadMeta(context: Context, targetTitle: String): Map<String, String>? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        for (id in getDownloadIds(context)) {
            if (prefs.getString("dl_${id}_title", "") == targetTitle) {
                completedMeta(context, id)?.let { return it }
            }
        }
        return null
    }

    /**
     * Completed download for one exact item (media type + TMDB id + S/E).
     * Falls back to the title lookup for legacy records saved without an
     * id, so older downloads keep working.
     */
    @JvmStatic
    fun getCompletedDownloadMetaById(
        context: Context, tmdbId: String, isTv: Boolean,
        season: Int, episode: Int, fallbackTitle: String
    ): Map<String, String>? {
        if (tmdbId.isNotBlank()) {
            for (id in getDownloadIds(context)) {
                val meta = getDownloadMeta(context, id)
                val sameItem = (meta["tmdbId"] ?: "") == tmdbId &&
                    meta["isTv"].toBoolean() == isTv &&
                    (!isTv || ((meta["season"]?.toIntOrNull() ?: 0) == season &&
                        (meta["episode"]?.toIntOrNull() ?: 0) == episode))
                if (sameItem) completedMeta(context, id)?.let { return it }
            }
        }
        return if (fallbackTitle.isNotBlank()) getCompletedDownloadMeta(context, fallbackTitle) else null
    }

    // Helper to completely delete a downloaded file and record from Java or Kotlin
    @JvmStatic
    fun removeDownloadAndFile(context: Context, downloadId: Long) {
        PRDownloader.cancel(downloadId.toInt())
        val meta = getDownloadMeta(context, downloadId)
        val fileName = meta["file"] ?: ""
        if (fileName.isNotEmpty()) {
            // Filenames are unique per item, and deletes stay inside the
            // two download dirs — one download can never remove another's.
            val name = safeFileName(fileName)
            for (dir in listOf(downloadDir(context), legacyDownloadDir())) {
                val file = File(dir, name)
                if (file.exists()) file.delete()
                val tempFile = File(dir, "$name.temp")
                if (tempFile.exists()) tempFile.delete()
            }
        }
        removeDownload(context, downloadId)
        checkAndStopServiceIfIdle(context)
    }
}
