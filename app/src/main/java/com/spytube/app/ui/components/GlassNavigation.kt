package com.spytube.app.ui.components

import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.spytube.app.ui.theme.NetflixRed
import com.spytube.app.ui.theme.SpyTubeMotion
import com.spytube.app.ui.theme.SpyTubeRadius
import com.spytube.app.ui.theme.focusRing
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ── Data & Design Spec (Apple iOS 26 Liquid Glass Capsule + Detached Search Orb) ──

private var softwareRendererCache: Boolean? = null

private fun isSoftwareRenderer(): Boolean {
    softwareRendererCache?.let { return it }
    val hardware = android.os.Build.HARDWARE.lowercase()
    val fingerprint = android.os.Build.FINGERPRINT.lowercase()
    val result = hardware.contains("ranchu") || hardware.contains("goldfish") ||
        fingerprint.contains("generic") && fingerprint.contains("emulator")
    softwareRendererCache = result
    return result
}

data class NavItem(
    val title: String,
    val icon: ImageVector,
    val isSelected: Boolean,
    val onClick: () -> Unit
)

object GlassFloatingNavSpec {
    const val BarHeightDp = 64
    const val SearchOrbSizeDp = 64
    const val SearchOrbGapDp = 10
    const val DropletBleedDp = 5
    const val HorizontalInsetDp = 18
    const val BottomFloatPaddingDp = 16
    const val BarCornerRadiusDp = 32
    const val InnerPaddingHorizontalDp = 6
    const val ActivePillHeightDp = 50
    const val ActivePillCornerRadiusDp = 25
    const val VisibilityAnimDurationMs = 300
    const val ShadowElevationDp = 18
    const val BackdropBlurRadiusDp = 12
    const val ActiveDropletBlurRadiusDp = 4
    const val LensHeightDp = 14
    const val LensAmountDp = 22
    const val ChromaticDispersion = 3.8f
    const val OuterConvexScale = 1.045f
    const val DropletConvexScale = 1.14f

    fun combineItems(mainItems: List<NavItem>, searchItem: NavItem): List<NavItem> =
        mainItems + searchItem

    fun resolveTargetTabIndex(dragFraction: Float, tabsCount: Int): Int {
        if (tabsCount <= 0) return -1
        return dragFraction.roundToInt().coerceIn(0, tabsCount - 1)
    }

    fun shouldShowFloatingNav(imeBottomPx: Int): Boolean = imeBottomPx <= 0
}

private val InactiveInkColor = Color(0xFFF4F7FF).copy(alpha = 0.90f)
private val ActiveInkColor = NetflixRed
// Red label text needs AA on dark: #E50914 is 4.23:1, #FF5252 is 5.94:1
private val ActiveLabelColor = Color(0xFFFF5252)
private val FloatingBarShape = RoundedCornerShape(GlassFloatingNavSpec.BarCornerRadiusDp.dp)
private val ActiveCapsuleShape = RoundedCornerShape(GlassFloatingNavSpec.ActivePillCornerRadiusDp.dp)

private val FallbackBarBrush = Brush.verticalGradient(
    0.0f to Color(0xFF1A202E).copy(alpha = 0.24f),
    0.5f to Color(0xFF10141F).copy(alpha = 0.30f),
    1.0f to Color(0xFF0A0D14).copy(alpha = 0.38f)
)

private val FallbackRimBrush = Brush.verticalGradient(
    0.0f to Color.White.copy(alpha = 0.65f),
    0.35f to Color(0xFFCDE5FF).copy(alpha = 0.22f),
    1.0f to Color.White.copy(alpha = 0.28f)
)

// ── Root Composable ─────────────────────────────────────────────────

/**
 * Authentic Apple iOS 26 Liquid Glass navigation bar matching Apple TV / Apple Music (`Tab(role: .search)`):
 * - Left floating rounded-capsule hosting primary tabs (`Home`, `Movies`, `Live TV`, `Offline`)
 *   with an interactive crystal magnifying selection droplet that swells & refracts tab glyphs.
 * - Right detached circular Liquid Glass Search orb (`10.dp` gap).
 * - Rendered with the kyant backdrop library (real lens refraction of the
 *   content behind the bar); software renderers get the Compose fallback.
 */
