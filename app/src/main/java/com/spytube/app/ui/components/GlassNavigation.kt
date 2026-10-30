package com.spytube.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spytube.app.ui.theme.NetflixRed
import com.kyant.backdrop.Backdrop
import kotlin.math.roundToInt

// ── Data ────────────────────────────────────────────────────────────

data class NavItem(
    val title: String,
    val icon: ImageVector,
    val isSelected: Boolean,
    val onClick: () -> Unit
)
private val InactiveGrey   = Color(0xFFA8A8C0) // textMuted token from DESIGN.md (WCAG AAA)

// Selection bubble
private val BubbleColor = Color.White.copy(alpha = 0.14f)

// ── Glass Configuration Profiles ─────────────────────────────────────
// Toggle these values to switch between the two different glass styles

// ** 1. The NEW tuned iOS style (Reduced blur, soft edge) **
private val ActiveShadowElevation = 20.dp
private val ActiveShadowColor = Color.Black.copy(alpha = 0.55f)
private val ActiveBlurRadius = 16.dp // Maximum safe hardware limit
private val ActiveLensAmount = 24.dp

/*
// ** 2. The OLD heavy glass style (Heavy blur, prominent dark edge) **
// To use this backup profile, comment out the section above and uncomment this one:
private val ActiveShadowElevation = 12.dp
private val ActiveShadowColor = Color.Black.copy(alpha = 0.5f)
private val ActiveBlurRadius = 24.dp
private val ActiveLensAmount = 48.dp
*/

// Shared glass surface tint - rich dark obsidian shade
private val GlassSurfaceColor = Color(0xFF0A0A0E).copy(alpha = 0.65f)

// ── Root Composable ─────────────────────────────────────────────────


