package com.spytube.app.ui.screens

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.downloader.PRDownloader
import com.downloader.Status
import com.spytube.app.models.HiCineDownloadManager
import com.spytube.app.ui.components.refractiveEdge
import com.spytube.app.ui.components.rubberBand
import com.spytube.app.ui.theme.Black
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeMotion
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.White
import com.spytube.app.ui.theme.safeTopBarPadding
import com.spytube.app.ui.theme.tabularNums
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class DownloadItem(
    val downloadId: Long,
    val title: String,
    val quality: String,
    val size: String,
    val fileName: String,
    val timestamp: Long,
    val status: Status,
    val progress: Int,         // 0-100
    val downloadedBytes: Long,
    val totalBytes: Long,
    val downloadSpeed: Long = 0L, // Bytes per second
    val localUri: String?,     // File URI for completed downloads
    val posterUrl: String?     // Poster URL for thumbnail
)

@Composable
fun DownloadsScreen() {
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    var downloads by remember { mutableStateOf<List<DownloadItem>>(emptyList()) }
    var previousBytesMap by remember { mutableStateOf(mapOf<Long, Long>()) }

    // Refresh download states every 1 second for accurate speed measurement
    LaunchedEffect(Unit) {
        while (true) {
            val nextDownloads = loadDownloads(context)
            val newPreviousBytes = mutableMapOf<Long, Long>()

            downloads = nextDownloads.map { item ->
                val prevBytes = previousBytesMap[item.downloadId] ?: item.downloadedBytes
                val speed = if (item.status == Status.RUNNING) {
                    item.downloadedBytes - prevBytes
                } else {
                    0L
                }
                newPreviousBytes[item.downloadId] = item.downloadedBytes
                item.copy(downloadSpeed = java.lang.Long.max(0L, speed))
            }
            previousBytesMap = newPreviousBytes
            delay(1000)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgGradient)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeTopBarPadding()
        ) {
            // Title with tabular count badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = SpyTubeSpacing.lg,
                        end = SpyTubeSpacing.lg,
                        top = SpyTubeSpacing.md,
                        bottom = SpyTubeSpacing.md
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Downloads",
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.Bold
                )
                if (downloads.isNotEmpty()) {
                    Spacer(Modifier.width(SpyTubeSpacing.sm))
                    Box(
                        modifier = Modifier
                            .clip(SpyTubeRadius.sm)
                            .background(colors.accentRed.copy(alpha = 0.10f))
                            .border(0.5.dp, colors.accentRed.copy(alpha = 0.4f), SpyTubeRadius.sm)
                            .refractiveEdge(cornerRadius = 8.dp, peakAlpha = 0.5f)
                            .padding(horizontal = SpyTubeSpacing.sm, vertical = SpyTubeSpacing.xxs)
                    ) {
                        Text(
                            text = "${downloads.size}",
                            color = colors.accentRed,
                            style = MaterialTheme.typography.bodyMedium.tabularNums(),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (downloads.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .padding(horizontal = SpyTubeSpacing.xxl)
                            .clip(SpyTubeRadius.xl)
                            .background(colors.glassSurface)
                            .border(0.8.dp, colors.textPrimary.copy(alpha = 0.16f), SpyTubeRadius.xl)
                            .refractiveEdge(cornerRadius = 24.dp, peakAlpha = 0.5f)
                            .padding(horizontal = 32.dp, vertical = 40.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(colors.accentRed.copy(alpha = 0.10f))
                                .border(1.dp, colors.accentRed.copy(alpha = 0.20f), CircleShape)
                                .refractiveEdge(isCircle = true, peakAlpha = 0.6f),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = colors.accentRed,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(SpyTubeSpacing.lg))
                        Text(
                            text = "No downloads yet",
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(SpyTubeSpacing.xs))
                        Text(
                            text = "Downloaded movies and episodes will appear here with offline access",
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = SpyTubeSpacing.lg, vertical = 0.dp),
                    verticalArrangement = Arrangement.spacedBy(SpyTubeSpacing.sm),
                    modifier = Modifier.fillMaxSize()
                ) {
                    val (active, rest) = downloads.partition {
                        it.status == Status.RUNNING || it.status == Status.QUEUED || it.status == Status.PAUSED
                    }
                    val (completed, failed) = rest.partition {
                        it.status == Status.COMPLETED
                    }

                    if (active.isNotEmpty()) {
                        item {
                            SectionHeader("DOWNLOADING", colors.accentRed, active.size)
                        }
                        items(active, key = { it.downloadId }) { item ->
                            DownloadCard(
                                item = item,
                                onPlay = null,
                                onRemove = {
                                    HiCineDownloadManager.removeDownloadAndFile(context, item.downloadId)
                                    downloads = loadDownloads(context)
                                },
                                onPause = {
                                    PRDownloader.pause(item.downloadId.toInt())
                                    HiCineDownloadManager.updateDownloadStatus(context, item.downloadId, HiCineDownloadManager.STATUS_PAUSED)
                                    HiCineDownloadManager.checkAndStopServiceIfIdle(context)
                                    downloads = loadDownloads(context)
                                },
                                onResume = {
                                    val realStatus = PRDownloader.getStatus(item.downloadId.toInt())
                                    if (realStatus == Status.PAUSED) {
                                        PRDownloader.resume(item.downloadId.toInt())
                                        HiCineDownloadManager.updateDownloadStatus(context, item.downloadId, HiCineDownloadManager.STATUS_RUNNING)
                                        com.spytube.app.services.DownloadForegroundService.start(context, item.title)
                                    } else {
                                        Toast.makeText(context, "Resuming download...", Toast.LENGTH_SHORT).show()
                                        HiCineDownloadManager.retryDownload(context, item.downloadId)
                                    }
                                    downloads = loadDownloads(context)
                                }
                            )
                        }
                    }

                    if (completed.isNotEmpty()) {
                        item {
                            SectionHeader("READY TO PLAY", colors.accentGreen, completed.size)
                        }
                        items(completed, key = { it.downloadId }) { item ->
                            SwipeToDeleteCard(
                                onDelete = {
                                    deleteDownloadedFile(context, item)
                                    downloads = loadDownloads(context)
                                }
                            ) {
                                DownloadCard(
                                    item = item,
                                    onPlay = { playDownloadedFile(context, item) },
                                    onRemove = {
                                        deleteDownloadedFile(context, item)
                                        downloads = loadDownloads(context)
                                    }
                                )
                            }
                        }
                    }

                    if (failed.isNotEmpty()) {
                        item {
                            SectionHeader("FAILED", colors.accentRed, failed.size)
                        }
                        items(failed, key = { it.downloadId }) { item ->
                            DownloadCard(
                                item = item,
                                onPlay = null,
                                onRemove = {
                                    HiCineDownloadManager.removeDownloadAndFile(context, item.downloadId)
                                    downloads = loadDownloads(context)
                                },
                                onResume = {
                                    Toast.makeText(context, "Retrying download...", Toast.LENGTH_SHORT).show()
                                    HiCineDownloadManager.retryDownload(context, item.downloadId)
                                    downloads = loadDownloads(context)
                                }
                            )
                        }
                    }

                    item { Spacer(Modifier.height(120.dp)) }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, color: Color, count: Int) {
    val colors = LocalSpyTubeColors.current
    Row(
        modifier = Modifier.padding(top = SpyTubeSpacing.sm, bottom = SpyTubeSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(SpyTubeRadius.sm)
                .background(colors.textPrimary.copy(alpha = 0.09f))
                .border(0.5.dp, colors.textPrimary.copy(alpha = 0.13f), SpyTubeRadius.sm)
                .refractiveEdge(cornerRadius = 8.dp, peakAlpha = 0.4f)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(color)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = title,
                    color = color,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
            }
        }
        Spacer(Modifier.width(SpyTubeSpacing.sm))
        Box(
            modifier = Modifier
                .height(22.dp)
                .defaultMinSize(minWidth = 22.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.16f))
                .border(0.5.dp, color.copy(alpha = 0.35f), CircleShape)
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "$count",
                color = color,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Velocity-preserving swipe-to-delete card with mid-flight interruption and rubber-band damping.
 * Quick left flicks (< -900 px/s) commit deletion without forcing a slow full-width drag.
 */
@Composable
private fun SwipeToDeleteCard(
    onDelete: () -> Unit,
    content: @Composable () -> Unit
) {
    val colors = LocalSpyTubeColors.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val offsetAnim = remember { Animatable(0f) }
    var rawDrag by remember { mutableFloatStateOf(0f) }
    val deleteThreshold = -180f

    Box(modifier = Modifier.fillMaxWidth()) {
        if (offsetAnim.value < -16f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .matchParentSize()
                    .clip(SpyTubeRadius.lg)
                    .background(colors.accentRed.copy(alpha = 0.22f)),
                contentAlignment = Alignment.CenterEnd
            ) {
                Row(
                    modifier = Modifier.padding(end = SpyTubeSpacing.xl),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = "Delete",
                        tint = colors.accentRed,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(SpyTubeSpacing.sm))
                    Text(
                        text = "Delete",
                        color = colors.accentRed,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetAnim.value.roundToInt(), 0) }
                .pointerInput(Unit) {
                    val velocityTracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            velocityTracker.resetTracking()
                            rawDrag = offsetAnim.value
                            scope.launch { offsetAnim.stop() }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            rawDrag = (rawDrag + dragAmount).coerceAtMost(0f)
                            val damped = if (rawDrag < deleteThreshold) {
                                deleteThreshold - rubberBand(-(rawDrag - deleteThreshold), 180f)
                            } else {
                                rawDrag
                            }
                            scope.launch { offsetAnim.snapTo(damped) }
                        },
                        onDragEnd = {
                            val velocityX = velocityTracker.calculateVelocity().x
                            scope.launch {
                                if (offsetAnim.value < deleteThreshold || velocityX < -900f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    offsetAnim.animateTo(
                                        targetValue = -size.width.toFloat(),
                                        animationSpec = SpyTubeMotion.SheetMomentumSpring,
                                        initialVelocity = velocityX
                                    )
                                    onDelete()
                                } else {
                                    offsetAnim.animateTo(
                                        targetValue = 0f,
                                        animationSpec = SpyTubeMotion.SheetMomentumSpring,
                                        initialVelocity = velocityX
                                    )
                                }
                            }
                        }
                    )
                }
        ) {
            content()
        }
    }
}

@Composable
private fun DownloadCard(
    item: DownloadItem,
    onPlay: (() -> Unit)?,
    onRemove: () -> Unit,
    onPause: (() -> Unit)? = null,
    onResume: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    val imageLoader = remember { coil.ImageLoader.Builder(context).build() }

    val isRunning = item.status == Status.RUNNING
    val isPending = item.status == Status.QUEUED
    val isComplete = item.status == Status.COMPLETED
    val isFailed = item.status == Status.FAILED || item.status == Status.CANCELLED || item.status == Status.UNKNOWN
    val isPaused = item.status == Status.PAUSED

    // iOS swipe-to-delete: trailing swipe removes the download.
    val dismissState = androidx.compose.material3.rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart) {
                onRemove()
            }
            false
        }
    )
    androidx.compose.material3.SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(SpyTubeRadius.lg)
                    .background(colors.accentRed)
                    .padding(end = SpyTubeSpacing.lg),
                contentAlignment = Alignment.CenterEnd
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = null,
                    tint = colors.onAccent,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    ) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SpyTubeRadius.lg)
            .background(colors.glassSurface)
            .border(
                0.8.dp,
                if (isRunning) colors.accentRed.copy(alpha = 0.5f) else colors.cardBorder,
                SpyTubeRadius.lg
            )
            .refractiveEdge(cornerRadius = 16.dp, peakAlpha = 0.45f)
            .then(
                if (isComplete && onPlay != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = LocalIndication.current,
                        role = Role.Button,
                        onClick = onPlay
                    )
                } else Modifier
            )
            .padding(all = 14.dp)
    ) {
        // TOP ROW: Thumbnail + Details (Title & Badges)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Strict 16:9 thumbnail with glass border
            Box(
                modifier = Modifier
                    .width(105.dp)
                    .aspectRatio(16f / 9f)
                    .clip(SpyTubeRadius.sm)
                    .background(Black.copy(alpha = 0.20f))
                    .border(0.5.dp, colors.textPrimary.copy(alpha = 0.19f), SpyTubeRadius.sm)
                    .refractiveEdge(cornerRadius = 8.dp, peakAlpha = 0.35f),
                contentAlignment = Alignment.Center
            ) {
                if (item.posterUrl != null) {
                    AsyncImage(
                        model = coil.request.ImageRequest.Builder(context)
                            .data(item.posterUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        imageLoader = imageLoader
                    )
                }

                if (isComplete) {
                    Box(modifier = Modifier.fillMaxSize().background(Black.copy(alpha = 0.35f)))
                }

                Icon(
                    imageVector = when {
                        isComplete -> Icons.Rounded.PlayArrow
                        isFailed -> Icons.Rounded.ErrorOutline
                        isPaused -> Icons.Rounded.Pause
                        else -> Icons.Rounded.Download
                    },
                    contentDescription = when {
                        isComplete -> "Play"
                        isFailed -> "Failed"
                        isPaused -> "Paused"
                        else -> "Downloading"
                    },
                    tint = when {
                        isComplete -> White
                        isFailed -> colors.accentRedText
                        isPaused -> colors.accentAmber
                        else -> colors.accentRedText.copy(alpha = 0.85f)
                    },
                    modifier = Modifier.size(if (isComplete) 30.dp else 26.dp)
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                var cleanTitle = item.title
                var seBadge = ""

                val m1 = Regex("^S(\\d+)\\s*E(\\d+)\\s*•\\s*(.*)$").find(item.title)
                val m2 = Regex("^(.*)\\s*S(\\d+)E(\\d+)$").find(item.title)
                if (m1 != null) {
                    seBadge = "S${m1.groupValues[1]} E${m1.groupValues[2]}"
                    cleanTitle = m1.groupValues[3].trim()
                } else if (m2 != null) {
                    seBadge = "S${m2.groupValues[2]} E${m2.groupValues[3]}"
                    cleanTitle = m2.groupValues[1].trim()
                }

                Text(
                    text = cleanTitle.ifBlank { "Untitled" },
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(6.dp))

                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Quality badge: Solid vibrant red with white text for unmistakable readability
                    if (item.quality.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(SpyTubeRadius.xs)
                                .background(colors.accentRed)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = item.quality,
                                color = colors.onAccent,
                                style = MaterialTheme.typography.labelSmall.tabularNums(),
                                fontWeight = FontWeight.Black
                            )
                        }
                    }

                    if (seBadge.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(SpyTubeRadius.xs)
                                .background(colors.textPrimary.copy(alpha = 0.16f))
                                .border(0.5.dp, colors.textPrimary.copy(alpha = 0.25f), SpyTubeRadius.xs)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = seBadge,
                                color = colors.textPrimary,
                                style = MaterialTheme.typography.labelSmall.tabularNums(),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (!isComplete) {
                        val (statusText, statusBg, statusBorder, statusTextCol) = when {
                            isRunning -> listOf("DOWNLOADING", colors.accentRed.copy(alpha = 0.20f), colors.accentRed.copy(alpha = 0.40f), colors.accentRedText)
                            isPaused -> listOf("PAUSED", colors.accentAmber.copy(alpha = 0.20f), colors.accentAmber.copy(alpha = 0.40f), colors.accentAmber)
                            isFailed -> listOf("FAILED", colors.accentRedText.copy(alpha = 0.20f), colors.accentRedText.copy(alpha = 0.40f), colors.accentRedText)
                            isPending -> listOf("QUEUED", colors.textPrimary.copy(alpha = 0.16f), colors.textPrimary.copy(alpha = 0.25f), colors.textPrimary)
                            else -> listOf("", Color.Transparent, Color.Transparent, Color.Transparent)
                        }
                        if ((statusText as String).isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(SpyTubeRadius.xs)
                                    .background(statusBg as Color)
                                    .border(0.5.dp, statusBorder as Color, SpyTubeRadius.xs)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = statusText,
                                    color = statusTextCol as Color,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.5.sp
                                )
                            }
                        }
                    }

                    if (item.size.isNotEmpty()) {
                        Text(
                            text = item.size,
                            color = colors.textMuted,
                            style = MaterialTheme.typography.labelMedium.tabularNums(),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                }
            }
        }

        // ACTIVE / PAUSED / FAILED SECTION: Full-Width Metrics + Progress + Controls Row
        if (isRunning || isPending || isPaused || isFailed) {
            Spacer(Modifier.height(12.dp))

            // Row 1: Metrics & Speed / ETA (Full width, no button crowding)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val downloadedStr = formatBytes(item.downloadedBytes)
                val totalStr = if (item.totalBytes > 0) formatBytes(item.totalBytes) else item.size
                Text(
                    text = if (item.totalBytes > 0 || item.downloadedBytes > 0) "$downloadedStr / $totalStr" else "",
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                    fontWeight = FontWeight.Medium
                )

                if (isRunning && item.downloadSpeed > 0) {
                    val speedStr = if (item.downloadSpeed > 1024 * 1024) {
                        String.format("%.1f MB/s", item.downloadSpeed / (1024f * 1024f))
                    } else {
                        String.format("%.0f KB/s", item.downloadSpeed / 1024f)
                    }
                    val remaining = item.totalBytes - item.downloadedBytes
                    val etaStr = if (remaining > 0 && item.downloadSpeed > 0) {
                        val etaSec = remaining / item.downloadSpeed
                        when {
                            etaSec < 60 -> " · ${etaSec}s"
                            etaSec < 3600 -> " · ${etaSec / 60}m ${etaSec % 60}s"
                            else -> " · ${etaSec / 3600}h ${(etaSec % 3600) / 60}m"
                        }
                    } else ""
                    Text(
                        text = "$speedStr$etaStr",
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                        fontWeight = FontWeight.Bold
                    )
                } else if (isPaused) {
                    Text(
                        text = "${item.progress}%",
                        color = colors.accentAmber,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                        fontWeight = FontWeight.Bold
                    )
                } else if (isFailed) {
                    Text(
                        text = "Failed · Tap retry",
                        color = colors.accentRedText,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Row 2: Full-Width Sleek Progress Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(colors.textPrimary.copy(alpha = 0.16f))
                    .border(0.3.dp, colors.textPrimary.copy(alpha = 0.09f), CircleShape)
            ) {
                val progressColor = when {
                    isRunning -> colors.accentRed
                    isPaused -> colors.accentAmber
                    else -> colors.accentRedText
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = (item.progress / 100f).coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(progressColor)
                )
            }

            Spacer(Modifier.height(10.dp))

            // Row 3: Dedicated Controls Row (Status Info on Left, Circular Action Buttons on Right)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isRunning -> colors.accentRed
                                    isPaused -> colors.accentAmber
                                    else -> colors.accentRedText
                                }
                            )
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            isRunning -> "${item.progress}% downloading"
                            isPaused -> "${item.progress}% paused"
                            else -> "Download paused"
                        },
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                        fontWeight = FontWeight.Medium
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isRunning && onPause != null) {
                        IconButton(
                            onClick = onPause,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(colors.textPrimary.copy(alpha = 0.13f))
                                .border(0.6.dp, colors.textPrimary.copy(alpha = 0.21f), CircleShape)
                                .refractiveEdge(isCircle = true, peakAlpha = 0.4f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = "Pause download",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else if ((isPaused || isFailed) && onResume != null) {
                        IconButton(
                            onClick = onResume,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(colors.accentGreen.copy(alpha = 0.18f))
                                .border(0.6.dp, colors.accentGreen.copy(alpha = 0.40f), CircleShape)
                                .refractiveEdge(isCircle = true, peakAlpha = 0.45f)
                        ) {
                            Icon(
                                imageVector = if (isFailed) Icons.Rounded.Refresh else Icons.Rounded.PlayArrow,
                                contentDescription = if (isFailed) "Retry" else "Resume",
                                tint = colors.accentGreen,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.textPrimary.copy(alpha = 0.10f))
                            .border(0.6.dp, colors.textPrimary.copy(alpha = 0.15f), CircleShape)
                            .refractiveEdge(isCircle = true, peakAlpha = 0.35f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = "Delete download",
                            tint = colors.accentRedText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        } else if (isComplete) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.accentGreen)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (item.downloadedBytes > 0) formatBytes(item.downloadedBytes) else item.size,
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                        fontWeight = FontWeight.Medium
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = {
                            try {
                                val file = HiCineDownloadManager.resolveDownloadFile(context, item.fileName)
                                    ?: throw IllegalStateException("Download file missing")
                                val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "video/*"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Export Video"))
                            } catch (_: Exception) {
                                Toast.makeText(context, "Cannot export file", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.textPrimary.copy(alpha = 0.12f))
                            .border(0.6.dp, colors.textPrimary.copy(alpha = 0.16f), CircleShape)
                            .refractiveEdge(isCircle = true, peakAlpha = 0.35f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Export video",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.textPrimary.copy(alpha = 0.10f))
                            .border(0.6.dp, colors.textPrimary.copy(alpha = 0.15f), CircleShape)
                            .refractiveEdge(isCircle = true, peakAlpha = 0.35f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = "Delete video",
                            tint = colors.accentRedText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
    }
}

// ── Format Bytes ───────────────────────────────────────────────────

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1_073_741_824 -> String.format("%.2f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576 -> String.format("%.0f MB", bytes / 1_048_576.0)
        bytes >= 1024 -> String.format("%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

// ── Play downloaded file ───────────────────────────────────────────

private fun playDownloadedFile(context: Context, item: DownloadItem) {
    try {
        val file = HiCineDownloadManager.resolveDownloadFile(context, item.fileName)
        if (file != null && file.exists()) {
            if (item.fileName.endsWith(".zip", ignoreCase = true)) {
                try {
                    val contentUri = androidx.core.content.FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(contentUri, "application/zip")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(intent)
                } catch (_: Exception) {
                    Toast.makeText(context, "Saved to Downloads: ${file.name}", Toast.LENGTH_LONG).show()
                }
                return
            }
            val meta = HiCineDownloadManager.getDownloadMeta(context, item.downloadId)
            val isTv = meta["isTv"]?.toBoolean() ?: false
            val tmdbId = meta["tmdbId"] ?: ""
            val season = meta["season"]?.toIntOrNull() ?: 1
            val episode = meta["episode"]?.toIntOrNull() ?: 1

            val intent = Intent(context, com.spytube.app.PlayerActivity::class.java).apply {
                putExtra("title", item.title)
                putExtra("localUri", android.net.Uri.fromFile(file).toString())
                putExtra("isTv", isTv)
                putExtra("tmdbId", tmdbId)
                putExtra("mediaId", tmdbId)
                putExtra("season", season)
                putExtra("episode", episode)
            }
            context.startActivity(intent)
        } else {
            Toast.makeText(context, "File not found — may have been deleted", Toast.LENGTH_SHORT).show()
        }
    } catch (_: Exception) {
        Toast.makeText(context, "No video player found", Toast.LENGTH_SHORT).show()
    }
}

// ── Delete downloaded file + tracking record ───────────────────────

private fun deleteDownloadedFile(context: Context, item: DownloadItem) {
    HiCineDownloadManager.removeDownloadAndFile(context, item.downloadId)
    Toast.makeText(context, "Deleted: ${item.title}", Toast.LENGTH_SHORT).show()
}

// ── Parse Size to Bytes ────────────────────────────────────────────

private fun parseSizeToBytes(sizeStr: String): Long {
    val cleanStr = sizeStr.trim().uppercase()
    val value = cleanStr.replace(Regex("[^0-9.]"), "").toDoubleOrNull() ?: return 0L
    return when {
        cleanStr.contains("GB") -> (value * 1024 * 1024 * 1024).toLong()
        cleanStr.contains("MB") -> (value * 1024 * 1024).toLong()
        cleanStr.contains("KB") -> (value * 1024).toLong()
        else -> value.toLong()
    }
}

// ── Load Downloads ─────────────────────────────────────────────────

/**
 * Read-only: builds display rows from persisted callback status and the
 * files on disk. Never deletes or rewrites a record — removal happens
 * only through the explicit delete actions.
 */
private fun loadDownloads(context: Context): List<DownloadItem> {
    val ids = HiCineDownloadManager.getDownloadIds(context)
    if (ids.isEmpty()) return emptyList()

    return ids.map { downloadId ->
        val meta = HiCineDownloadManager.getDownloadMeta(context, downloadId)
        val fileName = meta["file"] ?: ""

        val file = HiCineDownloadManager.resolveDownloadFile(context, fileName)
        val tempFile = HiCineDownloadManager.resolveTempFile(context, fileName)
        val downloadedBytes = file?.length() ?: tempFile?.length() ?: 0L

        // Real content length from the download callbacks wins; the
        // scraped size string is only a display fallback.
        val realTotalBytes = meta["totalBytes"]?.toLongOrNull() ?: 0L
        val totalBytes = if (realTotalBytes > 0) realTotalBytes else parseSizeToBytes(meta["size"] ?: "")

        val status = when (HiCineDownloadManager.deriveStatus(context, downloadId)) {
            HiCineDownloadManager.STATUS_COMPLETED -> Status.COMPLETED
            HiCineDownloadManager.STATUS_RUNNING -> Status.RUNNING
            HiCineDownloadManager.STATUS_PAUSED -> Status.PAUSED
            else -> Status.FAILED
        }

        val progress = if (status == Status.COMPLETED) {
            100
        } else if (totalBytes > 0) {
            ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
        } else 0

        DownloadItem(
            downloadId = downloadId,
            title = meta["title"] ?: "Unknown",
            quality = meta["quality"] ?: "",
            size = meta["size"] ?: "",
            fileName = fileName,
            timestamp = meta["time"]?.toLongOrNull() ?: 0,
            status = status,
            progress = java.lang.Integer.min(100, progress),
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            localUri = if (status == Status.COMPLETED) file?.toURI()?.toString() else null,
            posterUrl = meta["poster"]
        )
    }
}
