package com.spytube.app.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.spytube.app.R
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
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

val sfProDisplayFamily = FontFamily(
    Font(R.font.sf_pro_display_black, FontWeight.Black),
    Font(R.font.sf_pro_display_bold, FontWeight.Bold)
)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HeroBanner(
    items: List<MediaItem>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    onPlayClick: (MediaItem) -> Unit,
    onInfoClick: (MediaItem) -> Unit
) {
    val configuration = LocalConfiguration.current
    val reducedMotion = rememberReducedMotion()
    // Clamp height so split-screen, landscape, and foldables never clip foreground CTAs
    val heroHeight = (configuration.screenHeightDp * 0.68f).dp.coerceIn(380.dp, 620.dp)
    val themeColors = LocalSpyTubeColors.current

    if (items.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeight)
                .background(themeColors.cardBg)
        )
        return
    }

    // Auto-slide every 5s ONLY when user is not touching/scrolling and Reduced Motion is off
    LaunchedEffect(pagerState, items.size, reducedMotion) {
        if (items.size > 1 && !reducedMotion) {
            while (true) {
                delay(5000)
                if (!pagerState.isScrollInProgress) {
                    val nextPage = (pagerState.currentPage + 1) % items.size
                    pagerState.animateScrollToPage(nextPage)
                }
            }
        }
    }

    val context = LocalContext.current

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
                                    put(item.id, "https://image.tmdb.org/t/p/original" + bestLogo.filePath)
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
                    .data(path?.let { "https://image.tmdb.org/t/p/original$it" })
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
                    contentDescription = item.displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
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

        // Floating Foreground Content (Title, Meta, Buttons, Dots)
        val safePage = pagerState.currentPage.coerceIn(0, items.lastIndex)
        val currentItem = items[safePage]
        var isInMyList by remember(currentItem.id) {
            mutableStateOf(FavoritesManager.isFavorite(context, currentItem.id))
        }

        val cachedLogoUrl = logoCache.value[currentItem.id]
        val hasChecked = currentItem.id in checkedIds.value
        val isTitleReady = cachedLogoUrl != null || (hasChecked && cachedLogoUrl == null)

        // Emil Kowalski entrance: < 300ms strong ease-out + 0.96f -> 1f scale (never scale(0))
        val titleProgress by animateFloatAsState(
            targetValue = if (isTitleReady) 1f else 0f,
            animationSpec = tween(
                durationMillis = SpyTubeMotion.DurationBase,
                easing = SpyTubeMotion.EaseOutStrong
            ),
            label = "titleFade"
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = SpyTubeSpacing.xl)
                .padding(bottom = SpyTubeSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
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
                        fontFamily = sfProDisplayFamily,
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
                fontFamily = sfProDisplayFamily,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyMedium.tabularNums()
            )

            Spacer(modifier = Modifier.height(SpyTubeSpacing.lg))

            // Centered floating Play (48dp) + My List Toggle (48dp) + Info (48dp)
            val playInteraction = remember { MutableInteractionSource() }
            val listInteraction = remember { MutableInteractionSource() }
            val infoInteraction = remember { MutableInteractionSource() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .height(SpyTubeSpacing.MinTouchTarget)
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
                            material = GlassMaterial.Chrome
                        )
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = listInteraction,
                            indication = null,
                            role = Role.Button
                        ) {
                            val added = FavoritesManager.toggleFavorite(context, currentItem)
                            isInMyList = added
                            Toast.makeText(
                                context,
                                if (added) "Added to My List" else "Removed from My List",
                                Toast.LENGTH_SHORT
                            ).show()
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
                            material = GlassMaterial.Chrome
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

            Spacer(modifier = Modifier.height(SpyTubeSpacing.xl))

            // Pagination dots (spring-driven capsule indicator)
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

                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(6.dp)
                            .width(6.dp + (18.dp * activeFraction))
                            .clip(CircleShape)
                            .background(White.copy(alpha = 0.38f + 0.62f * activeFraction))
                    )
                }
            }
        }
    }
}