@Composable
fun GlassBottomNavigation(
    backdrop: Backdrop,
    mainItems: List<NavItem>,
    searchItem: NavItem,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.55f),
                            Color.Black.copy(alpha = 0.88f)
                        ),
                        startY = 0f,
                        endY = Float.POSITIVE_INFINITY
                    )
                )
        )

        // Navbar row on top of the gradient
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 6.dp)
                .windowInsetsPadding(WindowInsets.navigationBars),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // ── Component A: Main Pill (4 items) with Unified Droplet Swiper ──
            val haptic = LocalHapticFeedback.current
            val selectedIndex = mainItems.indexOfFirst { it.isSelected }
            var dragFraction by remember { mutableStateOf<Float?>(null) }

            // Spring motion for smooth slide with fluid Apple momentum
            val animatedTabPosition by animateFloatAsState(
                targetValue = dragFraction ?: if (selectedIndex >= 0) selectedIndex.toFloat() else 0f,
                animationSpec = spring(
                    dampingRatio = 0.72f,
                    stiffness = 380f
                ),
                label = "nav_slide_position"
            )

            // Dynamic velocity squish & spring momentum (from unified version)
            var prevPosition by remember { mutableFloatStateOf(animatedTabPosition) }
            var velocity by remember { mutableFloatStateOf(0f) }

            LaunchedEffect(animatedTabPosition) {
                velocity = animatedTabPosition - prevPosition
                prevPosition = animatedTabPosition
            }

            val squishScaleX by animateFloatAsState(
                targetValue = 1f + (kotlin.math.abs(velocity) * 0.75f).coerceIn(0f, 0.20f),
                animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
                label = "droplet_squish_x"
            )
            val squishScaleY by animateFloatAsState(
                targetValue = 1f / (1f + (kotlin.math.abs(velocity) * 0.35f).coerceIn(0f, 0.12f)),
                animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
                label = "droplet_squish_y"
            )

            // Bubble alpha transition
            val bubbleAlpha by animateFloatAsState(
                targetValue = if (selectedIndex >= 0 || dragFraction != null) 1f else 0f,
                animationSpec = tween(200),
                label = "nav_bubble_alpha"
            )

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(58.dp)
                    .shadow(ActiveShadowElevation, CircleShape, ambientColor = Color.Transparent, spotColor = ActiveShadowColor)
                    .safeGlass(
                        backdrop = backdrop,
                        shape = CircleShape,
                        surfaceColor = GlassSurfaceColor,
                        blurRadius = ActiveBlurRadius,
                        lensAmount = ActiveLensAmount
                    )
                    .clip(CircleShape)
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            0.0f to Color.White.copy(alpha = 0.32f),
                            0.5f to Color.White.copy(alpha = 0.08f),
                            1.0f to Color.Transparent
                        ),
                        shape = CircleShape
                    )
                    .pointerInput(mainItems) {
                        val tabsCount = mainItems.size
                        if (tabsCount <= 0) return@pointerInput

                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val tabWidthPx = size.width.toFloat() / tabsCount
                                dragFraction = (offset.x / tabWidthPx).coerceIn(0f, (tabsCount - 1).toFloat())
                            },
                            onDragEnd = {
                                val finalFraction = dragFraction
                                dragFraction = null
                                if (finalFraction != null) {
                                    val targetIndex = finalFraction.roundToInt().coerceIn(0, tabsCount - 1)
                                    if (targetIndex in mainItems.indices) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        mainItems[targetIndex].onClick()
                                    }
                                }
                            },
                            onDragCancel = {
                                dragFraction = null
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val tabWidthPx = size.width.toFloat() / tabsCount
                                val prevFraction = dragFraction ?: if (selectedIndex >= 0) selectedIndex.toFloat() else 0f
                                val newFraction = (prevFraction + dragAmount / tabWidthPx).coerceIn(0f, (tabsCount - 1).toFloat())

                                val prevTab = prevFraction.roundToInt()
                                val newTab = newFraction.roundToInt()
                                if (prevTab != newTab) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                dragFraction = newFraction
                            }
                        )
                    }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                val tabsCount = mainItems.size
                if (tabsCount > 0) {
                    val tabWidth = maxWidth / tabsCount
                    val bubbleWidth = tabWidth - 4.dp
                    val bubbleHeight = 48.dp

                    // ── 3D Floating Liquid Glass Droplet (from Unified Version) ──
                    Box(
                        modifier = Modifier
                            .offset(x = 2.dp + tabWidth * animatedTabPosition)
                            .width(bubbleWidth)
                            .height(bubbleHeight)
                            .align(Alignment.CenterStart)
                            .graphicsLayer {
                                alpha = bubbleAlpha
                                scaleX = squishScaleX
                                scaleY = squishScaleY
                            }
                            // 1. Sub-surface drop shadow for 3D floating presence
                            .shadow(
                                elevation = 6.dp,
                                shape = CircleShape,
                                ambientColor = Color.Black.copy(alpha = 0.35f),
                                spotColor = Color.Black.copy(alpha = 0.55f)
                            )
                            // 2. Optical Glass Refraction & Vibrancy
                            .safeGlass(
                                backdrop = backdrop,
                                shape = CircleShape,
                                surfaceColor = Color.White.copy(alpha = 0.12f),
                                blurRadius = 16.dp,
                                lensHeight = 16.dp,
                                lensAmount = 24.dp
                            )
                            .clip(CircleShape)
                            // 3. Glowing Specular Rim (Top diamond rim, lateral sheen)
                            .border(
                                width = 1.dp,
                                brush = Brush.verticalGradient(
                                    0.0f to Color.White.copy(alpha = 0.85f),
                                    0.3f to Color.White.copy(alpha = 0.35f),
                                    0.7f to Color.White.copy(alpha = 0.10f),
                                    1.0f to Color.White.copy(alpha = 0.02f)
                                ),
                                shape = CircleShape
                            )
                            // 4. Specular gloss wash across droplet face
                            .drawBehind {
                                val sweepFraction = animatedTabPosition - animatedTabPosition.toInt()
                                val sweepOffset = sweepFraction * size.width
                                drawRect(
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.25f),
                                            Color.White.copy(alpha = 0.06f),
                                            Color.Transparent
                                        ),
                                        start = Offset(sweepOffset, 0f),
                                        end = Offset(sweepOffset + size.width * 0.65f, size.height)
                                    )
                                )
                            }
                    )
                }

                // ── Interactive Tabs Row ────────────────────────────────
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    mainItems.forEach { item ->
                        IOSNavItem(item, modifier = Modifier.weight(1f))
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            // ── Component B: Detached Search Circle ─────────────────────
            SearchCircle(backdrop = backdrop, item = searchItem)
        }
    }
}

