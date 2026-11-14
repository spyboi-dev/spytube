package com.spytube.app.ui.screens

import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.spytube.app.R
import com.spytube.app.api.ApiClient
import com.spytube.app.models.MediaItem
import androidx.compose.foundation.border
import com.spytube.app.ui.components.GlassMaterial
import com.spytube.app.ui.components.safeGlass
import com.spytube.app.ui.components.safeLayerBackdrop
import com.spytube.app.ui.theme.Black
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeExtendedColors
import com.spytube.app.ui.theme.SpyTubeMotion
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.White
import com.spytube.app.ui.theme.rememberReducedMotion
import com.spytube.app.ui.theme.safeTopBarPadding
import com.spytube.app.ui.theme.tabularNums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SearchScreen(
    backdrop: Backdrop,
    onMediaClick: (MediaItem) -> Unit
) {
    val extColors = LocalSpyTubeColors.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    fun performSearch(text: String) {
        if (text.length < 2) {
            results = emptyList()
            hasSearched = false
            return
        }

        scope.launch {
            try {
                isLoading = true
                val items = withContext(Dispatchers.IO) {
                    val tmdbService = ApiClient.getTmdbService()
                    val apiKey = ApiClient.getApiKey(context)
                    val response = tmdbService.searchMulti(apiKey, text).execute()

                    if (response.isSuccessful) {
                        response.body()?.results?.filter {
                            it.posterPath != null && (it.mediaType == "movie" || it.mediaType == "tv")
                        }?.distinctBy { it.id } ?: emptyList()
                    } else {
                        emptyList()
                    }
                }
                results = items
                hasSearched = true
                isLoading = false
            } catch (e: Exception) {
                Log.e("SearchScreen", "Search error", e)
                isLoading = false
                hasSearched = true
            }
        }
    }

    LaunchedEffect(query) {
        if (query.length >= 2) {
            delay(500)
            performSearch(query)
        } else {
            results = emptyList()
            hasSearched = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .safeTopBarPadding()
    ) {
        // ── Body ─────────────────────────────────────────────────────
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeLayerBackdrop(backdrop as LayerBackdrop)
                .background(extColors.bgGradient)
        ) {
            val state = when {
                isLoading && results.isEmpty() -> SearchState.LOADING
                results.isNotEmpty() -> SearchState.RESULTS
                hasSearched && results.isEmpty() -> SearchState.EMPTY
                else -> SearchState.IDLE
            }

            when (state) {
                SearchState.IDLE -> IdleContent(extColors = extColors)
                SearchState.LOADING -> LoadingContent(extColors)
                SearchState.RESULTS -> ResultsList(results, extColors, onMediaClick)
                SearchState.EMPTY -> EmptyContent(extColors)
            }
        }

        // ── Bottom search bar (GlassMaterial.Chrome + 48dp Clear target) ──
        BottomSearchBar(
            query = query,
            onQueryChange = { query = it },
            onClear = {
                query = ""
                results = emptyList()
                hasSearched = false
            },
            isLoading = isLoading,
            focusRequester = focusRequester,
            extColors = extColors,
            backdrop = backdrop,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

private enum class SearchState { IDLE, LOADING, RESULTS, EMPTY }

// ══════════════════════════════════════════════════════════════════════════════
// ── Bottom search bar (GlassMaterial.Chrome, >= 48dp hit targets) ────────────
// ══════════════════════════════════════════════════════════════════════════════
@Composable
private fun BottomSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    isLoading: Boolean,
    focusRequester: FocusRequester,
    extColors: SpyTubeExtendedColors,
    backdrop: Backdrop,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    val isKeyboardVisible = imeBottom > 0

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isKeyboardVisible) {
                    Modifier
                        .imePadding()
                        .padding(horizontal = SpyTubeSpacing.lg, vertical = SpyTubeSpacing.sm)
                } else {
                    Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = SpyTubeSpacing.lg)
                        .padding(top = SpyTubeSpacing.md, bottom = 84.dp)
                }
            )
            .height(52.dp)
            .shadow(
                elevation = 16.dp,
                shape = SpyTubeRadius.pill,
                ambientColor = Color.Transparent,
                spotColor = Black.copy(alpha = 0.55f)
            )
            .safeGlass(
                backdrop = backdrop,
                shape = SpyTubeRadius.pill,
                material = GlassMaterial.Chrome
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = SpyTubeSpacing.lg,
                    end = if (query.isNotEmpty()) SpyTubeSpacing.xxs else SpyTubeSpacing.lg
                )
        ) {
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = extColors.textPrimary),
                singleLine = true,
                cursorBrush = SolidColor(extColors.accentRed),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { /* debounce handles it */ }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Search movies & TV shows…",
                                color = extColors.textMuted,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        innerTextField()
                    }
                }
            )

            Spacer(modifier = Modifier.width(SpyTubeSpacing.xs))

            if (query.isNotEmpty()) {
                AnimatedVisibility(
                    visible = true,
                    enter = fadeIn(tween(SpyTubeMotion.DurationFast)) + scaleIn(tween(SpyTubeMotion.DurationFast)),
                    exit = fadeOut(tween(SpyTubeMotion.DurationFast)) + scaleOut(tween(SpyTubeMotion.DurationFast))
                ) {
                    if (isLoading) {
                        Box(
                            modifier = Modifier.size(SpyTubeSpacing.MinTouchTarget),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = extColors.accentRed,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        // Full 48dp hit box around 22dp Clear icon
                        Box(
                            modifier = Modifier
                                .size(SpyTubeSpacing.MinTouchTarget)
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = LocalIndication.current,
                                    role = Role.Button
                                ) { onClear() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Clear,
                                contentDescription = "Clear search",
                                tint = extColors.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            } else {
                Icon(
                    painter = painterResource(id = R.drawable.ic_sparkle),
                    contentDescription = "Search",
                    tint = extColors.textMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

// ══════════════════════════════════════════════════════════════════════════════
// ── Idle ─────────────────────────────────────────────────────────────────────
// ══════════════════════════════════════════════════════════════════════════════
@Composable
private fun IdleContent(extColors: SpyTubeExtendedColors) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = SpyTubeSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(SpyTubeSpacing.xxxl))
        Text(
            text = "Search",
            color = extColors.textPrimary,
            style = MaterialTheme.typography.headlineLarge
        )
        Spacer(modifier = Modifier.height(SpyTubeSpacing.sm))
        Text(
            text = "Find movies & TV shows",
            color = extColors.textSecondary,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
    }
}

// ══════════════════════════════════════════════════════════════════════════════
// ── Loading (Reduced Motion safe, 16:9 skeleton thumbnails) ──────────────────
// ══════════════════════════════════════════════════════════════════════════════
@Composable
private fun LoadingContent(extColors: SpyTubeExtendedColors) {
    val reducedMotion = rememberReducedMotion()
    val shimmerAlpha = if (reducedMotion) {
        0.55f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "shimmer")
        val animatedAlpha by infiniteTransition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.75f,
            animationSpec = infiniteRepeatable(
                animation = tween(800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "shimmerAlpha"
        )
        animatedAlpha
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = SpyTubeSpacing.lg, vertical = SpyTubeSpacing.xs)
    ) {
        repeat(6) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = SpyTubeSpacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(136.dp)
                        .aspectRatio(16f / 9f)
                        .clip(SpyTubeRadius.sm)
                        .background(extColors.cardBgAlt.copy(alpha = shimmerAlpha))
                )
                Spacer(Modifier.width(SpyTubeSpacing.lg))
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.8f)
                            .height(14.dp)
                            .clip(SpyTubeRadius.xs)
                            .background(extColors.cardBgAlt.copy(alpha = shimmerAlpha))
                    )
                    Spacer(Modifier.height(SpyTubeSpacing.sm))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.5f)
                            .height(11.dp)
                            .clip(SpyTubeRadius.xs)
                            .background(extColors.cardBgAlt.copy(alpha = shimmerAlpha))
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(48.dp)
                            .height(11.dp)
                            .clip(SpyTubeRadius.xs)
                            .background(extColors.cardBgAlt.copy(alpha = shimmerAlpha))
                    )
                }
            }
        }
    }
}

