package com.muthukumar.augur.feature.home

import com.muthukumar.augur.core.design.HomeLegibility
import com.muthukumar.augur.core.design.HomeTextChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLegibilityTest {
    private val white = HomeLegibility.luminance(0xFFFFFFFF.toInt())
    private val black = HomeLegibility.luminance(0xFF000000.toInt())
    private val mid = HomeLegibility.luminance(0xFF808080.toInt())

    @Test fun autoFollowsTheWallpaperHint() {
        assertFalse(HomeLegibility.of(HomeTextChoice.AUTO, supportsDarkText = true, white, systemDark = true).lightText)
        assertTrue(HomeLegibility.of(HomeTextChoice.AUTO, supportsDarkText = false, black, systemDark = false).lightText)
    }

    @Test fun noColoursFallsBackToTheSystemThemeAndBaseScrim() {
        val t = HomeLegibility.of(HomeTextChoice.AUTO, null, null, systemDark = true)
        assertTrue(t.lightText)
        assertEquals(HomeLegibility.BASE_DARK, t.scrimAlpha, 1e-6f)
        assertFalse(HomeLegibility.of(HomeTextChoice.AUTO, null, null, systemDark = false).lightText)
    }

    @Test fun choiceOverridesTheHint() {
        assertTrue(HomeLegibility.of(HomeTextChoice.LIGHT, supportsDarkText = true, white, false).lightText)
        assertFalse(HomeLegibility.of(HomeTextChoice.DARK, supportsDarkText = false, black, true).lightText)
    }

    @Test fun scrimEasesOnHighContrastAndStrengthensOnLow() {
        val high = HomeLegibility.of(HomeTextChoice.AUTO, false, black, true) // light text on black
        assertEquals(HomeLegibility.BASE_DARK * 0.4f, high.scrimAlpha, 1e-4f)
        val low = HomeLegibility.of(HomeTextChoice.LIGHT, true, white, false) // forced light text on white
        assertEquals(HomeLegibility.BASE_DARK * 1.3f, low.scrimAlpha, 1e-4f) // 1.3 × base (cap 0.8)
        val m = HomeLegibility.of(HomeTextChoice.LIGHT, false, mid, true)
        assertTrue(m.scrimAlpha > high.scrimAlpha && m.scrimAlpha <= 0.8f)
    }

    @Test fun contrastIsWcag() {
        assertEquals(21f, HomeLegibility.contrast(white, black), 0.01f)
        assertEquals(1f, HomeLegibility.contrast(mid, mid), 1e-6f)
    }
}
