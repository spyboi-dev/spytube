package com.spytube.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.spytube.app.models.MediaItem
import com.spytube.app.ui.components.GlassFloatingNavSpec
import com.spytube.app.ui.components.projectMomentum
import com.spytube.app.ui.components.rubberBand
import com.spytube.app.ui.components.unwrapShortestAngleDelta
import com.spytube.app.ui.theme.DarkExtendedColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow

/**
 * Deterministic (no network) validator for the v1.6 design system:
 * WCAG 2.1 contrast, gyro angle unwrapping, momentum physics and break-ui data fallbacks.
 */
class UiDesignSystemV16Test {

    private val rootBg = Color(0xFF050510)
    private val cardBg = Color(0xFF141414)

    private fun channel(v: Int): Double {
        val c = v / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Double {
        val argb = color.toArgb()
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
    }

    private fun contrast(fg: Color, bg: Color): Double {
        val l1 = luminance(fg)
        val l2 = luminance(bg)
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    // ── WCAG 2.1 contrast ────────────────────────────────────────────────

    @Test
    fun textPrimary_meetsAAA_onBothSurfaces() {
        val c = DarkExtendedColors
        assertTrue(contrast(c.textPrimary, rootBg) >= 15.0)
        assertTrue(contrast(c.textPrimary, cardBg) >= 15.0)
    }

    @Test
    fun textSecondary_meetsAAA_onBothSurfaces() {
        val c = DarkExtendedColors
        assertTrue(contrast(c.textSecondary, rootBg) >= 10.0)
        assertTrue(contrast(c.textSecondary, cardBg) >= 10.0)
    }

    @Test
    fun textMuted_meetsAAA_onBothSurfaces() {
        val c = DarkExtendedColors
        assertTrue("muted/root", contrast(c.textMuted, rootBg) >= 7.0)
        assertTrue("muted/card", contrast(c.textMuted, cardBg) >= 7.0)
    }

    @Test
    fun surfaceTokens_matchSpec() {
        val c = DarkExtendedColors
        assertEquals(cardBg.toArgb(), c.cardBg.toArgb())
        assertEquals(rootBg.toArgb(), c.heroBannerGradientEnd.toArgb())
    }

    @Test
    fun singleBrandAccent_isLocked() {
        val c = DarkExtendedColors
        val red = c.accentRed.toArgb()
        assertEquals(0xFFE50914.toInt(), red)
        assertEquals(red, c.linkBlue.toArgb())
        assertEquals(red, c.accentCyan.toArgb())
        assertEquals(red, c.accentBlue.toArgb())
    }

    // ── Apple Liquid Glass optical suite ─────────────────────────────────

    @Test
    fun glassMaterial_hasOpticalLiquidGlassFeatures() {
        val chrome = com.spytube.app.ui.components.GlassMaterial.Chrome
        assertTrue("Chrome uses chromatic aberration", chrome.useChromaticAberration)
        assertTrue("Chrome uses spherical lens", chrome.useSpherical)
        assertTrue("Chrome uses highlight", chrome.useHighlight)
        assertTrue("Chrome uses inner shadow", chrome.useInnerShadow)
        assertTrue("Chrome uses vibrancy", chrome.useVibrancy)

        val sheet = com.spytube.app.ui.components.GlassMaterial.Sheet
        assertTrue("Sheet uses chromatic aberration", sheet.useChromaticAberration)
        assertTrue("Sheet uses spherical lens", sheet.useSpherical)
        assertTrue("Sheet uses highlight", sheet.useHighlight)
        assertTrue("Sheet uses inner shadow", sheet.useInnerShadow)

        val thin = com.spytube.app.ui.components.GlassMaterial.Thin
        assertTrue("Thin uses chromatic aberration", thin.useChromaticAberration)
        assertTrue("Thin uses spherical lens", thin.useSpherical)
        assertTrue("Thin uses highlight", thin.useHighlight)
    }

    // ── Gyro angle unwrapping ────────────────────────────────────────────

    @Test
    fun unwrapShortestAngle_crossesPositiveToNegativeBoundary() {
        assertEquals(2f, unwrapShortestAngleDelta(179f, -179f), 1e-3f)
    }

    @Test
    fun unwrapShortestAngle_crossesNegativeToPositiveBoundary() {
        assertEquals(-2f, unwrapShortestAngleDelta(-179f, 179f), 1e-3f)
    }

    @Test
    fun unwrapShortestAngle_neverExceedsHalfTurn() {
        var current = 0f
        for (measured in listOf(170f, -170f, 10f, -175f, 175f, 0f)) {
            val delta = unwrapShortestAngleDelta(current, measured)
            assertTrue("delta=$delta", abs(delta) <= 180f)
            current += delta
        }
    }

    // ── Momentum physics ─────────────────────────────────────────────────

    @Test
    fun projectMomentum_followsFlickDirection() {
        assertTrue(projectMomentum(1500f) > 0f)
        assertTrue(projectMomentum(-1500f) < 0f)
        assertEquals(0f, projectMomentum(0f), 1e-6f)
        assertTrue(projectMomentum(3000f) > projectMomentum(1500f))
    }

    @Test
    fun rubberBand_isSublinearAndBounded() {
        val dimension = 240f
        var previous = 0f
        for (overshoot in listOf(10f, 50f, 120f, 480f, 5000f)) {
            val r = rubberBand(overshoot, dimension)
            assertTrue("monotonic at $overshoot", r > previous)
            assertTrue("sub-linear at $overshoot", r < overshoot)
            assertTrue("bounded at $overshoot", r < dimension)
            previous = r
        }
        assertEquals(0f, rubberBand(100f, 0f), 0f)
    }

    // ── break-ui worst-case data ─────────────────────────────────────────

    @Test
    fun mediaItem_missingTitleAndName_fallsBackToUnknown() {
        val item = MediaItem()
        assertEquals("Unknown", item.displayTitle)
    }

    @Test
    fun mediaItem_titlePreferredOverName() {
        val item = MediaItem().apply { title = "A"; name = "B" }
        assertEquals("A", item.displayTitle)
        item.title = null
        assertEquals("B", item.displayTitle)
    }

    @Test
    fun mediaItem_missingOrShortReleaseDate_isNA() {
        val item = MediaItem()
        assertEquals("N/A", item.year)
        item.releaseDate = ""
        assertEquals("N/A", item.year)
        item.releaseDate = "202"
        assertEquals("N/A", item.year)
        item.releaseDate = "2026-05-01"
        assertEquals("2026", item.year)
    }

    @Test
    fun mediaItem_zeroAndMaxRating_formatWithoutCrash() {
        val item = MediaItem()
        item.voteAverage = 0.0
        assertTrue(item.voteAverage <= 0.0)
        assertTrue(item.rating.startsWith("0"))
        item.voteAverage = 10.0
        assertTrue(item.rating.startsWith("10"))
    }

    @Test
    fun mediaItem_emojiAndRtlTitles_areNotTruncated() {
        val emoji = "\uD83D\uDC69\uD83C\uDFFD\u200D\uD83D\uDCBB Priya's Cyber-Odyssey: Part III"
        val rtl = "نور الهدى عبد الرحمن — الحلقة ١٠"
        val a = MediaItem().apply { title = emoji }
        val b = MediaItem().apply { title = rtl }
        assertEquals(emoji, a.displayTitle)
        assertEquals(rtl, b.displayTitle)
    }

    // ── Floating Liquid Glass Nav Spec ───────────────────────────────────

    @Test
    fun floatingNavSpec_enforcesElevatedIslandGeometryAndSnapBounds() {
        assertTrue(GlassFloatingNavSpec.BarHeightDp >= 56)
        assertTrue(GlassFloatingNavSpec.ActivePillHeightDp >= 48)
        assertTrue(GlassFloatingNavSpec.BottomFloatPaddingDp >= 12)
        assertTrue(GlassFloatingNavSpec.HorizontalInsetDp >= 16)
        assertTrue(GlassFloatingNavSpec.BackdropBlurRadiusDp in 6..14)
        assertTrue(GlassFloatingNavSpec.ActiveDropletBlurRadiusDp in 4..GlassFloatingNavSpec.BackdropBlurRadiusDp)
        assertTrue(GlassFloatingNavSpec.OuterConvexScale > 1.0f)
        assertTrue(GlassFloatingNavSpec.DropletConvexScale >= GlassFloatingNavSpec.OuterConvexScale)
        assertTrue(GlassFloatingNavSpec.SearchOrbSizeDp == GlassFloatingNavSpec.BarHeightDp)
        assertTrue(GlassFloatingNavSpec.SearchOrbGapDp >= 8)
        assertTrue(GlassFloatingNavSpec.DropletBleedDp > 0)
        assertTrue(GlassFloatingNavSpec.ChromaticDispersion > 0f)
        assertTrue(GlassFloatingNavSpec.LensAmountDp > 0)

        assertTrue(GlassFloatingNavSpec.shouldShowFloatingNav(0))
        assertFalse(GlassFloatingNavSpec.shouldShowFloatingNav(420))

        assertEquals(0, GlassFloatingNavSpec.resolveTargetTabIndex(-0.8f, 5))
        assertEquals(2, GlassFloatingNavSpec.resolveTargetTabIndex(1.6f, 5))
        assertEquals(4, GlassFloatingNavSpec.resolveTargetTabIndex(9.9f, 5))
        assertEquals(-1, GlassFloatingNavSpec.resolveTargetTabIndex(0f, 0))
    }
}
