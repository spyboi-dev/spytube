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
fun SeriesScreen(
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

        fetch(tmdbService.getPopularTv(apiKey), "Popular Series")
        fetch(tmdbService.getTopRatedTv(apiKey), "Top Rated")
        fetch(tmdbService.getOnTheAirTv(apiKey), "On The Air")
        fetch(tmdbService.getAiringTodayTv(apiKey), "Airing Today")
        // Genre-based TV: Action=10759, Comedy=35, Drama=18, SciFi=10765, Crime=80, Mystery=9648, Reality=10764, Documentary=99
        fetch(tmdbService.discoverTv(apiKey, "10759", "popularity.desc"), "Action & Adventure")
        fetch(tmdbService.discoverTv(apiKey, "35", "popularity.desc"), "Comedy")
        fetch(tmdbService.discoverTv(apiKey, "18", "popularity.desc"), "Drama")
        fetch(tmdbService.discoverTv(apiKey, "10765", "popularity.desc"), "Sci-Fi & Fantasy")
        fetch(tmdbService.discoverTv(apiKey, "80", "popularity.desc"), "Crime")
        fetch(tmdbService.discoverTv(apiKey, "9648", "popularity.desc"), "Mystery")
        fetch(tmdbService.discoverTv(apiKey, "10764", "popularity.desc"), "Reality")
        fetch(tmdbService.discoverTv(apiKey, "99", "popularity.desc"), "Documentaries")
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
                    text = "TV Series",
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
