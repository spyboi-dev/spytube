package com.spytube.app.ui.screens

import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.spytube.app.api.ApiClient
import com.spytube.app.models.ContentPreloader
import com.spytube.app.models.MediaItem
import com.spytube.app.ui.components.GlassMaterial
import com.spytube.app.ui.components.rememberShimmerBrush
import com.spytube.app.ui.components.safeGlass
import com.spytube.app.ui.components.safeLayerBackdrop
import com.spytube.app.ui.theme.Black
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeExtendedColors
import com.spytube.app.ui.theme.SpyTubeMotion
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.White
import com.spytube.app.ui.theme.focusRing
import com.spytube.app.ui.theme.pressableScale
import com.spytube.app.ui.theme.safeTopBarPadding
import com.spytube.app.ui.theme.tabularNums
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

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
    var hasError by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    var recents by remember { mutableStateOf(loadRecents(context)) }

    fun performSearch(text: String) {
        if (text.length < 2) {
            results = emptyList()
            hasSearched = false
            hasError = false
            return
        }

        // Cancel the in-flight search so a slow stale response can never
        // overwrite a newer query's results
        searchJob?.cancel()
        searchJob = scope.launch {
            try {
                isLoading = true
                hasError = false
                var failed = false
                val items = withContext(Dispatchers.IO) {
                    val tmdbService = ApiClient.getTmdbService()
                    val apiKey = ApiClient.getApiKey(context)
                    val response = tmdbService.searchMulti(apiKey, text).execute()

                    if (response.isSuccessful) {
                        response.body()?.results?.filter {
                            it.posterPath != null && (it.mediaType == "movie" || it.mediaType == "tv")
                        }?.distinctBy { it.mediaKey } ?: emptyList()
                    } else {
                        failed = true
                        emptyList()
                    }
                }
                if (failed) {
                    hasError = true
                } else {
                    results = items
                    recents = saveRecent(context, text)
                }
                hasSearched = true
                isLoading = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("SearchScreen", "Search error", e)
                isLoading = false
                hasSearched = true
                hasError = true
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
                hasError -> SearchState.ERROR
                hasSearched && results.isEmpty() -> SearchState.EMPTY
                else -> SearchState.IDLE
            }

            when (state) {
                SearchState.IDLE -> IdleContent(
                    extColors = extColors,
                    recents = recents,
                    onChipTap = { query = it }
                )
                SearchState.LOADING -> LoadingContent(extColors)
                SearchState.RESULTS -> ResultsList(results, extColors, onMediaClick)
                SearchState.EMPTY -> EmptyContent(extColors)
                SearchState.ERROR -> ErrorContent(
                    extColors = extColors,
                    onRetry = { performSearch(query) }
                )
            }
        }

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

private enum class SearchState { IDLE, LOADING, RESULTS, EMPTY, ERROR }

private fun loadRecents(context: android.content.Context): List<String> {
    val raw = context.getSharedPreferences("search_recents", android.content.Context.MODE_PRIVATE)
        .getString("queries", null) ?: return emptyList()
    return try {
        val array = JSONArray(raw)
        List(array.length()) { array.optString(it) }.filter { it.isNotBlank() }
    } catch (e: Exception) {
        emptyList()
    }
}

private fun saveRecent(context: android.content.Context, query: String): List<String> {
    val trimmed = query.trim()
    if (trimmed.length < 2) return loadRecents(context)
    val updated = (listOf(trimmed) + loadRecents(context).filter {
        !it.equals(trimmed, ignoreCase = true)
    }).take(8)
    context.getSharedPreferences("search_recents", android.content.Context.MODE_PRIVATE)
        .edit()
        .putString("queries", JSONArray(updated).toString())
        .apply()
    return updated
}

// ══════════════════════════════════════════════════════════════════════════════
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
    // Offset, not padding: the IME lift is a visual move, and animating
    // padding would relayout the bar every frame.
    val navLift by animateDpAsState(
        targetValue = if (isKeyboardVisible) 0.dp else 76.dp,
        animationSpec = tween(SpyTubeMotion.DurationBase, easing = SpyTubeMotion.EaseOutStrong),
        label = "searchBarNavLift"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isKeyboardVisible) Modifier.imePadding()
                else Modifier.navigationBarsPadding()
            )
            .padding(horizontal = SpyTubeSpacing.lg)
            .padding(top = SpyTubeSpacing.md, bottom = SpyTubeSpacing.sm)
            .offset(y = -navLift),
        verticalAlignment = Alignment.CenterVertically
    ) {
    Box(
        modifier = Modifier
            .weight(1f)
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
                    enter = fadeIn(tween(SpyTubeMotion.DurationFast, easing = SpyTubeMotion.EaseOutStrong)) +
                        scaleIn(
                            animationSpec = tween(SpyTubeMotion.DurationFast, easing = SpyTubeMotion.EaseOutStrong),
                            initialScale = 0.9f
                        ),
                    exit = fadeOut(tween(SpyTubeMotion.DurationFast, easing = SpyTubeMotion.EaseOutStrong)) +
                        scaleOut(
                            animationSpec = tween(SpyTubeMotion.DurationFast, easing = SpyTubeMotion.EaseOutStrong),
                            targetScale = 0.9f
                        )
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
                                .focusRing(CircleShape)
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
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
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search",
                    tint = extColors.textMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
    // iOS search Cancel: appears with the keyboard, clears and dismisses.
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    AnimatedVisibility(
        visible = isKeyboardVisible,
        enter = fadeIn(tween(SpyTubeMotion.DurationFast, easing = SpyTubeMotion.EaseOutStrong)) +
            androidx.compose.animation.expandHorizontally(tween(SpyTubeMotion.DurationFast, easing = SpyTubeMotion.EaseOutStrong)),
        exit = fadeOut(tween(SpyTubeMotion.DurationFast, easing = SpyTubeMotion.EaseOutStrong)) +
            androidx.compose.animation.shrinkHorizontally(tween(SpyTubeMotion.DurationFast, easing = SpyTubeMotion.EaseOutStrong))
    ) {
        Text(
            text = "Cancel",
            color = extColors.accentRedText,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .padding(start = SpyTubeSpacing.md)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button
                ) {
                    onClear()
                    keyboardController?.hide()
                }
                .padding(vertical = SpyTubeSpacing.sm)
        )
    }
    }
}

