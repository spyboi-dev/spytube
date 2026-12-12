package com.spytube.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.spytube.app.models.FavoritesManager
import com.spytube.app.models.GlobalNavState
import com.spytube.app.models.MediaItem
import com.spytube.app.ui.theme.Black
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.focusRing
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
                style = MaterialTheme.typography.displayLarge,
                modifier = Modifier.padding(
                    start = SpyTubeSpacing.lg,
                    top = SpyTubeSpacing.md,
                    bottom = SpyTubeSpacing.lg
                )
            )

            StreamingSourcesSection()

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
                        Spacer(modifier = Modifier.height(SpyTubeSpacing.xl))
                        Button(
                            onClick = { GlobalNavState.currentTab.value = 1 },
                            modifier = Modifier.heightIn(min = SpyTubeSpacing.MinTouchTarget),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentRed,
                                contentColor = colors.onAccent
                            )
                        ) {
                            Text(
                                text = "Browse Movies",
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 108.dp),
                    contentPadding = PaddingValues(
                        start = SpyTubeSpacing.md,
                        end = SpyTubeSpacing.md,
                        bottom = SpyTubeSpacing.NavClearance +
                            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    ),
                    horizontalArrangement = Arrangement.spacedBy(SpyTubeSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(SpyTubeSpacing.md),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(favorites, key = { it.mediaKey }) { item ->
                        val interactionSource = remember { MutableInteractionSource() }
                        var posterFailed by remember(item.posterPath) { mutableStateOf(false) }
                        val itemTitle = item.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled"
                        val itemDescription = buildString {
                            append(itemTitle)
                            if (item.voteAverage > 0.0) append(", rated ${item.rating}")
                            item.year?.takeIf { it != "N/A" && it.isNotBlank() }?.let {
                                append(", $it")
                            }
                        }

                        Box(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics(mergeDescendants = true) {
                                        contentDescription = itemDescription
                                    }
                                    .focusRing(SpyTubeRadius.md)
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
                                        .clip(SpyTubeRadius.md)
                                        .background(colors.cardBg)
                                ) {
                                    if (!item.posterPath.isNullOrEmpty() && !posterFailed) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data("https://image.tmdb.org/t/p/w342" + item.posterPath)
                                                .crossfade(240)
                                                .build(),
                                            contentDescription = null,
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
                                }

                                Text(
                                    text = itemTitle,
                                    color = colors.textPrimary,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 6.dp, start = SpyTubeSpacing.xxs)
                                )
                            }

                            // Full 48dp hit box around 32dp remove pill (separate stop)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(SpyTubeSpacing.MinTouchTarget)
                                    .semantics(mergeDescendants = true) {}
                                    .focusRing(CircleShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        role = Role.Button
                                    ) {
                                        FavoritesManager.removeFromList(context, item)
                                        favorites = FavoritesManager.getList(context)
                                    },
                                contentAlignment = Alignment.TopEnd
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(SpyTubeSpacing.xs)
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(Black.copy(alpha = 0.65f)),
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
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingSourcesSection() {
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    var movieBox by remember {
        mutableStateOf(com.spytube.app.api.ProviderSettings.isEnabled(context, com.spytube.app.api.ProviderSettings.MOVIEBOX))
    }
    var fourK by remember {
        mutableStateOf(com.spytube.app.api.ProviderSettings.isEnabled(context, com.spytube.app.api.ProviderSettings.FOURKHDHUB))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SpyTubeSpacing.lg)
            .padding(bottom = SpyTubeSpacing.lg)
    ) {
        // iOS grouped list: small caps header, one rounded card, hairline.
        Text(
            text = "STREAMING SOURCES",
            color = colors.textMuted,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(start = SpyTubeSpacing.md, bottom = SpyTubeSpacing.sm)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SpyTubeRadius.xl)
                .background(colors.cardBg)
                .padding(horizontal = SpyTubeSpacing.md)
        ) {
        ProviderToggleRow(
            label = "MovieBox",
            detail = "Multi-language audio and subtitles",
            checked = movieBox,
            onCheckedChange = {
                movieBox = it
                com.spytube.app.api.ProviderSettings.setEnabled(context, com.spytube.app.api.ProviderSettings.MOVIEBOX, it)
            }
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(colors.textMuted.copy(alpha = 0.25f))
        )
        ProviderToggleRow(
            label = "4KHDHub",
            detail = "4K and high-bitrate releases",
            checked = fourK,
            onCheckedChange = {
                fourK = it
                com.spytube.app.api.ProviderSettings.setEnabled(context, com.spytube.app.api.ProviderSettings.FOURKHDHUB, it)
            }
        )
        }
    }
}

@Composable
private fun ProviderToggleRow(
    label: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = LocalSpyTubeColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = SpyTubeSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
            Text(text = detail, color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
        }
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedTrackColor = colors.accentRed,
                checkedThumbColor = colors.onAccent
            ),
            modifier = Modifier.focusRing(SpyTubeRadius.pill)
        )
    }
}
