package com.muthukumar.augur.eval

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * The ABAB experiment (spec: "ABAB experiment mode"): 4 consecutive weeks from a Monday 00:00
 * (local time). Weeks 1 and 3 are arm A (L0 with sticky slots), weeks 2 and 4 arm B (the
 * configuration `FlagController` enabled). [stoppedTs] ends it early; results so far are kept.
 */
data class AbabSchedule(val startTs: Long, val zone: ZoneId, val stoppedTs: Long? = null) {
    enum class Arm { A, B }

    /** Start of week [i] (0-based); [WEEKS] gives the end. Calendar weeks, so DST days stay whole. */
    fun weekStart(i: Int): Long = Instant.ofEpochMilli(startTs).atZone(zone).plusWeeks(i.toLong()).toInstant().toEpochMilli()

    val endTs: Long get() = weekStart(WEEKS)

    /** The week [ts] falls in (0–3), ignoring a stop; null outside the 4 weeks. */
    fun week(ts: Long): Int? {
        if (ts < startTs || ts >= endTs) return null
        return (0 until WEEKS).last { weekStart(it) <= ts }
    }

    fun armOfWeek(i: Int) = if (i % 2 == 0) Arm.A else Arm.B

    /** The arm a screen session at [ts] belongs to; null before the start, after the end or after a stop. */
    fun arm(ts: Long): Arm? {
        if (stoppedTs != null && ts >= stoppedTs) return null
        return week(ts)?.let(::armOfWeek)
    }

    fun state(now: Long): State = when {
        stoppedTs != null && stoppedTs < endTs -> State.STOPPED
        now < startTs -> State.SCHEDULED
        now < endTs -> State.RUNNING
        else -> State.FINISHED
    }

    enum class State { SCHEDULED, RUNNING, STOPPED, FINISHED }

    companion object {
        const val WEEKS = 4

        /** The first Monday 00:00 at or after [ts]: "starting Monday 00:00". */
        fun nextMonday(ts: Long, zone: ZoneId): Long {
            val t = Instant.ofEpochMilli(ts).atZone(zone)
            val midnight = t.toLocalDate().atStartOfDay(zone)
            val monday = if (t.dayOfWeek == DayOfWeek.MONDAY && t == midnight) midnight
            else midnight.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
            return monday.toInstant().toEpochMilli()
        }
    }
}

/** One week's row on the Experiment screen. [metrics] is null for a week that hasn't started. */
data class WeekResult(val index: Int, val arm: AbabSchedule.Arm, val start: Long, val end: Long, val metrics: LiveStats?, val complete: Boolean)

/**
 * Whether a B week beat the A week before it: lower median unlock-to-app time and lower
 * search/drawer share. [ok] is null while either week is incomplete; a week without the data to
 * compare fails ([reason] says so).
 */
data class BWeekCheck(val bWeek: Int, val ok: Boolean?, val reason: String)

data class AbabVerdict(val weeks: List<WeekResult>, val checks: List<BWeekCheck>) {
    /** True or false once all 4 weeks are complete; null before. */
    val pass: Boolean? get() = if (checks.size == AbabSchedule.WEEKS / 2 && checks.all { it.ok != null }) checks.all { it.ok == true } else null
}

object Abab {
    /** Per-week metrics (each week counts only sessions stamped with its arm) and the pass rule. */
    fun evaluate(s: AbabSchedule, d: MetricsData, now: Long): AbabVerdict {
        val stop = s.stoppedTs ?: Long.MAX_VALUE
        val weeks = (0 until AbabSchedule.WEEKS).map { i ->
            val start = s.weekStart(i)
            val end = minOf(s.weekStart(i + 1), stop)
            val arm = s.armOfWeek(i)
            val m = if (now < start || start >= stop) null else LiveMetrics.compute(d, start, minOf(end, now)) { it.arm == arm.name }
            WeekResult(i, arm, start, s.weekStart(i + 1), m, complete = now >= s.weekStart(i + 1) && stop >= s.weekStart(i + 1))
        }
        val checks = weeks.filter { it.arm == AbabSchedule.Arm.B && it.metrics != null }.map { b -> check(weeks[b.index - 1], b) }
        return AbabVerdict(weeks, checks)
    }

    private fun check(a: WeekResult, b: WeekResult): BWeekCheck {
        val label = "W${b.index + 1} vs W${a.index + 1}"
        if (!a.complete || !b.complete) return BWeekCheck(b.index, null, "$label: week not finished")
        val am = a.metrics!!
        val bm = b.metrics!!
        val aT = am.unlockMedianMs
        val bT = bm.unlockMedianMs
        val aS = am.searchShare
        val bS = bm.searchShare
        if (aT == null || bT == null || aS == null || bS == null) return BWeekCheck(b.index, false, "$label: not enough home launches to compare")
        val faster = bT < aT
        val lessSearch = bS < aS
        val why = buildList {
            add(if (faster) "unlock→app lower" else "unlock→app not lower")
            add(if (lessSearch) "search share lower" else "search share not lower")
        }.joinToString(", ")
        return BWeekCheck(b.index, faster && lessSearch, "$label: $why")
    }
}
