package com.spytube.app.ui.components

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.viewinterop.AndroidView
import com.kyant.backdrop.Backdrop
import com.spytube.app.models.FavoritesManager
import com.spytube.app.models.MediaItem
import com.spytube.app.ui.theme.Black
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeMotion
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.White
import com.spytube.app.ui.theme.pressableScale
import com.spytube.app.ui.theme.tabularNums
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

data class ActivePlaybackSession(
    val mediaItem: MediaItem,
    val season: Int = 1,
    val episode: Int = 1,
    val serverIndex: Int = 0
)

/**
 * Apple WWDC Fluid Interfaces exponential momentum projection:
 * projects where a flick is heading before picking the snap detent.
 */
internal fun projectMomentum(velocityPxPerSec: Float, decelerationRate: Float = 0.998f): Float {
    return (velocityPxPerSec / 1000f) * decelerationRate / (1f - decelerationRate)
}

/**
 * Progressive rubber-band resistance past top/bottom boundaries.
 */
internal fun rubberBand(overshoot: Float, dimension: Float, constant: Float = 0.55f): Float {
    if (dimension <= 0f) return 0f
    return (overshoot * dimension * constant) / (dimension + constant * abs(overshoot))
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ExpandablePlayerSheet(
    session: ActivePlaybackSession?,
    backdrop: Backdrop,
    onDismiss: () -> Unit,
    onOpenFullscreen: (ActivePlaybackSession, Int) -> Unit,
    onOpenDetails: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    if (session == null) return

    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var selectedServer by remember(session.mediaItem.id) { mutableIntStateOf(session.serverIndex) }
    var isInMyList by remember(session.mediaItem.id) {
        mutableStateOf(FavoritesManager.isFavorite(context, session.mediaItem.id))
    }

    // Detents: 1f = Full Expanded Sheet, 0f = Docked Mini-Player above bottom nav, < -0.28f = Dismiss
    val expansion = remember(session.mediaItem.id) { Animatable(1f) }

    val embedUrl = remember(session.mediaItem.id, selectedServer, session.season, session.episode) {
        val id = session.mediaItem.id
        val isTv = session.mediaItem.isTv
        when (selectedServer) {
            0 -> if (isTv) "https://peachify.top/embed/tv/$id/${session.season}/${session.episode}?autoPlay=true"
                 else "https://peachify.top/embed/movie/$id?autoPlay=true"
            1 -> if (isTv) "https://player.videasy.net/tv/$id/${session.season}/${session.episode}?color=E50914&autoplay=true"
                 else "https://player.videasy.net/movie/$id?color=E50914&autoplay=true"
            else -> if (isTv) "https://vidlink.pro/tv/$id/${session.season}/${session.episode}?autoplay=true"
                    else "https://vidlink.pro/movie/$id?autoplay=true"
        }
    }

    // Single persistent WebView across full-sheet <-> mini-player transitions; destroyed cleanly on dismiss
    val playerWebView = remember(session.mediaItem.id) {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.userAgentString =
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            loadUrl(embedUrl)
        }
    }

    LaunchedEffect(embedUrl) {
        if (playerWebView.url != embedUrl) {
            playerWebView.loadUrl(embedUrl)
        }
    }

    DisposableEffect(playerWebView) {
        onDispose {
            try {
                playerWebView.stopLoading()
                playerWebView.loadUrl("about:blank")
                (playerWebView.parent as? ViewGroup)?.removeView(playerWebView)
                playerWebView.destroy()
            } catch (_: Exception) {}
        }
    }

    // System Back collapses expanded sheet to Mini-Player instead of killing the app
    BackHandler(enabled = expansion.value > 0.5f) {
        scope.launch {
            expansion.animateTo(0f, SpyTubeMotion.SheetMomentumSpring)
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val statusTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBottomDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val miniHeightDp = 64.dp
        val miniBottomMarginDp = 72.dp + navBottomDp
        val dockedTopDp = (maxHeight - miniHeightDp - miniBottomMarginDp).coerceAtLeast(160.dp)
        val travelPx = with(density) { dockedTopDp.toPx() }

        val fraction = expansion.value.coerceIn(0f, 1f)
        val dismissOvershoot = expansion.value.coerceAtMost(0f)
        val overshootPx = if (dismissOvershoot < 0f) {
            rubberBand(-dismissOvershoot * 240f, 240f)
        } else if (expansion.value > 1f) {
            -rubberBand((expansion.value - 1f) * 180f, 180f)
        } else {
            0f
        }
        val yOffsetPx = (1f - fraction) * travelPx + overshootPx

        // Non-blocking progressive scrim (fades strictly with expansion fraction; absent when docked)
        if (fraction > 0.02f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = fraction * 0.78f }
                    .background(Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        scope.launch { expansion.animateTo(0f, SpyTubeMotion.SheetMomentumSpring) }
                    }
            )
        }

        val currentSheetHeight = lerp(miniHeightDp, maxHeight, fraction)
        val horizontalInset = lerp(SpyTubeSpacing.md, 0.dp, fraction)
        val topCorner = lerp(16.dp, 24.dp, fraction)
        val bottomCorner = lerp(16.dp, 0.dp, fraction)
        val sheetShape = RoundedCornerShape(
            topStart = topCorner,
            topEnd = topCorner,
            bottomStart = bottomCorner,
            bottomEnd = bottomCorner
        )

        val innerWidth = maxWidth - (horizontalInset * 2)
        val headerHeight = statusTopDp + SpyTubeSpacing.MinTouchTarget
        val videoWidth = lerp(96.dp, innerWidth, fraction)
        val videoHeight = lerp(54.dp, innerWidth * (9f / 16f), fraction)
        val videoStart = lerp(6.dp, 0.dp, fraction)
        val videoTop = lerp(5.dp, headerHeight, fraction)
        val videoCorner = lerp(8.dp, 0.dp, fraction)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalInset)
                .height(currentSheetHeight)
                .offset { IntOffset(0, yOffsetPx.roundToInt()) }
                .safeGlass(
                    backdrop = backdrop,
                    shape = sheetShape,
                    material = GlassMaterial.Sheet
                )
                .clip(sheetShape)
                .pointerInput(session.mediaItem.id, travelPx) {
                    val velocityTracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            velocityTracker.resetTracking()
                            scope.launch { expansion.stop() } // Interruptible mid-flight!
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val deltaFraction = -dragAmount / travelPx
                            val rawNext = expansion.value + deltaFraction
                            val dampedNext = when {
                                rawNext > 1f -> 1f + (rawNext - 1f) * 0.25f
                                rawNext < 0f -> rawNext * 0.65f
                                else -> rawNext
                            }
                            scope.launch { expansion.snapTo(dampedNext) }
                        },
                        onDragEnd = {
                            val velocityPx = velocityTracker.calculateVelocity().y // +down, -up
                            val velocityFraction = -velocityPx / travelPx
                            val projectedOffsetPx = projectMomentum(velocityPx)
                            val projectedFraction = expansion.value - (projectedOffsetPx / travelPx)

                            scope.launch {
                                if ((expansion.value <= 0.08f && (projectedFraction < -0.25f || velocityPx > 1100f)) ||
                                    expansion.value < -0.28f
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    expansion.animateTo(
                                        targetValue = -0.55f,
                                        animationSpec = SpyTubeMotion.SheetMomentumSpring,
                                        initialVelocity = velocityFraction
                                    )
                                    onDismiss()
                                } else {
                                    val target = if (projectedFraction >= 0.45f) 1f else 0f
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    expansion.animateTo(
                                        targetValue = target,
                                        animationSpec = SpyTubeMotion.SheetMomentumSpring,
                                        initialVelocity = velocityFraction
                                    )
                                }
                            }
                        }
                    )
                }
        ) {
            // ── 1. Expanded Grab Handle + Minimize / Fullscreen Bar ──────
            if (fraction > 0.2f) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = statusTopDp)
                        .height(SpyTubeSpacing.MinTouchTarget)
                        .padding(horizontal = SpyTubeSpacing.xs)
                        .graphicsLayer { alpha = ((fraction - 0.2f) / 0.8f).coerceIn(0f, 1f) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(SpyTubeSpacing.MinTouchTarget)
                            .clickable(role = Role.Button) {
                                scope.launch { expansion.animateTo(0f, SpyTubeMotion.SheetMomentumSpring) }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Minimize player",
                            tint = colors.textPrimary
                        )
                    }
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(White.copy(alpha = 0.28f))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(SpyTubeSpacing.MinTouchTarget)
                            .clickable(role = Role.Button) { onOpenFullscreen(session, selectedServer) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = "Landscape Fullscreen",
                            tint = colors.textPrimary
                        )
                    }
                }
            }

            // ── 2. Continuous Morphing 16:9 Video Stage ──────────────────
            Box(
                modifier = Modifier
                    .padding(start = videoStart, top = videoTop)
                    .size(width = videoWidth, height = videoHeight)
                    .clip(RoundedCornerShape(videoCorner))
                    .background(Black)
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { playerWebView }
                )
                // When docked as mini-player, tap video thumbnail to smoothly expand
                if (fraction < 0.25f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                scope.launch { expansion.animateTo(1f, SpyTubeMotion.SheetMomentumSpring) }
                            }
                    )
                }
            }

            // ── 3. Docked Mini-Player Controls (64dp height, >= 48dp targets) ──
            if (fraction < 0.35f) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(miniHeightDp)
                        .padding(start = 110.dp, end = SpyTubeSpacing.xs)
                        .graphicsLayer { alpha = ((0.35f - fraction) / 0.35f).coerceIn(0f, 1f) }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            scope.launch { expansion.animateTo(1f, SpyTubeMotion.SheetMomentumSpring) }
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.mediaItem.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Tap to expand · Swipe down to close",
                            color = colors.textMuted,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(SpyTubeSpacing.MinTouchTarget)
                            .clickable(role = Role.Button) { onOpenFullscreen(session, selectedServer) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = "Landscape Fullscreen",
                            tint = colors.textPrimary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(SpyTubeSpacing.MinTouchTarget)
                            .clickable(role = Role.Button) { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close player",
                            tint = colors.textSecondary
                        )
                    }
                }
            }

            // ── 4. Expanded Metadata, Server Selector & Actions ──────────
            if (fraction > 0.3f) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            top = videoTop + videoHeight + SpyTubeSpacing.lg,
                            start = SpyTubeSpacing.lg,
                            end = SpyTubeSpacing.lg,
                            bottom = SpyTubeSpacing.xl
                        )
                        .graphicsLayer { alpha = ((fraction - 0.3f) / 0.7f).coerceIn(0f, 1f) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = session.mediaItem.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
                                color = colors.textPrimary,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(SpyTubeSpacing.xs))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val yearStr = session.mediaItem.year?.takeIf { it != "N/A" && it.isNotBlank() }
                                Text(
                                    text = buildString {
                                        append(session.mediaItem.getMediaTypeLabel())
                                        if (yearStr != null) append(" · $yearStr")
                                    },
                                    color = colors.textMuted,
                                    style = MaterialTheme.typography.bodyMedium.tabularNums()
                                )
                                if (session.mediaItem.voteAverage > 0.0) {
                                    Text(" · ", color = colors.textMuted, style = MaterialTheme.typography.bodyMedium)
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = colors.accentGold,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = session.mediaItem.rating,
                                        color = colors.textPrimary,
                                        style = MaterialTheme.typography.bodyMedium.tabularNums(),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        val listBtnInteraction = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .size(SpyTubeSpacing.MinTouchTarget)
                                .pressableScale(listBtnInteraction, targetScale = 0.94f)
                                .clip(CircleShape)
                                .background(colors.cardBg)
                                .border(0.5.dp, colors.cardBorder, CircleShape)
                                .clickable(
                                    interactionSource = listBtnInteraction,
                                    indication = null,
                                    role = Role.Button
                                ) {
                                    val added = FavoritesManager.toggleFavorite(context, session.mediaItem)
                                    isInMyList = added
                                    Toast.makeText(
                                        context,
                                        if (added) "Added to My List" else "Removed from My List",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isInMyList) Icons.Rounded.Check else Icons.Rounded.Add,
                                contentDescription = if (isInMyList) "Remove from My List" else "Add to My List",
                                tint = White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(SpyTubeSpacing.lg))

                    // 48dp Server Selector Pills (Single Brand Accent #E50914)
                    Row(horizontalArrangement = Arrangement.spacedBy(SpyTubeSpacing.sm)) {
                        listOf("Server 1", "Server 2", "Server 3").forEachIndexed { idx, name ->
                            val active = selectedServer == idx
                            val pillInteraction = remember { MutableInteractionSource() }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(SpyTubeSpacing.MinTouchTarget)
                                    .pressableScale(pillInteraction, targetScale = 0.96f)
                                    .clip(SpyTubeRadius.pill)
                                    .background(if (active) colors.accentRed else colors.cardBg)
                                    .border(
                                        0.5.dp,
                                        if (active) colors.accentRed else colors.cardBorder,
                                        SpyTubeRadius.pill
                                    )
                                    .clickable(
                                        interactionSource = pillInteraction,
                                        indication = null,
                                        role = Role.Button
                                    ) {
                                        selectedServer = idx
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = name,
                                    color = if (active) White else colors.textSecondary,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(SpyTubeSpacing.lg))

                    if (!session.mediaItem.overview.isNullOrBlank()) {
                        Text(
                            text = session.mediaItem.overview,
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { onOpenDetails(session.mediaItem) }
                        )
                    }
                }
            }
        }
    }
}