// ── iOS Nav Item (Icon + Label) ─────────────────────────────────────

@Composable
private fun IOSNavItem(item: NavItem, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    val isSelected = item.isSelected

    // Press-bounce
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "nav_bounce"
    )

    // Color transition
    val tintColor by animateColorAsState(
        targetValue = if (isSelected) NetflixRed else InactiveGrey,
        animationSpec = tween(200),
        label = "tint_color"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxHeight()
            .pointerInput(Unit) {
                while (true) {
                    awaitPointerEventScope {
                        awaitFirstDown(requireUnconsumed = false)
                        isPressed = true
                        waitForUpOrCancellation()
                        isPressed = false
                    }
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (!isSelected) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                item.onClick()
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {

        // ── Icon + Label ──────────────────────────────────────────
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxHeight()
        ) {
            // ── Per-icon density calibration ──────────────────────
            // Material icons have inconsistent intrinsic padding/glyph weight.
            // We normalize them to sit on an identical visual baseline.
            val iconScale = when (item.title) {
                "Home" -> 1.0f
                "Movies" -> 1.05f    // Movie clapperboard is slightly narrow
                "Live TV" -> 1.0f
                "Offline" -> 1.1f    // Download arrow is thinner, scale up
                else -> 1f
            }
            val yOffset = when (item.title) {
                "Home" -> 0f
                "Movies" -> -0.3f
                "Live TV" -> -1.5f   // TV antenna pulls glyph center down
                "Offline" -> -0.2f
                else -> 0f
            }

            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.title,
                    tint = tintColor,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                        translationY = yOffset * density
                    }
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = item.title,
                color = tintColor,
                fontSize = 11.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                lineHeight = 12.sp
            )
        }
    }
}

// ── Detached Search Circle ──────────────────────────────────────────

@Composable
private fun SearchCircle(
    backdrop: Backdrop,
    item: NavItem,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val isSelected = item.isSelected

    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "search_bounce"
    )

    // Color transition matching design tokens (NetflixRed for active, InactiveGrey for inactive)
    val tintColor by animateColorAsState(
        targetValue = if (isSelected) NetflixRed else InactiveGrey,
        animationSpec = tween(200),
        label = "search_tint_color"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(58.dp)
            .shadow(ActiveShadowElevation, CircleShape, ambientColor = Color.Transparent, spotColor = ActiveShadowColor)
            .safeGlass(
                backdrop = backdrop,
                shape = CircleShape,
                surfaceColor = GlassSurfaceColor,
                blurRadius = ActiveBlurRadius,
                lensAmount = ActiveLensAmount
            )
            .clip(CircleShape)
            // Specular rim border: highlights red when selected, subtle white glass sheen when inactive
            .border(
                width = 1.dp,
                brush = if (isSelected) {
                    Brush.verticalGradient(
                        0.0f to NetflixRed.copy(alpha = 0.85f),
                        0.5f to NetflixRed.copy(alpha = 0.35f),
                        1.0f to NetflixRed.copy(alpha = 0.10f)
                    )
                } else {
                    Brush.verticalGradient(
                        0.0f to Color.White.copy(alpha = 0.32f),
                        0.5f to Color.White.copy(alpha = 0.08f),
                        1.0f to Color.Transparent
                    )
                },
                shape = CircleShape
            )
            .pointerInput(Unit) {
                while (true) {
                    awaitPointerEventScope {
                        awaitFirstDown(requireUnconsumed = false)
                        isPressed = true
                        waitForUpOrCancellation()
                        isPressed = false
                    }
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (!isSelected) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                item.onClick()
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = item.title,
            tint = tintColor,
            modifier = Modifier.size(24.dp)
        )
    }
}
