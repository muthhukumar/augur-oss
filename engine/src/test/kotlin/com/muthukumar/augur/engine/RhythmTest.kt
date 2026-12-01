package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RhythmTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) = LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    // Monday 30 Nov 2026.
    private val now = at(2026, 11, 30, 12, 30)

    @Test fun bucketsByHourOfWeekAndScalesToTheBusiestHour() {
        val ts = mutableListOf<Long>()
        // Sunday 22:00 four times a week for 4 weeks; Monday 09:00 once a week.
        for (w in 0 until 4) {
            val sun = at(2026, 11, 29, 22, 10) - w * RhythmWeek.WEEK_MS
            repeat(4) { ts += sun + it * 60_000L }
            ts += at(2026, 11, 23, 9, 5) - w * RhythmWeek.WEEK_MS
        }
        val week = RhythmWeek.of(ts, now, zone)
        assertEquals(20, week.launches)
        assertFalse(week.empty)
        assertEquals(1f, week.levels[6 * 24 + 22], 1e-6f)
        // sqrt(4) / sqrt(16) = 0.5: a quiet hour still shows.
        assertEquals(0.5f, week.levels[9], 1e-6f)
        assertEquals(0f, week.levels[10])
    }

    @Test fun ignoresLaunchesOutsideTheWindowAndInTheFuture() {
        val old = now - (RhythmWeek.WEEKS * RhythmWeek.WEEK_MS) - 1
        val future = now + 60_000
        val week = RhythmWeek.of(listOf(old, future), now, zone)
        assertEquals(0, week.launches)
        assertTrue(week.empty)
        assertTrue(week.levels.all { it == 0f })
    }

    @Test fun fewLaunchesCountAsEmpty() {
        val week = RhythmWeek.of(List(RhythmWeek.MIN_LAUNCHES - 1) { now - it * 3_600_000L }, now, zone)
        assertTrue(week.empty)
    }

    @Test fun ringStartsAtTheTopAndGoesClockwiseWithDayGaps() {
        val first = RhythmGeometry.angleOf(0, RhythmStyle.RING)
        val last = RhythmGeometry.angleOf(167, RhythmStyle.RING)
        assertTrue(first > -90f && first < -87f, "Monday 00 just past 12 o'clock: $first")
        assertTrue(last < 270f && last > 267f, "Sunday 23 just before 12 o'clock: $last")
        // Hours increase monotonically, and the step across midnight includes the day gap.
        val angles = (0 until 168).map { RhythmGeometry.angleOf(it, RhythmStyle.RING) }
        assertTrue(angles.zipWithNext().all { (a, b) -> b > a })
        val inDay = angles[1] - angles[0]
        val acrossDays = angles[24] - angles[23]
        assertEquals(inDay + RhythmGeometry.DAY_GAP_DEG, acrossDays, 1e-3f)
    }

    @Test fun arcStaysInsideItsSweep() {
        val s = RhythmStyle.ARC
        (0 until 168).forEach { h ->
            val a = RhythmGeometry.angleOf(h, s)
            assertTrue(a > s.startDeg && a < s.startDeg + s.sweepDeg)
        }
    }

    @Test fun nextHourTimer() {
        assertEquals(30 * 60_000L, RhythmGeometry.untilNextHour(now, zone))
        assertEquals(3_600_000L, RhythmGeometry.untilNextHour(at(2026, 11, 30, 13), zone))
    }

    @Test fun modeHoursFollowBlockAndDays() {
        // Weekdays 08–10 = block 4.
        assertTrue(RhythmGeometry.inMode(8, 4, DaysKind.WEEKDAYS))
        assertTrue(RhythmGeometry.inMode(4 * 24 + 9, 4, DaysKind.WEEKDAYS))
        assertFalse(RhythmGeometry.inMode(5 * 24 + 9, 4, DaysKind.WEEKDAYS))
        assertTrue(RhythmGeometry.inMode(5 * 24 + 9, 4, DaysKind.WEEKENDS))
        assertFalse(RhythmGeometry.inMode(10, 4, DaysKind.DAILY))
    }

    @Test fun modeTintsDifferAndStayOpaque() {
        val a = RhythmGeometry.tint(1, dark = true)
        val b = RhythmGeometry.tint(2, dark = true)
        assertTrue(a != b)
        assertEquals(0xFF, (a ushr 24))
        assertEquals(0xFF7F7F7F.toInt(), RhythmGeometry.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f))
    }

    @Test fun fitsTheFreeBandAboveHomeZones() {
        val w = 1080f
        val h = 2400f
        val def = RhythmGeometry.frame(w, h, RhythmStyle.RING)
        // A tall band: centred in it, never larger than the default.
        val tall = RhythmGeometry.frame(w, h, RhythmStyle.RING, 200f, 1400f)
        assertEquals(800f, tall.cy, 1e-3f)
        assertEquals(def.radius, tall.radius, 1e-3f)
        // A shorter band: shrinks so the outer edge stays inside.
        val short = RhythmGeometry.frame(w, h, RhythmStyle.RING, 200f, 900f)
        assertTrue(short.radius < def.radius)
        assertTrue(short.cy - short.radius * RhythmGeometry.OUTER_RATIO >= 200f)
        assertTrue(short.cy + short.radius * RhythmGeometry.OUTER_RATIO <= 900f)
        // Too short to read: back to the default place.
        assertEquals(def, RhythmGeometry.frame(w, h, RhythmStyle.RING, 200f, 400f))
    }
}
