package com.spytube.app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.spytube.app.models.MediaItem
import com.spytube.app.models.WatchHistoryManager
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.SpyTubeTheme
import com.spytube.app.ui.theme.SystemUiHelper
import com.spytube.app.ui.theme.tabularNums

class SeeAllActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        SystemUiHelper.hideStatusBar(window)

        val title = intent.getStringExtra("title") ?: "All Items"
        @Suppress("DEPRECATION", "UNCHECKED_CAST")
        val items = try {
            intent.getSerializableExtra("items") as? ArrayList<MediaItem> ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        setContent {
            SpyTubeTheme {
                SeeAllScreen(
                    title = title,
                    items = items,
                    onBack = { finish() },
                    onItemClick = { item ->
                        val i = Intent(this, DetailActivity::class.java)
                        i.putExtra("media", item)
                        startActivity(i)
                    }
                )
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            SystemUiHelper.hideStatusBar(window)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeeAllScreen(
    title: String,
    items: List<MediaItem>,
    onBack: () -> Unit,
    onItemClick: (MediaItem) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    val isTop10 = title.contains("Top 10")
    val isContinue = title.contains("Continue Watching") || title.contains("History")
    var displayedItems by remember(items) { mutableStateOf(items) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(SpyTubeSpacing.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                },
                windowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = colors.textPrimary
                )
            )
        },
        containerColor = Color.Transparent,
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgGradient)
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 100.dp)
        ) {
            itemsIndexed(displayedItems, key = { idx, item -> "${item.id}_$idx" }) { index, item ->
                if (isTop10) {
                    Top10ListRow(
                        item = item,
                        rank = index + 1,
                        onClick = { onItemClick(item) }
                    )
                } else if (isContinue) {
                    ContinueWatchingListRow(
                        item = item,
                        onClick = { onItemClick(item) },
                        onRemove = {
                            WatchHistoryManager.removeFromHistory(context, item.id)
                            displayedItems = displayedItems.filterNot { it.id == item.id }
                            Toast.makeText(context, "Removed from Continue Watching", Toast.LENGTH_SHORT).show()
                        }
                    )
                } else {
                    GenericLandscapeListRow(
                        item = item,
                        onClick = { onItemClick(item) }
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = if (isTop10) 80.dp else 168.dp, end = SpyTubeSpacing.lg)
                        .height(0.5.dp)
                        .background(colors.cardBorder)
                )
            }
        }
    }
}

@Composable
fun Top10ListRow(
    item: MediaItem,
    rank: Int,
    onClick: () -> Unit
) {
    val colors = LocalSpyTubeColors.current
    val posterPath = item.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
    var imageFailed by remember(posterPath) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = SpyTubeSpacing.lg, vertical = SpyTubeSpacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.width(SpyTubeSpacing.xxxl),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                text = "$rank",
                color = colors.textMuted,
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 22.sp).tabularNums(),
                fontWeight = FontWeight.Bold
            )
        }

        Box(
            modifier = Modifier
                .width(60.dp)
                .aspectRatio(2f / 3f)
                .clip(SpyTubeRadius.sm)
                .background(colors.cardBgAlt)
                .border(0.5.dp, colors.cardBorder, SpyTubeRadius.sm),
            contentAlignment = Alignment.Center
        ) {
            if (posterPath != null && !imageFailed) {
                AsyncImage(
                    model = posterPath,
                    contentDescription = item.displayTitle,
                    onError = { imageFailed = true },
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(SpyTubeSpacing.lg))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
                color = colors.textPrimary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(SpyTubeSpacing.xs))
            Text(
                text = if (item.isTv) "TV Series" else "Movie",
                color = colors.textSecondary,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
fun ContinueWatchingListRow(
    item: MediaItem,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = LocalSpyTubeColors.current
    val backdropPath = item.backdropPath?.let { "https://image.tmdb.org/t/p/w780$it" }
        ?: item.posterPath?.let { "https://image.tmdb.org/t/p/w780$it" }
    var imageFailed by remember(backdropPath) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = SpyTubeSpacing.lg, vertical = SpyTubeSpacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(136.dp)
                .aspectRatio(16f / 9f)
                .clip(SpyTubeRadius.sm)
                .background(colors.cardBgAlt)
                .border(0.5.dp, colors.cardBorder, SpyTubeRadius.sm),
            contentAlignment = Alignment.Center
        ) {
            if (backdropPath != null && !imageFailed) {
                AsyncImage(
                    model = backdropPath,
                    contentDescription = item.displayTitle,
                    onError = { imageFailed = true },
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(SpyTubeSpacing.lg))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
                color = colors.textPrimary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(SpyTubeSpacing.xs))
            Text(
                text = "Continue Watching",
                color = colors.textMuted,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        IconButton(
            onClick = onRemove,
            modifier = Modifier.size(SpyTubeSpacing.MinTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Remove from Continue Watching",
                tint = colors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun GenericLandscapeListRow(
    item: MediaItem,
    onClick: () -> Unit
) {
    val colors = LocalSpyTubeColors.current
    val backdropPath = item.backdropPath?.let { "https://image.tmdb.org/t/p/w780$it" }
        ?: item.posterPath?.let { "https://image.tmdb.org/t/p/w780$it" }
    var imageFailed by remember(backdropPath) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = SpyTubeSpacing.lg, vertical = SpyTubeSpacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(136.dp)
                .aspectRatio(16f / 9f)
                .clip(SpyTubeRadius.sm)
                .background(colors.cardBgAlt)
                .border(0.5.dp, colors.cardBorder, SpyTubeRadius.sm),
            contentAlignment = Alignment.Center
        ) {
            if (backdropPath != null && !imageFailed) {
                AsyncImage(
                    model = backdropPath,
                    contentDescription = item.displayTitle,
                    onError = { imageFailed = true },
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(SpyTubeSpacing.lg))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled",
                color = colors.textPrimary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(SpyTubeSpacing.xs))
            val yearStr = item.year?.takeIf { it != "N/A" && it.isNotBlank() }
            Text(
                text = buildString {
                    append(if (item.isTv) "TV Series" else "Movie")
                    if (yearStr != null) append(" · $yearStr")
                },
                color = colors.textSecondary,
                style = MaterialTheme.typography.bodyMedium.tabularNums()
            )
        }
    }
}
