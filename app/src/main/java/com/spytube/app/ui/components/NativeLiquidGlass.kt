package com.spytube.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.wiisoft.liquidglass.LiquidGlassConfig
import com.wiisoft.liquidglass.LiquidGlassView

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * True Apple Liquid Glass native component ported from cn.com.wiisoft.glass.
 * - On Android 12 (API < 33): FallbackPipelineTexture (OpenGL ES 2.0 dual Kawase blur + liquid refraction)
 * - On Android 13+ (API >= 33): AGSLPipeline (RenderEffect chain with RuntimeShader)
 */
@Composable
fun NativeLiquidGlass(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 29.dp,
    refractionHeight: Dp = 20.dp,
    refractionAmount: Dp = 60.dp,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val cornerRadiusPx = with(density) { cornerRadius.toPx() }
    val refractionHeightPx = with(density) { refractionHeight.toPx() }
    val refractionAmountPx = with(density) { refractionAmount.toPx() }

    Box(modifier = modifier) {
        AndroidView(
            factory = { ctx ->
                LiquidGlassView(ctx).apply {
                    val act = ctx.findActivity()
                    val targetView = act?.findViewById<View>(android.R.id.content) ?: this
                    val cfg = LiquidGlassConfig(ctx).apply {
                        setCORNER_RADIUS_PX(cornerRadiusPx)
                        setREFRACTION_HEIGHT_PX(refractionHeightPx)
                        setREFRACTION_AMOUNT_PX(refractionAmountPx)
                        setSIGMA(if (Build.VERSION.SDK_INT < 33) 4.9f else 0.1f)
                        setECCENTRIC_FACTOR(1.0f)
                        setCONTRAST(0.10f)
                        setWHITE_POINT(0.05f)
                        setCHROMA_MULTIPLIER(1.0f)
                        setPIXEL_COPY(true)
                        setPC_CAPTURE_INTERVAL_MS(16)
                    }
                    init(cfg, targetView)
                }
            },
            update = { glassView ->
                val cfg = glassView.config
                if (cfg != null) {
                    cfg.setCORNER_RADIUS_PX(cornerRadiusPx)
                    cfg.setREFRACTION_HEIGHT_PX(refractionHeightPx)
                    cfg.setREFRACTION_AMOUNT_PX(refractionAmountPx)
                    glassView.invalidate()
                }
            },
            modifier = Modifier.matchParentSize()
        )

        content()
    }
}
