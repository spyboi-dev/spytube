package com.spytube.app.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ── v1.6 Spacing Scale (4-pt Grid) ─────────────────────────────────────
object SpyTubeSpacing {
    val xxs: Dp = 2.dp
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
    val xxxl: Dp = 48.dp
    val MinTouchTarget: Dp = 48.dp

    // Bottom clearance so list tails clear the floating nav:
    // 64dp bar + 16dp float + 24dp breathing room (inset added by caller).
    val NavClearance: Dp = 104.dp
}

// ── v1.6 Shape Lock (Single Radius Scale) ──────────────────────────────
object SpyTubeRadius {
    val xs = RoundedCornerShape(6.dp)
    val sm = RoundedCornerShape(8.dp)
    val md = RoundedCornerShape(12.dp)
    val lg = RoundedCornerShape(16.dp)
    val xl = RoundedCornerShape(24.dp)
    val pill = CircleShape
}

// ── v1.6 Motion & Fluid Physics Tokens (Emil Kowalski + Apple WWDC) ────
object SpyTubeMotion {
    // Strong custom ease-out for entering/exiting UI (< 300ms)
    val EaseOutStrong = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    val EaseInOutStrong = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)
    val EaseDrawer = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

    const val DurationFast = 150
    const val DurationBase = 240
    const val DurationSheet = 320

    // Responsive card/button press spring (0.96x scale, controlled settle)
    val CardPressSpring = spring<Float>(
        dampingRatio = 0.75f,
        stiffness = 520f
    )

    // Critically damped default UI spring (no distracting overshoot)
    val CriticallyDampedSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 380f
    )

    // Sheet / mini-player momentum spring (velocity-preserving)
    val SheetMomentumSpring = spring<Float>(
        dampingRatio = 0.82f,
        stiffness = 340f
    )
}

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val scale = try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        } catch (_: Exception) {
            1f
        }
        scale == 0f
    }
}

fun TextStyle.tabularNums(): TextStyle = copy(fontFeatureSettings = "tnum")

// ── Core Palette ───────────────────────────────────────────────────────
val Black = Color(0xFF000000)
val NetflixRed = Color(0xFFE50914)
val NetflixDarkRed = Color(0xFFB20710)
val White = Color(0xFFFFFFFF)
val LightGray = Color(0xFFB3B3B3)
val DarkGray = Color(0xFF141414)

// Dark Glass Colors
val GlassSurface = Color(0x26FFFFFF)
val GlassSurfaceLight = Color(0x33FFFFFF)
val GlassBorder = Color(0x1AFFFFFF)
val GlassNavBg = Color(0xCC141414)

// ── Dark Color Scheme ──────────────────────────────────────────────────
private val DarkColorScheme = darkColorScheme(
    primary = NetflixRed,
    onPrimary = White,
    secondary = NetflixDarkRed,
    onSecondary = White,
    background = Color(0xFF050510),
    onBackground = Color(0xFFF0F0FF),
    surface = Color(0xFF141414),
    onSurface = Color(0xFFF0F0FF),
    surfaceVariant = Color(0xFF1A1A22),
    onSurfaceVariant = Color(0xFFA8A8C0),
    outline = Color(0x14FFFFFF)
)

// ── Light Color Scheme ─────────────────────────────────────────────────
private val LightColorScheme = lightColorScheme(
    primary = NetflixRed,
    onPrimary = White,
    secondary = NetflixDarkRed,
    onSecondary = White,
    background = Color(0xFFF5F5FA),
    onBackground = Color(0xFF1A1A2E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1A1A2E),
    surfaceVariant = Color(0xFFF0F0F8),
    onSurfaceVariant = Color(0xFF555566),
    outline = Color(0x18000000)
)

// ── Extended Colors (accessible via LocalSpyTubeColors) ────────────────
data class SpyTubeExtendedColors(
    val isDark: Boolean,
    val bgGradient: Brush,
    val cardBg: Color,
    val cardBgAlt: Color,
    val cardBorder: Color,
    val glassSurface: Color,
    val glassBorder: Color,
    val accentRed: Color,
    val accentRedText: Color,
    val accentRedGlow: Color,
    val accentBlue: Color,
    val accentCyan: Color,
    val accentGreen: Color,
    val accentGold: Color,
    val accentAmber: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val heroBannerGradientEnd: Color,
    val linkBlue: Color,
    val linkBlueDim: Color
)

val DarkExtendedColors = SpyTubeExtendedColors(
    isDark = true,
    bgGradient = Brush.verticalGradient(listOf(Color(0xFF050510), Color(0xFF07070E), Color(0xFF050510))),
    cardBg = Color(0xFF141414),
    cardBgAlt = Color(0xFF1A1A1F),
    cardBorder = Color(0x14FFFFFF),   // 8% crisp OLED card separation hairline
    glassSurface = Color(0xB814141A), // 72% obsidian tint for WCAG AAA readability
    glassBorder = Color(0x14FFFFFF),
    accentRed = NetflixRed,           // Locked single brand accent (#E50914)
    accentRedText = Color(0xFFFF5252), // Red for text on dark: 5.94:1 on #101016 (AA); #E50914 is 4.23:1
    accentRedGlow = NetflixRed.copy(alpha = 0.35f),
    accentBlue = NetflixRed,
    accentCyan = NetflixRed,
    accentGreen = Color(0xFF46D369),  // Semantic live / completed indicator
    accentGold = Color(0xFFFFD700),   // Semantic star rating gold
    accentAmber = Color(0xFFFFB74D),  // Semantic paused / warning indicator
    onAccent = Color.White,           // Content on accentRed fills (4.79:1)
    textPrimary = Color(0xFFF0F0FF),  // 17.85:1 on #050510, 16.23:1 on #141414 (WCAG AAA)
    textSecondary = Color(0xFFD0D0E0),// 11.90:1 on #141414 (WCAG AAA)
    textMuted = Color(0xFFA8A8C0),    // 7.92:1 on #141414 (WCAG AAA >= 7.0:1)
    heroBannerGradientEnd = Color(0xFF050510), // Matches root #050510 seamlessly
    linkBlue = NetflixRed,            // Locked single brand accent (Anti-Slop Law #2)
    linkBlueDim = NetflixDarkRed
)

