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
fun AnimeScreen(
    onMediaClick: (MediaItem) -> Unit
) {
    var contentRows by remember { mutableStateOf<List<ContentRow>>(emptyList()) }
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    val listState = rememberLazyListState()

    // TMDB Animation genre ID = 16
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

        // Genre 16 = Animation
        fetch(tmdbService.discoverTv(apiKey, "16", "popularity.desc"), "Popular Anime")
        fetch(tmdbService.discoverMovies(apiKey, "16", "popularity.desc"), "Anime Movies")
        fetch(tmdbService.discoverTv(apiKey, "16", "vote_average.desc"), "Top Rated Anime")
        fetch(tmdbService.discoverMovies(apiKey, "16", "vote_average.desc"), "Top Rated Anime Movies")
        // Sub-genres: Animation + Action=10759, Animation + Comedy=35, Animation + SciFi=10765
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
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .safeTopBarPadding(),
            contentPadding = PaddingValues(top = 0.dp, bottom = 112.dp)
        ) {
            item {
                Text(
                    text = "Anime",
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
