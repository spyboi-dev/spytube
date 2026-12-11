package com.spytube.app.ui.components

import android.os.Build
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
    val blurRadius: Dp,
    val lensHeight: Dp,
    val lensAmount: Dp,
    val useVibrancy: Boolean,
    val useChromaticAberration: Boolean,
    val useSpherical: Boolean,
    val useHighlight: Boolean,
    val useInnerShadow: Boolean
) {
    Thin(
        surfaceColor = Color(0xFF141418).copy(alpha = 0.40f),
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
    surfaceColor: Color = material.surfaceColor,
    surfaceBrush: Brush? = null,
    blurRadius: Dp = material.blurRadius,
    lensHeight: Dp = material.lensHeight,
    lensAmount: Dp = material.lensAmount,
    highlight: (() -> Highlight?)? = null,
    innerShadow: (() -> InnerShadow?)? = null,
    convexScale: Float = 1f,
    parallaxOffset: Offset = Offset.Zero,
    drawSurface: (DrawScope.() -> Unit)? = null,
    onDrawSurface: () -> Unit = {}
): Modifier {
    val defaultHighlight = if (material.useHighlight) Highlight.Default else null
    val defaultInnerShadow = if (material.useInnerShadow) InnerShadow.Default else null
    val hasOpticalTransform = convexScale != 1f || parallaxOffset != Offset.Zero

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
                lens(
                    refractionHeight = lensHeight.toPx(),
                    refractionAmount = lensAmount.toPx(),
                    depthEffect = material.useSpherical,
                    chromaticAberration = material.useChromaticAberration
                )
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
                    drawRect(surfaceColor)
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
