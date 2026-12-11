package com.spytube.app.ui.components

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.spytube.app.api.ApiClient
import com.spytube.app.models.FavoritesManager
import com.spytube.app.models.ImagesResponse
import com.spytube.app.models.MediaItem
import com.spytube.app.ui.theme.Black
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeMotion
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.White
import com.spytube.app.ui.theme.pressableScale
import com.spytube.app.ui.theme.rememberReducedMotion
import com.spytube.app.ui.theme.tabularNums
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HeroBanner(
    items: List<MediaItem>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    onPlayClick: (MediaItem) -> Unit,
    onInfoClick: (MediaItem) -> Unit,
    scrollOffset: () -> Int = { 0 }
) {
    val configuration = LocalConfiguration.current
    val reducedMotion = rememberReducedMotion()
    // Clamp height so split-screen, landscape, and foldables never clip foreground CTAs
    val heroHeight = (configuration.screenHeightDp * 0.68f).dp.coerceIn(380.dp, 620.dp)
    val themeColors = LocalSpyTubeColors.current

    if (items.isEmpty()) {
        HeroShimmer(height = heroHeight)
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Pause auto-rotation while a hero control is pressed/focused or touch
    // exploration is on, so the page never flips under the user's hands.
    val playInteraction = remember { MutableInteractionSource() }
    val listInteraction = remember { MutableInteractionSource() }
    val listPressed by listInteraction.collectIsPressedAsState()
    val infoInteraction = remember { MutableInteractionSource() }
    val infoPressed by infoInteraction.collectIsPressedAsState()
    val playPressed by playInteraction.collectIsPressedAsState()
    val playFocused by playInteraction.collectIsFocusedAsState()
    val listFocused by listInteraction.collectIsFocusedAsState()
    val infoFocused by infoInteraction.collectIsFocusedAsState()
    val heroInteracting = playPressed || listPressed || infoPressed ||
        playFocused || listFocused || infoFocused

    LaunchedEffect(pagerState, items.size, reducedMotion, heroInteracting) {
        if (items.size > 1 && !reducedMotion && !heroInteracting) {
            val accessibilityManager =
                context.getSystemService(AccessibilityManager::class.java)
            while (true) {
                delay(5000)
                val touchExploration = accessibilityManager?.isTouchExplorationEnabled == true
                if (!pagerState.isScrollInProgress && !touchExploration) {
                    val nextPage = (pagerState.settledPage + 1) % items.size
                    pagerState.animateScrollToPage(nextPage)
                }
            }
        }
    }

    // Pre-fetch ALL logos upfront for every banner item to eliminate per-page delay
    val logoCache = remember { mutableStateOf(mutableMapOf<Int, String?>()) }
    val checkedIds = remember { mutableStateOf(mutableSetOf<Int>()) }

    LaunchedEffect(items) {
        items.forEach { item ->
            if (item.id !in checkedIds.value) {
                val type = if (item.isTv) "tv" else "movie"
                ApiClient.getTmdbService().getMediaImages(type, item.id, ApiClient.getApiKey(context)).enqueue(object : Callback<ImagesResponse> {
                    override fun onResponse(call: Call<ImagesResponse>, response: Response<ImagesResponse>) {
                        if (response.isSuccessful && response.body() != null) {
                            val logos = response.body()!!.logos
                            if (logos != null && logos.isNotEmpty()) {
                                val bestLogo = logos.firstOrNull { "en" == it.language } ?: logos[0]
                                logoCache.value = logoCache.value.toMutableMap().apply {
                                    put(item.id, "https://image.tmdb.org/t/p/w500" + bestLogo.filePath)
                                }
                            }
                        }
                        checkedIds.value = checkedIds.value.toMutableSet().apply { add(item.id) }
                    }
                    override fun onFailure(call: Call<ImagesResponse>, t: Throwable) {
                        checkedIds.value = checkedIds.value.toMutableSet().apply { add(item.id) }
                    }
                })
            }
        }
    }

    val heroBackdrop = rememberLayerBackdrop()

    Box(modifier = Modifier.fillMaxWidth().height(heroHeight)) {
        androidx.compose.foundation.pager.HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .safeLayerBackdrop(heroBackdrop as LayerBackdrop),
            beyondViewportPageCount = 1 // Pre-load adjacent pages for smooth scroll
        ) { page ->
            val item = items[page]
            val pageContext = LocalContext.current
            val imageModel = remember(item.backdropPath, item.posterPath) {
                val path = item.backdropPath ?: item.posterPath
                ImageRequest.Builder(pageContext)
                    .data(path?.let { "https://image.tmdb.org/t/p/w1280$it" })
                    .crossfade(240)
                    .memoryCacheKey("hero_" + item.id)
                    .build()
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(themeColors.cardBg)
                    .graphicsLayer { clip = true }
            ) {
                Image(
                    painter = rememberAsyncImagePainter(model = imageModel),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // Scroll-driven parallax: artwork drifts at 0.3x scroll,
                            // overscaled so no edge gap opens. Off under reduced motion.
                            if (!reducedMotion) {
                                scaleX = 1.12f
                                scaleY = 1.12f
                                translationY = (scrollOffset() * 0.3f).coerceIn(0f, 180f)
                            }
                        }
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.3f to Black.copy(alpha = 0.2f),
                        0.6f to Black.copy(alpha = 0.5f),
                        0.85f to themeColors.heroBannerGradientEnd.copy(alpha = 0.86f),
                        1.0f to themeColors.heroBannerGradientEnd
                    )
                )
        )

        // Floating foreground: title/meta/buttons crossfade on the settled page
        // so they never swap mid-swipe; dots stay outside and track the settle.
        val safePage = pagerState.settledPage.coerceIn(0, items.lastIndex)

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = SpyTubeSpacing.xl)
                .padding(bottom = SpyTubeSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
          Crossfade(
            targetState = items[safePage],
            animationSpec = tween(
                durationMillis = SpyTubeMotion.DurationBase,
                easing = SpyTubeMotion.EaseOutStrong
            ),
            label = "heroForeground"
          ) { currentItem ->
            var isInMyList by remember(currentItem.mediaKey) {
                mutableStateOf(FavoritesManager.isFavorite(context, currentItem))
            }
            val cachedLogoUrl = logoCache.value[currentItem.id]
            val hasChecked = currentItem.id in checkedIds.value
            val isTitleReady = cachedLogoUrl != null || (hasChecked && cachedLogoUrl == null)
            val titleProgress by animateFloatAsState(
                targetValue = if (isTitleReady) 1f else 0f,
                animationSpec = tween(
                    durationMillis = SpyTubeMotion.DurationBase,
                    easing = SpyTubeMotion.EaseOutStrong
                ),
                label = "titleFade"
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp, max = 112.dp)
                    .padding(bottom = SpyTubeSpacing.sm)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button
                    ) { onInfoClick(currentItem) }
                    .graphicsLayer {
                        alpha = titleProgress
                        val s = if (reducedMotion) 1f else (0.96f + 0.04f * titleProgress)
                        scaleX = s
                        scaleY = s
                    },
                contentAlignment = Alignment.Center
            ) {
                if (cachedLogoUrl != null) {
                    Image(
                        painter = rememberAsyncImagePainter(
                            model = ImageRequest.Builder(context)
                                .data(cachedLogoUrl)
                                .crossfade(220)
                                .memoryCacheKey("logo_${currentItem.id}")
                                .build()
                        ),
                        contentDescription = currentItem.displayTitle,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .height(84.dp)
                            .fillMaxWidth()
                            .padding(horizontal = SpyTubeSpacing.lg)
                    )
                }

                // Show text fallback ONLY if we confirmed no logo exists
                if (hasChecked && cachedLogoUrl == null) {
                    val fallbackTitle = currentItem.displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled"
                    val dynamicSize = if (fallbackTitle.length > 26) 32.sp else 40.sp
                    val dynamicLineHeight = if (fallbackTitle.length > 26) 36.sp else 44.sp
                    Text(
                        text = fallbackTitle,
                        color = White,
                        fontSize = dynamicSize,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-1.5).sp,
                        lineHeight = dynamicLineHeight,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        style = TextStyle(
                            shadow = Shadow(
                                color = Black.copy(alpha = 0.8f),
                                offset = Offset(0f, 2f),
                                blurRadius = 4f
                            )
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Apple TV metadata centered (WCAG AAA contrast + graceful year fallback)
            val yearPart = currentItem.year?.takeIf { it != "N/A" && it.isNotBlank() }?.let { " · $it" } ?: ""
            Text(
                text = currentItem.getMediaTypeLabel() + yearPart,
                color = themeColors.textSecondary,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyMedium.tabularNums()
            )

            Spacer(modifier = Modifier.height(SpyTubeSpacing.lg))

            // Centered floating Play (48dp) + My List Toggle (48dp) + Info (48dp)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .heightIn(min = SpyTubeSpacing.MinTouchTarget)
                        .width(160.dp)
                        .pressableScale(playInteraction, targetScale = 0.96f)
                        .clip(SpyTubeRadius.xl)
                        .background(White)
                        .clickable(
                            interactionSource = playInteraction,
                            indication = null,
                            role = Role.Button
                        ) { onPlayClick(currentItem) }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play",
                        tint = Black,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(SpyTubeSpacing.xs))
                    Text(
                        text = "Play",
                        color = Black,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.width(SpyTubeSpacing.md))

                // "+" My List Button (48dp, performs advertised action!)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(SpyTubeSpacing.MinTouchTarget)
                        .pressableScale(listInteraction, targetScale = 0.94f)
                        .safeGlass(
                            backdrop = heroBackdrop,
                            shape = CircleShape,
                            material = GlassMaterial.Clear,
                            pressed = listPressed
                        )
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = listInteraction,
                            indication = null,
                            role = Role.Button
                        ) {
                            // Icon morph (Add -> Check) confirms; no Toast chrome
                            isInMyList = FavoritesManager.toggleFavorite(context, currentItem)
                        }
                ) {
                    AnimatedContent(
                        targetState = isInMyList,
                        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                        label = "myListIcon"
                    ) { inList ->
                        Icon(
                            imageVector = if (inList) Icons.Rounded.Check else Icons.Rounded.Add,
                            contentDescription = if (inList) "Remove from My List" else "Add to My List",
                            tint = White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(SpyTubeSpacing.md))

                // Details / Info Button (48dp)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(SpyTubeSpacing.MinTouchTarget)
                        .pressableScale(infoInteraction, targetScale = 0.94f)
                        .safeGlass(
                            backdrop = heroBackdrop,
                            shape = CircleShape,
                            material = GlassMaterial.Clear,
                            pressed = infoPressed
                        )
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = infoInteraction,
                            indication = null,
                            role = Role.Button
                        ) { onInfoClick(currentItem) }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = "More Info",
                        tint = White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            }
          }

            Spacer(modifier = Modifier.height(SpyTubeSpacing.xl))

            // Pagination dots: fixed 24dp tracks, capsule fill via graphicsLayer
            // scaleX (transform only), each a named 48dp button
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(items.size) { index ->
                    val isActive = index == safePage
                    val activeFraction by animateFloatAsState(
                        targetValue = if (isActive) 1f else 0f,
                        animationSpec = SpyTubeMotion.CriticallyDampedSpring,
                        label = "dotProgress"
                    )
                    val slideTitle = items[index].displayTitle?.takeIf { it.isNotBlank() } ?: "Untitled"
                    Box(
                        modifier = Modifier
                            .size(SpyTubeSpacing.MinTouchTarget)
                            .semantics {
                                contentDescription = "Slide ${index + 1} of ${items.size}: $slideTitle"
                                selected = isActive
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button
                            ) {
                                scope.launch { pagerState.animateScrollToPage(index) }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(24.dp)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(White.copy(alpha = 0.38f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = activeFraction
                                        transformOrigin = TransformOrigin(0f, 0.5f)
                                    }
                                    .background(White)
                            )
                        }
                    }
                }
            }
        }
    }
}
