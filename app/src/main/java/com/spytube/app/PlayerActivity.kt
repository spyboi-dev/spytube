package com.spytube.app

import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Rational
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.spytube.app.ui.components.GlassMaterial
import com.spytube.app.ui.components.LocalGyroAngle
import com.spytube.app.ui.components.refractiveEdge
import com.spytube.app.ui.components.rememberGyroAngle
import com.spytube.app.ui.components.safeGlass
import com.spytube.app.ui.components.safeLayerBackdrop
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.layout.ContentScale
import com.spytube.app.models.SeasonDetailResponse
import com.spytube.app.api.ApiClient
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.MediaMetadata
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.spytube.app.api.BoundedChunkHttpDataSource
import com.spytube.app.api.NxShaExtractor
import com.spytube.app.api.PlaybackSourcePolicy
import com.spytube.app.models.PlaybackResumeStore
import com.spytube.app.models.MediaItem
import com.spytube.app.models.WatchHistoryManager
import kotlinx.coroutines.delay
import java.util.Locale

fun formatQualityButtonLabel(raw: String): String {
    val q = raw.lowercase().trim()
    return when {
        q.isEmpty() || q == "auto" || q.startsWith("auto") -> "Quality"
        q.contains("2160") || q.contains("4k") -> "2160p"
        q.contains("1440") || q.contains("2k") -> "1440p"
        q.contains("1080") || q.contains("fhd") -> "1080p"
        q.contains("720") || q.contains("hd") -> "720p"
        q.contains("480") || q.contains("sd") -> "480p"
        q.contains("360") -> "360p"
        else -> {
            val m = Regex("""(\d{3,4})p?""").find(raw)
            if (m != null) "${m.groupValues[1]}p" else "Quality"
        }
    }
}

fun getAudioTrackDisplayName(format: androidx.media3.common.Format, index: Int, totalAudioTracks: Int): String {
    val lang = format.language?.lowercase()?.trim() ?: ""
    val label = format.label?.lowercase()?.trim() ?: ""

    // 1. Check ISO 639-1 / 639-2 language tag FIRST (ground truth in MKV/MP4/HLS)
    val langFromCode = when (lang) {
        "hi", "hin", "hindi" -> "Hindi"
        "en", "eng", "english" -> "English"
        "ta", "tam", "tamil" -> "Tamil"
        "te", "tel", "telugu" -> "Telugu"
        "bn", "ben", "bengali" -> "Bengali"
        "pa", "pan", "punjabi" -> "Punjabi"
        "mr", "mar", "marathi" -> "Marathi"
        "gu", "guj", "gujarati" -> "Gujarati"
        "ml", "mal", "malayalam" -> "Malayalam"
        "kn", "kan", "kannada" -> "Kannada"
        "ja", "jpn", "japanese" -> "Japanese"
        "ko", "kor", "korean" -> "Korean"
        "es", "spa", "spanish" -> "Spanish"
        "fr", "fra", "fre", "french" -> "French"
        "de", "deu", "ger", "german" -> "German"
        "zh", "zho", "chi", "chinese" -> "Chinese"
        else -> null
    }
    if (langFromCode != null) return langFromCode

    // 2. If lang is "und" or empty, inspect track-specific label (e.g. "Hindi DDP 5.1")
    if (label.isNotBlank()) {
        val labelName = when {
            label.contains("hindi") && !label.contains("english") -> "Hindi"
            label.contains("english") && !label.contains("hindi") -> "English"
            label.contains("tamil") && !label.contains("telugu") -> "Tamil"
            label.contains("telugu") -> "Telugu"
            label.contains("bengali") -> "Bengali"
            label.contains("punjabi") -> "Punjabi"
            label.contains("marathi") -> "Marathi"
            label.contains("gujarati") -> "Gujarati"
            label.contains("malayalam") -> "Malayalam"
            label.contains("kannada") -> "Kannada"
            label.contains("spanish") -> "Spanish"
            label.contains("french") -> "French"
            label.contains("german") -> "German"
            label.contains("japanese") -> "Japanese"
            label.contains("korean") -> "Korean"
            label.contains("chinese") -> "Chinese"
            else -> format.label
        }
        if (labelName != null) return labelName
    }

    // 3. Fallback to standard Locale or Track number
    if (lang.isNotBlank() && lang != "und") {
        try {
            return Locale.forLanguageTag(lang).displayLanguage.replaceFirstChar { it.uppercase() }
        } catch (_: Exception) {}
    }

    return if (totalAudioTracks > 1) "Audio ${index + 1}" else "Default"
}

fun getSubtitleDisplayName(langOrCode: String): String {
    val l = langOrCode.lowercase().trim()
    return when (l) {
        "en", "eng", "english" -> "English"
        "hi", "hin", "hindi" -> "Hindi"
        "es", "spa", "spanish" -> "Spanish"
        "fr", "fre", "fra", "french" -> "French"
        "ar", "ara", "arabic" -> "Arabic"
        "bn", "ben", "bengali" -> "Bengali"
        "de", "ger", "deu", "german" -> "German"
        "it", "ita", "italian" -> "Italian"
        "pt", "por", "pob", "portuguese" -> "Portuguese"
        "ru", "rus", "russian" -> "Russian"
        "ja", "jpn", "japanese" -> "Japanese"
        "ko", "kor", "korean" -> "Korean"
        "zh", "zho", "chi", "zhc", "zht", "chinese" -> "Chinese"
        else -> try {
            val loc = Locale.forLanguageTag(l)
            if (loc.displayLanguage.isNotBlank()) loc.displayLanguage.replaceFirstChar { it.uppercase() } else langOrCode
        } catch (e: Exception) {
            langOrCode
        }
    }
}

data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

