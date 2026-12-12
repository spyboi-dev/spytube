package com.spytube.app.ui.components

import android.os.Build
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.spytube.app.ui.theme.SpyTubeRadius

enum class GlassMaterial(
    val surfaceColor: Color,
    val lightSurfaceColor: Color,
    val blurRadius: Dp,
    val lensHeight: Dp,
    val lensAmount: Dp,
    val useVibrancy: Boolean,
    val useChromaticAberration: Boolean,
    val useSpherical: Boolean,
    val useHighlight: Boolean,
    val useInnerShadow: Boolean
) {
    // Clear variant: controls over photos and video (Apple HIG, Materials).
    Clear(
        surfaceColor = Color(0xFF0A0A0E).copy(alpha = 0.28f),
        lightSurfaceColor = Color(0xFFFFFFFF).copy(alpha = 0.32f),
        blurRadius = 12.dp,
        lensHeight = 20.dp,
        lensAmount = 36.dp,
        useVibrancy = true,
        useChromaticAberration = true,
        useSpherical = true,
        useHighlight = true,
        useInnerShadow = false
    ),
    Thin(
        surfaceColor = Color(0xFF141418).copy(alpha = 0.40f),
        lightSurfaceColor = Color(0xFFFFFFFF).copy(alpha = 0.45f),
        blurRadius = 16.dp,
        lensHeight = 16.dp,
        lensAmount = 24.dp,
        useVibrancy = true,
        useChromaticAberration = true,
        useSpherical = true,
        useHighlight = true,
        useInnerShadow = false
    ),
    Chrome(
        surfaceColor = Color(0xFF0A0A0A).copy(alpha = 0.55f),
        lightSurfaceColor = Color(0xFFFFFFFF).copy(alpha = 0.62f),
        blurRadius = 24.dp,
        lensHeight = 24.dp,
        lensAmount = 48.dp,
        useVibrancy = true,
        useChromaticAberration = true,
        useSpherical = true,
        useHighlight = true,
        useInnerShadow = true
    ),
    Sheet(
        surfaceColor = Color(0xFF0F0F12).copy(alpha = 0.65f),
        lightSurfaceColor = Color(0xFFFFFFFF).copy(alpha = 0.72f),
        blurRadius = 24.dp,
        lensHeight = 24.dp,
        lensAmount = 48.dp,
        useVibrancy = true,
        useChromaticAberration = true,
        useSpherical = true,
        useHighlight = true,
        useInnerShadow = true
    )
}

@Composable
fun Modifier.safeGlass(
    backdrop: Backdrop,
    shape: Shape = SpyTubeRadius.lg,
    width: Dp? = null,
    height: Dp? = null,
    material: GlassMaterial = GlassMaterial.Chrome,
    surfaceColor: Color? = null,
    surfaceBrush: Brush? = null,
    blurRadius: Dp = material.blurRadius,
    lensHeight: Dp = material.lensHeight,
    lensAmount: Dp = material.lensAmount,
    highlight: (() -> Highlight?)? = null,
    innerShadow: (() -> InnerShadow?)? = null,
    convexScale: Float = 1f,
    parallaxOffset: Offset = Offset.Zero,
    pressed: Boolean = false,
    drawSurface: (DrawScope.() -> Unit)? = null,
    onDrawSurface: () -> Unit = {}
): Modifier {
    val defaultHighlight = if (material.useHighlight) Highlight.Default else null
    val defaultInnerShadow = if (material.useInnerShadow) InnerShadow.Default else null
    val hasOpticalTransform = convexScale != 1f || parallaxOffset != Offset.Zero
    val isDark = com.spytube.app.ui.theme.LocalSpyTubeColors.current.isDark
    val resolvedSurface = surfaceColor ?: if (isDark) material.surfaceColor else material.lightSurfaceColor
    // Below API 31 the backdrop cannot blur; raise fill opacity so labels stay legible.
    val effectiveSurface = if (Build.VERSION.SDK_INT < 31) {
        resolvedSurface.copy(alpha = (resolvedSurface.alpha + 0.35f).coerceAtMost(0.92f))
    } else {
        resolvedSurface
    }
    // Interactive glass: refraction strengthens under touch (Apple glass .interactive()).
    val pressBoost by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 1.35f else 1f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.62f,
            stiffness = 380f
        ),
        label = "glassPressBoost"
    )

    return this
        .then(if (width != null) Modifier.width(width) else Modifier)
        .then(if (height != null) Modifier.height(height) else Modifier)
        .drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                // Optical blur + vibrancy (API 31+) and spherical chromatic lens (API 33+)
                if (material.useVibrancy) {
                    vibrancy()
                }
                blur(blurRadius.toPx())
                // kyant lens supports only rounded/corner shapes; a square
                // edge (inline nav bar) throws, so it gets blur only.
                if (shape is androidx.compose.foundation.shape.CornerBasedShape ||
                    shape is androidx.compose.foundation.shape.RoundedCornerShape
                ) {
                    lens(
                        refractionHeight = lensHeight.toPx(),
                        refractionAmount = lensAmount.toPx() * pressBoost,
                        depthEffect = material.useSpherical,
                        chromaticAberration = material.useChromaticAberration
                    )
                }
            },
            highlight = { highlight?.invoke() ?: defaultHighlight },
            innerShadow = { innerShadow?.invoke() ?: defaultInnerShadow },
            onDrawBackdrop = if (hasOpticalTransform) {
                { drawBackdropLayer ->
                    withTransform({
                        if (parallaxOffset != Offset.Zero) {
                            translate(left = parallaxOffset.x, top = parallaxOffset.y)
                        }
                        if (convexScale != 1f) {
                            scale(scaleX = convexScale, scaleY = convexScale, pivot = center)
                        }
                    }) {
                        drawBackdropLayer()
                    }
                }
            } else {
                { drawBackdropLayer -> drawBackdropLayer() }
            },
            onDrawSurface = {
                if (surfaceBrush != null) {
                    drawRect(brush = surfaceBrush)
                } else {
                    drawRect(effectiveSurface)
                }
                drawSurface?.invoke(this)
                onDrawSurface()
            }
        )
}

@Composable
fun Modifier.safeLayerBackdrop(backdrop: LayerBackdrop): Modifier {
    return this.layerBackdrop(backdrop)
}
