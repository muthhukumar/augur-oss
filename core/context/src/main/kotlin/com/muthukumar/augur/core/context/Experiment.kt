package com.muthukumar.augur.core.context

import android.util.Log
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.ExperimentArm
import com.muthukumar.augur.core.data.FeedbackKind
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.core.data.settings.Experiment
import com.muthukumar.augur.eval.AbabSchedule
import com.muthukumar.augur.eval.MCorrection
import com.muthukumar.augur.eval.MLaunch
import com.muthukumar.augur.eval.MResume
import com.muthukumar.augur.eval.MSession
import com.muthukumar.augur.eval.MShown
import com.muthukumar.augur.eval.MetricsData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject

/** The ABAB schedule stored in settings, or null when no experiment was started. */
fun AugurSettings.ababSchedule(): AbabSchedule? {
    if (!hasExperiment() || experiment.startTs == 0L) return null
    val zone = runCatching { ZoneId.of(experiment.zone) }.getOrDefault(ZoneId.systemDefault())
    return AbabSchedule(experiment.startTs, zone, experiment.stoppedTs.takeIf { it > 0 })
}

/** The arm a screen session starting at [ts] is stamped with (spec: "Each `ScreenOn` is stamped with its arm"). */
fun AugurSettings.armAt(ts: Long): ExperimentArm? = ababSchedule()?.arm(ts)?.let { ExperimentArm.valueOf(it.name) }

/**
 * The row size is frozen from Start until the 4 weeks end or the experiment stops: A and B weeks
 * must show the same N, or their top-N hit rates don't compare.
 */
fun AugurSettings.rowSizeLocked(now: Long): Boolean =
    ababSchedule()?.state(now).let { it == AbabSchedule.State.SCHEDULED || it == AbabSchedule.State.RUNNING }

/** Settings → Experiment: Start (from the next Monday 00:00) and Stop (results so far are kept). */
class ExperimentControl @Inject constructor(private val settings: SettingsStore, private val clock: Clock, private val zone: ZoneId) {
    suspend fun start() {
        val now = clock.millis()
        val start = AbabSchedule.nextMonday(now, zone)
        settings.updateData {
            it.toBuilder().setExperiment(Experiment.newBuilder().setStartTs(start).setCreatedTs(now).setZone(zone.id)).build()
        }
        Log.i(TAG, "ABAB scheduled from $start")
    }

    suspend fun stop() {
        val now = clock.millis()
        settings.updateData { s ->
            if (!s.hasExperiment() || s.experiment.startTs == 0L) return@updateData s
            // Stopped before it began: nothing to keep, so forget it.
            if (now < s.experiment.startTs) s.toBuilder().clearExperiment().build()
            else s.toBuilder().setExperiment(s.experiment.toBuilder().setStoppedTs(now)).build()
        }
        Log.i(TAG, "ABAB stopped at $now")
    }

    companion object { private const val TAG = "AugurExperiment" }
}

/** Loads the raw rows the live metrics read for screen sessions that started in `[fromTs, toTs)`. */
class MetricsSource @Inject constructor(private val db: AugurDatabase) {
    suspend fun load(fromTs: Long, toTs: Long): MetricsData = withContext(Dispatchers.IO) {
        val log = db.logDao()
        val sessions = log.screenOnsBetween(fromTs, toTs)
        // A session that started in the window can run past its end.
        val until = toTs + SESSION_SLACK_MS
        val launches = log.launchesBetween(fromTs, until)
        val resumes = log.resumesBetween(fromTs, until)
        // Churn compares the first row with the one shown before the window: start a day earlier.
        val shownFrom = log.firstScreenOnFrom(fromTs - DAY_MS) ?: Long.MAX_VALUE
        val shown = log.shownSlotsFrom(shownFrom)
        val corrections = log.correctionsBetween(fromTs, toTs)
        MetricsData(
            launches = launches.map { MLaunch(it.id, it.ts, it.pkg, it.source.name, it.slot, it.screenOnId, it.homeOriginated) },
            sessions = sessions.map { MSession(it.id, it.ts, it.unlockTs, it.homeShownTs, it.experimentArm?.name) },
            resumes = resumes.map { MResume(it.sessionId, it.ts, it.pkg) },
            shown = shown.map { MShown(it.id, it.screenOnId, it.slot, it.key) },
            corrections = corrections.filter { it.kind == FeedbackKind.NOT_NOW || it.kind == FeedbackKind.NEVER_HERE }.map { MCorrection(it.ts) },
        )
    }

    companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val SESSION_SLACK_MS = DAY_MS
    }
}

/** This week's and last week's live metrics (weeks start Monday 00:00 local), for the scorecard. */
data class WeekPair(val thisWeekStart: Long, val thisWeek: com.muthukumar.augur.eval.LiveStats, val lastWeek: com.muthukumar.augur.eval.LiveStats)

class Scorecard @Inject constructor(private val source: MetricsSource, private val clock: Clock, private val zone: ZoneId) {
    fun weekStart(now: Long): Long = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)).atStartOfDay(zone).toInstant().toEpochMilli()

    suspend fun weeks(now: Long = clock.millis()): WeekPair {
        val start = weekStart(now)
        val lastStart = java.time.Instant.ofEpochMilli(start).atZone(zone).minusWeeks(1).toInstant().toEpochMilli()
        val d = source.load(lastStart, now)
        return WeekPair(
            start,
            com.muthukumar.augur.eval.LiveMetrics.compute(d, start, now),
            com.muthukumar.augur.eval.LiveMetrics.compute(d, lastStart, start),
        )
    }

    /** Sunday from 18:00 (spec: "weekly scorecard (Sunday evening)"). */
    fun isSundayEvening(now: Long): Boolean {
        val t = java.time.Instant.ofEpochMilli(now).atZone(zone)
        return t.dayOfWeek == java.time.DayOfWeek.SUNDAY && t.hour >= SUNDAY_EVENING_HOUR
    }

    companion object {
        const val SUNDAY_EVENING_HOUR = 18
        /** Fewer home launches than this and "N times in 10" says nothing. */
        const val MIN_LAUNCHES = 10

        /** "7" for 0.68: the hit rate as times in 10. */
        fun inTen(rate: Double): Int = kotlin.math.round(rate * 10).toInt()
    }
}

/** [rowSizeLocked] for callers outside this package's extension imports. */
fun rowSizeLockedAt(s: AugurSettings, now: Long): Boolean = s.rowSizeLocked(now)