// ══════════════════════════════════════════════════════════════════════════════
// ── Idle ─────────────────────────────────────────────────────────────────────
// ══════════════════════════════════════════════════════════════════════════════
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdleContent(
    extColors: SpyTubeExtendedColors,
    recents: List<String>,
    onChipTap: (String) -> Unit
) {
    val trendingTitles = remember {
        ContentPreloader.trendingItems
            ?.mapNotNull { it.displayTitle?.takeIf { t -> t.isNotBlank() } }
            ?.distinct()
            ?.take(8)
            ?: emptyList()
    }
    val genres = listOf(
        "Action", "Comedy", "Drama", "Horror",
        "Sci-Fi", "Romance", "Thriller", "Animation"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = SpyTubeSpacing.lg),
        horizontalAlignment = Alignment.Start
    ) {
        Spacer(modifier = Modifier.height(SpyTubeSpacing.xxxl))
        // iOS large title, left aligned like the other tab roots.
        Text(
            text = "Search",
            color = extColors.textPrimary,
            style = MaterialTheme.typography.displayLarge
        )
        Spacer(modifier = Modifier.height(SpyTubeSpacing.xs))
        Text(
            text = "Find movies & TV shows",
            color = extColors.textSecondary,
            style = MaterialTheme.typography.bodyLarge
        )

        if (recents.isNotEmpty()) {
            IdleChipSection(
                title = "Recent",
                chips = recents,
                extColors = extColors,
                onChipTap = onChipTap
            )
        }
        if (trendingTitles.isNotEmpty()) {
            IdleChipSection(
                title = "Trending",
                chips = trendingTitles,
                extColors = extColors,
                onChipTap = onChipTap
            )
        }
        IdleChipSection(
            title = "Browse genres",
            chips = genres,
            extColors = extColors,
            onChipTap = onChipTap
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdleChipSection(
    title: String,
    chips: List<String>,
    extColors: SpyTubeExtendedColors,
    onChipTap: (String) -> Unit
) {
    Spacer(modifier = Modifier.height(SpyTubeSpacing.xl))
    Text(
        text = title,
        color = extColors.textPrimary,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(SpyTubeSpacing.sm))
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SpyTubeSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(SpyTubeSpacing.sm)
    ) {
        chips.forEach { chip ->
            val chipInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .heightIn(min = SpyTubeSpacing.MinTouchTarget)
                    .semantics(mergeDescendants = true) {}
                    .focusRing(SpyTubeRadius.pill)
                    .pressableScale(chipInteraction, targetScale = 0.96f)
                    .clip(SpyTubeRadius.pill)
                    .background(extColors.cardBgAlt)
                    .clickable(
                        interactionSource = chipInteraction,
                        indication = null,
                        role = Role.Button
                    ) { onChipTap(chip) }
                    .padding(horizontal = SpyTubeSpacing.lg),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = chip,
                    color = extColors.textPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// ══════════════════════════════════════════════════════════════════════════════
// ── Loading (Reduced Motion safe, 16:9 skeleton thumbnails) ──────────────────
// ══════════════════════════════════════════════════════════════════════════════
@Composable
private fun LoadingContent(extColors: SpyTubeExtendedColors) {
    val shimmerBrush = rememberShimmerBrush()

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
                        .background(shimmerBrush)
                )
                Spacer(Modifier.width(SpyTubeSpacing.lg))
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.8f)
                            .height(20.dp)
                            .clip(SpyTubeRadius.xs)
                            .background(shimmerBrush)
                    )
                    Spacer(Modifier.height(SpyTubeSpacing.sm))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.5f)
                            .height(11.dp)
                            .clip(SpyTubeRadius.xs)
                            .background(shimmerBrush)
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(48.dp)
                            .height(11.dp)
                            .clip(SpyTubeRadius.xs)
                            .background(shimmerBrush)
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
        contentPadding = PaddingValues(bottom = SpyTubeSpacing.NavClearance + 72.dp),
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
                color = extColors.accentRedText,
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

    val rowInteraction = remember { MutableInteractionSource() }
    val rowTitle = item.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled"
    val rowDescription = buildString {
        append(rowTitle)
        append(if (item.isTv) ", TV Series" else ", Movie")
        item.year?.takeIf { it != "N/A" && it.isNotBlank() }?.let { append(", $it") }
        if (item.voteAverage > 0.0) append(", rated ${item.rating}")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = rowDescription }
            .focusRing(SpyTubeRadius.sm)
            .pressableScale(rowInteraction, targetScale = 0.98f)
            .clickable(
                interactionSource = rowInteraction,
                indication = null,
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
                .background(extColors.cardBgAlt),
            contentAlignment = Alignment.Center
        ) {
            if (backdropUrl != null && !imageFailed) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(backdropUrl)
                        .crossfade(200)
                        .build(),
                    contentDescription = null,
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
                    Spacer(Modifier.width(SpyTubeSpacing.xxs))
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
                    color = extColors.accentRedText,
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

// ══════════════════════════════════════════════════════════════════════════════
// ── Error state (distinct from empty: the request failed, not zero matches) ──
// ══════════════════════════════════════════════════════════════════════════════
@Composable
private fun ErrorContent(
    extColors: SpyTubeExtendedColors,
    onRetry: () -> Unit
) {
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
                text = "Couldn't load results",
                color = extColors.textPrimary,
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Tap Retry to try again.",
                color = extColors.textMuted,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(SpyTubeSpacing.sm))
            Button(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = SpyTubeSpacing.MinTouchTarget),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extColors.accentRed,
                    contentColor = extColors.onAccent
                )
            ) {
                Text(text = "Retry", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
