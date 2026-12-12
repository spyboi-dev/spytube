package com.spytube.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.spytube.app.models.FavoritesManager
import com.spytube.app.models.MediaItem
import com.spytube.app.models.PlaybackResumeStore
import com.spytube.app.ui.theme.Black
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.posterCardWidth
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.White
import com.spytube.app.ui.theme.focusRing
import com.spytube.app.ui.theme.pressableScale
import com.spytube.app.ui.theme.tabularNums

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassMediaCard(
    mediaItem: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val colors = LocalSpyTubeColors.current
    val interactionSource = remember { MutableInteractionSource() }
    var menuExpanded by remember { mutableStateOf(false) }
    var imageLoadFailed by remember(mediaItem.posterPath) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .width(posterCardWidth())
            .pressableScale(interactionSource = interactionSource, targetScale = 0.96f)
            .focusRing(SpyTubeRadius.md)
            .semantics(mergeDescendants = true) {
                contentDescription = cardContentDescription(mediaItem)
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = { onClick() },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    menuExpanded = true
                }
            )
    ) {
        // True 2:3 poster, flat on the canvas: no resting shadow, border, or edge
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(SpyTubeRadius.md)
                .background(colors.cardBg)
        ) {
            PosterContextMenu(
                expanded = menuExpanded,
                mediaItem = mediaItem,
                onDismiss = { menuExpanded = false },
                onDetails = onClick
            )
            if (!mediaItem.posterPath.isNullOrEmpty() && !imageLoadFailed) {
                val imageModel = remember(mediaItem.posterPath) {
                    ImageRequest.Builder(context)
                        .data("https://image.tmdb.org/t/p/w500" + mediaItem.posterPath)
                        .crossfade(200)
                        .memoryCacheKey("poster_" + mediaItem.id)
                        .build()
                }

                AsyncImage(
                    model = imageModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onError = { imageLoadFailed = true },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // Worst-case fallback for missing / 404 posters
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(SpyTubeSpacing.md),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.height(SpyTubeSpacing.sm))
                    Text(
                        text = mediaItem.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Title (1-line clamped) + Tabular Rating/Year metadata
        Text(
            text = mediaItem.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
            color = colors.textPrimary,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = SpyTubeSpacing.sm, start = SpyTubeSpacing.xxs, end = SpyTubeSpacing.xxs)
        )
        CardMetaRow(mediaItem = mediaItem)
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Top10NumberedCard(
    mediaItem: MediaItem,
    rank: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val colors = LocalSpyTubeColors.current
    val interactionSource = remember { MutableInteractionSource() }
    var menuExpanded by remember { mutableStateOf(false) }
    var imageLoadFailed by remember(mediaItem.posterPath) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .width(posterCardWidth() + 8.dp)
            .pressableScale(interactionSource = interactionSource, targetScale = 0.96f)
            .focusRing(SpyTubeRadius.md)
            .semantics(mergeDescendants = true) {
                contentDescription = "Number $rank: " + cardContentDescription(mediaItem)
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = { onClick() },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    menuExpanded = true
                }
            )
    ) {
        // True 2:3 poster, flat on the canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(SpyTubeRadius.md)
                .background(colors.cardBg)
        ) {
            PosterContextMenu(
                expanded = menuExpanded,
                mediaItem = mediaItem,
                onDismiss = { menuExpanded = false },
                onDetails = onClick
            )
            if (!mediaItem.posterPath.isNullOrEmpty() && !imageLoadFailed) {
                val imageModel = remember(mediaItem.posterPath) {
                    ImageRequest.Builder(context)
                        .data("https://image.tmdb.org/t/p/w500" + mediaItem.posterPath)
                        .crossfade(200)
                        .memoryCacheKey("poster_" + mediaItem.id)
                        .build()
                }

                AsyncImage(
                    model = imageModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onError = { imageLoadFailed = true },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Bottom gradient for title text contrast
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.50f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Black.copy(alpha = 0.6f),
                                Black.copy(alpha = 0.85f)
                            )
                        )
                    )
            )
            Text(
                text = rank.toString(),
                color = White,
                fontSize = 38.sp,
                fontWeight = FontWeight.Black,
                style = MaterialTheme.typography.headlineLarge.tabularNums().copy(
                    shadow = Shadow(
                        color = Black.copy(alpha = 0.6f),
                        offset = Offset(1f, 2f),
                        blurRadius = 6f
                    )
                ),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = SpyTubeSpacing.md, top = SpyTubeSpacing.sm)
            )

            // Grapheme-safe 2-line clamped title (no UTF-16 .take(18) slicing!)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = SpyTubeSpacing.md, vertical = SpyTubeSpacing.md)
            ) {
                Text(
                    text = mediaItem.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
                    color = White,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 16.sp,
                        shadow = Shadow(
                            color = Black,
                            offset = Offset(0f, 1f),
                            blurRadius = 4f
                        )
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        CardMetaRow(mediaItem = mediaItem)
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueWatchingCard(
    mediaItem: MediaItem,
    onClick: () -> Unit,
    onPlayClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val colors = LocalSpyTubeColors.current
    val interactionSource = remember { MutableInteractionSource() }
    var menuExpanded by remember { mutableStateOf(false) }
    val playInteractionSource = remember { MutableInteractionSource() }

    // Real progress only: fraction from stored position + duration. TV history
    // items carry no season/episode, so their fraction would be wrong — hidden.
    val resumeFraction = remember(mediaItem.id, mediaItem.isTv) {
        if (mediaItem.isTv) {
            null
        } else {
            val position = PlaybackResumeStore.getPosition(
                context, "movie", mediaItem.id.toString(), null, null
            )
            val duration = PlaybackResumeStore.getDuration(
                context, "movie", mediaItem.id.toString(), null, null
            )
            if (position > 5f && duration > 0f) {
                (position / duration).coerceIn(0f, 1f)
            } else {
                null
            }
        }
    }

    Column(
        modifier = modifier
            .width(posterCardWidth() * 1.6f)
            .pressableScale(interactionSource = interactionSource, targetScale = 0.96f)
            .focusRing(SpyTubeRadius.md)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = { onClick() },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    menuExpanded = true
                }
            )
    ) {
        // True 16:9 landscape container, flat on the canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(SpyTubeRadius.md)
                .background(colors.cardBg)
        ) {
            PosterContextMenu(
                expanded = menuExpanded,
                mediaItem = mediaItem,
                onDismiss = { menuExpanded = false },
                onDetails = onClick
            )
            val imgPath = mediaItem.backdropPath ?: mediaItem.posterPath
            if (!imgPath.isNullOrEmpty()) {
                val imageModel = remember(imgPath) {
                    ImageRequest.Builder(context)
                        .data("https://image.tmdb.org/t/p/w780" + imgPath)
                        .crossfade(200)
                        .memoryCacheKey("cw_" + mediaItem.id)
                        .build()
                }

                AsyncImage(
                    model = imageModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Bottom gradient for title contrast
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.55f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Black.copy(alpha = 0.85f))
                        )
                    )
            )

            // 48dp touch target wrapping a 40dp visual circle + vector PlayArrow (RTL-safe)
            Box(
                modifier = Modifier
                    .size(SpyTubeSpacing.MinTouchTarget)
                    .align(Alignment.Center)
                    .pressableScale(interactionSource = playInteractionSource, targetScale = 0.94f)
                    .clickable(
                        interactionSource = playInteractionSource,
                        indication = null,
                        role = Role.Button
                    ) {
                        (onPlayClick ?: onClick).invoke()
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(Black.copy(alpha = 0.62f), CircleShape)
                        .refractiveEdge(isCircle = true, strokeWidth = 1.2.dp, peakAlpha = 0.65f),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Resume ${mediaItem.displayTitle ?: ""}",
                        tint = White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Grapheme-safe title overlay (no .take(22) surrogate corruption)
            Text(
                text = mediaItem.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
                color = White,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = SpyTubeSpacing.md, vertical = SpyTubeSpacing.sm)
            )

            if (resumeFraction != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(White.copy(alpha = 0.25f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(resumeFraction)
                            .background(colors.accentRed)
                    )
                }
            }
        }
    }
}

