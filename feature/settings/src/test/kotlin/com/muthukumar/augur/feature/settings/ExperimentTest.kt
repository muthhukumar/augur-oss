package com.muthukumar.augur.feature.settings

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.foundation.verticalScroll
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.eval.Abab
import com.muthukumar.augur.eval.AbabSchedule
import com.muthukumar.augur.eval.MLaunch
import com.muthukumar.augur.eval.MResume
import com.muthukumar.augur.eval.MSession
import com.muthukumar.augur.eval.MetricsData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

/** M6: Settings → Experiment shows the arm, per-week metrics and the verdict; Stop is there while it runs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ExperimentTest {
    @get:Rule val compose = createComposeRule()
    private val zone = ZoneOffset.UTC
    private fun ms(d: String) = LocalDate.parse(d).atStartOfDay(zone).toInstant().toEpochMilli()

    /** One home launch per session, [n] sessions in week [i]; unlock→app [unlockMs]; every [searchEvery]th from search. */
    private fun week(s: AbabSchedule, i: Int, unlockMs: Long, searchEvery: Int): Triple<List<MSession>, List<MLaunch>, List<MResume>> {
        val arm = s.armOfWeek(i).name
        val out = (0 until 14).map { k ->
            val id = i * 100L + k
            val ts = s.weekStart(i) + k * 12 * 3_600_000L
            val src = if (k % searchEvery == 0) "SEARCH" else "PREDICTION_ROW"
            Triple(MSession(id, ts, ts, ts, arm), MLaunch(id, ts + unlockMs - 10, "app", src, 1, id, true), MResume(id, ts + unlockMs, "app"))
        }
        return Triple(out.map { it.first }, out.map { it.second }, out.map { it.third })
    }

    @Test fun runningThenFinished() {
        val s = AbabSchedule(ms("2026-11-30"), zone)
        val weeks = listOf(week(s, 0, 3_900, 3), week(s, 1, 3_100, 5), week(s, 2, 4_000, 3), week(s, 3, 3_000, 5))
        val d = MetricsData(weeks.flatMap { it.second }, weeks.flatMap { it.first }, weeks.flatMap { it.third })

        val mid = s.weekStart(1) + 3 * 24 * 3_600_000L
        val running = experimentState(s, Abab.evaluate(s, d, mid), mid, "L0, L1, L2", zone)
        assertEquals("Running", running.status)
        assertEquals("Week 2 of 4 · Arm B", running.title)
        assertEquals("3.9 s", running.weeks[0].unlock)
        assertTrue(running.weeks[1].current)
        assertEquals("–", running.weeks[2].unlock)
        assertTrue(running.note, running.note.startsWith("Week 2 so far (3 of 7 days)."))

        var stopped = false
        compose.setContent {
            AugurTheme {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    ExperimentBody(running, onStart = {}, onStop = { stopped = true })
                }
            }
        }
        compose.onNodeWithText("Week 2 of 4 · Arm B").assertExists()
        compose.onNodeWithText("Stop experiment").performScrollTo().performClick()
        assertTrue(stopped)

        val done = experimentState(s, Abab.evaluate(s, d, s.endTs), s.endTs, "L0, L1, L2", zone)
        assertEquals("Passed", done.status)
        assertTrue(done.canStart)
    }

    @Test fun notStarted() {
        val st = experimentState(null, null, ms("2026-11-28"), "L0", zone)
        assertEquals("Not running", st.status)
        assertTrue(st.canStart)
        assertTrue(st.weeks.isEmpty())
    }
}
