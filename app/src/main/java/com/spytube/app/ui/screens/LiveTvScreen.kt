package com.spytube.app.ui.screens

import android.content.Intent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.spytube.app.LivePlayerActivity
import com.spytube.app.models.IptvChannel
import com.spytube.app.models.IptvRepository
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeMotion
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.components.rememberShimmerBrush
import com.spytube.app.ui.theme.White
import com.spytube.app.ui.theme.focusRing
import com.spytube.app.ui.theme.pressableScale
import com.spytube.app.ui.theme.rememberReducedMotion
import com.spytube.app.ui.theme.safeTopBarPadding
import com.spytube.app.ui.theme.tabularNums
import kotlinx.coroutines.launch

// ISO 3166-1 alpha-2 country code → regional indicator flag, or null (never UI-chrome emoji)
private fun countryFlag(code: String): String? {
    if (code.length != 2) return null
    val c0 = code[0].uppercaseChar()
    val c1 = code[1].uppercaseChar()
    if (c0 !in 'A'..'Z' || c1 !in 'A'..'Z') return null
    return try {
        val first = Character.toChars(0x1F1E6 + (c0 - 'A'))
        val second = Character.toChars(0x1F1E6 + (c1 - 'A'))
        String(first) + String(second)
    } catch (_: Exception) {
        null
    }
}

