package com.spytube.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.spytube.app.api.ApiClient
import com.spytube.app.models.ContentRow
import com.spytube.app.models.MediaItem
import com.spytube.app.models.TmdbResponse
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.safeTopBarPadding
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

@Composable
fun MoviesScreen(
    onMediaClick: (MediaItem) -> Unit
) {
    var contentRows by remember { mutableStateOf<List<ContentRow>>(emptyList()) }
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        val tmdbService = ApiClient.getTmdbService()
        val apiKey = ApiClient.getApiKey(context)
        val rows = mutableListOf<ContentRow>()

        fun fetch(call: Call<TmdbResponse>, title: String) {
            call.enqueue(object : Callback<TmdbResponse> {
                override fun onResponse(call: Call<TmdbResponse>, response: Response<TmdbResponse>) {
                    if (response.isSuccessful) {
                        response.body()?.results?.let { allItems ->
                            val items = allItems
                                .filter { !it.posterPath.isNullOrEmpty() }
                                .distinctBy { it.id }
                            if (items.isNotEmpty()) {
                                rows.add(ContentRow(title, items))
                                contentRows = rows.toList()
                            }
                        }
                    }
                }
                override fun onFailure(call: Call<TmdbResponse>, t: Throwable) {}
            })
        }

        fetch(tmdbService.getPopularMovies(apiKey), "Popular Movies")
        fetch(tmdbService.getTopRatedMovies(apiKey), "Top Rated")
        fetch(tmdbService.getNowPlayingMovies(apiKey), "Now Playing")
        fetch(tmdbService.getUpcomingMovies(apiKey), "Upcoming")
        // Genre-based: Action=28, Comedy=35, Horror=27, SciFi=878, Romance=10749, Drama=18, Thriller=53, Crime=80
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgGradient)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .safeTopBarPadding(),
            contentPadding = PaddingValues(top = 0.dp, bottom = 112.dp)
        ) {
            item {
                Text(
                    text = "Movies",
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.padding(
                        start = SpyTubeSpacing.lg,
                        top = SpyTubeSpacing.md,
                        end = SpyTubeSpacing.lg,
                        bottom = SpyTubeSpacing.lg
                    )
                )
            }

            items(
                count = contentRows.size,
                key = { contentRows[it].title }
            ) { index ->
                ContentFaceRow(row = contentRows[index], onMediaClick = onMediaClick)
            }
        }
    }
}
