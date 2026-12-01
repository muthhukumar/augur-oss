package com.muthukumar.augur.feature.settings

import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.muthukumar.augur.core.data.ModelInfo
import com.muthukumar.augur.core.data.ReplayResult
import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.core.data.settings.RungState
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.engine.Rung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset

/** M5 exit: each rung (and modes) is on or off per its replay result, with the reason visible in Settings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class IntelligenceTest {
    @get:Rule val compose = createComposeRule()

    private fun rung(r: Rung, on: Boolean, reason: String, without: Double = -1.0, with: Double = -1.0, override: Int = 0, auto: Boolean = on) =
        RungState.newBuilder().setRung(r.name).setOn(on).setAutoOn(auto).setReason(reason).setWeight(1.0)
            .setTop4Without(without).setTop4With(with).setN(486).setOverride(override).build()

    private val settings = AugurSettings.newBuilder()
        .addRungs(rung(Rung.L0, true, "Baseline. Always on."))
        .addRungs(rung(Rung.L1, true, "Top-4 52.4% → 55.8% (+3.4 points; needs +2.0)", 52.4, 55.8))
        .addRungs(rung(Rung.L2, true, "Top-4 55.8% → 61.9% (+6.1 points; needs +2.0)", 55.8, 61.9))
        .addRungs(rung(Rung.L3, false, "Top-4 61.9% → 62.5% (+0.6 points; needs +2.0)", 61.9, 62.5))
        .addRungs(rung(Rung.L4, true, "Manual override: on. Replay says off: Top-4 61.9% → 62.0% (+0.1 points; needs +2.0)", 61.9, 62.0, override = 1, auto = false))
        .setModeDetectionTs(1).setModeDetectionSummary("12 routines checked over the last 3 weeks; 0 qualify")
        .build()

    private val run = listOf(ReplayResult(1, 1_795_000_000_000, "L0", "HOME", 30.0, 52.4, 0.4, 486, 1_794_400_000_000, 1_795_000_000_000))

    @Test
    fun `each rung shows its replay decision, reason and numbers`() {
        val st = intelligenceState(settings, run, ModelInfo(3, 1_794_900_000_000, 62.0, 4203), emptyList(), ZoneOffset.UTC)
        val by = st.rungs.associateBy { it.rung }
        assertEquals(Rung.entries.toList(), st.rungs.map { it.rung })
        assertEquals("Top-4 52.4%", by.getValue(Rung.L0).numbers)
        assertEquals("Top-4 55.8%  +3.4", by.getValue(Rung.L1).numbers)
        assertFalse(by.getValue(Rung.L3).on)
        assertTrue(by.getValue(Rung.L4).on) // forced on
        assertEquals(1, by.getValue(Rung.L4).override)
        assertTrue(by.getValue(Rung.L4).detail!!.startsWith("Model v3"))
        assertEquals("Not run", by.getValue(Rung.NB).numbers)
        assertTrue(by.getValue(Rung.NB).reason.startsWith("Not replayed yet"))
        assertTrue(st.header.startsWith("Last replay"))
        assertEquals("12 routines checked over the last 3 weeks; 0 qualify", st.modesDetail)
        assertFalse(st.modesOn)
    }

    @Test
    fun `Intelligence shows every reason and an override reports the rung and value`() {
        val st = intelligenceState(settings, run, null, emptyList(), ZoneOffset.UTC)
        val calls = mutableListOf<Pair<Rung, Int>>()
        compose.setContent {
            AugurTheme {
                // As in Settings: the page scrolls.
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    IntelligenceBody(st, rebuilding = false, onOverride = { r, v -> calls += r to v }, onTuning = {})
                }
            }
        }
        for (r in st.rungs) compose.onNodeWithText(r.reason).performScrollTo()
        compose.onNodeWithText("12 routines checked over the last 3 weeks; 0 qualify").performScrollTo()
        compose.onNodeWithContentDescription("L3 override: On").performScrollTo().performClick()
        compose.onNodeWithContentDescription("L0 override: Off").performScrollTo().performClick() // L0 is always on
        compose.runOnIdle { assertEquals(listOf(Rung.L3 to 1), calls) }
    }
}