@Composable
fun GlassBottomNavigation(
    backdrop: Backdrop,
    mainItems: List<NavItem>,
    searchItem: NavItem,
    minimized: Boolean = false,
    onExpand: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val isNavVisible = GlassFloatingNavSpec.shouldShowFloatingNav(imeBottomPx)

    val hideProgress by animateFloatAsState(
        targetValue = if (isNavVisible) 0f else 1f,
        animationSpec = tween(durationMillis = GlassFloatingNavSpec.VisibilityAnimDurationMs),
        label = "nav_ime_visibility"
    )
    val slideOffsetPx = with(density) { 110.dp.toPx() } * hideProgress
    val contentAlpha = (1f - hideProgress).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = slideOffsetPx
                alpha = contentAlpha
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        val navModifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(
                start = GlassFloatingNavSpec.HorizontalInsetDp.dp,
                end = GlassFloatingNavSpec.HorizontalInsetDp.dp,
                bottom = (GlassFloatingNavSpec.BottomFloatPaddingDp - GlassFloatingNavSpec.DropletBleedDp).dp
            )

        // Software renderers (emulators, SwiftShader) cannot carry backdrop
        // refraction at frame rate; the Compose fallback keeps the same
        // material language at a fraction of the draw cost.
        if (!isSoftwareRenderer()) {
            IosLiquidGlassBar(
                backdrop = backdrop,
                mainItems = mainItems,
                searchItem = searchItem,
                minimized = minimized,
                onExpand = onExpand,
                modifier = navModifier
            )
        } else {
            ComposeFallbackGlassBar(
                backdrop = backdrop,
                mainItems = mainItems,
                searchItem = searchItem,
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(
                        start = GlassFloatingNavSpec.HorizontalInsetDp.dp,
                        end = GlassFloatingNavSpec.HorizontalInsetDp.dp,
                        bottom = GlassFloatingNavSpec.BottomFloatPaddingDp.dp
                    )
            )
        }
    }
}

/**
 * iOS 26 Liquid Glass tab bar on the kyant backdrop library
 * (github.com/Kyant0/AndroidLiquidGlass): floating capsule + detached
 * search orb, selection droplet with real lens refraction, press swell,
 * drag scrub. Metrics follow Apple's tab bar: 64dp bar, 50dp droplet,
 * full-radius pill.
 */
