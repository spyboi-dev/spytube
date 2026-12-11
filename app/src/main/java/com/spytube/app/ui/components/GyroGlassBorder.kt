package com.spytube.app.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spytube.app.ui.theme.rememberReducedMotion
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

// ─── Shared gyro angle via CompositionLocal ──────────────────────────

/**
 * Shared gyro angle as State — provide once at root (MainActivity).
 * Readers must read .value inside a draw/layout lambda so tilt updates
 * invalidate draw only, never recompose the readers.
 */
val LocalGyroAngle = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(-45f) }

internal fun unwrapShortestAngleDelta(currentUnwrappedDeg: Float, measuredDeg: Float): Float {
    var delta = (measuredDeg - currentUnwrappedDeg) % 360f
    if (delta > 180f) delta -= 360f
    if (delta < -180f) delta += 360f
    return delta
}

@Composable
fun rememberGyroAngle(): State<Float> {
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion()
    var unwrappedAngle by remember { mutableFloatStateOf(-45f) } // Studio top-left 135° light default

    DisposableEffect(context, reducedMotion) {
        if (reducedMotion) return@DisposableEffect onDispose {}

        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val x = event.values[0]
                val y = event.values[1]
                // Ignore flat-table sensor noise when lateral tilt magnitude is near zero
                if (x * x + y * y < 0.35f) return
                val measured = Math.toDegrees(atan2(y.toDouble(), x.toDouble())).toFloat()
                // Shortest-path angular delta prevents +180° <-> -180° full-circle spin glitch
                val delta = unwrapShortestAngleDelta(unwrappedAngle, measured)
                if (abs(delta) >= 1.5f) {
                    unwrappedAngle += delta
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        accelerometer?.let {
            sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI)
        }

        onDispose {
            sensorManager.unregisterListener(listener)
        }
    }

    val stillAngle = remember { mutableFloatStateOf(-45f) }
    if (reducedMotion) return stillAngle

    return animateFloatAsState(
        targetValue = unwrappedAngle,
        animationSpec = tween(durationMillis = 150),
        label = "gyroAngle"
    )
}

// ─── Shader-level refractive edge ────────────────────────────────────


@Composable
fun Modifier.refractiveEdge(
    cornerRadius: Dp = 12.dp,
    isCircle: Boolean = false,
    strokeWidth: Dp = 1.dp,
    peakAlpha: Float = 0.55f,
    baseAlpha: Float = 0.04f
): Modifier {
    val angleState = LocalGyroAngle.current

    return this.drawWithContent {
        drawContent()
        // Deferred read: tilt changes redraw the edge without recomposing
        val angle = angleState.value

        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val rad = Math.toRadians(angle.toDouble())

        // Specular highlight point based on gyro tilt
        val highlightX = cx + cos(rad).toFloat() * cx * 0.8f
        val highlightY = cy + sin(rad).toFloat() * cy * 0.8f

        val edgeBrush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = peakAlpha),
                Color.White.copy(alpha = peakAlpha * 0.6f),
                Color.White.copy(alpha = baseAlpha),
                Color.White.copy(alpha = baseAlpha * 0.5f)
            ),
            center = Offset(highlightX, highlightY),
            radius = maxOf(w, h) * 0.9f
        )

        val sw = strokeWidth.toPx()

        if (isCircle) {
            drawOval(
                brush = edgeBrush,
                topLeft = Offset(sw / 2, sw / 2),
                size = Size(w - sw, h - sw),
                style = Stroke(width = sw)
            )
        } else {
            val cr = cornerRadius.toPx()
            drawRoundRect(
                brush = edgeBrush,
                topLeft = Offset(sw / 2, sw / 2),
                size = Size(w - sw, h - sw),
                cornerRadius = CornerRadius(cr, cr),
                style = Stroke(width = sw)
            )
        }
    }
}
