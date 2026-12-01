package com.muthukumar.augur.feature.settings

import com.muthukumar.augur.eval.AbabSchedule
import com.muthukumar.augur.eval.AbabVerdict
import com.muthukumar.augur.eval.LiveStats
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One week's row on Settings → Experiment (M0 `.wk`): "–" for numbers not there yet. */
data class WeekRow(val week: String, val arm: String, val from: String, val unlock: String, val search: String, val top4: String, val current: Boolean)

/** Settings → Experiment. [weeks] is empty when no experiment has been started. */
data class ExperimentState(
    /** "Running", "Starts Monday", "Stopped", "Passed", "Failed", or "Not running". */
    val status: String,
    /** The status pill is the info colour while it runs or waits to start. */
    val active: Boolean,
    val title: String,
    val explainer: String,
    val weeks: List<WeekRow>,
    val note: String,
    val canStart: Boolean,
    val canStop: Boolean,
)

internal fun seconds(ms: Long?) = ms?.let { "%.1f s".format(it / 1000.0) } ?: "–"
internal fun percent(r: Double?) = r?.let { "%.0f%%".format(it * 100) } ?: "–"

/** [rungsOnB]: the rungs arm B ranks with now ("L0, L1, L2"). */
internal fun experimentState(s: AbabSchedule?, v: AbabVerdict?, now: Long, rungsOnB: String, zone: ZoneId): ExperimentState {
    val date = DateTimeFormatter.ofPattern("d MMM").withZone(zone)
    val explainer = "A = L0 with sticky slots. B = rungs on now ($rungsOnB). Arms switch Mondays at 00:00."
    val rule = "Passes if B beats A in every B week on median unlock-to-app time and search share."
    if (s == null || v == null) {
        return ExperimentState(
            status = "Not running", active = false,
            title = "ABAB over 4 weeks",
            explainer = "$explainer Starts on the next Monday at 00:00.",
            weeks = emptyList(), note = rule, canStart = true, canStop = false,
        )
    }
    val state = s.state(now)
    val week = s.week(now)
    val rows = v.weeks.map { w ->
        val m = w.metrics
        WeekRow(
            week = "W${w.index + 1}", arm = w.arm.name, from = date.format(Instant.ofEpochMilli(w.start)),
            unlock = seconds(m?.unlockMedianMs), search = percent(m?.searchShare), top4 = percent(m?.top4),
            current = state == AbabSchedule.State.RUNNING && week == w.index,
        )
    }
    val verdict = v.pass
    val (status, title) = when (state) {
        AbabSchedule.State.SCHEDULED -> "Starts ${DateTimeFormatter.ofPattern("EEE d MMM").withZone(zone).format(Instant.ofEpochMilli(s.startTs))}" to "Week 1 of 4 · Arm A"
        AbabSchedule.State.RUNNING -> "Running" to "Week ${week!! + 1} of 4 · Arm ${s.armOfWeek(week).name}"
        AbabSchedule.State.STOPPED -> "Stopped" to "Stopped ${date.format(Instant.ofEpochMilli(s.stoppedTs!!))}"
        AbabSchedule.State.FINISHED -> (if (verdict == true) "Passed" else "Failed") to "Finished ${date.format(Instant.ofEpochMilli(s.endTs))}"
    }
    val checks = v.checks.filter { it.ok != null }.joinToString(". ") { it.reason.replaceFirstChar { c -> c.uppercase() } }
    val progress = when (state) {
        AbabSchedule.State.RUNNING -> {
            val days = ((now - s.weekStart(week!!)) / DAY_MS).toInt().coerceIn(0, 7)
            "Week ${week + 1} so far ($days of 7 days)."
        }
        AbabSchedule.State.SCHEDULED -> "Nothing changes until Monday."
        AbabSchedule.State.STOPPED -> "Stopped early: no verdict. The weeks it ran are kept."
        AbabSchedule.State.FINISHED -> if (verdict == true) "B beat A in both B weeks." else
            "B didn't beat A in every B week. The design doc's kill criterion applies: keep L0 with sticky slots."
    }
    val note = listOf(progress, checks.takeIf { it.isNotEmpty() }?.let { "$it." }, rule).filterNotNull().joinToString(" ")
    val active = state == AbabSchedule.State.RUNNING || state == AbabSchedule.State.SCHEDULED
    return ExperimentState(status, active, title, explainer, rows, note, canStart = !active, canStop = active)
}