val LightExtendedColors = SpyTubeExtendedColors(
    isDark = false,
    bgGradient = Brush.verticalGradient(listOf(Color(0xFFF8F8FE), Color(0xFFF0F0F8), Color(0xFFEBEBF5))),
    cardBg = Color(0xFFFFFFFF),
    cardBgAlt = Color(0xFFF8F8FC),
    cardBorder = Color(0x14000000),
    glassSurface = Color(0xFFF0F0F8),
    glassBorder = Color(0x15000000),
    accentRed = Color(0xFFE50914),
    accentRedText = Color(0xFFC62828),
    accentRedGlow = Color(0x20E50914),
    accentBlue = Color(0xFFE50914),
    accentCyan = Color(0xFFE50914),
    accentGreen = Color(0xFF00C853),
    accentGold = Color(0xFFD99B00),
    accentAmber = Color(0xFFE67E22),
    onAccent = Color.White,
    textPrimary = Color(0xFF1A1A2E),
    textSecondary = Color(0xFF3E3E50),
    textMuted = Color(0xFF555568),
    heroBannerGradientEnd = Color(0xFFF8F8FE),
    linkBlue = Color(0xFFE50914),
    linkBlueDim = Color(0xFFB20710)
)

// Single family by decision: poster artwork carries display weight in a
// catalog UI, and one platform face keeps small-size legibility uniform.
// Hierarchy comes from weight, size, and tracking tokens below.
// iOS hierarchy at Android sizes: same ranking and tracking as HIG, sized
// for Android densities and the full range of screen widths.
val SpyTubeTypography = Typography(
    displayLarge = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp, letterSpacing = (-0.6).sp),
    headlineLarge = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 31.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp, letterSpacing = (-0.2).sp),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 21.sp, letterSpacing = (-0.1).sp),
    bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp, letterSpacing = (-0.1).sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, lineHeight = 13.sp, letterSpacing = 0.1.sp)
)

// Responsive buckets by window width: compact phones, large phones and
// foldables, tablets. Layout sizes key off these, never one fixed size.
enum class SpyTubeWindowClass { Compact, Medium, Expanded }

@Composable
fun rememberWindowClass(): SpyTubeWindowClass {
    val widthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    return when {
        widthDp < 600 -> SpyTubeWindowClass.Compact
        widthDp < 840 -> SpyTubeWindowClass.Medium
        else -> SpyTubeWindowClass.Expanded
    }
}

@Composable
fun posterCardWidth(): androidx.compose.ui.unit.Dp = when (rememberWindowClass()) {
    SpyTubeWindowClass.Compact -> 116.dp
    SpyTubeWindowClass.Medium -> 132.dp
    SpyTubeWindowClass.Expanded -> 152.dp
}

val LocalSpyTubeColors = staticCompositionLocalOf { DarkExtendedColors }
val ColorScheme = DarkColorScheme

@Composable
fun SpyTubeTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalSpyTubeColors provides extendedColors) {
        androidx.compose.material3.MaterialTheme(
            colorScheme = colorScheme,
            typography = SpyTubeTypography,
            content = content
        )
    }
}

// ── Shared UI Utilities ──────────────────────────────────────────────────

/**
 * Fluid 0.96x spring press feedback with frame-synced haptic tick and Reduced Motion support.
 * GPU-accelerated via graphicsLayer (transform only, zero layout/shadow invalidation).
 */
fun Modifier.pressableScale(
    interactionSource: InteractionSource,
    targetScale: Float = 0.96f,
    enableHaptics: Boolean = true
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = rememberReducedMotion()
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(isPressed) {
        if (isPressed && enableHaptics) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reducedMotion) targetScale else 1f,
        animationSpec = if (reducedMotion) tween(SpyTubeMotion.DurationFast) else SpyTubeMotion.CardPressSpring,
        label = "pressScale"
    )

    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Visible keyboard / D-pad / switch focus ring for controls whose ripple is
 * suppressed (indication = null). Draws a 2dp accent border only while focused.
 */
fun Modifier.focusRing(shape: Shape = SpyTubeRadius.md): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val colors = LocalSpyTubeColors.current
    this
        .onFocusChanged { focused = it.isFocused }
        .then(
            if (focused) Modifier.border(2.dp, colors.accentRedText, shape)
            else Modifier
        )
}

fun Modifier.frostedGlass(shape: Shape) = composed {
    this
        .clip(shape)
        .background(Color(0xFF14141A).copy(alpha = 0.78f))
        .border(
            0.5.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.04f))
            ),
            shape
        )
}
