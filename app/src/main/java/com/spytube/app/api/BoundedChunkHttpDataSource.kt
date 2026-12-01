package com.spytube.app.api

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import okhttp3.Call
import okhttp3.Headers
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.Collections
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Media3 [HttpDataSource] backed by [DohTunnel.client] that:
 * 1. Bypasses ISP DNS poisoning via DoH and reuses HTTP/2 connections cleanly.
 * 2. Sanitizes unsafe URL path/redirect characters (spaces, `[`, `]`) and strips `Referer`/`Origin`
 *    headers on direct cloud/worker storage origins (matching webapp stream-proxy behavior).
 * 3. Fetches streams requiring bounded ranges (`.workers.dev` GDrive proxies, or hosts that
 *    reject open-ended requests with HTTP 403) in sequential bounded 4 MB `Range` slices so
 *    upstream returns `HTTP 206 Partial Content` instead of `403 downloadQuotaExceeded`.
 */
@UnstableApi
class BoundedChunkHttpDataSource private constructor(
    private val callFactory: Call.Factory,
    private val userAgent: String,
    private val defaultRequestProperties: MutableMap<String, String>,
    private val chunkSizeBytes: Long,
    private val totalLengthCache: ConcurrentHashMap<String, Long>,
    private val boundedHostCache: ConcurrentHashMap<String, Boolean>
) : BaseDataSource(/* isNetwork = */ true), HttpDataSource {

    data class ContentRangeInfo(
        val start: Long,
        val endInclusive: Long,
        val totalLength: Long // C.LENGTH_UNSET (-1L) when server sends '/*'
    )

    class Factory(
        private val userAgent: String = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        private val chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES
    ) : HttpDataSource.Factory {

        private val requestProperties = HashMap<String, String>()
        private val totalLengthCache = ConcurrentHashMap<String, Long>()
        private val boundedHostCache = ConcurrentHashMap<String, Boolean>()

        private val streamingClient: Call.Factory by lazy {
            DohTunnel.client.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .build()
        }

        override fun setDefaultRequestProperties(defaultRequestProperties: Map<String, String>): HttpDataSource.Factory {
            synchronized(requestProperties) {
                requestProperties.clear()
                requestProperties.putAll(defaultRequestProperties)
            }
            return this
        }

        override fun createDataSource(): HttpDataSource {
            val propsCopy = synchronized(requestProperties) { HashMap(requestProperties) }
            return BoundedChunkHttpDataSource(
                callFactory = streamingClient,
                userAgent = userAgent,
                defaultRequestProperties = propsCopy,
                chunkSizeBytes = chunkSizeBytes,
                totalLengthCache = totalLengthCache,
                boundedHostCache = boundedHostCache
            )
        }
    }

    private val instanceRequestProperties = HashMap<String, String>(defaultRequestProperties)

    private var activeDataSpec: DataSpec? = null
    private var opened = false
    private var resolvedUri: Uri? = null
    private var canonicalUrlKey: String = ""

    private var currentResponse: Response? = null
    private var currentInputStream: InputStream? = null
    private var currentResponseCode: Int = -1
    private var currentResponseHeaders: Map<String, List<String>> = emptyMap()

    private var useBoundedMode = false
    private var isChunkedStream = false
    private var knownTotalLength: Long = C.LENGTH_UNSET.toLong()
    private var currentPos: Long = 0L
    private var logicalBytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var chunkBytesRemaining: Long = C.LENGTH_UNSET.toLong()

    private data class PrefetchKey(
        val url: String,
        val startPos: Long,
        val endInclusive: Long?
    )

    private class PrefetchSlot(
        val key: PrefetchKey,
        val cancelled: AtomicBoolean,
        val responseRef: java.util.concurrent.atomic.AtomicReference<OpenSliceResult?>,
        val future: Future<OpenSliceResult>
    )

    @Volatile
    private var prefetchSlot: PrefetchSlot? = null

    override fun setRequestProperty(name: String, value: String) {
        synchronized(instanceRequestProperties) {
            instanceRequestProperties[name] = value
        }
    }

    override fun clearRequestProperty(name: String) {
        synchronized(instanceRequestProperties) {
            instanceRequestProperties.remove(name)
        }
    }

    override fun clearAllRequestProperties() {
        synchronized(instanceRequestProperties) {
            instanceRequestProperties.clear()
        }
    }

    override fun getResponseCode(): Int = if (opened) currentResponseCode else -1

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (opened) currentResponseHeaders else emptyMap()

    override fun getUri(): Uri? = resolvedUri ?: activeDataSpec?.uri

    override fun open(dataSpec: DataSpec): Long {
        cancelPendingPrefetchQuietly()
        this.activeDataSpec = dataSpec
        transferInitializing(dataSpec)

        val initialUrl = PlaybackSourcePolicy.sanitizeStreamUrl(
            PlaybackSourcePolicy.unwrapStreamProxyUrl(dataSpec.uri.toString())
        )
        canonicalUrlKey = initialUrl
        currentPos = dataSpec.position.coerceAtLeast(0L)
        knownTotalLength = totalLengthCache[canonicalUrlKey] ?: C.LENGTH_UNSET.toLong()

        val initialHost = Uri.parse(initialUrl).host?.lowercase(Locale.ROOT).orEmpty()
        useBoundedMode = PlaybackSourcePolicy.requiresBoundedRange(initialUrl) ||
            (boundedHostCache[initialHost] == true && !PlaybackSourcePolicy.isM3u8Url(initialUrl))

        if (knownTotalLength > 0L && currentPos >= knownTotalLength) {
            // Seeking right at/past EOF
            if (currentPos > knownTotalLength) {
                throw HttpDataSourceException(
                    DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE),
                    dataSpec,
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    HttpDataSourceException.TYPE_OPEN
                )
            }
            opened = true
            isChunkedStream = false
            logicalBytesRemaining = 0L
            chunkBytesRemaining = 0L
            transferStarted(dataSpec)
            return 0L
        }

        val propsSnapshot = buildRequestPropertiesSnapshot(dataSpec)
        val rangeEnd = computeSliceEnd(currentPos, dataSpec.length, knownTotalLength, useBoundedMode, initialUrl)
        var openResult = tryOpenSliceWithRedirect(propsSnapshot, dataSpec, initialUrl, currentPos, rangeEnd)
        if (openResult.requiresBounded) {
            useBoundedMode = true
        }

        // Adaptive 403 -> bounded Range fallback when an unknown host rejects open-ended GET/Range
        if (openResult.code == 403 && !useBoundedMode && !PlaybackSourcePolicy.isM3u8Url(initialUrl)) {
            openResult.closeQuietly()
            Log.d(TAG, "HTTP 403 on unbounded open for host=$initialHost; retrying with 4MB bounded Range")
            useBoundedMode = true
            if (initialHost.isNotEmpty()) {
                boundedHostCache[initialHost] = true
            }
            val boundedEnd = computeSliceEnd(currentPos, dataSpec.length, knownTotalLength, bounded = true, url = initialUrl)
            openResult = tryOpenSliceWithRedirect(propsSnapshot, dataSpec, initialUrl, currentPos, boundedEnd)
        }

        // Large-slice safety net: if a big slice is refused, pin this host to 4 MB slices and retry once.
        if (useBoundedMode && isRetryableSliceFailure(openResult.code) && isLargeSliceFor(initialUrl)) {
            openResult.closeQuietly()
            markHostSmall(initialUrl)
            val smallEnd = computeSliceEnd(currentPos, dataSpec.length, knownTotalLength, bounded = true, url = initialUrl)
            openResult = tryOpenSliceWithRedirect(propsSnapshot, dataSpec, initialUrl, currentPos, smallEnd)
        }

        val response = openResult.response
        val code = openResult.code
        currentResponseCode = code
        currentResponseHeaders = response.headers.toMultimap()
        resolvedUri = Uri.parse(openResult.finalUrl)

        if (code == 416) {
            val crHeader = response.header("Content-Range")
            val totalFrom416 = parseTotalFromUnsatisfiableRange(crHeader)
            if (totalFrom416 > 0L) {
                knownTotalLength = totalFrom416
                totalLengthCache[canonicalUrlKey] = totalFrom416
            }
            openResult.closeQuietly()
            throw HttpDataSourceException(
                DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE),
                dataSpec,
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                HttpDataSourceException.TYPE_OPEN
            )
        }

        if (code !in 200..299) {
            val errBody = try {
                response.body?.bytes()?.take(2048)?.toByteArray() ?: ByteArray(0)
            } catch (_: Exception) {
                ByteArray(0)
            }
            openResult.closeQuietly()
            throw HttpDataSource.InvalidResponseCodeException(
                code,
                response.message,
                null,
                currentResponseHeaders,
                dataSpec,
                errBody
            )
        }

        val sliceLen = attachSliceResponse(response, code, currentPos, dataSpec.length, dataSpec)

        opened = true
        transferStarted(dataSpec)

        val returnLength = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            knownTotalLength > 0L -> (knownTotalLength - currentPos).coerceAtLeast(0L)
            !isChunkedStream && chunkBytesRemaining >= 0L -> chunkBytesRemaining
            else -> C.LENGTH_UNSET.toLong()
        }
        logicalBytesRemaining = returnLength
        scheduleNextSlicePrefetch(
            spec = dataSpec,
            sliceUrl = PlaybackSourcePolicy.sanitizeStreamUrl(openResult.finalUrl),
            currentSliceStart = currentPos,
            currentSliceLen = sliceLen,
            currentLogicalRemaining = returnLength,
            propsSnapshot = propsSnapshot
        )
        return returnLength
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val spec = activeDataSpec ?: return C.RESULT_END_OF_INPUT

        while (true) {
            if (logicalBytesRemaining == 0L) {
                return C.RESULT_END_OF_INPUT
            }

            if (chunkBytesRemaining == 0L) {
                if (!openNextBoundedSlice(spec)) {
                    return C.RESULT_END_OF_INPUT
                }
            }

            val stream = currentInputStream ?: return C.RESULT_END_OF_INPUT
            val maxToRead = minOf(
                length.toLong(),
                if (logicalBytesRemaining != C.LENGTH_UNSET.toLong()) logicalBytesRemaining else Long.MAX_VALUE,
                if (chunkBytesRemaining != C.LENGTH_UNSET.toLong()) chunkBytesRemaining else Long.MAX_VALUE
            ).toInt().coerceAtLeast(1)

            val readCount = try {
                stream.read(buffer, offset, maxToRead)
            } catch (e: IOException) {
                throw HttpDataSourceException.createForIOException(e, spec, HttpDataSourceException.TYPE_READ)
            }

            if (readCount == -1) {
                if (isChunkedStream && shouldContinueChunking()) {
                    if (!openNextBoundedSlice(spec)) {
                        return C.RESULT_END_OF_INPUT
                    }
                    continue
                }
                return C.RESULT_END_OF_INPUT
            }

            currentPos += readCount
            if (chunkBytesRemaining != C.LENGTH_UNSET.toLong()) {
                chunkBytesRemaining = (chunkBytesRemaining - readCount).coerceAtLeast(0L)
            }
            if (logicalBytesRemaining != C.LENGTH_UNSET.toLong()) {
                logicalBytesRemaining = (logicalBytesRemaining - readCount).coerceAtLeast(0L)
            }
            bytesTransferred(readCount)
            return readCount
        }
    }

    override fun close() {
        cancelPendingPrefetchQuietly()
        try {
            closeCurrentConnectionQuietly()
        } finally {
            activeDataSpec = null
            resolvedUri = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    private fun shouldContinueChunking(): Boolean {
        if (logicalBytesRemaining == 0L) return false
        if (knownTotalLength > 0L && currentPos >= knownTotalLength) return false
        return true
    }

    private fun openNextBoundedSlice(spec: DataSpec): Boolean {
        if (!isChunkedStream || !shouldContinueChunking()) return false
        closeCurrentConnectionQuietly()

        val sliceUrl = resolvedUri?.toString()?.let { PlaybackSourcePolicy.sanitizeStreamUrl(it) }
            ?: PlaybackSourcePolicy.sanitizeStreamUrl(spec.uri.toString())
        val nextEnd = computeSliceEnd(currentPos, logicalBytesRemaining, knownTotalLength, bounded = true, url = sliceUrl)
        if (nextEnd != null && nextEnd < currentPos) {
            return false
        }

        val propsSnapshot = buildRequestPropertiesSnapshot(spec)
        val slot = prefetchSlot
        prefetchSlot = null

        var res: OpenSliceResult? = null
        if (slot != null) {
            if (slot.key.startPos == currentPos && slot.key.endInclusive == nextEnd && slot.key.url == sliceUrl) {
                res = try {
                    slot.future.get()
                    slot.responseRef.getAndSet(null)
                } catch (_: Exception) {
                    slot.responseRef.getAndSet(null)?.closeQuietly()
                    null
                }
            } else {
                cancelSlotQuietly(slot)
            }
        }

        if (res == null) {
            res = tryOpenSliceWithRedirect(propsSnapshot, spec, sliceUrl, currentPos, nextEnd)
        }
        if (res.requiresBounded) {
            useBoundedMode = true
        }

        if (isRetryableSliceFailure(res.code) && isLargeSliceFor(sliceUrl)) {
            res.closeQuietly()
            markHostSmall(sliceUrl)
            val smallEnd = computeSliceEnd(currentPos, logicalBytesRemaining, knownTotalLength, bounded = true, url = sliceUrl)
            res = tryOpenSliceWithRedirect(propsSnapshot, spec, sliceUrl, currentPos, smallEnd)
        }

        val code = res.code
        if (code == 416) {
            val totalFrom416 = parseTotalFromUnsatisfiableRange(res.response.header("Content-Range"))
            if (totalFrom416 > 0L) {
                knownTotalLength = totalFrom416
                totalLengthCache[canonicalUrlKey] = totalFrom416
            }
            res.closeQuietly()
            return false
        }
        if (code !in 200..299) {
            val errBody = try {
                res.response.body?.bytes()?.take(2048)?.toByteArray() ?: ByteArray(0)
            } catch (_: Exception) {
                ByteArray(0)
            }
            val headersMap = res.response.headers.toMultimap()
            val msg = res.response.message
            res.closeQuietly()
            throw HttpDataSource.InvalidResponseCodeException(code, msg, null, headersMap, spec, errBody)
        }

        val attachedUrl = PlaybackSourcePolicy.sanitizeStreamUrl(res.finalUrl)
        resolvedUri = Uri.parse(attachedUrl)
        val sliceLen = attachSliceResponse(res.response, code, currentPos, logicalBytesRemaining, spec)
        scheduleNextSlicePrefetch(
            spec = spec,
            sliceUrl = attachedUrl,
            currentSliceStart = currentPos,
            currentSliceLen = sliceLen,
            currentLogicalRemaining = logicalBytesRemaining,
            propsSnapshot = propsSnapshot
        )
        return true
    }

    private fun attachSliceResponse(
        response: Response,
        code: Int,
        expectedStart: Long,
        specLength: Long,
        spec: DataSpec
    ): Long {
        currentResponse = response
        val body = response.body ?: throw HttpDataSourceException(
            "Empty response body",
            spec,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            HttpDataSourceException.TYPE_OPEN
        )
        val stream = body.byteStream()
        currentInputStream = stream

        val contentLength = body.contentLength()
        if (code == 206) {
            val cr = parseContentRangeHeader(response.header("Content-Range"))
            if (cr != null && cr.totalLength > 0L) {
                knownTotalLength = cr.totalLength
                totalLengthCache[canonicalUrlKey] = cr.totalLength
            }
            val sliceLen = when {
                cr != null && cr.endInclusive >= cr.start -> (cr.endInclusive - cr.start + 1L)
                contentLength >= 0L -> contentLength
                else -> C.LENGTH_UNSET.toLong()
            }
            chunkBytesRemaining = sliceLen
            isChunkedStream = useBoundedMode || (knownTotalLength > 0L && (expectedStart + (sliceLen.coerceAtLeast(0L))) < knownTotalLength)
            return sliceLen
        } else {
            // HTTP 200 OK (full stream without Range support, or full-file open)
            isChunkedStream = false
            if (expectedStart > 0L) {
                skipExactly(stream, expectedStart, spec)
            }
            chunkBytesRemaining = if (contentLength >= 0L) {
                (contentLength - expectedStart).coerceAtLeast(0L)
            } else {
                C.LENGTH_UNSET.toLong()
            }
            if (specLength == C.LENGTH_UNSET.toLong() && contentLength > 0L) {
                knownTotalLength = contentLength
                totalLengthCache[canonicalUrlKey] = contentLength
            }
            return chunkBytesRemaining
        }
    }

    private fun skipExactly(stream: InputStream, bytesToSkip: Long, spec: DataSpec) {
        if (bytesToSkip <= 0L) return
        val skipBuf = ByteArray(4096)
        var remaining = bytesToSkip
        while (remaining > 0L) {
            if (Thread.currentThread().isInterrupted) {
                throw HttpDataSourceException(
                    InterruptedIOException(),
                    spec,
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                    HttpDataSourceException.TYPE_OPEN
                )
            }
            val read = try {
                stream.read(skipBuf, 0, minOf(remaining, skipBuf.size.toLong()).toInt())
            } catch (e: IOException) {
                throw HttpDataSourceException.createForIOException(e, spec, HttpDataSourceException.TYPE_OPEN)
            }
            if (read == -1) {
                throw HttpDataSourceException(
                    DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE),
                    spec,
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    HttpDataSourceException.TYPE_OPEN
                )
            }
            remaining -= read
        }
    }

    private data class OpenSliceResult(
        val response: Response,
        val code: Int,
        val finalUrl: String,
        val requiresBounded: Boolean
    ) {
        fun closeQuietly() {
            try { response.close() } catch (_: Exception) {}
        }
    }

    private fun buildRequestPropertiesSnapshot(spec: DataSpec): Map<String, String> {
        val mergedProps = synchronized(instanceRequestProperties) { HashMap(instanceRequestProperties) }
        spec.httpRequestHeaders.forEach { (k, v) -> mergedProps[k] = v }
        return mergedProps
    }

    private fun scheduleNextSlicePrefetch(
        spec: DataSpec,
        sliceUrl: String,
        currentSliceStart: Long,
        currentSliceLen: Long,
        currentLogicalRemaining: Long,
        propsSnapshot: Map<String, String>
    ) {
        if (!isChunkedStream || spec.httpMethod == DataSpec.HTTP_METHOD_HEAD || currentSliceLen <= 0L) return
        val nextStart = currentSliceStart + currentSliceLen
        if (knownTotalLength > 0L && nextStart >= knownTotalLength) return
        val remainingAfterCurrent = if (currentLogicalRemaining != C.LENGTH_UNSET.toLong()) {
            val rem = currentLogicalRemaining - currentSliceLen
            if (rem <= 0L) return else rem
        } else {
            C.LENGTH_UNSET.toLong()
        }
        val nextEnd = computeSliceEnd(nextStart, remainingAfterCurrent, knownTotalLength, bounded = true, url = sliceUrl)
        if (nextEnd != null && nextEnd < nextStart) return

        cancelPendingPrefetchQuietly()
        val cancelled = AtomicBoolean(false)
        val responseRef = java.util.concurrent.atomic.AtomicReference<OpenSliceResult?>(null)
        val key = PrefetchKey(sliceUrl, nextStart, nextEnd)
        try {
            val future = PREFETCH_EXECUTOR.submit(Callable<OpenSliceResult> {
                if (cancelled.get() || Thread.currentThread().isInterrupted) {
                    throw InterruptedIOException("Prefetch cancelled")
                }
                val result = tryOpenSliceWithRedirect(propsSnapshot, spec, sliceUrl, nextStart, nextEnd, cancelled)
                responseRef.set(result)
                if (cancelled.get() || Thread.currentThread().isInterrupted) {
                    responseRef.getAndSet(null)?.closeQuietly()
                    throw InterruptedIOException("Prefetch cancelled after connect")
                }
                result
            })
            prefetchSlot = PrefetchSlot(key, cancelled, responseRef, future)
        } catch (_: Exception) {
            // Non-fatal: fallback to direct synchronous open
        }
    }

    private fun cancelPendingPrefetchQuietly() {
        val slot = prefetchSlot
        prefetchSlot = null
        if (slot != null) {
            cancelSlotQuietly(slot)
        }
    }

    private fun cancelSlotQuietly(slot: PrefetchSlot) {
        slot.cancelled.set(true)
        slot.responseRef.getAndSet(null)?.closeQuietly()
        slot.future.cancel(true)
        slot.responseRef.getAndSet(null)?.closeQuietly()
    }

    private fun tryOpenSliceWithRedirect(
        mergedProps: Map<String, String>,
        spec: DataSpec,
        startUrl: String,
        startPos: Long,
        endInclusive: Long?,
        cancelled: AtomicBoolean? = null
    ): OpenSliceResult {
        var currentUrl = startUrl
        var discoveredBounded = false

        for (hop in 0..MAX_REDIRECTS) {
            if (cancelled?.get() == true) {
                throw HttpDataSourceException(
                    InterruptedIOException(),
                    spec,
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                    HttpDataSourceException.TYPE_OPEN
                )
            }
            val stripRefs = PlaybackSourcePolicy.shouldStripRefererAndOrigin(currentUrl)
            val headersBuilder = Headers.Builder()
            headersBuilder.set("User-Agent", userAgent)
            for ((k, v) in mergedProps) {
                if (k.equals("Range", ignoreCase = true) || k.equals("User-Agent", ignoreCase = true)) continue
                if (stripRefs && (k.equals("Referer", ignoreCase = true) || k.equals("Origin", ignoreCase = true))) {
                    continue
                }
                headersBuilder.set(k, v)
            }
            val rangeHeader = buildRangeHeader(startPos, endInclusive)
            if (rangeHeader != null) {
                headersBuilder.set("Range", rangeHeader)
            }

            val reqBuilder = Request.Builder()
                .url(currentUrl)
                .headers(headersBuilder.build())
            if (spec.httpMethod == DataSpec.HTTP_METHOD_HEAD) {
                reqBuilder.head()
            } else {
                reqBuilder.get()
            }

            val response = try {
                callFactory.newCall(reqBuilder.build()).execute()
            } catch (e: IOException) {
                throw HttpDataSourceException.createForIOException(e, spec, HttpDataSourceException.TYPE_OPEN)
            }

            val code = response.code
            if (code == 300 || code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = response.header("Location")
                response.close()
                if (location.isNullOrBlank()) {
                    throw HttpDataSourceException(
                        "Redirect $code with missing Location header",
                        spec,
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                        HttpDataSourceException.TYPE_OPEN
                    )
                }
                val nextUrl = PlaybackSourcePolicy.resolveRedirectUrl(currentUrl, location)
                val nextHost = Uri.parse(nextUrl).host?.lowercase(Locale.ROOT).orEmpty()
                if (PlaybackSourcePolicy.requiresBoundedRange(nextUrl)) {
                    discoveredBounded = true
                    if (nextHost.isNotEmpty()) boundedHostCache[nextHost] = true
                }
                currentUrl = nextUrl
                continue
            }

            return OpenSliceResult(response, code, currentUrl, discoveredBounded)
        }

        throw HttpDataSourceException(
            "Too many redirects (> $MAX_REDIRECTS)",
            spec,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            HttpDataSourceException.TYPE_OPEN
        )
    }

    /**
     * Slice size for [url]'s host: [PlaybackTuning.FAST_SLICES_ENABLED] uses large slices, but a host
     * that ever rejected a large slice (403 / 429 / 5xx) is pinned to the original small slices for
     * the rest of the app session.
     */
    private fun effectiveChunkSize(url: String): Long {
        if (!PlaybackTuning.FAST_SLICES_ENABLED) return chunkSizeBytes
        val host = try { Uri.parse(url).host?.lowercase(Locale.ROOT).orEmpty() } catch (_: Exception) { "" }
        return if (host.isNotEmpty() && SMALL_SLICE_HOSTS.containsKey(host)) {
            SAFE_CHUNK_SIZE_BYTES
        } else {
            maxOf(chunkSizeBytes, PlaybackTuning.FAST_SLICE_BYTES)
        }
    }

    private fun isLargeSliceFor(url: String): Boolean =
        PlaybackTuning.FAST_SLICES_ENABLED && effectiveChunkSize(url) > SAFE_CHUNK_SIZE_BYTES

    private fun markHostSmall(url: String) {
        val host = try { Uri.parse(url).host?.lowercase(Locale.ROOT).orEmpty() } catch (_: Exception) { "" }
        if (host.isNotEmpty()) SMALL_SLICE_HOSTS[host] = true
        Log.w(TAG, "Large slice rejected by $host; falling back to ${SAFE_CHUNK_SIZE_BYTES / 1024 / 1024} MB slices")
    }

    private fun isRetryableSliceFailure(code: Int) = code == 403 || code == 429 || code in 500..599

    private fun computeSliceEnd(
        startPos: Long,
        requestedLength: Long,
        totalLength: Long,
        bounded: Boolean,
        url: String = canonicalUrlKey
    ): Long? {
        if (!bounded) {
            return if (requestedLength != C.LENGTH_UNSET.toLong()) startPos + requestedLength - 1L else null
        }
        var end = startPos + effectiveChunkSize(url) - 1L
        if (requestedLength != C.LENGTH_UNSET.toLong()) {
            end = minOf(end, startPos + requestedLength - 1L)
        }
        if (totalLength > 0L) {
            end = minOf(end, totalLength - 1L)
        }
        return end
    }

    private fun closeCurrentConnectionQuietly() {
        try {
            currentInputStream?.close()
        } catch (_: Exception) {
        } finally {
            currentInputStream = null
        }
        try {
            currentResponse?.close()
        } catch (_: Exception) {
        } finally {
            currentResponse = null
        }
        chunkBytesRemaining = C.LENGTH_UNSET.toLong()
    }

    companion object {
        private const val TAG = "BoundedChunkDataSource"
        private const val MAX_REDIRECTS = 6
        const val DEFAULT_CHUNK_SIZE_BYTES = 4L * 1024L * 1024L // 4 MB slices (accepted with HTTP 206 by GDrive workers)
        const val SAFE_CHUNK_SIZE_BYTES = DEFAULT_CHUNK_SIZE_BYTES

        /** Hosts that rejected a large slice this session; they stay on small slices. */
        private val SMALL_SLICE_HOSTS = ConcurrentHashMap<String, Boolean>()

        private val PREFETCH_THREAD_SEQ = AtomicInteger(1)
        private val PREFETCH_EXECUTOR: ExecutorService = Executors.newCachedThreadPool { r ->
            Thread(r, "ChunkPrefetch-${PREFETCH_THREAD_SEQ.getAndIncrement()}").apply {
                isDaemon = true
            }
        }

        private val CONTENT_RANGE_PATTERN = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
        private val CONTENT_RANGE_UNSATISFIABLE = Regex("""bytes\s+\*/(\d+)""", RegexOption.IGNORE_CASE)

        fun buildRangeHeader(startPos: Long, endInclusive: Long?): String? {
            return when {
                endInclusive != null && endInclusive >= startPos -> "bytes=$startPos-$endInclusive"
                startPos > 0L -> "bytes=$startPos-"
                else -> null
            }
        }

        fun parseContentRangeHeader(header: String?): ContentRangeInfo? {
            if (header.isNullOrBlank()) return null
            val m = CONTENT_RANGE_PATTERN.find(header) ?: return null
            val start = m.groupValues[1].toLongOrNull() ?: return null
            val end = m.groupValues[2].toLongOrNull() ?: return null
            val totalStr = m.groupValues[3]
            val total = if (totalStr == "*") C.LENGTH_UNSET.toLong() else (totalStr.toLongOrNull() ?: C.LENGTH_UNSET.toLong())
            return ContentRangeInfo(start, end, total)
        }

        fun parseTotalFromUnsatisfiableRange(header: String?): Long {
            if (header.isNullOrBlank()) return C.LENGTH_UNSET.toLong()
            val m = CONTENT_RANGE_UNSATISFIABLE.find(header) ?: return C.LENGTH_UNSET.toLong()
            return m.groupValues[1].toLongOrNull() ?: C.LENGTH_UNSET.toLong()
        }
    }
}