@Composable
private fun IosLiquidGlassBar(
    backdrop: Backdrop,
    mainItems: List<NavItem>,
    searchItem: NavItem,
    minimized: Boolean = false,
    onExpand: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val isDark = com.spytube.app.ui.theme.LocalSpyTubeColors.current.isDark

    val selectedMainIndex = mainItems.indexOfFirst { it.isSelected }
    val isSearchSelected = searchItem.isSelected

    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var isPressedInCapsule by remember { mutableStateOf(false) }
    var tabSwitchPulse by remember { mutableStateOf(false) }
    var initializedMainTab by remember { mutableStateOf(false) }

    LaunchedEffect(selectedMainIndex) {
        if (!initializedMainTab) {
            initializedMainTab = true
            return@LaunchedEffect
        }
        if (selectedMainIndex >= 0) {
            tabSwitchPulse = true
            delay(240)
            tabSwitchPulse = false
        }
    }

    var lastValidMainIndex by remember { mutableIntStateOf(if (selectedMainIndex >= 0) selectedMainIndex else 0) }
    if (selectedMainIndex >= 0) {
        lastValidMainIndex = selectedMainIndex
    }

    val reducedMotion = com.spytube.app.ui.theme.rememberReducedMotion()
    val animatedTabPosition by animateFloatAsState(
        targetValue = dragFraction ?: lastValidMainIndex.toFloat(),
        animationSpec = if (reducedMotion) {
            androidx.compose.animation.core.snap()
        } else {
            // Apple fluid spring: quick settle with a hint of overshoot.
            spring(dampingRatio = 0.75f, stiffness = 300f)
        },
        label = "ios_glass_droplet_pos"
    )

    var prevPosition by remember { mutableFloatStateOf(animatedTabPosition) }
    var velocity by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animatedTabPosition) {
        velocity = animatedTabPosition - prevPosition
        prevPosition = animatedTabPosition
    }

    val dropletActive by animateFloatAsState(
        targetValue = if (selectedMainIndex >= 0 || dragFraction != null || isPressedInCapsule) 1f else 0f,
        animationSpec = tween(220),
        label = "ios_glass_droplet_active"
    )
    val dropletPress by animateFloatAsState(
        targetValue = if (reducedMotion) 0f else if (dragFraction != null || isPressedInCapsule || tabSwitchPulse) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 420f),
        label = "ios_glass_droplet_press"
    )

    // Entrance: the bar rises and fades in like the iOS tab bar.
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val enterProgress by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = if (reducedMotion) {
            tween(150)
        } else {
            spring(dampingRatio = 0.8f, stiffness = 260f)
        },
        label = "ios_glass_enter"
    )

    // Minimize on scroll (iOS tabBarMinimizeBehavior): the capsule shrinks
    // to the selected tab; tapping it expands again.
    val minimizeProgress by animateFloatAsState(
        targetValue = if (minimized) 1f else 0f,
        animationSpec = if (reducedMotion) tween(150) else spring(dampingRatio = 0.8f, stiffness = 300f),
        label = "ios_glass_minimize"
    )
    val capsuleFraction = 1f - 0.78f * minimizeProgress

    val barFill = if (isDark) Color(0xFF101014).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.28f)
    val effectiveBarFill = if (android.os.Build.VERSION.SDK_INT < 31) {
        barFill.copy(alpha = (barFill.alpha + 0.35f).coerceAtMost(0.92f))
    } else {
        barFill
    }
    val dropletFill = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.05f)

    Row(
        modifier = modifier
            .height(GlassFloatingNavSpec.BarHeightDp.dp)
            .graphicsLayer {
                alpha = enterProgress.coerceIn(0f, 1f)
                translationY = (1f - enterProgress) * 24.dp.toPx()
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            contentAlignment = Alignment.CenterStart
        ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth(capsuleFraction)
                .fillMaxHeight()
                .then(
                    if (minimized) Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onExpand() } else Modifier
                )
                .shadow(
                    elevation = GlassFloatingNavSpec.ShadowElevationDp.dp,
                    shape = FloatingBarShape,
                    ambientColor = Color.Transparent,
                    spotColor = Color.Black.copy(alpha = 0.35f)
                )
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { FloatingBarShape },
                    effects = {
                        vibrancy()
                        blur(GlassFloatingNavSpec.BackdropBlurRadiusDp.dp.toPx())
                        lens(
                            refractionHeight = GlassFloatingNavSpec.LensHeightDp.dp.toPx(),
                            refractionAmount = GlassFloatingNavSpec.LensAmountDp.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = true
                        )
                    },
                    highlight = { Highlight.Default },
                    innerShadow = { InnerShadow.Default },
                    onDrawSurface = { drawRect(effectiveBarFill) }
                )
                .clip(FloatingBarShape)
                .pointerInput(mainItems) {
                    val count = mainItems.size
                    if (count <= 0) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val itemWidthPx = size.width.toFloat() / count
                            dragFraction = (offset.x / itemWidthPx).coerceIn(0f, (count - 1).toFloat())
                        },
                        onDragEnd = {
                            val finalFraction = dragFraction
                            dragFraction = null
                            isPressedInCapsule = false
                            if (finalFraction != null) {
                                val target = GlassFloatingNavSpec.resolveTargetTabIndex(finalFraction, count)
                                if (target in mainItems.indices) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    mainItems[target].onClick()
                                }
                            }
                        },
                        onDragCancel = {
                            dragFraction = null
                            isPressedInCapsule = false
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val itemWidthPx = size.width.toFloat() / count
                            val prev = dragFraction ?: lastValidMainIndex.toFloat()
                            val next = (prev + dragAmount / itemWidthPx).coerceIn(0f, (count - 1).toFloat())
                            if (prev.roundToInt() != next.roundToInt()) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            dragFraction = next
                        }
                    )
                }
        ) {
            val tabsCount = mainItems.size.coerceAtLeast(1)
            val tabWidth = maxWidth / tabsCount
            val dropletWidth = (tabWidth - 10.dp).coerceAtLeast(40.dp)
            val dropletX = tabWidth * animatedTabPosition + (tabWidth - dropletWidth) / 2
            val stretch = (abs(velocity) * 0.60f).coerceIn(0f, 0.24f)
            // Liquid morph: the droplet widens while travelling between
            // tabs and settles back on arrival.
            val transit = kotlin.math.sin((animatedTabPosition % 1f) * kotlin.math.PI).toFloat()
            val morphScaleX = 1f + transit * 0.16f

            // Selection droplet: clearer glass, stronger lens, swells on press.
            Box(
                modifier = Modifier
                    .offset(x = dropletX)
                    .align(Alignment.CenterStart)
                    .size(width = dropletWidth, height = GlassFloatingNavSpec.ActivePillHeightDp.dp)
                    .alpha(dropletActive)
                    .graphicsLayer {
                        scaleX = (1f + stretch) * morphScaleX * (1f + 0.05f * dropletPress)
                        scaleY = (1f + 0.10f * dropletPress) * (1f - transit * 0.05f)
                    }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { ActiveCapsuleShape },
                        effects = {
                            vibrancy()
                            blur(GlassFloatingNavSpec.ActiveDropletBlurRadiusDp.dp.toPx())
                            lens(
                                refractionHeight = 20.dp.toPx(),
                                refractionAmount = 36.dp.toPx() * (1f + 0.35f * dropletPress),
                                depthEffect = true,
                                chromaticAberration = true
                            )
                        },
                        highlight = { Highlight.Default },
                        onDrawSurface = { drawRect(dropletFill) }
                    )
                    .clip(ActiveCapsuleShape)
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = GlassFloatingNavSpec.InnerPaddingHorizontalDp.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                mainItems.forEach { item ->
                    FloatingGlassTabItem(
                        item = item,
                        templateMode = false,
                        onPressedChanged = { pressed -> isPressedInCapsule = pressed },
                        modifier = Modifier
                            .weight(1f)
                            .alpha(if (item.isSelected) 1f else 1f - minimizeProgress)
                    )
                }
            }
        }

        }
        Spacer(modifier = Modifier.width(GlassFloatingNavSpec.SearchOrbGapDp.dp))

        // Detached circular search orb, same glass as the capsule.
        val orbInteraction = remember { MutableInteractionSource() }
        val orbPressed by orbInteraction.collectIsPressedAsState()
        val orbScale by animateFloatAsState(
            targetValue = if (orbPressed) 0.94f else 1f,
            animationSpec = spring(dampingRatio = 0.6f, stiffness = 420f),
            label = "ios_glass_orb_scale"
        )
        Box(
            modifier = Modifier
                .size(GlassFloatingNavSpec.SearchOrbSizeDp.dp)
                .graphicsLayer { scaleX = orbScale; scaleY = orbScale }
                .shadow(
                    elevation = GlassFloatingNavSpec.ShadowElevationDp.dp,
                    shape = CircleShape,
                    ambientColor = Color.Transparent,
                    spotColor = Color.Black.copy(alpha = 0.35f)
                )
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(GlassFloatingNavSpec.BackdropBlurRadiusDp.dp.toPx())
                        lens(
                            refractionHeight = GlassFloatingNavSpec.LensHeightDp.dp.toPx(),
                            refractionAmount = GlassFloatingNavSpec.LensAmountDp.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = true
                        )
                    },
                    highlight = { Highlight.Default },
                    innerShadow = { InnerShadow.Default },
                    onDrawSurface = { drawRect(effectiveBarFill) }
                )
                .clip(CircleShape)
                .semantics(mergeDescendants = true) {}
                .focusRing(CircleShape)
                .selectable(
                    selected = searchItem.isSelected,
                    interactionSource = orbInteraction,
                    indication = null,
                    role = Role.Tab
                ) { searchItem.onClick() },
            contentAlignment = Alignment.Center
        ) {
            if (isSearchSelected) {
                var orbDropletIn by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { orbDropletIn = true }
                val orbDropletScale by animateFloatAsState(
                    targetValue = if (orbDropletIn) 1f else 0.8f,
                    animationSpec = spring(dampingRatio = 0.65f, stiffness = 380f),
                    label = "ios_glass_orb_droplet"
                )
                Box(
                    modifier = Modifier
                        .size(GlassFloatingNavSpec.ActivePillHeightDp.dp)
                        .graphicsLayer { scaleX = orbDropletScale; scaleY = orbDropletScale }
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { CircleShape },
                            effects = {
                                vibrancy()
                                blur(GlassFloatingNavSpec.ActiveDropletBlurRadiusDp.dp.toPx())
                                lens(
                                    refractionHeight = 20.dp.toPx(),
                                    refractionAmount = 36.dp.toPx(),
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            },
                            highlight = { Highlight.Default },
                            onDrawSurface = { drawRect(dropletFill) }
                        )
                        .clip(CircleShape)
                )
            }
            Icon(
                imageVector = searchItem.icon,
                contentDescription = searchItem.title,
                tint = if (searchItem.isSelected) ActiveInkColor else InactiveInkColor,
                modifier = Modifier.size(25.dp)
            )
        }
    }
}

