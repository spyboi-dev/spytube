package com.spytube.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.spytube.app.SeeAllActivity
import com.spytube.app.api.ApiClient
import com.spytube.app.models.ContentPreloader
import com.spytube.app.models.ContentRow
import com.spytube.app.models.GlobalNavState
import com.spytube.app.models.MediaItem
import com.spytube.app.models.TmdbResponse
import com.spytube.app.models.WatchHistoryManager
import com.spytube.app.ui.components.ContinueWatchingCard
import com.spytube.app.ui.components.GlassMediaCard
import com.spytube.app.ui.components.HeroBanner
import com.spytube.app.ui.components.ShimmerRow
import com.spytube.app.ui.components.Top10NumberedCard
import com.spytube.app.ui.components.safeLayerBackdrop
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.pressableScale
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response


@Composable
fun MainScreen(
    backdrop: Backdrop,
    onMediaClick: (MediaItem) -> Unit,
    onPlayClick: (MediaItem) -> Unit,
    onSearchClick: () -> Unit
) {
    var contentRows by remember { mutableStateOf<List<ContentRow>>(emptyList()) }
    var heroItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var watchHistory by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val listState = rememberLazyListState()
    val context = LocalContext.current

    // Scroll to top when re-tapping Home tab (YouTube / Netflix standard ergonomics)
    val retapCount by GlobalNavState.homeRetapTrigger.collectAsState()
    LaunchedEffect(retapCount) {
        if (retapCount > 0 && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
            listState.animateScrollToItem(0)
        }
    }

    // Refresh watch history live on every resume (returning from player/detail)
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                watchHistory = WatchHistoryManager.getHistory(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        val tmdbService = ApiClient.getTmdbService()
        val apiKey = ApiClient.getApiKey(context)

        // Use preloaded data if available (from splash screen), otherwise fetch fresh
        if (ContentPreloader.isLoaded) {
            val rows = mutableListOf<ContentRow>()
            ContentPreloader.trendingItems?.let {
                val withPoster = it.filter { item -> !item.posterPath.isNullOrEmpty() }
                if (withPoster.isNotEmpty()) {
                    heroItems = withPoster.filter { item -> !item.backdropPath.isNullOrEmpty() }.shuffled().take(5)
                    rows.add(ContentRow("Trending Now", withPoster))
                }
            }
            ContentPreloader.popularMovies?.let {
                val withPoster = it.filter { item -> !item.posterPath.isNullOrEmpty() }
                if (withPoster.isNotEmpty()) rows.add(ContentRow("Popular Movies", withPoster))
            }
            ContentPreloader.popularTv?.let {
                val withPoster = it.filter { item -> !item.posterPath.isNullOrEmpty() }
                if (withPoster.isNotEmpty()) rows.add(ContentRow("Popular TV Shows", withPoster))
            }
            ContentPreloader.topRatedMovies?.let {
                val withPoster = it.filter { item -> !item.posterPath.isNullOrEmpty() }
                if (withPoster.isNotEmpty()) rows.add(ContentRow("Top Rated Movies", withPoster))
            }
            ContentPreloader.nowPlaying?.let {
                val withPoster = it.filter { item -> !item.posterPath.isNullOrEmpty() }
                if (withPoster.isNotEmpty()) rows.add(ContentRow("New Releases", withPoster))
            }
            contentRows = rows

            // Fetch additional categories dynamically
            fun fetchExtra(call: Call<TmdbResponse>, title: String) {
                call.enqueue(object : Callback<TmdbResponse> {
                    override fun onResponse(call: Call<TmdbResponse>, response: Response<TmdbResponse>) {
                        if (response.isSuccessful) {
                            response.body()?.results?.let { allItems ->
                                val items = allItems.filter { !it.posterPath.isNullOrEmpty() }
                                if (items.isNotEmpty() && contentRows.none { r -> r.title == title }) {
                                    contentRows = contentRows + ContentRow(title, items)
                                }
                            }
                        }
                    }
                    override fun onFailure(call: Call<TmdbResponse>, t: Throwable) {}
                })
            }

            fetchExtra(tmdbService.getUpcomingMovies(apiKey), "Coming Soon")
            fetchExtra(tmdbService.getAiringTodayTv(apiKey), "Airing Today")
            fetchExtra(tmdbService.getOnTheAirTv(apiKey), "On The Air")
            fetchExtra(tmdbService.discoverMovies(apiKey, "28", "popularity.desc"), "Action & Adventure")
            fetchExtra(tmdbService.discoverMovies(apiKey, "35", "popularity.desc"), "Comedy")
            fetchExtra(tmdbService.discoverMovies(apiKey, "27", "popularity.desc"), "Horror")
            fetchExtra(tmdbService.discoverMovies(apiKey, "878", "popularity.desc"), "Sci-Fi")
            fetchExtra(tmdbService.discoverMovies(apiKey, "10749", "popularity.desc"), "Romance")
            fetchExtra(tmdbService.discoverMovies(apiKey, "53", "popularity.desc"), "Thriller")
            fetchExtra(tmdbService.discoverMovies(apiKey, "99", "popularity.desc"), "Documentaries")
        } else {
            // Fallback: fresh fetch if preloader didn't run
            fun fetch(call: Call<TmdbResponse>, title: String, isHeroCandidate: Boolean = false) {
                call.enqueue(object : Callback<TmdbResponse> {
                    override fun onResponse(call: Call<TmdbResponse>, response: Response<TmdbResponse>) {
                        if (response.isSuccessful) {
                            response.body()?.results?.let { allItems ->
                                val items = allItems.filter { !it.posterPath.isNullOrEmpty() }
                                if (items.isNotEmpty() && contentRows.none { r -> r.title == title }) {
                                    if (isHeroCandidate && heroItems.isEmpty()) {
                                        heroItems = items.filter { !it.backdropPath.isNullOrEmpty() }.shuffled().take(5)
                                    }
                                    contentRows = contentRows + ContentRow(title, items)
                                }
                            }
                        }
                    }
                    override fun onFailure(call: Call<TmdbResponse>, t: Throwable) {}
                })
            }

            fetch(tmdbService.getTrending(apiKey), "Trending Now", true)
            fetch(tmdbService.getPopularMovies(apiKey), "Popular Movies")
            fetch(tmdbService.getPopularTv(apiKey), "Popular TV Shows")
            fetch(tmdbService.getTopRatedMovies(apiKey), "Top Rated Movies")
            fetch(tmdbService.getNowPlayingMovies(apiKey), "New Releases")
            fetch(tmdbService.getTrendingWeek(apiKey), "Trending This Week")
            fetch(tmdbService.getUpcomingMovies(apiKey), "Coming Soon")
            fetch(tmdbService.getAiringTodayTv(apiKey), "Airing Today")
            fetch(tmdbService.getOnTheAirTv(apiKey), "On The Air")
            fetch(tmdbService.discoverMovies(apiKey, "28", "popularity.desc"), "Action & Adventure")
            fetch(tmdbService.discoverMovies(apiKey, "35", "popularity.desc"), "Comedy")
            fetch(tmdbService.discoverMovies(apiKey, "27", "popularity.desc"), "Horror")
            fetch(tmdbService.discoverMovies(apiKey, "878", "popularity.desc"), "Sci-Fi")
            fetch(tmdbService.discoverMovies(apiKey, "10749", "popularity.desc"), "Romance")
            fetch(tmdbService.discoverMovies(apiKey, "53", "popularity.desc"), "Thriller")
            fetch(tmdbService.discoverMovies(apiKey, "99", "popularity.desc"), "Documentaries")
        }
    }

    val heroPagerState = androidx.compose.foundation.pager.rememberPagerState(
        pageCount = { heroItems.size.coerceAtLeast(1) }
    )
    val themeColors = LocalSpyTubeColors.current

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeLayerBackdrop(backdrop as LayerBackdrop)
                .background(themeColors.bgGradient)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 156.dp)
            ) {
                // Hero Banner
                item(key = "hero") {
                    HeroBanner(
                        items = heroItems,
                        pagerState = heroPagerState,
                        onPlayClick = { item ->
                            WatchHistoryManager.addToHistory(context, item)
                            watchHistory = WatchHistoryManager.getHistory(context)
                            onPlayClick(item)
                        },
                        onInfoClick = { item -> onMediaClick(item) }
                    )
                }

                if (watchHistory.isNotEmpty()) {
                    item(key = "continue_watching") {
                        Column(modifier = Modifier.padding(vertical = SpyTubeSpacing.xs)) {
                            FeedSectionHeader(
                                title = "Continue Watching",
                                onSeeAll = {
                                    val intent = Intent(context, SeeAllActivity::class.java)
                                    intent.putExtra("title", "Continue Watching")
                                    intent.putExtra("items", ArrayList(watchHistory))
                                    context.startActivity(intent)
                                }
                            )
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = SpyTubeSpacing.lg),
                                horizontalArrangement = Arrangement.spacedBy(SpyTubeSpacing.md)
                            ) {
                                items(
                                    items = watchHistory,
                                    key = { "cw_${it.id}" }
                                ) { item ->
                                    ContinueWatchingCard(
                                        mediaItem = item,
                                        onClick = { onMediaClick(item) },
                                        onPlayClick = {
                                            WatchHistoryManager.addToHistory(context, item)
                                            watchHistory = WatchHistoryManager.getHistory(context)
                                            onPlayClick(item)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // ── Top 10 rows first (Popular Movies/TV) ──────
                val top10Rows = contentRows.filter { it.title == "Popular Movies" || it.title == "Popular TV Shows" }
                if (top10Rows.isNotEmpty()) {
                    items(
                        count = top10Rows.size,
                        key = { "top10_${top10Rows[it].title}" }
                    ) { index ->
                        ContentFaceRow(row = top10Rows[index], onMediaClick = onMediaClick)
                    }
                }

                // ── Remaining TMDB content rows (skip Top 10 + duplicates) ──────
                val skipTitles = setOf("Popular Movies", "Popular TV Shows", "Trending This Week")
                val remainingRows = contentRows.filter { it.title !in skipTitles }
                if (remainingRows.isEmpty() && contentRows.isEmpty()) {
                    items(4) {
                        ShimmerRow()
                    }
                } else {
                    items(
                        count = remainingRows.size,
                        key = { remainingRows[it].title }
                    ) { index ->
                        ContentFaceRow(row = remainingRows[index], onMediaClick = onMediaClick)
                    }
                }
            }
        }
    }
}


@Composable
fun ContentFaceRow(
    row: ContentRow,
    onMediaClick: (MediaItem) -> Unit
) {
    val isTop10Row = row.title == "Popular Movies" || row.title == "Popular TV Shows"
    val displayTitle = if (isTop10Row) {
        if (row.title.contains("Movies")) "Top 10 Movies" else "Top 10 TV Shows"
    } else {
        row.title
    }
    val rowItems = remember(row.items, isTop10Row) {
        val distinct = row.items.distinctBy { it.id }
        if (isTop10Row) distinct.take(10) else distinct
    }

    Column(modifier = Modifier.padding(vertical = SpyTubeSpacing.xs)) {
        val context = LocalContext.current
        FeedSectionHeader(
            title = displayTitle,
            onSeeAll = {
                val intent = Intent(context, SeeAllActivity::class.java)
                intent.putExtra("title", displayTitle)
                intent.putExtra("items", ArrayList(row.items))
                context.startActivity(intent)
            }
        )

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = SpyTubeSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(SpyTubeSpacing.md)
        ) {
            items(
                items = rowItems,
                key = { "${displayTitle}_${it.id}" }
            ) { item ->
                if (isTop10Row) {
                    Top10NumberedCard(
                        mediaItem = item,
                        rank = rowItems.indexOf(item) + 1,
                        onClick = { onMediaClick(item) }
                    )
                } else {
                    GlassMediaCard(mediaItem = item, onClick = { onMediaClick(item) })
                }
            }
        }
    }
}

@Composable
private fun FeedSectionHeader(
    title: String,
    onSeeAll: () -> Unit
) {
    val colors = LocalSpyTubeColors.current
    val seeAllInteraction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = SpyTubeSpacing.lg, end = SpyTubeSpacing.xs, top = SpyTubeSpacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = colors.textPrimary,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        // Enforces 48dp minimum touch target + single locked brand accent (#E50914)
        Box(
            modifier = Modifier
                .heightIn(min = SpyTubeSpacing.MinTouchTarget)
                .pressableScale(seeAllInteraction, targetScale = 0.96f)
                .clickable(
                    interactionSource = seeAllInteraction,
                    indication = null,
                    role = Role.Button
                ) { onSeeAll() }
                .padding(horizontal = SpyTubeSpacing.md),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "See All",
                color = colors.accentRed,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