@Composable
private fun CardMetaRow(mediaItem: MediaItem) {
    val colors = LocalSpyTubeColors.current
    val hasValidRating = mediaItem.voteAverage > 0.0
    val validYear = mediaItem.year?.takeIf { it != "N/A" && it.isNotBlank() }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = SpyTubeSpacing.xs, start = SpyTubeSpacing.xxs)
    ) {
        if (hasValidRating) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = colors.accentGold,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(SpyTubeSpacing.xs))
            Text(
                text = mediaItem.rating,
                color = colors.textPrimary,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontWeight = FontWeight.Bold
            )
        } else {
            Text(
                text = "New",
                color = colors.accentRedText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }

        if (validYear != null) {
            Text(
                text = " · $validYear",
                color = colors.textMuted,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                maxLines = 1
            )
        }
    }
}

/** One TalkBack stop per card: "Title, rated 8.5, 2024". */
private fun cardContentDescription(mediaItem: MediaItem): String {
    val title = mediaItem.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled"
    val parts = mutableListOf(title)
    if (mediaItem.voteAverage > 0.0) parts.add("rated ${mediaItem.rating}")
    mediaItem.year?.takeIf { it != "N/A" && it.isNotBlank() }?.let { parts.add(it) }
    return parts.joinToString(", ")
}