@Composable
private fun ComposeFallbackGlassBar(
    backdrop: Backdrop,
    mainItems: List<NavItem>,
    searchItem: NavItem,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.height(GlassFloatingNavSpec.BarHeightDp.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .safeGlass(
                    backdrop = backdrop,
                    shape = FloatingBarShape,
                    material = GlassMaterial.Chrome,
                    surfaceBrush = FallbackBarBrush,
                    blurRadius = GlassFloatingNavSpec.BackdropBlurRadiusDp.dp,
                    lensHeight = GlassFloatingNavSpec.LensHeightDp.dp,
                    lensAmount = GlassFloatingNavSpec.LensAmountDp.dp
                )
                .clip(FloatingBarShape)
                .border(0.9.dp, FallbackRimBrush, FloatingBarShape)
                .padding(horizontal = GlassFloatingNavSpec.InnerPaddingHorizontalDp.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                mainItems.forEach { item ->
                    FloatingGlassTabItem(
                        item = item,
                        templateMode = false,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(GlassFloatingNavSpec.SearchOrbGapDp.dp))

        Box(
            modifier = Modifier
                .size(GlassFloatingNavSpec.SearchOrbSizeDp.dp)
                .safeGlass(
                    backdrop = backdrop,
                    shape = CircleShape,
                    material = GlassMaterial.Chrome,
                    surfaceBrush = FallbackBarBrush,
                    blurRadius = GlassFloatingNavSpec.BackdropBlurRadiusDp.dp,
                    lensHeight = GlassFloatingNavSpec.LensHeightDp.dp,
                    lensAmount = GlassFloatingNavSpec.LensAmountDp.dp
                )
                .clip(CircleShape)
                .border(0.9.dp, FallbackRimBrush, CircleShape)
                .semantics(mergeDescendants = true) {}
                .focusRing(CircleShape)
                .selectable(
                    selected = searchItem.isSelected,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Tab
                ) { searchItem.onClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = searchItem.icon,
                contentDescription = searchItem.title,
                tint = if (searchItem.isSelected) ActiveInkColor else InactiveInkColor,
                modifier = Modifier.size(25.dp)
            )
        }
    }
}

// ── Tab Item ────────────────────────────────────────────────────────

@Composable
private fun FloatingGlassTabItem(
    item: NavItem,
    templateMode: Boolean,
    modifier: Modifier = Modifier,
    onPressedChanged: (Boolean) -> Unit = {}
) {
    val density = LocalDensity.current.density
    val isSelected = item.isSelected
    var isPressed by remember { mutableStateOf(false) }

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = SpyTubeMotion.CardPressSpring,
        label = "nav_item_press_scale"
    )

    val labelColor by animateColorAsState(
        targetValue = if (templateMode) {
            Color.White
        } else if (isSelected) {
            ActiveLabelColor
        } else {
            InactiveInkColor
        },
        animationSpec = tween(180),
        label = "nav_item_label_color"
    )

    val tintColor by animateColorAsState(
        targetValue = if (templateMode) {
            Color.White
        } else if (isSelected) {
            ActiveInkColor
        } else {
            InactiveInkColor
        },
        animationSpec = tween(180),
        label = "nav_item_tint_color"
    )

    val (iconScale, yOffset) = rememberIconCalibration(item.title)

    // Selection pop: the newly selected symbol bounces like an SF Symbol.
    var popped by remember { mutableStateOf(false) }
    LaunchedEffect(isSelected) {
        if (isSelected) {
            popped = true
        }
    }
    val selectionPop by animateFloatAsState(
        targetValue = if (popped) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 500f),
        label = "nav_selection_pop"
    )
    val popScale = 1f + 0.14f * (1f - selectionPop) * if (isSelected) 1f else 0f

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxHeight()
            .pressableNavTarget(
                title = item.title,
                isSelected = isSelected,
                onPressChanged = { pressed ->
                    isPressed = pressed
                    onPressedChanged(pressed)
                },
                onClick = item.onClick
            )
            .graphicsLayer {
                if (!templateMode) {
                    scaleX = pressScale
                    scaleY = pressScale
                }
            }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxHeight()
        ) {
            Box(
                modifier = Modifier.size(22.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.title,
                    tint = tintColor,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = iconScale * popScale
                            scaleY = iconScale * popScale
                            translationY = yOffset * density
                        }
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = baseDensity.density,
                    fontScale = baseDensity.fontScale.coerceAtMost(1.3f)
                )
            ) {
                Text(
                    text = item.title,
                    style = TextStyle(
                        color = labelColor,
                        fontSize = 11.sp,
                        fontWeight = if (templateMode || isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        lineHeight = 14.sp,
                        shadow = if (templateMode) null else Shadow(
                            color = Color.Black.copy(alpha = 0.65f),
                            offset = Offset(0f, 1.5f),
                            blurRadius = 6f
                        )
                    ),
                    softWrap = false,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

// ── Shared Helpers ──────────────────────────────────────────────────

@Composable
private fun Modifier.pressableNavTarget(
    title: String,
    isSelected: Boolean,
    onPressChanged: (Boolean) -> Unit,
    onClick: () -> Unit
): Modifier {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    return this
        .semantics(mergeDescendants = true) {}
        .focusRing(SpyTubeRadius.pill)
        .pointerInput(Unit) {
            while (true) {
                awaitPointerEventScope {
                    awaitFirstDown(requireUnconsumed = false)
                    onPressChanged(true)
                    waitForUpOrCancellation()
                    onPressChanged(false)
                }
            }
        }
        .selectable(
            selected = isSelected,
            interactionSource = interactionSource,
            indication = null,
            role = Role.Tab
        ) {
            if (!isSelected) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onClick()
        }
}

private fun rememberIconCalibration(title: String): Pair<Float, Float> = when (title) {
    "Home" -> 1.0f to 0f
    "Movies" -> 1.05f to -0.3f
    "Live TV" -> 1.0f to -1.5f
    "Offline" -> 1.1f to -0.2f
    "Search" -> 1.02f to 0f
    else -> 1.0f to 0f
}
