package com.spytube.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.spytube.app.models.PlaybackResumeStore
import com.spytube.app.models.FavoritesManager
import com.spytube.app.models.MediaItem
import com.spytube.app.ui.theme.Black
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.White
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
    var imageLoadFailed by remember(mediaItem.posterPath) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .width(128.dp)
            .pressableScale(interactionSource = interactionSource, targetScale = 0.96f)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = { onClick() },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val added = FavoritesManager.toggleFavorite(context, mediaItem)
                    val msg = if (added) "Added to My List" else "Removed from My List"
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            )
    ) {
        // True 2:3 Poster Container (#141414 elevated surface + crisp hairline)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .shadow(elevation = 6.dp, shape = SpyTubeRadius.md, spotColor = Black)
                .clip(SpyTubeRadius.md)
                .background(colors.cardBg)
                .border(0.5.dp, colors.cardBorder, SpyTubeRadius.md)
                .refractiveEdge(cornerRadius = 12.dp)
        ) {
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
                    contentDescription = mediaItem.displayTitle,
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

            // Gradient overlay at bottom of poster
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Black.copy(alpha = 0.55f))
                        )
                    )
            )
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
    var imageLoadFailed by remember(mediaItem.posterPath) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .width(136.dp)
            .pressableScale(interactionSource = interactionSource, targetScale = 0.96f)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = { onClick() },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val added = FavoritesManager.toggleFavorite(context, mediaItem)
                    val msg = if (added) "Added to My List" else "Removed from My List"
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            )
    ) {
        // True 2:3 Poster with unified 12.dp clip & refractiveEdge
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .shadow(elevation = 6.dp, shape = SpyTubeRadius.md, spotColor = Black)
                .clip(SpyTubeRadius.md)
                .background(colors.cardBg)
                .border(0.5.dp, colors.cardBorder, SpyTubeRadius.md)
                .refractiveEdge(cornerRadius = 12.dp)
        ) {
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
                    contentDescription = mediaItem.displayTitle,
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
                    .padding(start = 10.dp, top = SpyTubeSpacing.sm)
            )

            // Grapheme-safe 2-line clamped title (no UTF-16 .take(18) slicing!)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp)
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
    val playInteractionSource = remember { MutableInteractionSource() }

    val itemTitle = mediaItem.displayTitle ?: ""
    val resumeSeconds = remember(itemTitle) { PlaybackResumeStore.getPosition(context, itemTitle) }
    val estimatedDuration = if (mediaItem.isTv) 2520f else 5400f
    val progressFraction = if (resumeSeconds > 5f) {
        (resumeSeconds / estimatedDuration).coerceIn(0.05f, 0.98f)
    } else {
        0.08f
    }

    Column(
        modifier = modifier
            .width(208.dp)
            .pressableScale(interactionSource = interactionSource, targetScale = 0.96f)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = { onClick() },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val added = FavoritesManager.toggleFavorite(context, mediaItem)
                    val msg = if (added) "Added to My List" else "Removed from My List"
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            )
    ) {
        // True 16:9 Landscape Container
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .shadow(elevation = 8.dp, shape = SpyTubeRadius.md, spotColor = Black)
                .clip(SpyTubeRadius.md)
                .background(colors.cardBg)
                .border(0.5.dp, colors.cardBorder, SpyTubeRadius.md)
                .refractiveEdge(cornerRadius = 12.dp, strokeWidth = 0.5.dp)
        ) {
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
                    contentDescription = mediaItem.displayTitle,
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
                    .padding(horizontal = 10.dp, vertical = SpyTubeSpacing.sm)
            )

            // Real clamped progress bar at very bottom
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .align(Alignment.BottomCenter)
                    .background(White.copy(alpha = 0.18f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .fillMaxHeight()
                        .background(colors.accentRed)
                )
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
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = mediaItem.rating,
                color = colors.textPrimary,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontWeight = FontWeight.Bold
            )
        } else {
            Text(
                text = "New",
                color = colors.accentRed,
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
