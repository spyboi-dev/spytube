package com.spytube.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.rememberReducedMotion

/** One shimmer language app-wide: a linear sweep, still under reduced motion. */
@Composable
fun rememberShimmerBrush(): Brush {
    val colors = LocalSpyTubeColors.current
    val reducedMotion = rememberReducedMotion()
    val shimmerColors = listOf(
        colors.cardBg,
        colors.cardBgAlt,
        colors.cardBg
    )
    return if (reducedMotion) {
        Brush.linearGradient(shimmerColors)
    } else {
        val transition = rememberInfiniteTransition(label = "shimmer")
        val translateAnim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1200f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "shimmerSlide"
        )
        Brush.linearGradient(
            colors = shimmerColors,
            start = Offset(translateAnim - 400f, 0f),
            end = Offset(translateAnim, 0f)
        )
    }
}

@Composable
fun ShimmerRow(modifier: Modifier = Modifier) {
    val brush = rememberShimmerBrush()

    Column(modifier = modifier.padding(vertical = SpyTubeSpacing.xs)) {
        // Header shimmer inside the real 48dp header box, so the swap moves nothing
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(SpyTubeSpacing.MinTouchTarget)
                .padding(start = SpyTubeSpacing.lg),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(24.dp)
                    .clip(SpyTubeRadius.xs)
                    .background(brush)
            )
        }

        // Card shimmer matching GlassMediaCard geometry: poster + title + meta
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = SpyTubeSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(SpyTubeSpacing.md),
            userScrollEnabled = false
        ) {
            items(5) {
                Column(modifier = Modifier.width(128.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .clip(SpyTubeRadius.md)
                            .background(brush)
                    )
                    Spacer(modifier = Modifier.height(SpyTubeSpacing.sm))
                    Box(
                        modifier = Modifier
                            .width(96.dp)
                            .height(14.dp)
                            .clip(SpyTubeRadius.xs)
                            .background(brush)
                    )
                    Spacer(modifier = Modifier.height(SpyTubeSpacing.xs))
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .height(11.dp)
                            .clip(SpyTubeRadius.xs)
                            .background(brush)
                    )
                }
            }
        }
    }
}

/** Hero skeleton at real geometry: backdrop block, 84dp title zone, Play pill, dots. */
@Composable
fun HeroShimmer(height: Dp, modifier: Modifier = Modifier) {
    val colors = LocalSpyTubeColors.current
    val brush = rememberShimmerBrush()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(colors.cardBg)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(brush)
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
                    .height(84.dp)
                    .fillMaxWidth(0.62f)
                    .clip(SpyTubeRadius.sm)
                    .background(brush)
            )
            Spacer(modifier = Modifier.height(SpyTubeSpacing.sm))
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(14.dp)
                    .clip(SpyTubeRadius.xs)
                    .background(brush)
            )
            Spacer(modifier = Modifier.height(SpyTubeSpacing.lg))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(160.dp)
                        .height(SpyTubeSpacing.MinTouchTarget)
                        .clip(SpyTubeRadius.xl)
                        .background(brush)
                )
                Spacer(modifier = Modifier.width(SpyTubeSpacing.md))
                Box(
                    modifier = Modifier
                        .size(SpyTubeSpacing.MinTouchTarget)
                        .clip(SpyTubeRadius.pill)
                        .background(brush)
                )
                Spacer(modifier = Modifier.width(SpyTubeSpacing.md))
                Box(
                    modifier = Modifier
                        .size(SpyTubeSpacing.MinTouchTarget)
                        .clip(SpyTubeRadius.pill)
                        .background(brush)
                )
            }
            Spacer(modifier = Modifier.height(SpyTubeSpacing.xl))
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(5) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .size(6.dp)
                            .clip(SpyTubeRadius.pill)
                            .background(brush)
                    )
                }
            }
        }
    }
}