// iOS context menu: long-press a poster for quick actions.
@Composable
private fun PosterContextMenu(
    expanded: Boolean,
    mediaItem: MediaItem,
    onDismiss: () -> Unit,
    onDetails: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    val isFavorite = FavoritesManager.isFavorite(context, mediaItem)
    androidx.compose.material3.DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        // Fully opaque: a translucent tint lets hero dots and titles bleed through.
        containerColor = colors.cardBgAlt,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    ) {
        androidx.compose.material3.DropdownMenuItem(
            text = { Text("Play", color = colors.textPrimary) },
            leadingIcon = {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = colors.textPrimary)
            },
            onClick = {
                onDismiss()
                com.spytube.app.models.WatchHistoryManager.addToHistory(context, mediaItem)
                val intent = android.content.Intent(context, com.spytube.app.PlayerActivity::class.java)
                intent.putExtra("media", mediaItem)
                context.startActivity(intent)
            }
        )
        androidx.compose.material3.HorizontalDivider(
            color = colors.textPrimary.copy(alpha = 0.08f),
            thickness = 0.5.dp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        androidx.compose.material3.DropdownMenuItem(
            text = {
                Text(
                    if (isFavorite) "Remove from My List" else "Add to My List",
                    color = colors.textPrimary
                )
            },
            leadingIcon = {
                Icon(
                    if (isFavorite) Icons.Rounded.Check else Icons.Rounded.Add,
                    contentDescription = null,
                    tint = colors.textPrimary
                )
            },
            onClick = {
                FavoritesManager.toggleFavorite(context, mediaItem)
                onDismiss()
            }
        )
        androidx.compose.material3.HorizontalDivider(
            color = colors.textPrimary.copy(alpha = 0.08f),
            thickness = 0.5.dp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        androidx.compose.material3.DropdownMenuItem(
            text = { Text("Details", color = colors.textPrimary) },
            leadingIcon = {
                Icon(Icons.Rounded.Info, contentDescription = null, tint = colors.textPrimary)
            },
            onClick = {
                onDismiss()
                onDetails()
            }
        )
    }
}