private const val DAY_MS = 24L * 60 * 60 * 1000

/** One metric row on Settings → Scorecard: this week, last week. */
data class ScoreRow(val name: String, val thisWeek: String, val lastWeek: String, val hint: String)

/** A correction this week, newest first. */
data class CorrectionRow(val app: String, val kind: String, val time: String)

data class ScorecardState(
    val headline: String,
    val detail: String,
    val rows: List<ScoreRow>,
    val corrections: List<CorrectionRow>,
)

/** Step 5's numbers for one week: bounce rate per row slot, and peeks that saved a launch. */
data class MomentStats(val bounceRate: Map<Int, Double>, val peeksSaved: Int)

/** "S1 4% · S2 0%": the bounce rate of each slot that had launches. */
internal fun bounceLine(m: MomentStats?): String =
    m?.bounceRate?.takeIf { it.isNotEmpty() }?.entries?.joinToString(" · ") { (slot, r) -> "S$slot ${percent(r)}" } ?: "–"

internal fun scorecardState(
    thisWeek: LiveStats,
    lastWeek: LiveStats,
    weekStart: Long,
    corrections: List<CorrectionRow>,
    zone: ZoneId,
    moments: Pair<MomentStats, MomentStats>? = null,
): ScorecardState {
    val date = DateTimeFormatter.ofPattern("EEE d MMM").withZone(zone)
    val rate = thisWeek.top4
    val headline = if (rate == null) "No home launches yet this week"
    else "Your next app was in the row ${kotlin.math.round(rate * 10).toInt()} times in 10"
    fun unlock(m: LiveStats) = if (m.unlockMedianMs == null) "–" else "${seconds(m.unlockMedianMs)} · p75 ${seconds(m.unlockP75Ms)}"
    fun churn(m: LiveStats) = m.churn?.let { "%.2f".format(it) } ?: "–"
    fun corr(m: LiveStats) = "${m.corrections}" + (m.correctionRate?.let { " · %.0f%%".format(it * 100) } ?: "")
    val rows = listOf(
        ScoreRow("Top-4 hit rate", percent(thisWeek.top4), percent(lastWeek.top4), "Home launches from the prediction row"),
        ScoreRow("Unlock → app", unlock(thisWeek), unlock(lastWeek), "Median time from unlock to the app you opened from home"),
        ScoreRow("Search share", percent(thisWeek.searchShare), percent(lastWeek.searchShare), "Home launches through search or the A–Z list"),
        ScoreRow("Slot churn", churn(thisWeek), churn(lastWeek), "Changed slots per screen-on (aim: under 1)"),
        ScoreRow("Corrections", corr(thisWeek), corr(lastWeek), "Not now and Never here, and per home visit"),
        ScoreRow("Bounce rate", bounceLine(moments?.first), bounceLine(moments?.second), "Row apps opened and left within 3 s, per slot. High on slot 1: τ is too low"),
        ScoreRow("Ongoing returns", "${thisWeek.ongoingLaunches}", "${lastWeek.ongoingLaunches}", "Back to a task in progress from the pill (not counted in the hit rate)"),
        ScoreRow("Clipboard opens", "${thisWeek.clipLaunches}", "${lastWeek.clipLaunches}", "A copied address, number or link opened from the chip"),
        ScoreRow("Saved launches", "${moments?.first?.peeksSaved ?: 0}", "${moments?.second?.peeksSaved ?: 0}", "Peeks at a widget that didn't need the app"),
    )
    return ScorecardState(
        headline = headline,
        detail = "Since ${date.format(Instant.ofEpochMilli(weekStart))} · ${thisWeek.homeLaunches} home launches (last week ${lastWeek.homeLaunches})",
        rows = rows,
        corrections = corrections,
    )
}
