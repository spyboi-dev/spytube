package com.spytube.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.spytube.app.ui.theme.LocalSpyTubeColors
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.SpyTubeSpacing
import com.spytube.app.ui.theme.rememberReducedMotion


@Composable
fun ShimmerRow(modifier: Modifier = Modifier) {
    val colors = LocalSpyTubeColors.current
    val reducedMotion = rememberReducedMotion()
    val shimmerColors = listOf(
        colors.cardBg,
        colors.cardBgAlt,
        colors.cardBg
    )

    val brush = if (reducedMotion) {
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

    Column(modifier = modifier.padding(vertical = SpyTubeSpacing.sm)) {
        // Header shimmer
        Box(
            modifier = Modifier
                .padding(start = SpyTubeSpacing.lg, bottom = SpyTubeSpacing.md)
                .width(120.dp)
                .height(18.dp)
                .clip(SpyTubeRadius.xs)
                .background(brush)
        )

        // Card shimmer row matching exact 128dp 2:3 GlassMediaCard geometry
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
                            .height(12.dp)
                            .clip(SpyTubeRadius.xs)
                            .background(brush)
                    )
                }
            }
        }
    }
}
