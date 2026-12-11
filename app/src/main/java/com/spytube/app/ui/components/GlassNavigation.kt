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

private class GlassViewHolder {
    var view: AppleLiquidGlassSurfaceView? = null
}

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
 * - Uses [AppleLiquidGlassSurfaceView] (OpenGL ES 2.0 real-time optical refraction + dispersion
 *   + Dual-Kawase blur + gyro-reactive Fresnel catchlights) when [LocalBackdropTargetView] is bound,
 *   functioning cleanly across API 24–36 (including Android 12 API 31).
 */
@Composable
fun GlassBottomNavigation(
    backdrop: Backdrop,
    mainItems: List<NavItem>,
    searchItem: NavItem,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val backdropTargetView = LocalBackdropTargetView.current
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

        // Software renderers (emulators, SwiftShader) cannot carry the GL glass
        // capture at frame rate; the Compose fallback keeps the same material
        // language at a fraction of the draw cost.
        val useGlGlass = backdropTargetView != null && !isSoftwareRenderer()
        if (useGlGlass) {
            AppleLiquidGlassBar(
                targetView = backdropTargetView,
                mainItems = mainItems,
                searchItem = searchItem,
                isHidden = hideProgress >= 0.99f,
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

@Composable
private fun AppleLiquidGlassBar(
    targetView: View,
    mainItems: List<NavItem>,
    searchItem: NavItem,
    isHidden: Boolean,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val gyroAngleState = LocalGyroAngle.current

    val bleedDp = GlassFloatingNavSpec.DropletBleedDp.dp
    val totalHeightDp = (GlassFloatingNavSpec.BarHeightDp + GlassFloatingNavSpec.DropletBleedDp * 2).dp
    val barHeightPx = with(density) { GlassFloatingNavSpec.BarHeightDp.dp.toPx() }
    val orbDiameterPx = with(density) { GlassFloatingNavSpec.SearchOrbSizeDp.dp.toPx() }
    val gapPx = with(density) { GlassFloatingNavSpec.SearchOrbGapDp.dp.toPx() }
    val cornerRadiusPx = with(density) { GlassFloatingNavSpec.BarCornerRadiusDp.dp.toPx() }
    val innerPadPx = with(density) { GlassFloatingNavSpec.InnerPaddingHorizontalDp.dp.toPx() }
    val refractionHeightPx = with(density) { GlassFloatingNavSpec.LensHeightDp.dp.toPx() }
    val refractionAmountPx = with(density) { GlassFloatingNavSpec.LensAmountDp.dp.toPx() }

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

    // Reduced motion: the droplet settles without liquid morphing.
    val reducedMotion = com.spytube.app.ui.theme.rememberReducedMotion()
    val animatedTabPosition by animateFloatAsState(
        targetValue = dragFraction ?: lastValidMainIndex.toFloat(),
        animationSpec = if (reducedMotion) {
            androidx.compose.animation.core.snap()
        } else {
            spring(dampingRatio = 0.68f, stiffness = 360f)
        },
        label = "apple_glass_droplet_pos"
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
        label = "apple_glass_droplet_active"
    )
    val dropletPress by animateFloatAsState(
        targetValue = if (reducedMotion) 0f else if (dragFraction != null || isPressedInCapsule || tabSwitchPulse) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 420f),
        label = "apple_glass_droplet_press"
    )
    val searchActive by animateFloatAsState(
        targetValue = if (isSearchSelected) 1f else 0f,
        animationSpec = tween(220),
        label = "apple_glass_search_active"
    )

    // Light vector biased toward top-left overhead key light while gently tracking gyro tilt
    val keyLightAngleDeg by remember {
        derivedStateOf {
            val tiltRad = Math.toRadians(gyroAngleState.value.toDouble())
            (-102.0 + cos(tiltRad) * 26.0 + sin(tiltRad) * 10.0).toFloat()
        }
    }

    var rowSize by remember { mutableStateOf(IntSize.Zero) }
    val glassViewHolder = remember { GlassViewHolder() }
    var tabsBitmapUploaded by remember { mutableStateOf(false) }
    val overlayGraphicsLayer = rememberGraphicsLayer()
    var overlayCaptureVersion by remember { mutableIntStateOf(0) }
    val sizeScope = rememberCoroutineScope()
    var sizeChangeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    LaunchedEffect(selectedMainIndex, isSearchSelected) {
        overlayCaptureVersion++
    }

    // Capture crisp white template of all icons + labels once per layout resize; GL handles ink tint + refraction cleanly
    LaunchedEffect(rowSize, mainItems.size, overlayCaptureVersion) {
        if (rowSize.width <= 0 || rowSize.height <= 0) return@LaunchedEffect
        withFrameNanos { }
        val targetViewSurface = glassViewHolder.view ?: return@LaunchedEffect
        runCatching {
            val bmp = overlayGraphicsLayer.toImageBitmap().asAndroidBitmap()
            if (bmp.width > 0 && bmp.height > 0) {
                targetViewSurface.updateOverlayBitmap(bmp)
                tabsBitmapUploaded = true
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            glassViewHolder.view?.release()
            glassViewHolder.view = null
        }
    }

    val capsuleWidthPx = (rowSize.width.toFloat() - orbDiameterPx - gapPx).coerceAtLeast(barHeightPx)
    val tabsCount = mainItems.size.coerceAtLeast(1)
    val tabWidthPx = ((capsuleWidthPx - innerPadPx * 2f) / tabsCount).coerceAtLeast(1f)
    val dropletCenterX = innerPadPx + (animatedTabPosition + 0.5f) * tabWidthPx

    val idleHalfW = tabWidthPx * 0.47f
    val dragVelocityStretch = (abs(velocity) * 0.60f).coerceIn(0f, 0.24f)
    val dropletHalfW = idleHalfW * (1f + 0.08f * dropletPress + dragVelocityStretch)
    val dropletHalfH = with(density) {
        val restHalf = GlassFloatingNavSpec.ActivePillHeightDp.dp.toPx() * 0.5f
        val swellHalf = (GlassFloatingNavSpec.BarHeightDp * 0.5f + GlassFloatingNavSpec.DropletBleedDp * 0.72f).dp.toPx()
        (restHalf + (swellHalf - restHalf) * dropletPress) / (1f + dragVelocityStretch * 0.22f)
    }

    val currentParams = LiquidNavShaderParams(
        barHeightPx = barHeightPx,
        orbDiameterPx = orbDiameterPx,
        gapPx = gapPx,
        cornerRadiusPx = cornerRadiusPx,
        refractionHeightPx = refractionHeightPx,
        refractionAmountPx = refractionAmountPx,
        dispersion = GlassFloatingNavSpec.ChromaticDispersion,
        lightAngleDeg = keyLightAngleDeg,
        dropletCenterX = dropletCenterX,
        dropletHalfW = dropletHalfW,
        dropletHalfH = dropletHalfH,
        dropletActive = dropletActive,
        dropletPress = dropletPress,
        searchSelected = searchActive
    )

    Box(
        modifier = modifier
            .height(totalHeightDp)
            .onSizeChanged { newSize ->
                if (newSize != rowSize) {
                    sizeChangeJob?.cancel()
                    sizeChangeJob = sizeScope.launch {
                        withFrameNanos { }
                        if (newSize != rowSize) {
                            rowSize = newSize
                            tabsBitmapUploaded = false
                            overlayCaptureVersion++
                        }
                    }
                }
            }
            .drawBehind {
                // Multi-ring soft ambient contact shadow (no hard circle/capsule step lines)
                val capW = (size.width - orbDiameterPx - gapPx).coerceAtLeast(barHeightPx)
                val barTop = bleedDp.toPx()
                val baseDrop = 3.dp.toPx()
                val orbBaseCenter = Offset(size.width - orbDiameterPx * 0.5f, size.height * 0.5f + baseDrop)
                val spreads = floatArrayOf(8f, 5f, 3f, 1.5f)
                val alphas = floatArrayOf(0.055f, 0.075f, 0.095f, 0.11f)
                for (i in spreads.indices) {
                    val s = spreads[i].dp.toPx()
                    val a = alphas[i]
                    drawRoundRect(
                        color = Color.Black.copy(alpha = a),
                        topLeft = Offset(-s * 0.5f, barTop + baseDrop - s * 0.25f),
                        size = Size(capW + s, barHeightPx + s),
                        cornerRadius = CornerRadius(cornerRadiusPx + s * 0.5f, cornerRadiusPx + s * 0.5f)
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = a),
                        radius = orbDiameterPx * 0.5f + s * 0.5f,
                        center = orbBaseCenter.copy(y = orbBaseCenter.y + s * 0.25f)
                    )
                }
            }
    ) {
        // 1. Live GPU OpenGL ES 2.0 Liquid Glass Surface (Dual-SDF + Chromatic Dispersion + Sliding Droplet)
        AndroidView(
            factory = { ctx ->
                AppleLiquidGlassSurfaceView(ctx).apply {
                    glassViewHolder.view = this
                    setTargetView(targetView)
                    updateParams(currentParams)
                }
            },
            update = { view ->
                glassViewHolder.view = view
                view.setTargetView(targetView)
                view.setRenderingPaused(isHidden)
                view.visibility = if (isHidden) View.INVISIBLE else View.VISIBLE
                view.updateParams(currentParams)
            },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Interactive Hit-Test + Semantics + Glyph Template Capture Row (aligned 1:1 with GL Surface)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    overlayGraphicsLayer.record {
                        this@drawWithContent.drawContent()
                    }
                    // Render glyphs directly on screen ONLY on frame 0 before the GL shader uploads the template
                    if (!tabsBitmapUploaded) {
                        drawLayer(overlayGraphicsLayer)
                    }
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Floating Capsule Hit & Scrub Container
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(totalHeightDp)
                    .padding(vertical = bleedDp, horizontal = GlassFloatingNavSpec.InnerPaddingHorizontalDp.dp)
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
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    mainItems.forEach { item ->
                        FloatingGlassTabItem(
                            item = item,
                            templateMode = true,
                            onPressedChanged = { pressed -> isPressedInCapsule = pressed },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(GlassFloatingNavSpec.SearchOrbGapDp.dp))

            // Right Detached Circular Search Orb Hit Target
            Box(
                modifier = Modifier
                    .size(width = GlassFloatingNavSpec.SearchOrbSizeDp.dp, height = totalHeightDp)
                    .semantics(mergeDescendants = true) {}
                    .focusRing(CircleShape)
                    .clip(CircleShape)
                    .selectable(
                        selected = searchItem.isSelected,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab
                    ) {
                        if (!searchItem.isSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        searchItem.onClick()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = searchItem.icon,
                    contentDescription = searchItem.title,
                    tint = Color.White,
                    modifier = Modifier.size(25.dp)
                )
            }
        }
    }
}

// ── Fallback Compose Glass Bar (Used cleanly in Previews / Isolated Composition) ──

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
                            scaleX = iconScale
                            scaleY = iconScale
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

/**
 * Mounts [backdropTargetView] as Child 0 (full bleed) and [navOverlayView] as sibling Child 1
 * (bottom-aligned overlay) inside a non-clipping [FrameLayout], broadcasting unconsumed window &
 * IME insets to every child so sibling backdrop capture stays free of self-capture feedback.
 */
fun buildLiquidGlassOverlayHost(
    context: android.content.Context,
    backdropTargetView: View,
    navOverlayView: View
): FrameLayout {
    val root = FrameLayout(context).apply {
        clipChildren = false
        clipToPadding = false
    }
    (backdropTargetView.parent as? ViewGroup)?.removeView(backdropTargetView)
    (navOverlayView.parent as? ViewGroup)?.removeView(navOverlayView)

    root.addView(
        backdropTargetView,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    )
    root.addView(
        navOverlayView,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        )
    )

    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        for (i in 0 until root.childCount) {
            ViewCompat.dispatchApplyWindowInsets(
                root.getChildAt(i),
                WindowInsetsCompat.Builder(insets).build()
            )
        }
        insets
    }
    return root
}
