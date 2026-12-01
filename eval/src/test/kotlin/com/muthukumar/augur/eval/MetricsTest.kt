package com.muthukumar.augur.eval

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

class MetricsTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    @Test
    fun `top-4, search share, unlock-to-app and corrections from raw rows`() {
        val sessions = listOf(
            MSession(1, 1_000, unlockTs = 1_100, homeShownTs = 1_100),
            MSession(2, 5_000, unlockTs = 5_100, homeShownTs = 5_100),
            MSession(3, 9_000, unlockTs = 9_100, homeShownTs = 9_100),
            MSession(4, 13_000, unlockTs = 13_100, homeShownTs = null),
        )
        val launches = listOf(
            MLaunch(1, 2_000, "maps", "PREDICTION_ROW", 2, 1, true),   // unlock→app 950
            MLaunch(2, 2_500, "chat", "PREDICTION_ROW", 6, 1, true),   // rank 5–8: still counts (spec: every row launch)
            MLaunch(3, 6_000, "files", "SEARCH", null, 2, true),       // unlock→app 930
            MLaunch(4, 9_500, "mail", "OTHER", null, 3, false),        // first launch not from home: no time
            MLaunch(5, 9_800, "news", "APP_LIST", null, 3, true),
            MLaunch(6, 14_000, "cam", "DOCK", null, 4, true),          // unlock→app 900
        )
        val resumes = listOf(
            MResume(1, 2_050, "maps"), MResume(1, 2_520, "chat"),
            MResume(2, 6_030, "files"), MResume(3, 9_500, "mail"), MResume(3, 9_810, "news"),
            MResume(4, 14_000, "cam"),
        )
        val m = LiveMetrics.compute(MetricsData(launches, sessions, resumes, corrections = listOf(MCorrection(3_000), MCorrection(99_000))), 0, 20_000)
        assertEquals(5, m.homeLaunches)
        assertEquals(0.4, m.top4!!, 1e-9)
        assertEquals(0.4, m.searchShare!!, 1e-9)
        assertEquals(3, m.unlockN)
        assertEquals(930L, m.unlockMedianMs)
        assertEquals(950L, m.unlockP75Ms)
        assertEquals(1, m.corrections)
        assertEquals(1.0 / 3, m.correctionRate!!, 1e-9)
    }

    @Test
    fun `churn counts changed visible slots against the previous display`() {
        val sessions = (1L..3).map { MSession(it, it * 1_000, null, it * 1_000) }
        val shown = listOf(
            // session 1: a, b, c, d
            MShown(1, 1, 1, "a"), MShown(2, 1, 2, "b"), MShown(3, 1, 3, "c"), MShown(4, 1, 4, "d"),
            MShown(5, 1, 0, "z"), // a logged rank that wasn't in a slot
            // session 2: a, b, x, d (1 change), then refined within the session to a, y, x, d (1 more)
            MShown(6, 2, 1, "a"), MShown(7, 2, 2, "b"), MShown(8, 2, 3, "x"), MShown(9, 2, 4, "d"),
            MShown(10, 2, 1, "a"), MShown(11, 2, 2, "y"), MShown(12, 2, 3, "x"), MShown(13, 2, 4, "d"),
            // session 3: a, y (slots 3–4 empty: 2 changes)
            MShown(14, 3, 1, "a"), MShown(15, 3, 2, "y"),
        )
        assertEquals(4, LiveMetrics.displays(shown).size)
        val all = LiveMetrics.compute(MetricsData(emptyList(), sessions, emptyList(), shown), 0, 10_000)
        assertEquals(3, all.rowSessions)
        assertEquals(4, all.changedSlots)
        // Only session 3 in the window: still compared with session 2's last row.
        val last = LiveMetrics.compute(MetricsData(emptyList(), sessions, emptyList(), shown), 3_000, 10_000)
        assertEquals(1, last.rowSessions)
        assertEquals(2.0, last.churn!!, 1e-9)
    }

    @Test
    fun `empty window gives null ratios`() {
        val m = LiveMetrics.compute(MetricsData(emptyList(), emptyList(), emptyList()), 0, 1)
        assertNull(m.top4); assertNull(m.unlockMedianMs); assertNull(m.churn)
    }

    // ------------------------------------------------------------------ ABAB

    private fun ms(date: String) = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()

    @Test
    fun `schedule starts on the next Monday and alternates A B A B`() {
        val sat = ms("2026-11-28") + 3_600_000
        val start = AbabSchedule.nextMonday(sat, zone)
        assertEquals(ms("2026-11-30"), start)
        assertEquals(start, AbabSchedule.nextMonday(start, zone)) // already Monday 00:00
        assertEquals(ms("2026-12-07"), AbabSchedule.nextMonday(start + 1, zone))

        val s = AbabSchedule(start, zone)
        assertNull(s.arm(start - 1))
        assertEquals(AbabSchedule.Arm.A, s.arm(start))
        assertEquals(AbabSchedule.Arm.B, s.arm(ms("2026-12-07")))
        assertEquals(AbabSchedule.Arm.A, s.arm(ms("2026-12-14") + 5))
        assertEquals(AbabSchedule.Arm.B, s.arm(ms("2026-12-27")))
        assertNull(s.arm(ms("2026-12-28")))
        assertEquals(AbabSchedule.State.SCHEDULED, s.state(sat))
        assertEquals(AbabSchedule.State.FINISHED, s.state(ms("2026-12-28")))

        val stopped = s.copy(stoppedTs = ms("2026-12-09"))
        assertEquals(AbabSchedule.Arm.B, stopped.arm(ms("2026-12-08")))
        assertNull(stopped.arm(ms("2026-12-10")))
        assertEquals(AbabSchedule.State.STOPPED, stopped.state(ms("2026-12-10")))
    }

    @Test
    fun `DST weeks stay calendar weeks`() {
        val ny = ZoneId.of("America/New_York")
        val start = AbabSchedule.nextMonday(LocalDate.parse("2026-10-27").atStartOfDay(ny).toInstant().toEpochMilli(), ny)
        val s = AbabSchedule(start, ny)
        // Week 2 starts Monday 9 Nov 00:00 local even though 1 Nov had 25 hours.
        assertEquals(LocalDate.parse("2026-11-09").atStartOfDay(ny).toInstant().toEpochMilli(), s.weekStart(1))
    }

    /** One home launch per session at a fixed unlock→app time and source, [n] sessions a day. */
    private fun week(s: AbabSchedule, i: Int, arm: String, unlockMs: Long, searchEvery: Int, idBase: Long): Triple<List<MSession>, List<MLaunch>, List<MResume>> {
        val sessions = ArrayList<MSession>(); val launches = ArrayList<MLaunch>(); val resumes = ArrayList<MResume>()
        for (k in 0 until 20) {
            val id = idBase + k
            val ts = s.weekStart(i) + k * 6 * 3_600_000L
            sessions += MSession(id, ts, ts + 10, ts + 10, arm)
            val src = if (k % searchEvery == 0) "SEARCH" else "PREDICTION_ROW"
            launches += MLaunch(id, ts + 10 + unlockMs - 50, "app$k", src, if (src == "SEARCH") null else 1, id, true)
            resumes += MResume(id, ts + 10 + unlockMs, "app$k")
        }
        return Triple(sessions, launches, resumes)
    }

    private fun data(vararg w: Triple<List<MSession>, List<MLaunch>, List<MResume>>) =
        MetricsData(w.flatMap { it.second }, w.flatMap { it.first }, w.flatMap { it.third })

    @Test
    fun `passes only when B beats the A week before it in every B week`() {
        val s = AbabSchedule(ms("2026-11-30"), zone)
        val end = s.endTs
        val good = data(
            week(s, 0, "A", 4_000, 3, 100), week(s, 1, "B", 3_000, 5, 200),
            week(s, 2, "A", 4_000, 3, 300), week(s, 3, "B", 3_200, 5, 400),
        )
        val v = Abab.evaluate(s, good, end)
        assertEquals(true, v.pass, v.checks.toString())
        assertEquals(3_000L, v.weeks[1].metrics!!.unlockMedianMs)

        // W4 is faster but searches as much as W3: fail.
        val bad = data(
            week(s, 0, "A", 4_000, 3, 100), week(s, 1, "B", 3_000, 5, 200),
            week(s, 2, "A", 4_000, 3, 300), week(s, 3, "B", 3_200, 3, 400),
        )
        val vb = Abab.evaluate(s, bad, end)
        assertEquals(false, vb.pass)
        assertTrue(vb.checks[1].reason.contains("search share not lower"))

        // Mid-experiment: no verdict yet, W2 is already decided.
        val mid = Abab.evaluate(s, good, s.weekStart(2) + 1)
        assertNull(mid.pass)
        assertEquals(true, mid.checks[0].ok)
        assertNull(mid.weeks[3].metrics)
    }

    @Test
    fun `sessions stamped with the other arm don't count, and a stop ends the experiment`() {
        val s = AbabSchedule(ms("2026-11-30"), zone)
        // Week 2's sessions carry arm A (e.g. the experiment was off when they were stamped): B week has no data.
        val d = data(week(s, 0, "A", 4_000, 3, 100), week(s, 1, "A", 3_000, 5, 200))
        val v = Abab.evaluate(s, d, s.weekStart(2))
        assertEquals(0, v.weeks[1].metrics!!.homeLaunches)
        assertEquals(false, v.checks[0].ok)

        val stopped = Abab.evaluate(s.copy(stoppedTs = s.weekStart(1) + 1), d, s.endTs)
        assertFalse(stopped.weeks[1].complete)
        assertNull(stopped.weeks[2].metrics)
        assertNull(stopped.pass)
    }
}
