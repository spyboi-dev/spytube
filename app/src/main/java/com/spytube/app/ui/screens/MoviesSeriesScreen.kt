package com.spytube.app.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spytube.app.api.ApiClient
import com.spytube.app.models.ContentRow
import com.spytube.app.models.MediaItem
import com.spytube.app.models.TmdbResponse
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeMotion
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.components.ShimmerRow
import com.spytube.app.ui.theme.White
import com.spytube.app.ui.theme.focusRing
import com.spytube.app.ui.theme.frostedGlass
import com.spytube.app.ui.theme.pressableScale
import com.spytube.app.ui.theme.safeTopBarPadding
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

@Composable
fun MoviesSeriesScreen(
    onMediaClick: (MediaItem) -> Unit
) {
    // 0 = Movies, 1 = Series, 2 = Anime
    var selectedTabIndex by remember { mutableIntStateOf(0) }

    var movieRows by remember { mutableStateOf<List<ContentRow>>(emptyList()) }
    var seriesRows by remember { mutableStateOf<List<ContentRow>>(emptyList()) }
    var animeRows by remember { mutableStateOf<List<ContentRow>>(emptyList()) }

    // Per-tab fetch accounting: settled==total with failures -> error, else skeleton
    var reloadKey by remember { mutableIntStateOf(0) }
    var movieSettled by remember { mutableIntStateOf(0) }
    var movieFailed by remember { mutableIntStateOf(0) }
    var seriesSettled by remember { mutableIntStateOf(0) }
    var seriesFailed by remember { mutableIntStateOf(0) }
    var animeSettled by remember { mutableIntStateOf(0) }
    var animeFailed by remember { mutableIntStateOf(0) }

    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    val listState = rememberLazyListState()

    // Load movies (14 fetches)
    LaunchedEffect(reloadKey) {
        movieSettled = 0
        movieFailed = 0
        movieRows = emptyList()
        val tmdbService = ApiClient.getTmdbService()
        val apiKey = ApiClient.getApiKey(context)
        val rows = mutableListOf<ContentRow>()

        fun fetch(call: Call<TmdbResponse>, title: String) {
            call.enqueue(object : Callback<TmdbResponse> {
                override fun onResponse(call: Call<TmdbResponse>, response: Response<TmdbResponse>) {
                    movieSettled++
                    if (!response.isSuccessful) movieFailed++
                    if (response.isSuccessful) {
                        response.body()?.results?.let { allItems ->
                            val items = allItems
                                .filter { !it.posterPath.isNullOrEmpty() }
                                .distinctBy { it.mediaKey }
                            if (items.isNotEmpty()) {
                                rows.add(ContentRow(title, items))
                                movieRows = rows.toList()
                            }
                        }
                    }
                }
                override fun onFailure(call: Call<TmdbResponse>, t: Throwable) {
                    movieSettled++
                    movieFailed++
                }
            })
        }

        fetch(tmdbService.getPopularMovies(apiKey), "Popular Movies")
        fetch(tmdbService.getTopRatedMovies(apiKey), "Top Rated")
        fetch(tmdbService.getNowPlayingMovies(apiKey), "Now Playing")
        fetch(tmdbService.getUpcomingMovies(apiKey), "Upcoming")
        fetch(tmdbService.discoverMovies(apiKey, "28", "popularity.desc"), "Action & Adventure")
        fetch(tmdbService.discoverMovies(apiKey, "35", "popularity.desc"), "Comedy")
        fetch(tmdbService.discoverMovies(apiKey, "27", "popularity.desc"), "Horror")
        fetch(tmdbService.discoverMovies(apiKey, "878", "popularity.desc"), "Sci-Fi")
        fetch(tmdbService.discoverMovies(apiKey, "10749", "popularity.desc"), "Romance")
        fetch(tmdbService.discoverMovies(apiKey, "18", "popularity.desc"), "Drama")
        fetch(tmdbService.discoverMovies(apiKey, "53", "popularity.desc"), "Thriller")
        fetch(tmdbService.discoverMovies(apiKey, "80", "popularity.desc"), "Crime")
        fetch(tmdbService.discoverMovies(apiKey, "99", "popularity.desc"), "Documentaries")
        fetch(tmdbService.discoverMovies(apiKey, "10751", "popularity.desc"), "Family")
    }

    // Load series (12 fetches)
    LaunchedEffect(reloadKey) {
        seriesSettled = 0
        seriesFailed = 0
        seriesRows = emptyList()
        val tmdbService = ApiClient.getTmdbService()
        val apiKey = ApiClient.getApiKey(context)
        val rows = mutableListOf<ContentRow>()

        fun fetch(call: Call<TmdbResponse>, title: String) {
            call.enqueue(object : Callback<TmdbResponse> {
                override fun onResponse(call: Call<TmdbResponse>, response: Response<TmdbResponse>) {
                    seriesSettled++
                    if (!response.isSuccessful) seriesFailed++
                    if (response.isSuccessful) {
                        response.body()?.results?.let { allItems ->
                            val items = allItems
                                .filter { !it.posterPath.isNullOrEmpty() }
                                .distinctBy { it.mediaKey }
                            if (items.isNotEmpty()) {
                                rows.add(ContentRow(title, items))
                                seriesRows = rows.toList()
                            }
                        }
                    }
                }
                override fun onFailure(call: Call<TmdbResponse>, t: Throwable) {
                    seriesSettled++
                    seriesFailed++
                }
            })
        }

        fetch(tmdbService.getPopularTv(apiKey), "Popular Series")
        fetch(tmdbService.getTopRatedTv(apiKey), "Top Rated")
        fetch(tmdbService.getOnTheAirTv(apiKey), "On The Air")
        fetch(tmdbService.getAiringTodayTv(apiKey), "Airing Today")
        fetch(tmdbService.discoverTv(apiKey, "10759", "popularity.desc"), "Action & Adventure")
        fetch(tmdbService.discoverTv(apiKey, "35", "popularity.desc"), "Comedy")
        fetch(tmdbService.discoverTv(apiKey, "18", "popularity.desc"), "Drama")
        fetch(tmdbService.discoverTv(apiKey, "10765", "popularity.desc"), "Sci-Fi & Fantasy")
        fetch(tmdbService.discoverTv(apiKey, "80", "popularity.desc"), "Crime")
        fetch(tmdbService.discoverTv(apiKey, "9648", "popularity.desc"), "Mystery")
        fetch(tmdbService.discoverTv(apiKey, "10764", "popularity.desc"), "Reality")
        fetch(tmdbService.discoverTv(apiKey, "99", "popularity.desc"), "Documentaries")
    }

    // Load Anime (8 fetches)
    LaunchedEffect(reloadKey) {
        animeSettled = 0
        animeFailed = 0
        animeRows = emptyList()
        val tmdbService = ApiClient.getTmdbService()
        val apiKey = ApiClient.getApiKey(context)
        val rows = mutableListOf<ContentRow>()

        fun fetch(call: Call<TmdbResponse>, title: String) {
            call.enqueue(object : Callback<TmdbResponse> {
                override fun onResponse(call: Call<TmdbResponse>, response: Response<TmdbResponse>) {
                    animeSettled++
                    if (!response.isSuccessful) animeFailed++
                    if (response.isSuccessful) {
                        response.body()?.results?.let { allItems ->
                            val items = allItems
                                .filter { !it.posterPath.isNullOrEmpty() }
                                .distinctBy { it.mediaKey }
                            if (items.isNotEmpty()) {
                                rows.add(ContentRow(title, items))
                                animeRows = rows.toList()
                            }
                        }
                    }
                }
                override fun onFailure(call: Call<TmdbResponse>, t: Throwable) {
                    animeSettled++
                    animeFailed++
                }
            })
        }

        fetch(tmdbService.discoverTv(apiKey, "16", "popularity.desc"), "Popular Anime Series")
        fetch(tmdbService.discoverMovies(apiKey, "16", "popularity.desc"), "Popular Anime Movies")
        fetch(tmdbService.discoverTv(apiKey, "16", "vote_average.desc"), "Top Rated TV")
        fetch(tmdbService.discoverMovies(apiKey, "16", "vote_average.desc"), "Top Rated Movies")
        fetch(tmdbService.discoverTv(apiKey, "16,10759", "popularity.desc"), "Action Anime")
        fetch(tmdbService.discoverTv(apiKey, "16,35", "popularity.desc"), "Comedy Anime")
        fetch(tmdbService.discoverTv(apiKey, "16,10765", "popularity.desc"), "Sci-Fi Anime")
        fetch(tmdbService.discoverMovies(apiKey, "16,28", "popularity.desc"), "Action Anime Movies")
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgGradient)
    ) {
        val titleCollapsed = com.spytube.app.ui.components.rememberTitleCollapsed(listState)
        com.spytube.app.ui.components.IosInlineNavBar(
            title = "Movies",
            visible = titleCollapsed,
            modifier = Modifier.align(Alignment.TopCenter).zIndex(5f)
        )
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .safeTopBarPadding(),
            contentPadding = PaddingValues(
                top = SpyTubeSpacing.md,
                bottom = SpyTubeSpacing.NavClearance +
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            )
        ) {
            item(key = "large_title") {
                com.spytube.app.ui.components.IosLargeTitle("Movies")
            }
            // Segmented glass toggle (48dp touch targets + WCAG AAA inactive contrast)
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = SpyTubeSpacing.sm),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .clip(SpyTubeRadius.pill)
                            .frostedGlass(SpyTubeRadius.pill)
                            .padding(SpyTubeSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ToggleTab("Movies", selectedTabIndex == 0) { selectedTabIndex = 0 }
                        ToggleTab("Series", selectedTabIndex == 1) { selectedTabIndex = 1 }
                        ToggleTab("Anime", selectedTabIndex == 2) { selectedTabIndex = 2 }
                    }
                }
            }

            // Content rows with fast crossfade transition
            item {
                Crossfade(
                    targetState = selectedTabIndex,
                    animationSpec = tween(120, easing = SpyTubeMotion.EaseOutStrong),
                    label = "moviesSeriesTab"
                ) { tabIndex ->
                    val rows = when (tabIndex) {
                        0 -> movieRows
                        1 -> seriesRows
                        else -> animeRows
                    }
                    val settled = when (tabIndex) {
                        0 -> movieSettled >= 14
                        1 -> seriesSettled >= 12
                        else -> animeSettled >= 8
                    }
                    val failed = when (tabIndex) {
                        0 -> movieFailed
                        1 -> seriesFailed
                        else -> animeFailed
                    }
                    Column {
                        if (rows.isEmpty()) {
                            if (settled && failed > 0) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            horizontal = SpyTubeSpacing.xl,
                                            vertical = SpyTubeSpacing.xxl
                                        ),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "Couldn't load content",
                                        color = colors.textPrimary,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Spacer(modifier = Modifier.height(SpyTubeSpacing.sm))
                                    Text(
                                        text = "Tap Retry to try again.",
                                        color = colors.textSecondary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Spacer(modifier = Modifier.height(SpyTubeSpacing.lg))
                                    Button(
                                        onClick = { reloadKey++ },
                                        modifier = Modifier.heightIn(
                                            min = SpyTubeSpacing.MinTouchTarget
                                        ),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.accentRed,
                                            contentColor = colors.onAccent
                                        )
                                    ) {
                                        Text(text = "Retry", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            } else {
                                repeat(3) { ShimmerRow() }
                            }
                        } else {
                            rows.forEach { row ->
                                ContentFaceRow(row = row, onMediaClick = onMediaClick)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleTab(label: String, isSelected: Boolean, onClick: () -> Unit) {
    val colors = LocalSpyTubeColors.current
    val interactionSource = remember { MutableInteractionSource() }

    val bgColor by animateColorAsState(
        targetValue = if (isSelected) colors.accentRed else Color.Transparent,
        animationSpec = tween(SpyTubeMotion.DurationFast),
        label = "toggleBg"
    )
    Box(
        modifier = Modifier
            .heightIn(min = SpyTubeSpacing.MinTouchTarget)
            .semantics(mergeDescendants = true) {}
            .focusRing(SpyTubeRadius.pill)
            .pressableScale(interactionSource, targetScale = 0.96f)
            .clip(SpyTubeRadius.pill)
            .background(bgColor)
            .selectable(
                selected = isSelected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab
            ) { onClick() }
            .padding(horizontal = SpyTubeSpacing.xl, vertical = SpyTubeSpacing.sm),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (isSelected) White else colors.textSecondary,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