object SubtitleParser {
    private val TIME_REGEX = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})""")

    fun parse(content: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        val lines = content.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            val match = TIME_REGEX.find(line)
            if (match != null) {
                val start = parseTime(match.groupValues[1], match.groupValues[2], match.groupValues[3], match.groupValues[4])
                val end = parseTime(match.groupValues[5], match.groupValues[6], match.groupValues[7], match.groupValues[8])
                i++
                val textLines = mutableListOf<String>()
                while (i < lines.size && lines[i].isNotBlank()) {
                    val textLine = lines[i].trim()
                    val cleanLine = textLine.replace(Regex("<[^>]*>"), "").trim()
                    if (cleanLine.isNotBlank()) {
                        textLines.add(cleanLine)
                    }
                    i++
                }
                if (textLines.isNotEmpty()) {
                    cues.add(SubtitleCue(start, end, textLines.joinToString("\n")))
                }
            } else {
                i++
            }
        }
        return cues
    }

    private fun parseTime(h: String, m: String, s: String, ms: String): Long {
        val hours = h.toLongOrNull() ?: 0L
        val minutes = m.toLongOrNull() ?: 0L
        val seconds = s.toLongOrNull() ?: 0L
        val millis = ms.toLongOrNull() ?: 0L
        return (hours * 3600 + minutes * 60 + seconds) * 1000 + millis
    }
}

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    private var isPipMode by mutableStateOf(false)

    /** Mirrors ExoPlayer's isPlaying; PiP-on-leave only makes sense while playing. */
    @Volatile
    private var playerPlaying = false

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isPipMode = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!playerPlaying) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            } catch (ignored: Exception) {}
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // iOS full-screen cover: slide up.
        @Suppress("DEPRECATION") overridePendingTransition(R.anim.ios_cover_in, R.anim.ios_cover_out)
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this, backCallback)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        setupImmersiveFullscreen()

        val mediaItem = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getSerializableExtra("media", MediaItem::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getSerializableExtra("media") as? MediaItem
        }

        val directM3u8 = intent.getStringExtra("m3u8")
        val localUri = intent.getStringExtra("localUri")
        val season = intent.getIntExtra("season", 1)
        val episode = intent.getIntExtra("episode", 1)
        val isTv = if (intent.hasExtra("isTv")) {
            intent.getBooleanExtra("isTv", false)
        } else {
            mediaItem?.isTv ?: false
        }

        val tmdbId = intent.getStringExtra("tmdbId")
            ?: (if (mediaItem != null && mediaItem.id > 0) mediaItem.id.toString() else null)
            ?: intent.getStringExtra("mediaId")
            ?: intent.getIntExtra("id", 0).takeIf { it > 0 }?.toString()

        val passedEpisodes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            @Suppress("UNCHECKED_CAST")
            (intent.getSerializableExtra("episodes") as? ArrayList<SeasonDetailResponse.Episode>)
        } else {
            @Suppress("DEPRECATION", "UNCHECKED_CAST")
            intent.getSerializableExtra("episodes") as? ArrayList<SeasonDetailResponse.Episode>
        }

        val title = when {
            mediaItem != null -> (if (mediaItem.isTv) mediaItem.name ?: mediaItem.title else mediaItem.title ?: mediaItem.name) ?: "SPYTube"
            intent.hasExtra("title") -> intent.getStringExtra("title") ?: "SPYTube"
            else -> "SPYTube"
        }

        val year = mediaItem?.year?.takeIf { it.isNotBlank() && it != "N/A" && it != "Unknown" }

        val subtitle = if (isTv) {
            String.format(Locale.US, "Season %d • Episode %d", season, episode)
        } else {
            intent.getStringExtra("subtitle") ?: ""
        }

        // Track history
        mediaItem?.let { WatchHistoryManager.addToHistory(this, it) }

        val handleBack: () -> Unit = {
            if (isTaskRoot) {
                val homeIntent = android.content.Intent(this@PlayerActivity, MainActivity::class.java).apply {
                    flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                startActivity(homeIntent)
            }
            finish()
        }

        val initialSheetStr = intent.getStringExtra("initialSheet")
        val initSheet = when (initialSheetStr?.lowercase()) {
            "quality" -> SheetType.Quality
            "audio", "subtitles" -> SheetType.AudioSubtitles
            "episodes" -> SheetType.Episodes
            "speed" -> SheetType.Speed
            else -> SheetType.None
        }
        val initialSub = intent.getStringExtra("initialSub") ?: "Off"

        setContent {
            val gyroAngle = rememberGyroAngle()
            CompositionLocalProvider(LocalGyroAngle provides gyroAngle) {
                MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFE50914))) {
                    NetflixPlayerScreen(
                        directM3u8 = directM3u8 ?: localUri,
                        tmdbId = tmdbId,
                        isTv = isTv,
                        season = season,
                        episode = episode,
                        title = title,
                        year = year,
                        subtitle = subtitle,
                        isPip = isPipMode,
                        initialSheet = initSheet,
                        initialSub = initialSub,
                        passedEpisodes = passedEpisodes,
                        onPlayingChanged = { playing -> playerPlaying = playing },
                        onBack = handleBack
                    )
                }
            }
        }
    }

    // Predictive back: callback instead of the deprecated override, so the
    // system gesture can preview the exit (enableOnBackInvokedCallback).
    private val backCallback = object : androidx.activity.OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (isTaskRoot) {
                val homeIntent = android.content.Intent(
                    this@PlayerActivity, MainActivity::class.java
                ).apply {
                    flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                startActivity(homeIntent)
            }
            isEnabled = false
            onBackPressedDispatcher.onBackPressed()
        }
    }

    private fun setupImmersiveFullscreen() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            val controller = window.insetsController
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        } else {
            @Suppress("DEPRECATION")
            window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
        }
    }
}

enum class SheetType { None, AudioSubtitles, Quality, Speed, Episodes }

private var cachedDeviceSupportsDolbyVision: Boolean? = null

@OptIn(UnstableApi::class)
private fun deviceSupportsDolbyVision(): Boolean {
    cachedDeviceSupportsDolbyVision?.let { return it }
    val supported = try {
        MediaCodecSelector.DEFAULT
            .getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, false, false)
            .isNotEmpty()
    } catch (_: Exception) {
        false
    }
    cachedDeviceSupportsDolbyVision = supported
    return supported
}

/**
 * Rewrites Dolby Vision MIME metadata to its HEVC base layer on hardware without a DoVi decoder,
 * allowing Main10 HEVC hardware decoders to play Profile 7/8 base layers instead of failing init.
 */
@OptIn(UnstableApi::class)
private fun normalizeDoViFormatIfUnsupported(format: Format): Format {
    if (format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION || deviceSupportsDolbyVision()) {
        return format
    }
    return format.buildUpon()
        .setSampleMimeType(MimeTypes.VIDEO_H265)
        .setCodecs(null)
        .build()
}

/**
 * Video renderer that falls back from Dolby Vision tracks to the underlying HEVC base layer
 * when the device lacks a native `video/dolby-vision` decoder.
 */
@UnstableApi
private class DoViFallbackMediaCodecVideoRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    allowedJoiningTimeMs: Long,
    enableDecoderFallback: Boolean,
    eventHandler: android.os.Handler,
    eventListener: VideoRendererEventListener,
    maxDroppedFramesToNotify: Int
) : MediaCodecVideoRenderer(
    context,
    codecAdapterFactory,
    mediaCodecSelector,
    allowedJoiningTimeMs,
    enableDecoderFallback,
    eventHandler,
    eventListener,
    maxDroppedFramesToNotify
) {
    override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int {
        return super.supportsFormat(mediaCodecSelector, normalizeDoViFormatIfUnsupported(format))
    }

    override fun getDecoderInfos(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
        requiresSecureDecoder: Boolean
    ): List<MediaCodecInfo> {
        return super.getDecoderInfos(
            mediaCodecSelector,
            normalizeDoViFormatIfUnsupported(format),
            requiresSecureDecoder
        )
    }

    override fun onStreamChanged(
        formats: Array<Format>,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId
    ) {
        val normalized = Array(formats.size) { index -> normalizeDoViFormatIfUnsupported(formats[index]) }
        super.onStreamChanged(normalized, startPositionUs, offsetUs, mediaPeriodId)
    }

    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
        formatHolder.format?.let { formatHolder.format = normalizeDoViFormatIfUnsupported(it) }
        return super.onInputFormatChanged(formatHolder)
    }
}

@UnstableApi
@Composable
fun NetflixPlayerScreen(
    directM3u8: String?,
    tmdbId: String?,
    isTv: Boolean,
    season: Int,
    episode: Int,
    title: String,
    year: String? = null,
    subtitle: String,
    isPip: Boolean = false,
    initialSheet: SheetType = SheetType.None,
    initialSub: String = "Off",
    passedEpisodes: List<SeasonDetailResponse.Episode>? = null,
    onPlayingChanged: ((Boolean) -> Unit)? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val sharedBackdrop = rememberLayerBackdrop()

    var isExtracting by remember { mutableStateOf(directM3u8 == null) }
    var extractionFailed by remember { mutableStateOf(false) }
    var streamResult by remember { mutableStateOf<NxShaExtractor.StreamResult?>(null) }
    var currentSource by remember { mutableStateOf<NxShaExtractor.StreamSource?>(null) }
    var retryCount by remember { mutableIntStateOf(0) }
    var directRetryLoopCount by remember { mutableIntStateOf(0) }
    var streamRequestGeneration by remember { mutableLongStateOf(0L) }
    var activeExtractionJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val triedDirectUrls = remember { mutableSetOf<String>() }

    // Track Selector: Locked to Hindi and Best Highest Bitrate, Subtitles Disabled by default
    val trackSelector = remember {
        DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setPreferredAudioLanguage("hi")
                    .setForceHighestSupportedBitrate(true)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            )
        }
    }

    val loadControl = remember {
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000,
                50_000,
                1_500,
                4_000
            )
            // Cap buffered bytes so high-bitrate 4K cannot grow the heap
            // without bound on low-RAM devices.
            .setTargetBufferBytes(64 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
    }

    val renderersFactory = remember {
        object : DefaultRenderersFactory(context) {
            override fun buildVideoRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                eventHandler: android.os.Handler,
                eventListener: VideoRendererEventListener,
                allowedVideoJoiningTimeMs: Long,
                out: java.util.ArrayList<Renderer>
            ) {
                val tempOut = java.util.ArrayList<Renderer>()
                super.buildVideoRenderers(
                    context,
                    extensionRendererMode,
                    mediaCodecSelector,
                    enableDecoderFallback,
                    eventHandler,
                    eventListener,
                    allowedVideoJoiningTimeMs,
                    tempOut
                )
                for (renderer in tempOut) {
                    if (renderer is MediaCodecVideoRenderer) {
                        out.add(
                            DoViFallbackMediaCodecVideoRenderer(
                                context = context,
                                codecAdapterFactory = getCodecAdapterFactory(),
                                mediaCodecSelector = mediaCodecSelector,
                                allowedJoiningTimeMs = allowedVideoJoiningTimeMs,
                                enableDecoderFallback = enableDecoderFallback,
                                eventHandler = eventHandler,
                                eventListener = eventListener,
                                maxDroppedFramesToNotify = MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
                            )
                        )
                    } else {
                        out.add(renderer)
                    }
                }
            }
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)
    }

    val player = remember {
        ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .build()
    }

    DisposableEffect(Unit) {
        onDispose { player.release() }
    }

    // Google Cast: a real CastPlayer session, not a placeholder button.
    // Playback transfers between the local ExoPlayer and the receiver,
    // keeping position and the current stream.
    var isCasting by remember { mutableStateOf(false) }
    var castDeviceName by remember { mutableStateOf<String?>(null) }
    var lastStreamUrl by remember { mutableStateOf<String?>(null) }
    var lastStreamIsHls by remember { mutableStateOf(false) }
    var lastStreamTitle by remember { mutableStateOf(title) }

    val castPlayer = remember {
        runCatching { CastPlayer(CastContext.getSharedInstance(context)) }.getOrNull()
    }

    fun activePlayer(): Player = if (isCasting && castPlayer != null) castPlayer else player

    fun buildCastMediaItem(url: String, isHls: Boolean): Media3Item {
        val builder = Media3Item.Builder()
            .setUri(Uri.parse(url))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(lastStreamTitle)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
                    .build()
            )
        if (isHls) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        return builder.build()
    }

    fun loadOnCast(url: String, isHls: Boolean, startPosMs: Long) {
        val cp = castPlayer ?: return
        cp.setMediaItem(buildCastMediaItem(url, isHls), startPosMs.coerceAtLeast(0L))
        cp.prepare()
        cp.play()
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var isBuffering by remember { mutableStateOf(false) }
    var isPlaybackReady by remember { mutableStateOf(false) }
    val isLoading = isBuffering || isExtracting || !isPlaybackReady
    var sheet by remember(initialSheet) { mutableStateOf(initialSheet) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var showUnlockPrompt by remember { mutableStateOf(false) }
    var pillDragOffsetY by remember { mutableFloatStateOf(0f) }

    // Intercept back button/gesture: dismiss open sheet if any, else safely exit player
    BackHandler {
        if (sheet != SheetType.None) {
            sheet = SheetType.None
        } else {
            onBack()
        }
    }
    
    // Netflix 10-second Seek Animation state (matching reference images)
    var seekFeedbackDirection by remember { mutableIntStateOf(0) } // -1 for rewind, 1 for forward, 0 for idle
    var seekFeedbackSeconds by remember { mutableIntStateOf(0) } // accumulated: 10, 20, 30...
    var seekFeedbackTrigger by remember { mutableLongStateOf(0L) }
    val forwardRotation = remember { Animatable(0f) }
    val rewindRotation = remember { Animatable(0f) }

    var currentSeason by remember { mutableIntStateOf(season) }
    var currentEpisode by remember { mutableIntStateOf(episode) }

    // Resume bookkeeping, keyed by media identity (never title).
    var readySinceMs by remember { mutableLongStateOf(0L) }
    var lastResumeSaveMs by remember { mutableLongStateOf(0L) }
    // Set by the cached playNextEpisode() path so the episode-change effect
    // does not re-extract what the preload already handled.
    var effectSuppressedForEpisode by remember { mutableStateOf<String?>(null) }

    fun resumeMediaType(): String = if (isTv) "tv" else "movie"

    fun saveResumeNow() {
        val id = tmdbId ?: return
        val pos = activePlayer().currentPosition
        val dur = activePlayer().duration
        if (pos <= 5000L || dur <= 0L) return
        if (pos >= dur * 0.95) {
            PlaybackResumeStore.clear(context, resumeMediaType(), id, currentSeason, currentEpisode)
            return
        }
        PlaybackResumeStore.savePosition(
            context, resumeMediaType(), id, currentSeason, currentEpisode,
            pos / 1000.0, dur / 1000.0
        )
        lastResumeSaveMs = System.currentTimeMillis()
    }

    fun clearResume() {
        val id = tmdbId ?: return
        PlaybackResumeStore.clear(context, resumeMediaType(), id, currentSeason, currentEpisode)
    }

    // Save resume on dispose, before the player is released.
    DisposableEffect(Unit) {
        onDispose { saveResumeNow() }
    }

    // Pause when the app leaves the foreground, unless PiP is carrying playback.
    DisposableEffect(context) {
        val activity = context.findActivity()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    activity?.isInPictureInPictureMode == true
                if (!inPip && !isCasting && player.isPlaying) {
                    player.pause()
                }
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    val episodesList = remember {
        mutableStateListOf<SeasonDetailResponse.Episode>().apply {
            if (!passedEpisodes.isNullOrEmpty()) {
                addAll(passedEpisodes)
            }
        }
    }
    var isLoadingEpisodes by remember { mutableStateOf(false) }

    LaunchedEffect(tmdbId, currentSeason, isTv) {
        if ((isTv || currentEpisode > 0) && !tmdbId.isNullOrEmpty()) {
            val id = tmdbId.toIntOrNull()
            if (id != null && (episodesList.isEmpty() || currentSeason != season)) {
                isLoadingEpisodes = true
                withContext(Dispatchers.IO) {
                    try {
                        val apiKey = ApiClient.getApiKey(context)
                        val resp = ApiClient.getTmdbService().getSeasonDetail(id, currentSeason, apiKey).execute()
                        if (resp.isSuccessful && resp.body()?.episodes != null) {
                            val fetched = resp.body()!!.episodes
                            withContext(Dispatchers.Main) {
                                episodesList.clear()
                                episodesList.addAll(fetched)
                                isLoadingEpisodes = false
                            }
                        } else {
                            withContext(Dispatchers.Main) { isLoadingEpisodes = false }
                        }
                    } catch (e: Exception) {
                        Log.e("PlayerActivity", "Failed to fetch episodes", e)
                        withContext(Dispatchers.Main) { isLoadingEpisodes = false }
                    }
                }
            }
        }
    }

    var brightness by remember {
        val act = context.findActivity()
        val cur = act?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(if (cur < 0f) 0.5f else cur)
    }

    fun updateBrightness(delta: Float) {
        val newB = (brightness + delta).coerceIn(0.02f, 1.0f)
        brightness = newB
        val act = context.findActivity() ?: return
        val lp = act.window.attributes
        lp.screenBrightness = newB
        act.window.attributes = lp
    }

    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }

    var qualities by remember { mutableStateOf(listOf("Auto")) }
    var audios by remember { mutableStateOf(emptyList<String>()) }
    var subtitles by remember { mutableStateOf(listOf("Off")) }
    var selectedQuality by remember { mutableStateOf("Auto") }
    var isExplicitQualitySelected by remember { mutableStateOf(false) }
    var selectedAudio by remember { mutableStateOf("") }
    var currentAudioAppliedForUrl by remember { mutableStateOf<String?>(null) }
    var selectedSub by remember { mutableStateOf(initialSub) }
    var speed by remember { mutableFloatStateOf(1f) }
    var activeSubtitleCues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var embeddedCues by remember { mutableStateOf<List<String>>(emptyList()) }

    fun applySubtitle(option: String) {
        selectedSub = option
        val params = trackSelector.buildUponParameters()
        if (option == "Off") {
            activeSubtitleCues = emptyList()
            embeddedCues = emptyList()
            trackSelector.setParameters(
                params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            )
            return
        }

        val targetLang = when (option.lowercase()) {
            "english" -> "eng"
            "hindi" -> "hin"
            "spanish" -> "spa"
            "french", "fra", "fre" -> "fra"
            "german", "ger", "deu" -> "deu"
            "italian", "ita" -> "ita"
            "portuguese", "por", "pob" -> "por"
            "russian", "rus" -> "rus"
            "japanese", "jpn" -> "jpn"
            "korean", "kor" -> "kor"
            "chinese", "zho", "chi" -> "zho"
            else -> option.lowercase()
        }
        val targetIso2 = when (targetLang) {
            "eng" -> "en"
            "hin" -> "hi"
            "spa" -> "es"
            "fre", "fra" -> "fr"
            "ger", "deu" -> "de"
            "ita" -> "it"
            "por", "pob" -> "pt"
            "rus" -> "ru"
            "jpn" -> "ja"
            "kor" -> "ko"
            "zho", "chi" -> "zh"
            else -> targetLang
        }

        val groups = player.currentTracks.groups
        var matched = false
        val optLower = option.lowercase()

        for (i in 0 until groups.size) {
            val g = groups[i]
            if (g.type != C.TRACK_TYPE_TEXT) continue
            for (j in 0 until g.length) {
                val f = g.getTrackFormat(j)
                val fLabel = f.label?.lowercase() ?: ""
                val fLang = f.language?.lowercase() ?: ""
                val fDisplayName = getSubtitleDisplayName(f.label ?: f.language ?: "").lowercase()

                val isMatch = fDisplayName == optLower ||
                        fLabel == optLower ||
                        fLang == targetLang ||
                        fLang == targetIso2 ||
                        fLang == optLower ||
                        fLabel.contains(optLower) ||
                        optLower.contains(fLabel)

                if (isMatch) {
                    trackSelector.setParameters(
                        params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setPreferredTextLanguage(targetLang)
                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, j))
                    )
                    matched = true
                    android.util.Log.d("PlayerActivity", "Applied embedded subtitle override for $option (track $j in group $i)")
                    break
                }
            }
            if (matched) break
        }

        if (!matched) {
            trackSelector.setParameters(
                params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setPreferredTextLanguage(targetLang)
            )
            android.util.Log.d("PlayerActivity", "Applied preferred subtitle language: $targetLang ($option)")
        }

        // Asynchronously fetch and parse external subtitles
        val targetSub = streamResult?.subtitles?.firstOrNull {
            it.label.equals(option, ignoreCase = true) ||
            getSubtitleDisplayName(it.label).equals(option, ignoreCase = true) ||
            getSubtitleDisplayName(it.lang).equals(option, ignoreCase = true)
        }

        if (targetSub != null) {
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    android.util.Log.d("PlayerActivity", "Fetching external subtitle: ${targetSub.label} from ${targetSub.url}")
                    val conn = (java.net.URL(targetSub.url).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 8000
                        readTimeout = 8000
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                        instanceFollowRedirects = true
                    }
                    if (conn.responseCode in 200..299) {
                        val bytes = conn.inputStream.use { it.readBytes() }
                        val rawText = try {
                            String(bytes, java.nio.charset.StandardCharsets.UTF_8)
                        } catch (e: Exception) {
                            String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1)
                        }
                        val parsed = SubtitleParser.parse(rawText)
                        withContext(Dispatchers.Main) {
                            if (selectedSub == option) {
                                activeSubtitleCues = parsed
                                android.util.Log.d("PlayerActivity", "Successfully loaded and parsed ${parsed.size} cues for subtitle: $option")
                            }
                        }
                    } else {
                        android.util.Log.e("PlayerActivity", "Subtitle HTTP ${conn.responseCode} for ${targetSub.url}")
                    }
                } catch (e: Exception) {
                    android.util.Log.e("PlayerActivity", "Error loading subtitle ${targetSub.url}", e)
                }
            }
        }
    }

    fun loadAndPlayStream(
        sourceUrl: String,
        headers: Map<String, String>,
        subs: List<NxShaExtractor.Subtitle>,
        isHls: Boolean,
        resumePosMs: Long? = null,
        isDash: Boolean = false
    ) {
        val cleanUrl = PlaybackSourcePolicy.sanitizeStreamUrl(sourceUrl)
        android.util.Log.d("PlayerActivity", "loadAndPlayStream: url=$cleanUrl, isHls=$isHls, subsCount=${subs.size}")
        lastStreamUrl = cleanUrl
        lastStreamIsHls = isHls
        lastStreamTitle = if (isTv) "S$currentSeason:E$currentEpisode $title" else title
        if (isCasting && castPlayer != null) {
            // Receiver fetches the stream itself; local headers and track
            // overrides do not apply. Sources that demand a Referer may
            // refuse the receiver, which surfaces as a cast error and
            // falls back to phone playback.
            isPlaybackReady = false
            readySinceMs = 0L
            loadOnCast(cleanUrl, isHls, resumePosMs ?: 0L)
            return
        }
        // Never carry the previous stream's cues into the new one.
        activeSubtitleCues = emptyList()
        embeddedCues = emptyList()
        readySinceMs = 0L
        isPlaybackReady = false

        val reqHeaders = headers.toMutableMap()
        if (PlaybackSourcePolicy.shouldStripRefererAndOrigin(cleanUrl)) {
            reqHeaders.keys.removeAll { it.equals("Referer", ignoreCase = true) || it.equals("Origin", ignoreCase = true) }
        } else if (cleanUrl.contains("hubcloud") || cleanUrl.contains("hubcdn") || cleanUrl.contains("gpdl") || cleanUrl.contains("fsl")) {
            reqHeaders["Referer"] = "https://hubcloud.ist/"
        } else if (cleanUrl.contains("nxsha.space")) {
            reqHeaders["Referer"] = "https://nxsha.space/"
        }

        val userAgent = reqHeaders.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        val httpDataSourceFactory = BoundedChunkHttpDataSource.Factory(userAgent = userAgent)
            .setDefaultRequestProperties(reqHeaders)

        val dataSourceFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)

        val mediaItemBuilder = Media3Item.Builder().setUri(Uri.parse(cleanUrl))
        if (isHls) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        } else if (isDash || cleanUrl.contains(".mpd", ignoreCase = true)) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
        }

        val mediaSource = DefaultMediaSourceFactory(dataSourceFactory)
            .createMediaSource(mediaItemBuilder.build())

        // Clear all stale overrides from previous stream so ExoPlayer never freezes or gets stuck
        currentAudioAppliedForUrl = null
        val cleanParams = trackSelector.buildUponParameters()
            .clearOverrides()
            .clearVideoSizeConstraints()
            .setForceHighestSupportedBitrate(true)
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)

        val desiredLang = when {
            selectedAudio.contains("English", ignoreCase = true) -> "en"
            selectedAudio.contains("Hindi", ignoreCase = true) -> "hi"
            selectedAudio.contains("Tamil", ignoreCase = true) -> "ta"
            selectedAudio.contains("Telugu", ignoreCase = true) -> "te"
            else -> null
        }
        if (desiredLang != null) {
            cleanParams.setPreferredAudioLanguage(desiredLang)
        }

        trackSelector.setParameters(cleanParams)
        player.trackSelectionParameters = cleanParams.build()

        player.setMediaSource(mediaSource)
        player.prepare()

        if (selectedSub != "Off") {
            applySubtitle(selectedSub)
        } else {
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            )
        }

        val startPos = resumePosMs ?: run {
            val id = tmdbId
            val savedSec = if (id != null) {
                PlaybackResumeStore.getPosition(context, resumeMediaType(), id, currentSeason, currentEpisode)
            } else {
                0f
            }
            if (savedSec > 5f) (savedSec * 1000L).toLong() else 0L
        }
        if (startPos > 0L) {
            player.seekTo(startPos)
        }
        player.playWhenReady = true
        player.play()
    }

    fun applyAudio(option: String, tracksToUse: androidx.media3.common.Tracks? = null) {
        selectedAudio = option
        val groups = (tracksToUse ?: player.currentTracks).groups
        val target = option.lowercase().trim()

        var totalAudioCount = 0
        for (i in 0 until groups.size) {
            val g = groups[i]
            if (g.type == C.TRACK_TYPE_AUDIO) totalAudioCount += g.length
        }

        // If audio tracks haven't finished loading from stream yet, do not attempt to override or switch stream
        if (totalAudioCount == 0) {
            android.util.Log.d("PlayerActivity", "applyAudio deferred: 0 audio tracks ready yet for $option")
            return
        }

        data class AudioCandidate(
            val group: androidx.media3.common.Tracks.Group,
            val trackIndex: Int,
            val format: androidx.media3.common.Format,
            val displayName: String,
            val isSupported: Boolean,
            val score: Int
        )

        val matchingCandidates = mutableListOf<AudioCandidate>()
        val allAudioCandidates = mutableListOf<AudioCandidate>()

        var currentAudioIdx = 0
        for (i in 0 until groups.size) {
            val g = groups[i]
            if (g.type != C.TRACK_TYPE_AUDIO) continue
            for (j in 0 until g.length) {
                val f = g.getTrackFormat(j)
                val trackName = getAudioTrackDisplayName(f, currentAudioIdx, totalAudioCount)
                currentAudioIdx++

                val lang = f.language?.lowercase()?.trim() ?: ""
                val label = f.label?.lowercase()?.trim() ?: ""
                val mime = (f.sampleMimeType ?: "").lowercase()
                val isSupported = g.isTrackSupported(j)

                // Compatibility score: prioritize decodable supported formats (AC3, E-AC3, AAC, Opus, FLAC, Vorbis, PCM)
                var score = 0
                if (isSupported) score += 5000
                if (mime.contains("eac3") || mime.contains("ac3") || mime.contains("mp4a") || mime.contains("aac") || mime.contains("opus") || mime.contains("vorbis") || mime.contains("flac") || mime.contains("raw")) {
                    score += 2500
                }
                if (f.channelCount in 1..6) score += 200
                // Lossless 7.1 formats like TrueHD/MLP or unhandled DTS-HD are deprioritized if not supported
                if ((mime.contains("truehd") || mime.contains("mlp") || mime.contains("dts")) && !isSupported) {
                    score -= 3000
                }

                val candidate = AudioCandidate(g, j, f, trackName, isSupported, score)
                allAudioCandidates.add(candidate)

                val isMatch = trackName.equals(option, ignoreCase = true) ||
                    when {
                        target == "hindi" || target.startsWith("hindi") -> lang == "hi" || lang == "hin" || (label.contains("hindi") && !label.contains("english"))
                        target == "english" || target.startsWith("english") -> lang == "en" || lang == "eng" || (label.contains("english") && !label.contains("hindi"))
                        target == "tamil" || target.startsWith("tamil") -> lang == "ta" || lang == "tam" || label.contains("tamil")
                        target == "telugu" || target.startsWith("telugu") -> lang == "te" || lang == "tel" || label.contains("telugu")
                        target == "bengali" || target.startsWith("bengali") -> lang == "bn" || lang == "ben" || label.contains("bengali")
                        target == "malayalam" || target.startsWith("malayalam") -> lang == "ml" || lang == "mal" || label.contains("malayalam")
                        target == "kannada" || target.startsWith("kannada") -> lang == "kn" || lang == "kan" || label.contains("kannada")
                        target == "marathi" || target.startsWith("marathi") -> lang == "mr" || lang == "mar" || label.contains("marathi")
                        target == "gujarati" || target.startsWith("gujarati") -> lang == "gu" || lang == "guj" || label.contains("gujarati")
                        target == "punjabi" || target.startsWith("punjabi") -> lang == "pa" || lang == "pan" || label.contains("punjabi")
                        target == "spanish" || target.startsWith("spanish") -> lang == "es" || lang == "spa" || label.contains("spanish")
                        target == "french" || target.startsWith("french") -> lang == "fr" || lang == "fre" || lang == "fra" || label.contains("french")
                        target == "german" || target.startsWith("german") -> lang == "de" || lang == "deu" || lang == "ger" || label.contains("german")
                        target == "japanese" || target.startsWith("japanese") -> lang == "ja" || lang == "jpn" || label.contains("japanese")
                        target == "korean" || target.startsWith("korean") -> lang == "ko" || lang == "kor" || label.contains("korean")
                        target == "chinese" || target.startsWith("chinese") -> lang == "zh" || lang == "zho" || label.contains("chinese")
                        else -> trackName.contains(target, ignoreCase = true)
                    }

                if (isMatch) {
                    matchingCandidates.add(candidate)
                }
            }
        }

        // Always pick highest scoring candidate matching requested language first, then decodable format
        val chosen = matchingCandidates.filter { it.isSupported }.maxByOrNull { it.score }
            ?: matchingCandidates.maxByOrNull { it.score }
            ?: allAudioCandidates.filter { it.isSupported }.maxByOrNull { it.score }
            ?: allAudioCandidates.maxByOrNull { it.score }

        if (chosen != null) {
            val preferredLang = when {
                target.contains("hindi") -> "hi"
                target.contains("english") -> "en"
                target.contains("tamil") -> "ta"
                target.contains("telugu") -> "te"
                else -> (chosen.format.language ?: "").trim()
            }
            val params = trackSelector.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .setOverrideForType(TrackSelectionOverride(chosen.group.mediaTrackGroup, chosen.trackIndex))
            if (preferredLang.isNotBlank() && preferredLang != "und") {
                params.setPreferredAudioLanguage(preferredLang)
            }
            trackSelector.setParameters(params)
            player.trackSelectionParameters = params.build()
            currentAudioAppliedForUrl = currentSource?.url
            android.util.Log.d("PlayerActivity", "applyAudio: selected ${chosen.displayName} (track ${chosen.trackIndex}, mime=${chosen.format.sampleMimeType}, supported=${chosen.isSupported}, score=${chosen.score}) for option=$option")
            return
        }

        // Never switch away to a different stream URL if playing a direct download / 4K stream
        val isDirectStream = currentSource?.isHls == false || currentSource?.quality?.contains("•") == true || (currentSource?.url?.contains("r2.cloudflarestorage") == true) || selectedQuality.contains("4k", ignoreCase = true) || selectedQuality.contains("2160")
        if (!isDirectStream) {
            val src = streamResult?.allSources?.firstOrNull { it.language.equals(option, ignoreCase = true) }
            if (src != null && src.url != currentSource?.url) {
                currentSource = src
                loadAndPlayStream(src.url, src.headers.ifEmpty { streamResult?.headers ?: emptyMap() }, streamResult?.subtitles ?: emptyList(), src.isHls, player.currentPosition, src.isDash)
            }
        }
    }

    fun applyQuality(option: String) {
        streamRequestGeneration++
        activeExtractionJob?.cancel()
        activeExtractionJob = null
        val isAutoOption = option == "Auto" || option.startsWith("Auto")
        selectedQuality = if (isAutoOption) "Auto" else option
        isExplicitQualitySelected = !isAutoOption
        triedDirectUrls.clear()
        retryCount = 0
        directRetryLoopCount = 0
        extractionFailed = false

        val params = trackSelector.buildUponParameters()
        if (isAutoOption) {
            val clean = params.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .clearVideoSizeConstraints()
                .setForceHighestSupportedBitrate(true)
            trackSelector.setParameters(clean)
            player.trackSelectionParameters = clean.build()
            val primary = streamResult?.primarySource
            if (primary != null && primary.url != currentSource?.url) {
                currentSource = primary
                loadAndPlayStream(primary.url, primary.headers.ifEmpty { streamResult?.headers ?: emptyMap() }, streamResult?.subtitles ?: emptyList(), primary.isHls, player.currentPosition.coerceAtLeast(0L), primary.isDash)
            }
        } else {
            val resetVideo = params.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .clearVideoSizeConstraints()
                .setForceHighestSupportedBitrate(true)

            // 1. Exact direct / stream source URL matching the user's explicit selection (never switch releases or downgrade)
            val directMatch = PlaybackSourcePolicy.selectBestSourceForQuality(
                option = option,
                sources = streamResult?.allSources.orEmpty(),
                strictExactOnly = true
            )
            if (directMatch != null) {
                if (directMatch.url != currentSource?.url || !isPlaybackReady || extractionFailed) {
                    trackSelector.setParameters(resetVideo)
                    player.trackSelectionParameters = resetVideo.build()
                    currentSource = directMatch
                    loadAndPlayStream(
                        sourceUrl = directMatch.url,
                        headers = directMatch.headers.ifEmpty { streamResult?.headers ?: emptyMap() },
                        subs = streamResult?.subtitles ?: emptyList(),
                        isHls = directMatch.isHls,
                        resumePosMs = player.currentPosition.coerceAtLeast(0L),
                        isDash = directMatch.isDash
                    )
                }
                return
            }

            // 2. Try ExoPlayer internal tracks (multi-bitrate HLS)
            val targetH = when {
                option.contains("2160") || option.contains("4k", ignoreCase = true) -> 2160
                option.contains("1440") -> 1440
                option.contains("1080") -> 1080
                option.contains("720") -> 720
                option.contains("480") -> 480
                option.contains("360") -> 360
                else -> option.removeSuffix("p").toIntOrNull() ?: 0
            }

            var matchedInTracks = false
            if (targetH > 0) {
                val groups = player.currentTracks.groups
                var bestGroup: androidx.media3.common.Tracks.Group? = null
                var bestIndex = -1
                var bestDiff = Int.MAX_VALUE

                for (i in 0 until groups.size) {
                    val g = groups[i]
                    if (g.type != C.TRACK_TYPE_VIDEO) continue
                    for (j in 0 until g.length) {
                        val formatH = g.getTrackFormat(j).height
                        val diff = kotlin.math.abs(formatH - targetH)
                        if (diff < bestDiff && diff <= 45) {
                            bestDiff = diff
                            bestGroup = g
                            bestIndex = j
                        }
                    }
                }

                if (bestGroup != null && bestIndex >= 0) {
                    val actualH = bestGroup.getTrackFormat(bestIndex).height
                    val builder = params.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                        .setMinVideoSize(0, actualH)
                        .setMaxVideoSize(Int.MAX_VALUE, actualH)
                        .setOverrideForType(TrackSelectionOverride(bestGroup.mediaTrackGroup, bestIndex))
                    trackSelector.setParameters(builder)
                    player.trackSelectionParameters = builder.build()
                    matchedInTracks = true
                }
            }

            // Do not silently fall back to a different release or resolution when user explicitly picked a quality
            if (!matchedInTracks) {
                player.stop()
                isBuffering = false
                isExtracting = false
                extractionFailed = true
            }
        }
    }

    fun updateTracksAndSources(
        tracks: androidx.media3.common.Tracks? = player.currentTracks,
        result: NxShaExtractor.StreamResult? = streamResult
    ) {
        val aList = mutableListOf<String>()
        val sSet = linkedSetOf<String>()

        // 1. From streamResult.allSources & subtitles
        result?.let { res ->
            for (src in res.allSources) {
                if (src.language.isNotBlank() && src.language != "Default") {
                    if (src.language.contains(",")) {
                        src.language.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach { aList += it }
                    } else {
                        aList += src.language
                    }
                }
            }
            for (sub in res.subtitles) {
                val clean = getSubtitleDisplayName(sub.label.ifBlank { sub.lang })
                if (clean.isNotBlank() && clean != "Off") sSet.add(clean)
            }
        }

        // 2. From ExoPlayer Tracks (manifest video/audio/subtitles)
        val embeddedAudioNames = mutableListOf<String>()
        val videoTrackHeights = mutableListOf<Int>()
        var currentlyPlayingAudio: String? = null

        var totalAudioCount = 0
        tracks?.groups?.forEach { g ->
            if (g.type == C.TRACK_TYPE_AUDIO) totalAudioCount += g.length
        }

        var currentAudioIdx = 0
        tracks?.groups?.forEach { g ->
            if (g.type == C.TRACK_TYPE_VIDEO) {
                for (j in 0 until g.length) {
                    val f = g.getTrackFormat(j)
                    if (f.height > 0) videoTrackHeights += f.height
                }
            }
            if (g.type == C.TRACK_TYPE_AUDIO) {
                for (j in 0 until g.length) {
                    val f = g.getTrackFormat(j)
                    val name = getAudioTrackDisplayName(f, currentAudioIdx, totalAudioCount)
                    currentAudioIdx++
                    embeddedAudioNames += name
                    if (g.isTrackSelected(j)) {
                        currentlyPlayingAudio = name
                    }
                }
            }
            if (g.type == C.TRACK_TYPE_TEXT) {
                for (j in 0 until g.length) {
                    val f = g.getTrackFormat(j)
                    val raw = f.label ?: f.language ?: ""
                    val clean = getSubtitleDisplayName(raw)
                    if (clean.isNotBlank() && clean != "Off") sSet.add(clean)
                }
            }
        }

        // 3. ONLY genuinely available qualities (preserves individual direct sizes; suppresses redundant track rows)
        qualities = PlaybackSourcePolicy.buildQualityMenuOptions(
            sources = result?.allSources ?: streamResult?.allSources.orEmpty(),
            trackHeights = videoTrackHeights,
            playingIsDirect = currentSource?.isHls == false
        )

        // 4. ONLY genuinely available audio languages (prioritizing embedded tracks)
        val distinctAudios = if (embeddedAudioNames.isNotEmpty()) {
            embeddedAudioNames.distinct()
        } else {
            aList.distinct().filter { it.isNotBlank() }
        }

        audios = if (distinctAudios.isNotEmpty()) {
            distinctAudios
        } else {
            listOf("Default")
        }

        // Auto-select and enforce target audio language:
        // 1. Maintain user's current selectedAudio if present in audios
        // 2. Otherwise prefer Hindi if available
        // 3. Otherwise prefer English if available
        // 4. Otherwise first available audio track
        val targetAudio = when {
            selectedAudio.isNotBlank() && audios.any { it.equals(selectedAudio, ignoreCase = true) } -> {
                audios.first { it.equals(selectedAudio, ignoreCase = true) }
            }
            audios.any { it.contains("Hindi", ignoreCase = true) } -> {
                audios.first { it.contains("Hindi", ignoreCase = true) }
            }
            audios.any { it.contains("English", ignoreCase = true) } -> {
                audios.first { it.contains("English", ignoreCase = true) }
            }
            else -> audios.firstOrNull() ?: "Default"
        }

        val hasAudioOverride = player.trackSelectionParameters.overrides.any { it.value.type == C.TRACK_TYPE_AUDIO }
        val needApply = currentAudioAppliedForUrl != currentSource?.url ||
            !hasAudioOverride ||
            currentlyPlayingAudio == null ||
            !currentlyPlayingAudio.equals(targetAudio, ignoreCase = true)

        if (totalAudioCount > 0 && needApply && audios.isNotEmpty()) {
            applyAudio(targetAudio, tracks)
        } else if (currentlyPlayingAudio != null) {
            selectedAudio = currentlyPlayingAudio
        } else {
            selectedAudio = targetAudio
        }

        subtitles = listOf("Off") + sSet.toList()
        android.util.Log.d("PlayerActivity", "Populated Qualities: $qualities, Audios: $audios, Subtitles: $subtitles (playing=$currentlyPlayingAudio, target=$targetAudio)")
    }

    var preloadedNextResult by remember { mutableStateOf<NxShaExtractor.StreamResult?>(null) }
    var preloadedEpisodeKey by remember { mutableStateOf<String?>(null) }

    fun preloadNextEpisode() {
        if (!isTv || tmdbId == null) return
        val nextEp = currentEpisode + 1
        val key = "$tmdbId:$currentSeason:$nextEp"
        if (preloadedEpisodeKey == key && preloadedNextResult != null) return

        coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                android.util.Log.d("PlayerActivity", "Preloading next episode $currentSeason:$nextEp in background...")
                val res = NxShaExtractor.extractTv(tmdbId, currentSeason, nextEp, lang = "hi", title = title, context = context, year = year)

                if (res != null) {
                    preloadedNextResult = res
                    preloadedEpisodeKey = key
                    android.util.Log.d("PlayerActivity", "Preloaded next episode $currentSeason:$nextEp successfully!")
                }
            } catch (e: Exception) {
                android.util.Log.e("PlayerActivity", "Error preloading next episode", e)
            }
        }
    }

    fun playNextEpisode() {
        if (!isTv) {
            activePlayer().seekTo(activePlayer().currentPosition + 60_000)
            return
        }
        val nextEp = currentEpisode + 1
        val key = "$tmdbId:$currentSeason:$nextEp"

        if (preloadedEpisodeKey == key && preloadedNextResult != null) {
            val cachedResult = preloadedNextResult!!
            streamRequestGeneration++
            activeExtractionJob?.cancel()
            activeExtractionJob = null
            // The preload path handles this episode change itself; stop the
            // episode-change effect from re-extracting over it.
            effectSuppressedForEpisode = "$currentSeason:$nextEp"
            currentEpisode = nextEp
            triedDirectUrls.clear()
            directRetryLoopCount = 0
            retryCount = 0
            streamResult = cachedResult
            currentSource = cachedResult.primarySource
            isExplicitQualitySelected = false
            selectedQuality = "Auto"
            isExtracting = false
            extractionFailed = false

            updateTracksAndSources(result = cachedResult)

            loadAndPlayStream(
                sourceUrl = cachedResult.primarySource.url,
                headers = cachedResult.primarySource.headers.ifEmpty { cachedResult.headers },
                subs = cachedResult.subtitles,
                isHls = cachedResult.primarySource.isHls,
                resumePosMs = 0L,
                isDash = cachedResult.primarySource.isDash
            )
            preloadedNextResult = null
            preloadedEpisodeKey = null
            preloadNextEpisode()
        } else {
            currentEpisode = nextEp
        }
    }

    DisposableEffect(castPlayer) {
        val cp = castPlayer
        if (cp == null) {
            onDispose { }
        } else {
            val sessionListener = object : SessionAvailabilityListener {
                override fun onCastSessionAvailable() {
                    isCasting = true
                    castDeviceName = runCatching {
                        CastContext.getSharedInstance(context).sessionManager.currentCastSession?.castDevice?.friendlyName
                    }.getOrNull()
                    val url = lastStreamUrl
                    if (url != null) {
                        val pos = player.currentPosition.coerceAtLeast(0L)
                        val wasPlaying = player.isPlaying
                        player.pause()
                        loadOnCast(url, lastStreamIsHls, pos)
                        if (!wasPlaying) cp.pause()
                    }
                }

                override fun onCastSessionUnavailable() {
                    val pos = cp.currentPosition.coerceAtLeast(0L)
                    val wasPlaying = cp.isPlaying
                    isCasting = false
                    castDeviceName = null
                    val url = lastStreamUrl
                    if (url != null) {
                        player.seekTo(pos)
                        if (wasPlaying) player.play()
                    }
                }
            }
            cp.setSessionAvailabilityListener(sessionListener)
            val castListener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (!isCasting) return
                    isBuffering = playbackState == Player.STATE_BUFFERING
                    if (playbackState == Player.STATE_READY) {
                        isPlaybackReady = true
                        if (readySinceMs == 0L) readySinceMs = System.currentTimeMillis()
                    }
                    if (playbackState == Player.STATE_ENDED) {
                        clearResume()
                        if (isTv) {
                            playNextEpisode()
                        } else {
                            cp.seekTo(0L)
                            cp.pause()
                        }
                    }
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    if (isCasting) isPlaying = playing
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (!isCasting) return
                    android.widget.Toast.makeText(
                        context,
                        "Cast playback failed on this source. Playing on phone.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    val pos = cp.currentPosition.coerceAtLeast(0L)
                    runCatching { CastContext.getSharedInstance(context).sessionManager.endCurrentSession(true) }
                    isCasting = false
                    player.seekTo(pos)
                    player.play()
                }
            }
            cp.addListener(castListener)
            onDispose {
                cp.setSessionAvailabilityListener(null)
                cp.removeListener(castListener)
                cp.release()
            }
        }
    }


    fun startExtraction(
        isUserRetry: Boolean = false,
        preferredQuality: String? = null,
        preservePositionMs: Long? = null
    ) {
        if (directM3u8 != null) {
            isExtracting = false
            loadAndPlayStream(directM3u8, emptyMap(), emptyList(), directM3u8.contains(".m3u8"))
            return
        }

        if (tmdbId == null) {
            extractionFailed = true
            isExtracting = false
            return
        }

        if (isUserRetry) {
            retryCount = 0
            directRetryLoopCount = 0
            triedDirectUrls.clear()
            NxShaExtractor.clearCache()
        }

        val hasExplicitPref = !preferredQuality.isNullOrBlank() &&
            preferredQuality != "Auto" &&
            !preferredQuality.startsWith("Auto")
        isExplicitQualitySelected = hasExplicitPref
        if (!hasExplicitPref) {
            selectedQuality = "Auto"
        }
        val requestGen = ++streamRequestGeneration
        activeExtractionJob?.cancel()
        isExtracting = true
        extractionFailed = false

        activeExtractionJob = coroutineScope.launch {
            var res: NxShaExtractor.StreamResult? = null
            val pendingSources = java.util.concurrent.ConcurrentLinkedQueue<NxShaExtractor.StreamSource>()
            val pendingSubs = java.util.concurrent.ConcurrentLinkedQueue<NxShaExtractor.Subtitle>()
            val maxAttempts = 3
            for (attempt in 1..maxAttempts) {
                if (requestGen != streamRequestGeneration) return@launch
                try {
                    android.util.Log.d("PlayerActivity", "Extracting stream (attempt $attempt/$maxAttempts, preferredQuality=$preferredQuality)...")
                    val onMore: ((List<NxShaExtractor.StreamSource>) -> Unit)? = if (hasExplicitPref) {
                        // Await direct4kJob inside raceParallelExtract so exact requested release/quality is present
                        null
                    } else {
                        { moreSources ->
                            pendingSources.addAll(moreSources)
                            coroutineScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                                if (requestGen != streamRequestGeneration) return@launch
                                val current = streamResult
                                if (current != null) {
                                    val combined = PlaybackSourcePolicy.mergeAndDeduplicateSources(current.allSources + moreSources)
                                    if (combined != current.allSources) {
                                        streamResult = current.copy(allSources = combined)
                                        updateTracksAndSources(result = streamResult)
                                        android.util.Log.d("PlayerActivity", "Discovered ${moreSources.size} more sources in background! Total sources: ${combined.size}")
                                    }
                                }
                            }
                        }
                    }
                    val onMoreSubs: (List<NxShaExtractor.Subtitle>) -> Unit = { moreSubs ->
                        pendingSubs.addAll(moreSubs)
                        coroutineScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                            if (requestGen != streamRequestGeneration) return@launch
                            val current = streamResult
                            if (current != null) {
                                val combined = (current.subtitles + moreSubs).distinctBy { it.url }
                                if (combined.size > current.subtitles.size) {
                                    streamResult = current.copy(subtitles = combined)
                                    updateTracksAndSources(result = streamResult)
                                    android.util.Log.d("PlayerActivity", "Discovered ${moreSubs.size} subtitles in background! Total subtitles: ${combined.size}")
                                    if (selectedSub != "Off" && activeSubtitleCues.isEmpty()) {
                                        applySubtitle(selectedSub)
                                    }
                                }
                            }
                        }
                    }
                    res = if (isTv) {
                        NxShaExtractor.extractTv(tmdbId, currentSeason, currentEpisode, lang = "hi", title = title, onMoreSources = onMore, onSubtitles = onMoreSubs, context = context, year = year)
                    } else {
                        NxShaExtractor.extractMovie(tmdbId, lang = "hi", title = title, onMoreSources = onMore, onSubtitles = onMoreSubs, context = context, year = year)
                    }
                    if (res != null) break
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    android.util.Log.e("PlayerActivity", "Extraction attempt $attempt failed", e)
                }
                if (attempt < maxAttempts) {
                    NxShaExtractor.clearCache()
                    kotlinx.coroutines.delay(1200L * attempt)
                }
            }

            if (requestGen != streamRequestGeneration) return@launch

            if (res != null) {
                // Retry counters reset only after 30s of sustained READY
                // (see ticker), not merely because extraction returned.
                val allSources = PlaybackSourcePolicy.mergeAndDeduplicateSources(res.allSources + pendingSources)
                val allSubs = (res.subtitles + pendingSubs).distinctBy { it.url }
                val finalRes = res.copy(allSources = allSources, subtitles = allSubs)
                streamResult = finalRes

                val chosenSource: NxShaExtractor.StreamSource = if (hasExplicitPref) {
                    val exactMatch = PlaybackSourcePolicy.selectBestSourceForQuality(
                        option = preferredQuality!!,
                        sources = finalRes.allSources,
                        strictExactOnly = true
                    )
                    if (exactMatch == null) {
                        // Never silently downgrade or play a different release when user selected an explicit quality
                        isExtracting = false
                        isBuffering = false
                        extractionFailed = true
                        currentSource = null
                        selectedQuality = preferredQuality
                        isExplicitQualitySelected = true
                        updateTracksAndSources(result = finalRes)
                        return@launch
                    }
                    selectedQuality = preferredQuality
                    isExplicitQualitySelected = true
                    exactMatch
                } else {
                    isExplicitQualitySelected = false
                    selectedQuality = "Auto"
                    finalRes.primarySource
                }
                currentSource = chosenSource
                isExtracting = false
                updateTracksAndSources(result = finalRes)
                loadAndPlayStream(
                    sourceUrl = chosenSource.url,
                    headers = chosenSource.headers.ifEmpty { finalRes.headers },
                    subs = finalRes.subtitles,
                    isHls = chosenSource.isHls,
                    resumePosMs = preservePositionMs,
                    isDash = chosenSource.isDash
                )
                if (selectedSub != "Off") {
                    applySubtitle(selectedSub)
                }
                // Preload next episode in background immediately
                preloadNextEpisode()
            } else {
                isExtracting = false
                extractionFailed = true
            }
        }
    }

    LaunchedEffect(tmdbId, currentSeason, currentEpisode) {
        val episodeKey = "$currentSeason:$currentEpisode"
        if (effectSuppressedForEpisode == episodeKey) {
            effectSuppressedForEpisode = null
            return@LaunchedEffect
        }
        triedDirectUrls.clear()
        directRetryLoopCount = 0
        startExtraction()
    }

    // Player event listener
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                updateTracksAndSources(tracks = tracks)
                if (selectedSub != "Off" && activeSubtitleCues.isEmpty()) {
                    applySubtitle(selectedSub)
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    android.util.Log.i("PlayerActivity", "Video size active: ${videoSize.width}x${videoSize.height}, selectedQuality=$selectedQuality, url=${currentSource?.url}")
                }
            }

            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                val texts = cueGroup.cues.mapNotNull { it.text?.toString() }
                embeddedCues = texts
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                onPlayingChanged?.invoke(playing)
                if (!playing) {
                    saveResumeNow()
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val httpErr = error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
                android.util.Log.e(
                    "PlayerActivity",
                    "Playback error: code=${error.errorCodeName}, msg=${error.message}, failed URI=${httpErr?.dataSpec?.uri}, responseCode=${httpErr?.responseCode}, selectedQuality=$selectedQuality, explicit=$isExplicitQualitySelected, currentUrl=${currentSource?.url}",
                    error
                )
                currentSource?.url?.let { triedDirectUrls.add(it) }

                val explicitSelected = isExplicitQualitySelected &&
                    selectedQuality != "Auto" &&
                    !selectedQuality.startsWith("Auto")

                // Explicit selection NEVER switches quality or release size — only identical untried mirrors or same-quality reconnects
                val nextSource = PlaybackSourcePolicy.nextFallbackSource(
                    selectedQuality = if (explicitSelected) selectedQuality else "Auto",
                    currentSource = currentSource,
                    allSources = streamResult?.allSources.orEmpty(),
                    triedUrls = triedDirectUrls
                )

                if (nextSource != null) {
                    retryCount++
                    val errGen = streamRequestGeneration
                    val resumePos = player.currentPosition.coerceAtLeast(0L)
                    android.util.Log.d(
                        "PlayerActivity",
                        "Trying next untried ${if (explicitSelected) "identical-quality" else "Auto"} mirror: quality=${nextSource.quality}, url=${nextSource.url} (tried=${triedDirectUrls.size})"
                    )
                    coroutineScope.launch {
                        kotlinx.coroutines.delay(350L)
                        if (errGen != streamRequestGeneration) return@launch
                        currentSource = nextSource
                        loadAndPlayStream(
                            sourceUrl = nextSource.url,
                            headers = nextSource.headers.ifEmpty { streamResult?.headers ?: emptyMap() },
                            subs = streamResult?.subtitles ?: emptyList(),
                            isHls = nextSource.isHls,
                            resumePosMs = resumePos,
                            isDash = nextSource.isDash
                        )
                    }
                    return
                }

                val isFatalCodecError = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED

                if (explicitSelected) {
                    if (!isFatalCodecError && directRetryLoopCount < 3) {
                        directRetryLoopCount++
                        // Keep triedDirectUrls: re-extraction is the same
                        // failure episode, mirrors already tried stay tried.
                        val errGen = streamRequestGeneration
                        val targetQuality = selectedQuality
                        val resumePos = player.currentPosition.coerceAtLeast(0L)
                        android.util.Log.d(
                            "PlayerActivity",
                            "Re-extracting fresh links preserving exact selection=$targetQuality (attempt #$directRetryLoopCount/3)"
                        )
                        coroutineScope.launch {
                            kotlinx.coroutines.delay(1200L)
                            if (errGen != streamRequestGeneration) return@launch
                            NxShaExtractor.clearCache()
                            startExtraction(
                                isUserRetry = false,
                                preferredQuality = targetQuality,
                                preservePositionMs = resumePos
                            )
                        }
                    } else {
                        player.stop()
                        isBuffering = false
                        isExtracting = false
                        extractionFailed = true
                    }
                    return
                }

                if (!isFatalCodecError && retryCount < 3) {
                    retryCount++
                    val errGen = streamRequestGeneration
                    val resumePos = player.currentPosition.coerceAtLeast(0L)
                    coroutineScope.launch {
                        kotlinx.coroutines.delay(1000L * retryCount)
                        if (errGen != streamRequestGeneration) return@launch
                        NxShaExtractor.clearCache()
                        startExtraction(
                            isUserRetry = false,
                            preferredQuality = null,
                            preservePositionMs = resumePos
                        )
                    }
                } else {
                    player.stop()
                    isBuffering = false
                    isExtracting = false
                    extractionFailed = true
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    isPlaybackReady = true
                    // Retry counters reset only after 30s of continuous
                    // READY (ticker checks readySinceMs); a stream that
                    // flaps READY->error must not earn a fresh budget.
                    if (readySinceMs == 0L) {
                        readySinceMs = System.currentTimeMillis()
                    }
                    duration = player.duration.coerceAtLeast(0L)
                    updateTracksAndSources(tracks = player.currentTracks)
                } else {
                    readySinceMs = 0L
                }
                if (state == Player.STATE_ENDED) {
                    clearResume()
                    val hasNextEpisode = isTv &&
                        (episodesList.isEmpty() || episodesList.any { it.episodeNumber == currentEpisode + 1 })
                    if (hasNextEpisode) {
                        playNextEpisode()
                    } else {
                        // Replay state: back to 0, paused, controls up so the
                        // center play affordance reads as "play again".
                        player.seekTo(0L)
                        player.pause()
                        position = 0L
                        controlsVisible = true
                    }
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // Progress ticker: 500ms polls (scrubber animates between them);
    // resume writes throttled to every 5s, plus on pause and on dispose.
    LaunchedEffect(player) {
        while (true) {
            val ap = activePlayer()
            position = ap.currentPosition.coerceAtLeast(0L)
            buffered = ap.bufferedPosition.coerceAtLeast(0L)
            duration = ap.duration.coerceAtLeast(0L)
            val now = System.currentTimeMillis()
            if (readySinceMs > 0L && now - readySinceMs >= 30_000L) {
                if (retryCount != 0 || directRetryLoopCount != 0 || triedDirectUrls.isNotEmpty()) {
                    retryCount = 0
                    directRetryLoopCount = 0
                    triedDirectUrls.clear()
                }
            }
            if (duration > 0L && position >= duration * 0.95) {
                clearResume()
            } else if (now - lastResumeSaveMs >= 5_000L) {
                saveResumeNow()
            }
            delay(500)
        }
    }

    // Auto-hide controls. Never hide while touch exploration (TalkBack) is
    // active: the user may be navigating the controls by accessibility focus.
    LaunchedEffect(controlsVisible, isPlaying, sheet, isScreenLocked) {
        if (controlsVisible && isPlaying && sheet == SheetType.None && !isScreenLocked) {
            delay(3500)
            val a11y = context.getSystemService(Context.ACCESSIBILITY_SERVICE)
                as? android.view.accessibility.AccessibilityManager
            if (a11y?.isTouchExplorationEnabled != true) {
                controlsVisible = false
            }
        }
    }

    LaunchedEffect(showUnlockPrompt, pillDragOffsetY) {
        if (showUnlockPrompt && pillDragOffsetY == 0f) {
            delay(3500)
            showUnlockPrompt = false
        }
    }

    LaunchedEffect(seekFeedbackTrigger) {
        if (seekFeedbackTrigger > 0L) {
            delay(1200)
            seekFeedbackDirection = 0
            seekFeedbackSeconds = 0
        }
    }

    fun triggerSeek(isForward: Boolean) {
        val deltaSec = if (isForward) 10 else -10
        val targetPos = (activePlayer().currentPosition + deltaSec * 1000L).coerceIn(0L, duration)
        activePlayer().seekTo(targetPos)
        controlsVisible = true

        val dir = if (isForward) 1 else -1
        if (seekFeedbackDirection == dir) {
            seekFeedbackSeconds += 10
        } else {
            seekFeedbackDirection = dir
            seekFeedbackSeconds = 10
        }
        seekFeedbackTrigger = System.currentTimeMillis()

        coroutineScope.launch {
            if (isForward) {
                forwardRotation.snapTo(0f)
                forwardRotation.animateTo(
                    targetValue = 360f,
                    animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
                )
            } else {
                rewindRotation.snapTo(0f)
                rewindRotation.animateTo(
                    targetValue = -360f,
                    animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
                )
            }
        }
    }

    fun seekBy(ms: Long) {
        activePlayer().seekTo((activePlayer().currentPosition + ms).coerceIn(0L, duration))
        controlsVisible = true
    }

    LaunchedEffect(isPip) {
        if (isPip) {
            controlsVisible = false
            sheet = SheetType.None
            showUnlockPrompt = false
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isScreenLocked, sheet, isPip) {
                if (isPip) return@pointerInput
                if (isScreenLocked) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        showUnlockPrompt = true
                        do {
                            val event = awaitPointerEvent()
                        } while (event.changes.any { it.pressed })
                    }
                } else {
                    detectTapGestures(
                        onDoubleTap = { offset ->
                            if (sheet == SheetType.None) {
                                if (offset.x < size.width / 2) {
                                    triggerSeek(isForward = false)
                                } else {
                                    triggerSeek(isForward = true)
                                }
                            }
                        },
                        onTap = {
                            if (sheet != SheetType.None) {
                                sheet = SheetType.None
                            } else {
                                controlsVisible = !controlsVisible
                            }
                        }
                    )
                }
            }
    ) {
        // Video surface using TextureView with real-time backdrop capture for Liquid Glass
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeLayerBackdrop(sharedBackdrop)
        ) {
            AndroidView(
                factory = { ctx ->
                    val view = LayoutInflater.from(ctx).inflate(R.layout.compose_player_view, null) as PlayerView
                    view.player = player
                    view.resizeMode = resizeMode
                    // The Compose caption overlay renders subtitles; the
                    // PlayerView's own subtitle surface would double-draw.
                    view.subtitleView?.visibility = View.GONE
                    view
                },
                update = { pv ->
                    pv.player = if (isCasting) null else player
                    pv.resizeMode = resizeMode
                },
                modifier = Modifier.fillMaxSize()
            )
            if (isCasting) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Default.Cast,
                        contentDescription = null,
                        tint = Color(0xFFE50914),
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Casting to ${castDeviceName ?: "TV"}",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = lastStreamTitle,
                        color = Color.White.copy(0.7f),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                }
            }
        }

        // Subtitle Overlay (Netflix style caption pill)
        val activeCueText = remember(position, activeSubtitleCues, embeddedCues, selectedSub) {
            if (selectedSub == "Off") {
                ""
            } else if (embeddedCues.isNotEmpty()) {
                embeddedCues.joinToString("\n")
            } else if (activeSubtitleCues.isNotEmpty()) {
                // Cues are start-time ordered: binary search the last cue
                // that has started, then check it has not ended.
                val cues = activeSubtitleCues
                var lo = 0
                var hi = cues.lastIndex
                var candidate = -1
                while (lo <= hi) {
                    val mid = (lo + hi) ushr 1
                    if (cues[mid].startMs <= position) {
                        candidate = mid
                        lo = mid + 1
                    } else {
                        hi = mid - 1
                    }
                }
                if (candidate >= 0 && position <= cues[candidate].endMs) {
                    cues[candidate].text
                } else {
                    ""
                }
            } else {
                ""
            }
        }

        if (!isPip && activeCueText.isNotBlank() && selectedSub != "Off") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(
                        bottom = if (controlsVisible) 96.dp else 30.dp,
                        start = 40.dp,
                        end = 40.dp
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = activeCueText,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp,
                    style = TextStyle(
                        shadow = Shadow(
                            color = Color.Black,
                            offset = Offset(2f, 2f),
                            blurRadius = 4f
                        )
                    ),
                    modifier = Modifier
                        .background(
                            color = Color.Black.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(6.dp)
                        )
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        // Buffering / Loading Indicator when controls are hidden or locked
        if (!isPip && isLoading && (!controlsVisible || isScreenLocked)) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(52.dp),
                color = Color(0xFFE50914),
                strokeWidth = 3.5.dp
            )
        }

        // Floating Netflix Seek Indicator when controls are hidden (matching Image 1)
        AnimatedVisibility(
            visible = !isPip && !controlsVisible && seekFeedbackDirection != 0 && !isScreenLocked,
            enter = fadeIn(tween(100)) + scaleIn(initialScale = 0.85f, animationSpec = tween(120)),
            exit = fadeOut(tween(250)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(Modifier.fillMaxSize()) {
                if (seekFeedbackDirection == 1) {
                    // Forward 10s indicator on right side (matching Image 1)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 130.dp)
                    ) {
                        NetflixCircularArrow(
                            isForward = true,
                            rotation = forwardRotation.value,
                            modifier = Modifier.size(42.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "+$seekFeedbackSeconds",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else if (seekFeedbackDirection == -1) {
                    // Rewind 10s indicator on left side
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 130.dp)
                    ) {
                        Text(
                            text = "-$seekFeedbackSeconds",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.width(10.dp))
                        NetflixCircularArrow(
                            isForward = false,
                            rotation = rewindRotation.value,
                            modifier = Modifier.size(42.dp)
                        )
                    }
                }
            }
        }

        // Screen Lock: Floating Unlock Pill (Option 2 ONLY: Drag the Unlock Pill upwards)
        AnimatedVisibility(
            visible = !isPip && isScreenLocked && showUnlockPrompt,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 54.dp)
                .offset { IntOffset(0, pillDragOffsetY.roundToInt()) }
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xEE141414),
                border = BorderStroke(1.dp, Color.White.copy(0.35f))
            ) {
                Row(
                    modifier = Modifier
                        .pointerInput(isScreenLocked) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    pillDragOffsetY = 0f
                                },
                                onDragEnd = {
                                    if (pillDragOffsetY <= -80f) {
                                        isScreenLocked = false
                                        showUnlockPrompt = false
                                        controlsVisible = true
                                    }
                                    pillDragOffsetY = 0f
                                },
                                onDragCancel = {
                                    pillDragOffsetY = 0f
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    // Only allow dragging upwards (negative Y offset)
                                    pillDragOffsetY = (pillDragOffsetY + dragAmount).coerceIn(-180f, 0f)
                                    if (pillDragOffsetY <= -110f) {
                                        isScreenLocked = false
                                        showUnlockPrompt = false
                                        controlsVisible = true
                                        pillDragOffsetY = 0f
                                    }
                                }
                            )
                        }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Lock,
                        contentDescription = null,
                        tint = Color(0xFFE50914),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Drag Up to Unlock",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Default.KeyboardArrowUp,
                        contentDescription = null,
                        tint = Color.White.copy(0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Error State with Automatic Retry & Manual Retry
        if (!isPip && extractionFailed) {
            var autoRetryCountdown by remember { mutableIntStateOf(5) }
            LaunchedEffect(extractionFailed) {
                autoRetryCountdown = 5
                while (autoRetryCountdown > 0) {
                    delay(1000L)
                    autoRetryCountdown--
                }
                if (extractionFailed) {
                    val preservedQuality = selectedQuality.takeIf {
                        isExplicitQualitySelected && it != "Auto" && !it.startsWith("Auto")
                    }
                    startExtraction(isUserRetry = true, preferredQuality = preservedQuality)
                }
            }

            Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Unable to load video",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (autoRetryCountdown > 0) "Auto-retrying in ${autoRetryCountdown}s..." else "Retrying now...",
                    color = Color.White.copy(0.7f),
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = {
                        val preservedQuality = selectedQuality.takeIf {
                            isExplicitQualitySelected && it != "Auto" && !it.startsWith("Auto")
                        }
                        startExtraction(isUserRetry = true, preferredQuality = preservedQuality)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE50914)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Retry Now", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Left side touch area for smooth vertical brightness drag
        if (!isPip) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(160.dp)
                    .align(Alignment.CenterStart)
                    .pointerInput(isScreenLocked) {
                        if (!isScreenLocked) {
                            detectVerticalDragGestures { _, dragAmount ->
                                val delta = -dragAmount / 350f
                                updateBrightness(delta)
                                controlsVisible = true
                            }
                        }
                    }
            )
        }

        // Main Controls Overlay (Hidden when locked or in PiP)
        AnimatedVisibility(
            visible = !isPip && !isScreenLocked && controlsVisible,
            enter = fadeIn(animationSpec = tween(180, easing = FastOutSlowInEasing)),
            exit = fadeOut(animationSpec = tween(180, easing = FastOutSlowInEasing))
        ) {
            Box(Modifier.fillMaxSize()) {
                // Top Bar
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(0.85f), Color.Transparent)
                            )
                        )
                        .align(Alignment.TopCenter)
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // ✕ Close Button
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Close",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        Spacer(Modifier.width(10.dp))

                        // Title: e.g. S21:E1 "Let the Auditions Begin!" or "Deadpool"
                        val displayTitle = if (isTv) {
                            val currentEpObj = episodesList.firstOrNull { it.episodeNumber == currentEpisode }
                            val epName = currentEpObj?.name?.takeIf { it.isNotBlank() }
                                ?: (if (subtitle.isNotBlank() && !subtitle.startsWith("Season")) subtitle else title)
                            "S$currentSeason:E$currentEpisode \"$epName\""
                        } else {
                            title
                        }

                        Text(
                            text = displayTitle,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        // Top Right: Cast, PiP, Lock
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (castPlayer != null) {
                                AndroidView(
                                    factory = { ctx ->
                                        MediaRouteButton(ctx).apply {
                                            CastButtonFactory.setUpMediaRouteButton(ctx, this)
                                        }
                                    },
                                    modifier = Modifier.size(48.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (isCasting) {
                                        android.widget.Toast.makeText(context, "Stop casting to use PiP", android.widget.Toast.LENGTH_SHORT).show()
                                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        val act = context.findActivity()
                                        if (act != null) {
                                            controlsVisible = false
                                            sheet = SheetType.None
                                            showUnlockPrompt = false
                                            val params = PictureInPictureParams.Builder()
                                                .setAspectRatio(Rational(16, 9))
                                                .build()
                                            act.enterPictureInPictureMode(params)
                                        }
                                    }
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Default.PictureInPictureAlt,
                                    contentDescription = "PiP",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    isScreenLocked = true
                                    controlsVisible = false
                                    sheet = SheetType.None
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Default.Lock,
                                    contentDescription = "Lock",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }

                // Left Vertical Brightness Indicator: a level fill only (no
                // thumb, nothing to drag here — the side zone drags).
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Default.WbSunny,
                        contentDescription = "Brightness",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(125.dp)
                            .background(Color.White.copy(0.30f), RoundedCornerShape(2.dp)),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(fraction = brightness.coerceIn(0.02f, 1f))
                                .background(Color.White, RoundedCornerShape(2.dp))
                        )
                    }
                }

                // Center Controls: Pure white icons (Replay10, Play/Pause, Forward10)
                // Spread widely across screen matching reference image (~25% and ~75% width)
                Row(
                    modifier = Modifier
                        .fillMaxWidth(0.58f)
                        .align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Rewind 10s button with Netflix animated feedback
                    Box(
                        modifier = Modifier
                            .width(110.dp)
                            .height(56.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        if (seekFeedbackDirection == -1) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clickable(
                                        indication = null,
                                        interactionSource = remember { MutableInteractionSource() }
                                    ) {
                                        triggerSeek(isForward = false)
                                        controlsVisible = true
                                    }
                            ) {
                                Text(
                                    text = "-$seekFeedbackSeconds",
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.width(8.dp))
                                NetflixCircularArrow(
                                    isForward = false,
                                    rotation = rewindRotation.value,
                                    modifier = Modifier.size(42.dp)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    triggerSeek(isForward = false)
                                    controlsVisible = true
                                },
                                modifier = Modifier.size(56.dp)
                            ) {
                                Icon(
                                    Icons.Default.Replay10,
                                    contentDescription = "Replay 10s",
                                    tint = Color.White,
                                    modifier = Modifier.size(44.dp)
                                )
                            }
                        }
                    }

                    // Center: Play / Pause Button OR Loading Spinner (Do NOT show play/pause while loading)
                    Box(
                        modifier = Modifier.wrapContentSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(52.dp),
                                color = Color(0xFFE50914),
                                strokeWidth = 3.5.dp
                            )
                        } else {
                            // iOS player feel: glyph pops with a spring on
                            // play/pause change and compresses under touch.
                            val centerInteraction = remember { MutableInteractionSource() }
                            val centerPressed by centerInteraction.collectIsPressedAsState()
                            var glyphPop by remember { mutableStateOf(false) }
                            LaunchedEffect(isPlaying) { glyphPop = true }
                            val glyphScale by animateFloatAsState(
                                targetValue = when {
                                    centerPressed -> 0.85f
                                    glyphPop -> 1f
                                    else -> 0.8f
                                },
                                animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 420f),
                                label = "centerGlyphScale"
                            )
                            IconButton(
                                onClick = {
                                    glyphPop = false
                                    if (activePlayer().isPlaying) activePlayer().pause() else activePlayer().play()
                                    controlsVisible = true
                                },
                                interactionSource = centerInteraction,
                                modifier = Modifier.size(68.dp)
                            ) {
                                Icon(
                                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .graphicsLayer { scaleX = glyphScale; scaleY = glyphScale }
                                )
                            }
                        }
                    }

                    // Forward 10s button with Netflix animated feedback (matching Image 2)
                    Box(
                        modifier = Modifier
                            .width(110.dp)
                            .height(56.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (seekFeedbackDirection == 1) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clickable(
                                        indication = null,
                                        interactionSource = remember { MutableInteractionSource() }
                                    ) {
                                        triggerSeek(isForward = true)
                                        controlsVisible = true
                                    }
                            ) {
                                NetflixCircularArrow(
                                    isForward = true,
                                    rotation = forwardRotation.value,
                                    modifier = Modifier.size(42.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "+$seekFeedbackSeconds",
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    triggerSeek(isForward = true)
                                    controlsVisible = true
                                },
                                modifier = Modifier.size(56.dp)
                            ) {
                                Icon(
                                    Icons.Default.Forward10,
                                    contentDescription = "Forward 10s",
                                    tint = Color.White,
                                    modifier = Modifier.size(44.dp)
                                )
                            }
                        }
                    }
                }

                // Bottom Section: Scrub Bar + Remaining Time + Bottom Action Bar
                Column(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(0.92f))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(start = 40.dp, end = 40.dp, top = 2.dp, bottom = 18.dp)
                ) {
                    // Scrub bar row matching reference image: [ Sleek Progress Bar ]  [ 1:36:54 ]
                    var isScrubbing by remember { mutableStateOf(false) }
                    var scrubFraction by remember { mutableFloatStateOf(0f) }

                    val rawFraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                    // Animate between 500ms polls so the thumb glides instead
                    // of stepping; while scrubbing the thumb follows the finger.
                    val animatedFraction by animateFloatAsState(
                        targetValue = rawFraction,
                        animationSpec = tween(durationMillis = 500, easing = LinearEasing),
                        label = "scrubberProgress"
                    )
                    val progressFraction = if (isScrubbing) scrubFraction else animatedFraction
                    val bufferedFraction = if (duration > 0) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .semantics {
                                    contentDescription = "Seek"
                                    progressBarRangeInfo = ProgressBarRangeInfo(progressFraction, 0f..1f)
                                    setProgress { target ->
                                        if (duration > 0) {
                                            activePlayer().seekTo((target.coerceIn(0f, 1f) * duration).toLong())
                                            controlsVisible = true
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                }
                                .pointerInput(duration) {
                                    detectTapGestures(
                                        onTap = { offset ->
                                            if (duration > 0) {
                                                val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                                                activePlayer().seekTo((fraction * duration).toLong())
                                                controlsVisible = true
                                            }
                                        }
                                    )
                                }
                                .pointerInput(duration) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { offset ->
                                            isScrubbing = true
                                            scrubFraction = (offset.x / size.width).coerceIn(0f, 1f)
                                        },
                                        onDragEnd = {
                                            if (duration > 0) {
                                                activePlayer().seekTo((scrubFraction * duration).toLong())
                                            }
                                            isScrubbing = false
                                            controlsVisible = true
                                        },
                                        onDragCancel = {
                                            isScrubbing = false
                                        },
                                        onHorizontalDrag = { _, dragAmount ->
                                            val delta = dragAmount / size.width
                                            scrubFraction = (scrubFraction + delta).coerceIn(0f, 1f)
                                            controlsVisible = true
                                        }
                                    )
                                },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val y = size.height / 2
                                val barHeight = 3.dp.toPx()
                                val thumbRadius = if (isScrubbing) 8.dp.toPx() else 6.5.dp.toPx()
                                val trackStart = thumbRadius
                                val trackEnd = size.width - thumbRadius
                                val trackWidth = (trackEnd - trackStart).coerceAtLeast(0f)

                                drawLine(
                                    color = Color.White.copy(0.35f),
                                    start = androidx.compose.ui.geometry.Offset(trackStart, y),
                                    end = androidx.compose.ui.geometry.Offset(trackEnd, y),
                                    strokeWidth = barHeight,
                                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                                )

                                // Buffered segment (white, under the played red)
                                val bufferedX = trackStart + trackWidth * bufferedFraction
                                if (bufferedX > 0f) {
                                    drawLine(
                                        color = Color.White.copy(0.35f),
                                        start = androidx.compose.ui.geometry.Offset(0f, y),
                                        end = androidx.compose.ui.geometry.Offset(bufferedX, y),
                                        strokeWidth = barHeight,
                                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                                    )
                                }

                                // Played red line
                                val progressX = trackStart + trackWidth * progressFraction
                                if (progressX > 0f) {
                                    drawLine(
                                        color = Color(0xFFE50914),
                                        start = androidx.compose.ui.geometry.Offset(0f, y),
                                        end = androidx.compose.ui.geometry.Offset(progressX, y),
                                        strokeWidth = barHeight,
                                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                                    )
                                }

                                drawCircle(
                                    color = Color(0xFFE50914),
                                    radius = thumbRadius,
                                    center = androidx.compose.ui.geometry.Offset(progressX, y)
                                )
                            }

                            if (isScrubbing && duration > 0) {
                                val bubbleWidth = 76.dp
                                val thumbX = maxWidth * progressFraction
                                val bubbleX = (thumbX - bubbleWidth / 2)
                                    .coerceIn(0.dp, (maxWidth - bubbleWidth).coerceAtLeast(0.dp))
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .offset(x = bubbleX, y = (-30).dp)
                                        .width(bubbleWidth)
                                        .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                                        .padding(vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = formatTime((scrubFraction * duration).toLong()),
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        style = TextStyle(fontFeatureSettings = "tnum")
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.width(16.dp))

                        // Remaining time on the exact same row as the scrubber
                        val remainingMs = (duration - position).coerceAtLeast(0L)
                        Text(
                            text = formatTime(remainingMs),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // Netflix Reference Bottom Action Bar: Centered in the middle horizontally
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                        val resizeLabel = when (resizeMode) {
                            AspectRatioFrameLayout.RESIZE_MODE_FIT -> "Fit"
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
                            else -> "Fill"
                        }
                        BottomAction(
                            icon = Icons.Default.Fullscreen,
                            label = resizeLabel,
                            onClick = {
                                resizeMode = when (resizeMode) {
                                    AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                            }
                        )

                        BottomAction(
                            icon = Icons.Default.Speed,
                            label = if (speed == 1f) "Speed (1x)" else "Speed (${speed}x)",
                            isActive = sheet == SheetType.Speed,
                            onClick = {
                                controlsVisible = true
                                sheet = SheetType.Speed
                            }
                        )

                        BottomAction(
                            icon = Icons.Default.HighQuality,
                            label = formatQualityButtonLabel(selectedQuality),
                            isActive = sheet == SheetType.Quality,
                            onClick = {
                                if (isCasting) {
                                    android.widget.Toast.makeText(context, "Quality is set by the TV while casting", android.widget.Toast.LENGTH_SHORT).show()
                                } else {
                                    controlsVisible = true
                                    sheet = SheetType.Quality
                                }
                            }
                        )

                        if (isTv) {
                            BottomAction(
                                icon = Icons.Default.Layers,
                                label = "Episodes",
                                isActive = sheet == SheetType.Episodes,
                                    onClick = {
                                    controlsVisible = true
                                    sheet = SheetType.Episodes
                                }
                            )
                        }

                        BottomAction(
                            icon = Icons.Default.Subtitles,
                            label = "Audio & Subtitles",
                            isActive = sheet == SheetType.AudioSubtitles,
                            onClick = {
                                if (isCasting) {
                                    android.widget.Toast.makeText(context, "Audio and subtitles are set by the TV while casting", android.widget.Toast.LENGTH_SHORT).show()
                                } else {
                                    controlsVisible = true
                                    sheet = SheetType.AudioSubtitles
                                }
                            }
                        )

                        if (isTv) {
                            BottomAction(
                                icon = Icons.Default.SkipNext,
                                label = "Next",
                                onClick = { playNextEpisode() }
                            )
                        }
                        }
                    }
                }
            }
        }

        // Scrim backdrop when any modal window is open - subtle so video remains visible behind glass
        AnimatedVisibility(
            visible = !isPip && sheet != SheetType.None,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(140))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(0.24f))
                    .clickable { sheet = SheetType.None }
            )
        }

        // Modern Minimal Glass Floating Window Container
        AnimatedVisibility(
            visible = !isPip && sheet != SheetType.None,
            enter = scaleIn(
                initialScale = 0.90f,
                animationSpec = tween(220, easing = FastOutSlowInEasing)
            ) + fadeIn(tween(180)),
            exit = scaleOut(
                targetScale = 0.92f,
                animationSpec = tween(150)
            ) + fadeOut(tween(130)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            when (sheet) {
                SheetType.Quality -> {
                    GlassWindow(
                        title = "Video Quality",
                        icon = Icons.Default.HighQuality,
                        width = 360.dp,
                        maxHeight = 340.dp,
                        backdrop = sharedBackdrop,
                        onClose = { sheet = SheetType.None }
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            qualities.forEach { q ->
                                val subtitleText = when {
                                    q == "Auto" -> "Max Quality (Highest Available)"
                                    else -> {
                                        val matchedSrc = PlaybackSourcePolicy.selectBestSourceForQuality(
                                            option = q,
                                            sources = streamResult?.allSources.orEmpty()
                                        )
                                        val subParts = mutableListOf<String>()
                                        if (matchedSrc != null) {
                                            if (matchedSrc.rawLabel.isNotBlank()) {
                                                val info = NxShaExtractor.parseDownloadInfo(matchedSrc.rawLabel)
                                                if (info.format.isNotBlank()) subParts.add(info.format)
                                            } else if (matchedSrc.language.isNotBlank() && matchedSrc.language != "Default") {
                                                subParts.add(matchedSrc.language)
                                            }
                                        }
                                        if (q.contains("•")) {
                                            subParts.add("SPYTube Direct")
                                        } else {
                                            subParts.add("SPYTube Fast Stream")
                                        }
                                        subParts.distinct().joinToString(" • ")
                                    }
                                }
                                SheetRow(
                                    text = q,
                                    selected = q == selectedQuality,
                                    subtitle = subtitleText
                                ) {
                                    applyQuality(q)
                                    sheet = SheetType.None
                                }
                            }
                        }
                    }
                }
                SheetType.AudioSubtitles -> {
                    GlassWindow(
                        title = "Audio & Subtitles",
                        icon = Icons.Default.Subtitles,
                        width = 520.dp,
                        maxHeight = 330.dp,
                        backdrop = sharedBackdrop,
                        onClose = { sheet = SheetType.None }
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                        ) {
                            // Left Column: AUDIO
                            Column(
                                Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState())
                                    .padding(end = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    "AUDIO",
                                    color = Color.White.copy(0.5f),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    letterSpacing = 1.2.sp
                                )
                                Spacer(Modifier.height(2.dp))
                                audios.forEach { a ->
                                    SheetRow(
                                        text = a,
                                        selected = a == selectedAudio
                                    ) {
                                        applyAudio(a)
                                    }
                                }
                            }

                            // Glowing Glass Divider
                            Box(
                                Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color.White.copy(0.04f),
                                                Color.White.copy(0.20f),
                                                Color.White.copy(0.04f)
                                            )
                                        )
                                    )
                            )

                            // Right Column: SUBTITLES
                            Column(
                                Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState())
                                    .padding(start = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    "SUBTITLES",
                                    color = Color.White.copy(0.5f),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    letterSpacing = 1.2.sp
                                )
                                Spacer(Modifier.height(2.dp))
                                subtitles.forEach { s ->
                                    SheetRow(
                                        text = s,
                                        selected = s == selectedSub
                                    ) {
                                        applySubtitle(s)
                                    }
                                }
                            }
                        }
                    }
                }
                SheetType.Speed -> {
                    GlassWindow(
                        title = "Playback Speed",
                        icon = Icons.Default.Speed,
                        width = 310.dp,
                        maxHeight = 310.dp,
                        backdrop = sharedBackdrop,
                        onClose = { sheet = SheetType.None }
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { sp ->
                                val label = if (sp == 1f) "1X (Normal)" else "${sp}X"
                                SheetRow(label, sp == speed) {
                                    speed = sp
                                    activePlayer().setPlaybackSpeed(sp)
                                    sheet = SheetType.None
                                }
                            }
                        }
                    }
                }
                SheetType.Episodes -> {
                    GlassWindow(
                        title = "Episodes • Season $currentSeason",
                        icon = Icons.Default.Layers,
                        width = 560.dp,
                        maxHeight = 360.dp,
                        backdrop = sharedBackdrop,
                        onClose = { sheet = SheetType.None }
                    ) {
                        if (isLoadingEpisodes && episodesList.isEmpty()) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(180.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(36.dp),
                                    color = Color(0xFFE50914),
                                    strokeWidth = 3.dp
                                )
                            }
                        } else if (episodesList.isNotEmpty()) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                episodesList.forEach { ep ->
                                    val isCurrent = ep.episodeNumber == currentEpisode
                                    val epTitle = if (!ep.name.isNullOrBlank()) "${ep.episodeNumber}. ${ep.name}" else "Episode ${ep.episodeNumber}"
                                    val thumbUrl = if (!ep.stillPath.isNullOrBlank()) {
                                        if (ep.stillPath.startsWith("http")) ep.stillPath
                                        else "https://image.tmdb.org/t/p/w300${ep.stillPath}"
                                    } else null

                                    EpisodeItemRow(
                                        episodeNumber = ep.episodeNumber,
                                        title = epTitle,
                                        stillUrl = thumbUrl,
                                        runtimeMinutes = ep.runtime,
                                        overview = ep.overview,
                                        selected = isCurrent
                                    ) {
                                        sheet = SheetType.None
                                        val epNum = ep.episodeNumber
                                        if (epNum == currentEpisode + 1 && preloadedEpisodeKey == "$tmdbId:$currentSeason:$epNum" && preloadedNextResult != null) {
                                            playNextEpisode()
                                        } else if (epNum != currentEpisode) {
                                            currentEpisode = epNum
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                SheetType.None -> Unit
            }
        }
    }
}

@Composable
private fun BottomAction(
    icon: ImageVector,
    label: String,
    isActive: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val activeColor = Color(0xFFE50914)
    val inactiveColor = Color.White
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick
            )
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (isActive) activeColor else inactiveColor,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            color = if (isActive) activeColor else inactiveColor,
            fontSize = 13.5.sp,
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GlassWindow(
    title: String,
    icon: ImageVector? = null,
    width: Dp,
    maxHeight: Dp = 340.dp,
    backdrop: com.kyant.backdrop.Backdrop? = null,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val windowShape = RoundedCornerShape(24.dp)

    Box(
        modifier = Modifier
            .width(width)
            .heightIn(max = maxHeight)
            .shadow(
                elevation = 32.dp,
                shape = windowShape,
                ambientColor = Color.Black.copy(alpha = 0.85f),
                spotColor = Color.Black.copy(alpha = 0.85f)
            )
            .then(
                if (backdrop != null) {
                    Modifier.safeGlass(
                        backdrop = backdrop,
                        shape = windowShape,
                        material = GlassMaterial.Chrome,
                        surfaceColor = Color(0xFF12121A).copy(alpha = 0.45f),
                        blurRadius = 24.dp,
                        lensHeight = 18.dp,
                        lensAmount = 32.dp
                    )
                } else {
                    Modifier.background(Color(0xFF12121A).copy(alpha = 0.60f), windowShape)
                }
            )
            .refractiveEdge(
                cornerRadius = 24.dp,
                strokeWidth = 1.dp,
                peakAlpha = 0.70f,
                baseAlpha = 0.14f
            )
            .border(
                BorderStroke(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.45f),
                            Color.White.copy(alpha = 0.14f),
                            Color.White.copy(alpha = 0.04f)
                        )
                    )
                ),
                windowShape
            )
            .clip(windowShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
    ) {
        // Specular inner light catch / top rim illumination
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.10f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp)
        ) {
            // iOS sheet grabber
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 5.dp)
                    .background(Color.White.copy(alpha = 0.30f), RoundedCornerShape(3.dp))
            )
            Spacer(Modifier.height(12.dp))
            // Header Row
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (icon != null) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .background(Color.White.copy(alpha = 0.12f), CircleShape)
                                .border(BorderStroke(0.8.dp, Color.White.copy(alpha = 0.25f)), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                icon,
                                contentDescription = null,
                                tint = Color(0xFFE50914),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Text(
                        title,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        letterSpacing = 0.2.sp
                    )
                }

                // Minimal Glass Close Button
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .background(Color.White.copy(alpha = 0.12f), CircleShape)
                        .border(BorderStroke(0.8.dp, Color.White.copy(alpha = 0.25f)), CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClose
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Color.White.copy(alpha = 0.90f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            content()
        }
    }
}

@Composable
private fun SheetRow(
    text: String,
    selected: Boolean,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (selected) {
                    Modifier
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0x38E50914), Color(0x1CE50914))
                            )
                        )
                        .border(
                            BorderStroke(
                                1.dp,
                                Brush.horizontalGradient(
                                    listOf(Color(0xFFE50914).copy(alpha = 0.80f), Color(0xFFE50914).copy(alpha = 0.40f))
                                )
                            ),
                            shape
                        )
                } else {
                    Modifier
                        .background(Color.White.copy(alpha = 0.04f))
                        .border(BorderStroke(0.5.dp, Color.White.copy(alpha = 0.08f)), shape)
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = text,
                color = if (selected) Color(0xFFFF5252) else Color.White.copy(0.92f),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 14.5.sp
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = if (selected) Color(0xFFFF8A80) else Color.White.copy(0.52f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Normal
                )
            }
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(Color(0xFFE50914), CircleShape)
                    .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = "Selected",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun Context.findActivity(): ComponentActivity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is ComponentActivity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * Custom Netflix-style circular arrow matching reference image (empty circle with sleek arrow tip).
 * Rotates smoothly during seek actions.
 */
@Composable
fun NetflixCircularArrow(
    isForward: Boolean,
    rotation: Float,
    modifier: Modifier = Modifier,
    color: Color = Color.White
) {
    Canvas(
        modifier = modifier.graphicsLayer {
            rotationZ = rotation
        }
    ) {
        val strokeWidth = 2.4.dp.toPx()
        val radius = (size.minDimension - strokeWidth * 2.5f) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        // Arc starts at top-right (-35 degrees) and sweeps around 305 degrees
        val startAngle = if (isForward) -35f else -145f
        val sweepAngle = if (isForward) 305f else -305f

        drawArc(
            color = color,
            startAngle = startAngle,
            sweepAngle = sweepAngle,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )

        // Arrow head at the tip of the sweep
        val endAngleDeg = startAngle + sweepAngle
        val endAngleRad = Math.toRadians(endAngleDeg.toDouble())
        val tipX = center.x + radius * Math.cos(endAngleRad).toFloat()
        val tipY = center.y + radius * Math.sin(endAngleRad).toFloat()

        // Tangent direction at tip
        val tangentRad = endAngleRad + (if (isForward) Math.PI / 2.0 else -Math.PI / 2.0)
        val arrowLen = 6.5.dp.toPx()
        val wingSpread = Math.toRadians(36.0)

        val wing1Rad = tangentRad - Math.PI + wingSpread
        val wing2Rad = tangentRad - Math.PI - wingSpread

        val p1X = tipX + arrowLen * Math.cos(wing1Rad).toFloat()
        val p1Y = tipY + arrowLen * Math.sin(wing1Rad).toFloat()

        val p2X = tipX + arrowLen * Math.cos(wing2Rad).toFloat()
        val p2Y = tipY + arrowLen * Math.sin(wing2Rad).toFloat()

        val arrowPath = Path().apply {
            moveTo(p1X, p1Y)
            lineTo(tipX, tipY)
            lineTo(p2X, p2Y)
        }

        drawPath(
            path = arrowPath,
            color = color,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}


@Composable
private fun EpisodeItemRow(
    episodeNumber: Int,
    title: String,
    stillUrl: String?,
    runtimeMinutes: Int?,
    overview: String?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (selected) {
                    Modifier
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0x38E50914), Color(0x1CE50914))
                            )
                        )
                        .border(
                            BorderStroke(
                                1.dp,
                                Brush.horizontalGradient(
                                    listOf(Color(0xFFE50914).copy(alpha = 0.85f), Color(0xFFE50914).copy(alpha = 0.40f))
                                )
                            ),
                            shape
                        )
                } else {
                    Modifier
                        .background(Color.White.copy(alpha = 0.04f))
                        .border(BorderStroke(0.5.dp, Color.White.copy(alpha = 0.08f)), shape)
                }
            )
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 16:9 Thumbnail
        Box(
            modifier = Modifier
                .width(116.dp)
                .height(65.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            if (!stillUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(stillUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    Icons.Default.Movie,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.35f),
                    modifier = Modifier.size(28.dp)
                )
            }

            // Dark gradient overlay on thumbnail bottom
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.60f))
                        )
                    )
            )

            // If selected: red play button badge overlay; else: subtle duration
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(Color(0xFFE50914), CircleShape)
                        .border(BorderStroke(1.dp, Color.White), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Playing",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else if (runtimeMinutes != null && runtimeMinutes > 0) {
                Text(
                    text = "${runtimeMinutes}m",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .background(Color.Black.copy(alpha = 0.70f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }

        Spacer(Modifier.width(14.dp))

        // Episode Info (Title + Overview)
        Column(
            modifier = Modifier.weight(1f)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selected) {
                    Text(
                        "NOW PLAYING",
                        color = Color(0xFFE50914),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = title,
                    color = if (selected) Color(0xFFFF5252) else Color.White,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!overview.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = overview,
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 15.sp
                )
            }
        }
    }
}