@Composable
fun LiveTvScreen() {
    val context = LocalContext.current
    val colors = LocalSpyTubeColors.current
    val reducedMotion = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val categories = remember { IptvRepository.getCategories() }

    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedCategory by remember { mutableStateOf("all") }
    var channels by remember { mutableStateOf<List<IptvChannel>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<IptvChannel>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    // Load channels when category changes
    LaunchedEffect(selectedCategory) {
        if (searchQuery.isBlank()) {
            isLoading = true
            error = null
            val result = IptvRepository.loadChannels(selectedCategory)
            result.fold(
                onSuccess = { channels = it },
                onFailure = { error = it.message ?: "Failed to load" }
            )
            isLoading = false
        }
    }

    // Universal search with debounce
    LaunchedEffect(searchQuery) {
        if (searchQuery.isBlank()) {
            searchResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        kotlinx.coroutines.delay(300)
        val result = IptvRepository.searchAll(searchQuery)
        result.fold(
            onSuccess = { searchResults = it },
            onFailure = { searchResults = emptyList() }
        )
        isSearching = false
    }

    val isInSearch = searchQuery.isNotBlank()
    val displayChannels = if (isInSearch) searchResults else channels

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgGradient)
            .safeTopBarPadding()
    ) {
        // ── Header ─────────────────────────────────────────────────────
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SpyTubeSpacing.lg, vertical = SpyTubeSpacing.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedVisibility(
                    visible = showSearch,
                    enter = fadeIn(tween(SpyTubeMotion.DurationFast)) + expandHorizontally(tween(SpyTubeMotion.DurationBase, easing = SpyTubeMotion.EaseOutStrong)),
                    exit = fadeOut(tween(SpyTubeMotion.DurationFast)) + shrinkHorizontally(tween(SpyTubeMotion.DurationFast))
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = SpyTubeSpacing.MinTouchTarget)
                                .clip(SpyTubeRadius.pill)
                                .background(colors.cardBg)
                                .padding(horizontal = SpyTubeSpacing.lg),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search all channels...",
                                    color = colors.textMuted,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary),
                                cursorBrush = SolidColor(colors.accentRed),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(modifier = Modifier.width(SpyTubeSpacing.sm))
                        IconButton(
                            onClick = {
                                showSearch = false
                                searchQuery = ""
                                scope.launch {
                                    isLoading = true
                                    error = null
                                    val r = IptvRepository.loadChannels(selectedCategory)
                                    r.fold(
                                        onSuccess = { channels = it },
                                        onFailure = { error = it.message }
                                    )
                                    isLoading = false
                                }
                            },
                            modifier = Modifier.size(SpyTubeSpacing.MinTouchTarget)
                        ) {
                            Icon(Icons.Rounded.Close, "Close search", tint = colors.textSecondary)
                        }
                    }
                }

                if (!showSearch) {
                    Text(
                        text = "Live TV",
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.displayLarge,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { showSearch = true },
                        modifier = Modifier.size(SpyTubeSpacing.MinTouchTarget)
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = "Search channels",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            scope.launch {
                                isLoading = true
                                error = null
                                val r = IptvRepository.loadChannels(selectedCategory, forceRefresh = true)
                                r.fold(
                                    onSuccess = { channels = it },
                                    onFailure = { error = it.message }
                                )
                                isLoading = false
                            }
                        },
                        modifier = Modifier.size(SpyTubeSpacing.MinTouchTarget)
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Refresh channels",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }

        // ── Category Chips (48dp outer touch target) ───────────────────
        AnimatedVisibility(
            visible = !isInSearch,
            enter = fadeIn(tween(SpyTubeMotion.DurationFast)),
            exit = fadeOut(tween(SpyTubeMotion.DurationFast))
        ) {
            LazyRow(
                modifier = Modifier.padding(bottom = SpyTubeSpacing.sm),
                contentPadding = PaddingValues(horizontal = SpyTubeSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(SpyTubeSpacing.sm)
            ) {
                items(categories, key = { it.id }) { cat ->
                    CategoryChip(
                        label = cat.name,
                        isSelected = selectedCategory == cat.id
                    ) { selectedCategory = cat.id }
                }
            }
        }

        // ── Content ────────────────────────────────────────────────────
        when {
            isLoading || isSearching -> {
                ChannelSkeletons(
                    label = if (isSearching) "Searching channels" else "Loading channels"
                )
            }
            error != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .padding(horizontal = SpyTubeSpacing.xxl)
                            .clip(SpyTubeRadius.xl)
                            .background(colors.cardBg)
                            .padding(SpyTubeSpacing.xxl)
                    ) {
                        Icon(
                            Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = colors.accentRed,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(Modifier.height(SpyTubeSpacing.lg))
                        Text(
                            text = "Failed to load",
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(Modifier.height(SpyTubeSpacing.xs))
                        Text(
                            text = error ?: "",
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = SpyTubeSpacing.sm),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(SpyTubeSpacing.xl))
                        Button(
                            onClick = {
                                error = null
                                scope.launch {
                                    isLoading = true
                                    val r = IptvRepository.loadChannels(selectedCategory, forceRefresh = true)
                                    r.fold(
                                        onSuccess = { channels = it },
                                        onFailure = { error = it.message }
                                    )
                                    isLoading = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accentRed),
                            shape = SpyTubeRadius.pill,
                            modifier = Modifier.heightIn(min = SpyTubeSpacing.MinTouchTarget)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(SpyTubeSpacing.sm))
                            Text("Retry", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            displayChannels.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Rounded.LiveTv,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(Modifier.height(SpyTubeSpacing.md))
                        Text(
                            text = "No channels found",
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
            else -> {
                val liveDotAlpha = if (reducedMotion) {
                    1f
                } else {
                    val infiniteTransition = rememberInfiniteTransition(label = "sharedLive")
                    val animatedAlpha by infiniteTransition.animateFloat(
                        initialValue = 1f,
                        targetValue = 0.35f,
                        animationSpec = infiniteRepeatable(
                            tween(900, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "sharedDotPulse"
                    )
                    animatedAlpha
                }

                // Channel count with tabular numerals
                Row(
                    modifier = Modifier.padding(horizontal = SpyTubeSpacing.lg, vertical = SpyTubeSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(colors.accentGreen)
                    )
                    Spacer(Modifier.width(SpyTubeSpacing.sm))
                    Text(
                        text = "${displayChannels.size} channel${if (displayChannels.size != 1) "s" else ""} available",
                        color = colors.textMuted,
                        style = MaterialTheme.typography.labelMedium.tabularNums()
                    )
                }

                val liveListState = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(
                    state = liveListState,
                    contentPadding = PaddingValues(
                        start = SpyTubeSpacing.lg,
                        end = SpyTubeSpacing.lg,
                        top = SpyTubeSpacing.xs,
                        bottom = SpyTubeSpacing.NavClearance +
                            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    ),
                    verticalArrangement = Arrangement.spacedBy(SpyTubeSpacing.sm)
                ) {
                    items(displayChannels, key = { it.streamUrl }) { channel ->
                        ChannelCard(channel, liveDotAlpha) {
                            val intent = Intent(context, LivePlayerActivity::class.java)
                            intent.putExtra("channel", channel)
                            context.startActivity(intent)
                        }
                    }
                }
            }
        }
    }
}

// ── Category Chip (48dp minimum touch target, single accent #E50914) ───
@Composable
private fun CategoryChip(label: String, isSelected: Boolean, onClick: () -> Unit) {
    val colors = LocalSpyTubeColors.current
    val interactionSource = remember { MutableInteractionSource() }

    val bgColor by animateColorAsState(
        targetValue = if (isSelected) colors.accentRed else colors.cardBg,
        animationSpec = tween(SpyTubeMotion.DurationFast),
        label = "chipBg"
    )
    val textColor by animateColorAsState(
        targetValue = if (isSelected) White else colors.textSecondary,
        animationSpec = tween(SpyTubeMotion.DurationFast),
        label = "chipText"
    )

    Box(
        modifier = Modifier
            .heightIn(min = SpyTubeSpacing.MinTouchTarget)
            .semantics(mergeDescendants = true) {}
            .focusRing(SpyTubeRadius.pill)
            .pressableScale(interactionSource, targetScale = 0.96f)
            .selectable(
                selected = isSelected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab
            ) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(SpyTubeRadius.pill)
                .background(bgColor)
                .padding(horizontal = SpyTubeSpacing.lg, vertical = SpyTubeSpacing.sm)
        ) {
            Text(
                text = label,
                color = textColor,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ── Channel Card (Ripple highlight for list rows; break-ui resilient) ──
@Composable
private fun ChannelCard(channel: IptvChannel, liveDotAlpha: Float, onClick: () -> Unit) {
    val colors = LocalSpyTubeColors.current
    val context = LocalContext.current
    var logoFailed by remember(channel.logoUrl) { mutableStateOf(false) }

    val cardInteraction = remember { MutableInteractionSource() }
    val cardDescription = buildString {
        append("Play ")
        append(channel.name.ifBlank { "Unnamed Channel" })
        if (channel.country.isNotEmpty()) append(", ${channel.country}")
        append(", live")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = cardDescription }
            .focusRing(SpyTubeRadius.lg)
            .pressableScale(cardInteraction, targetScale = 0.98f)
            .clip(SpyTubeRadius.lg)
            .background(colors.cardBg)
            .clickable(
                interactionSource = cardInteraction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(SpyTubeSpacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Channel logo with 404 / missing vector fallback
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(SpyTubeRadius.md)
                .background(colors.cardBgAlt),
            contentAlignment = Alignment.Center
        ) {
            if (!channel.logoUrl.isNullOrEmpty() && !logoFailed) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(channel.logoUrl)
                        .crossfade(240)
                        .build(),
                    contentDescription = null,
                    onError = { logoFailed = true },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(SpyTubeRadius.sm),
                    contentScale = ContentScale.Fit
                )
            } else {
                val flag = countryFlag(channel.country)
                if (flag != null) {
                    Text(text = flag, fontSize = 22.sp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Tv,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        Spacer(Modifier.width(SpyTubeSpacing.md))

        // Info column (constrained with weight(1f) + single-line non-wrapping badges)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = channel.name.ifBlank { "Unnamed Channel" },
                color = colors.textPrimary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(SpyTubeSpacing.xs))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SpyTubeSpacing.xs)
            ) {
                if (channel.country.isNotEmpty()) {
                    val flag = countryFlag(channel.country)
                    Box(
                        modifier = Modifier
                            .clip(SpyTubeRadius.xs)
                            .background(colors.cardBgAlt)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (flag != null) "$flag ${channel.country}" else channel.country,
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                channel.categories.take(2).forEach { cat ->
                    if (cat.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clip(SpyTubeRadius.xs)
                                .background(colors.cardBgAlt)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = cat.replaceFirstChar { it.uppercase() },
                                color = colors.textMuted,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // LIVE semantic indicator + Play affordance
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(start = SpyTubeSpacing.sm)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(colors.accentGreen.copy(alpha = liveDotAlpha))
                )
                Spacer(Modifier.width(SpyTubeSpacing.xs))
                Text(
                    text = "LIVE",
                    color = colors.accentGreen,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Spacer(Modifier.height(SpyTubeSpacing.xxs))
            Icon(
                Icons.Rounded.PlayCircleFilled,
                contentDescription = null,
                tint = colors.accentRed,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

// ── Loading skeletons at real channel-row geometry ───────────────────────
@Composable
private fun ChannelSkeletons(label: String) {
    val shimmerBrush = rememberShimmerBrush()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = label }
            .padding(horizontal = SpyTubeSpacing.lg, vertical = SpyTubeSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(SpyTubeSpacing.sm)
    ) {
        repeat(6) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SpyTubeRadius.lg)
                    .padding(SpyTubeSpacing.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(SpyTubeRadius.md)
                        .background(shimmerBrush)
                )
                Spacer(Modifier.width(SpyTubeSpacing.md))
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.6f)
                            .height(16.dp)
                            .clip(SpyTubeRadius.xs)
                            .background(shimmerBrush)
                    )
                    Spacer(Modifier.height(SpyTubeSpacing.sm))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.35f)
                            .height(11.dp)
                            .clip(SpyTubeRadius.xs)
                            .background(shimmerBrush)
                    )
                }
            }
        }
    }
}