// ══════════════════════════════════════════════════════════════════════════════
// ── Results list ────────────────────────────────────────────────────────────
// ══════════════════════════════════════════════════════════════════════════════
@Composable
private fun ResultsList(
    results: List<MediaItem>,
    extColors: SpyTubeExtendedColors,
    onMediaClick: (MediaItem) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()

    if (listState.isScrollInProgress) {
        focusManager.clearFocus()
    }

    val movies = results.filter { !it.isTv }
    val tvShows = results.filter { it.isTv }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = 160.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text(
                text = "${results.size} result${if (results.size != 1) "s" else ""} found",
                color = extColors.textMuted,
                style = MaterialTheme.typography.bodyMedium.tabularNums(),
                modifier = Modifier.padding(
                    start = SpyTubeSpacing.lg,
                    top = SpyTubeSpacing.md,
                    bottom = SpyTubeSpacing.sm
                )
            )
        }

        if (movies.isNotEmpty()) {
            item {
                SectionLabel("Movies", movies.size, extColors)
            }
            items(movies.size, key = { "movie_${movies[it].id}" }) { index ->
                SearchResultCard(
                    item = movies[index],
                    extColors = extColors,
                    context = context,
                    onClick = { onMediaClick(movies[index]) }
                )
            }
        }

        if (tvShows.isNotEmpty()) {
            item {
                SectionLabel("TV Shows", tvShows.size, extColors)
            }
            items(tvShows.size, key = { "tv_${tvShows[it].id}" }) { index ->
                SearchResultCard(
                    item = tvShows[index],
                    extColors = extColors,
                    context = context,
                    onClick = { onMediaClick(tvShows[index]) }
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(
    title: String,
    count: Int,
    extColors: SpyTubeExtendedColors
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(
            start = SpyTubeSpacing.lg,
            top = SpyTubeSpacing.md,
            bottom = SpyTubeSpacing.xs,
            end = SpyTubeSpacing.lg
        )
    ) {
        Text(
            text = title,
            color = extColors.textPrimary,
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(Modifier.width(SpyTubeSpacing.sm))
        Box(
            modifier = Modifier
                .clip(SpyTubeRadius.sm)
                .background(extColors.accentRed.copy(alpha = 0.16f))
                .padding(horizontal = SpyTubeSpacing.sm, vertical = SpyTubeSpacing.xxs)
        ) {
            Text(
                text = "$count",
                color = extColors.accentRed,
                style = MaterialTheme.typography.labelMedium.tabularNums()
            )
        }
    }
}

@Composable
private fun SearchResultCard(
    item: MediaItem,
    extColors: SpyTubeExtendedColors,
    context: android.content.Context,
    onClick: () -> Unit
) {
    val backdropUrl = item.backdropPath?.let { "https://image.tmdb.org/t/p/w780$it" }
        ?: item.posterPath?.let { "https://image.tmdb.org/t/p/w780$it" }
    var imageFailed by remember(backdropUrl) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = SpyTubeSpacing.lg, vertical = SpyTubeSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Strict 16:9 landscape thumbnail
        Box(
            modifier = Modifier
                .width(136.dp)
                .aspectRatio(16f / 9f)
                .clip(SpyTubeRadius.sm)
                .background(extColors.cardBgAlt)
                .border(0.5.dp, extColors.cardBorder, SpyTubeRadius.sm),
            contentAlignment = Alignment.Center
        ) {
            if (backdropUrl != null && !imageFailed) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(backdropUrl)
                        .crossfade(200)
                        .build(),
                    contentDescription = item.displayTitle,
                    onError = { imageFailed = true },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = extColors.textMuted,
                    modifier = Modifier.size(28.dp)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Black.copy(alpha = 0.45f))
                        )
                    )
            )

            // Media type badge (locked single brand accent; no purple escape)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(SpyTubeSpacing.xs)
                    .clip(SpyTubeRadius.xs)
                    .background(
                        if (item.isTv) extColors.cardBg.copy(alpha = 0.88f)
                        else extColors.accentRed.copy(alpha = 0.90f)
                    )
                    .border(
                        0.5.dp,
                        if (item.isTv) extColors.cardBorder else extColors.accentRed,
                        SpyTubeRadius.xs
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (item.isTv) "TV" else "FILM",
                    color = White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(Modifier.width(SpyTubeSpacing.md))

        // Info column
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
                color = extColors.textPrimary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(SpyTubeSpacing.xs))

            val yearStr = item.year?.takeIf { it != "N/A" && it.isNotBlank() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (yearStr != null) {
                    Text(
                        text = yearStr,
                        color = extColors.textSecondary,
                        style = MaterialTheme.typography.bodyMedium.tabularNums()
                    )
                    Text(
                        text = " · ",
                        color = extColors.textMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Text(
                    text = if (item.isTv) "TV Series" else "Movie",
                    color = extColors.textSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(Modifier.height(SpyTubeSpacing.xs))

            if (item.voteAverage > 0.0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = extColors.accentGold,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = item.rating,
                        color = extColors.textPrimary,
                        style = MaterialTheme.typography.bodyMedium.tabularNums(),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                Text(
                    text = "New",
                    color = extColors.accentGreen,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// ══════════════════════════════════════════════════════════════════════════════
// ── Empty state ─────────────────────────────────────────────────────────────
// ══════════════════════════════════════════════════════════════════════════════
@Composable
private fun EmptyContent(extColors: SpyTubeExtendedColors) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(SpyTubeSpacing.xxl),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(SpyTubeSpacing.sm)
        ) {
            Icon(
                Icons.Rounded.SearchOff,
                contentDescription = null,
                tint = extColors.textMuted,
                modifier = Modifier.size(56.dp)
            )
            Text(
                text = "No results found",
                color = extColors.textPrimary,
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Try a different search term",
                color = extColors.textMuted,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
