package com.spytube.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.spytube.app.models.FavoritesManager
import com.spytube.app.models.MediaItem
import com.spytube.app.ui.theme.Black
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.pressableScale
import com.spytube.app.ui.theme.safeTopBarPadding

@Composable
fun MyListScreen(
    onMediaClick: (MediaItem) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    var favorites by remember { mutableStateOf(FavoritesManager.getList(context)) }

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
            Text(
                text = "My List",
                color = colors.textPrimary,
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.padding(
                    start = SpyTubeSpacing.lg,
                    top = SpyTubeSpacing.md,
                    bottom = SpyTubeSpacing.lg
                )
            )

            if (favorites.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .padding(horizontal = SpyTubeSpacing.xxl)
                            .clip(SpyTubeRadius.xl)
                            .background(colors.cardBg)
                            .border(0.5.dp, colors.cardBorder, SpyTubeRadius.xl)
                            .padding(SpyTubeSpacing.xxl)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = colors.accentRed.copy(alpha = 0.8f),
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.height(SpyTubeSpacing.lg))
                        Text(
                            text = "Your list is empty",
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(modifier = Modifier.height(SpyTubeSpacing.sm))
                        Text(
                            text = "Long press any title to add it here",
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(
                        start = SpyTubeSpacing.md,
                        end = SpyTubeSpacing.md,
                        bottom = 112.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(SpyTubeSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(SpyTubeSpacing.md),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(favorites, key = { it.id }) { item ->
                        val interactionSource = remember { MutableInteractionSource() }
                        var posterFailed by remember(item.posterPath) { mutableStateOf(false) }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressableScale(interactionSource, targetScale = 0.96f)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    role = Role.Button
                                ) { onMediaClick(item) }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(2f / 3f)
                                    .shadow(6.dp, SpyTubeRadius.md, spotColor = Black)
                                    .clip(SpyTubeRadius.md)
                                    .background(colors.cardBg)
                                    .border(
                                        width = 0.5.dp,
                                        color = colors.cardBorder,
                                        shape = SpyTubeRadius.md
                                    )
                            ) {
                                if (!item.posterPath.isNullOrEmpty() && !posterFailed) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data("https://image.tmdb.org/t/p/w342" + item.posterPath)
                                            .crossfade(240)
                                            .build(),
                                        contentDescription = item.displayTitle,
                                        onError = { posterFailed = true },
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Movie,
                                        contentDescription = null,
                                        tint = colors.textMuted,
                                        modifier = Modifier
                                            .size(32.dp)
                                            .align(Alignment.Center)
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp)
                                        .align(Alignment.BottomCenter)
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(Color.Transparent, Black.copy(alpha = 0.55f))
                                            )
                                        )
                                )

                                // Full 48dp hit box around 32dp glass remove pill
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(SpyTubeSpacing.MinTouchTarget)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button
                                        ) {
                                            FavoritesManager.removeFromList(context, item.id)
                                            favorites = FavoritesManager.getList(context)
                                        },
                                    contentAlignment = Alignment.TopEnd
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(SpyTubeSpacing.xs)
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(Black.copy(alpha = 0.65f))
                                            .border(0.5.dp, colors.cardBorder, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.BookmarkRemove,
                                            contentDescription = "Remove from My List",
                                            tint = colors.accentRed,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            Text(
                                text = item.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
                                color = colors.textPrimary,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp, start = SpyTubeSpacing.xxs)
                            )
                        }
                    }
                }
            }
        }
    }
}
