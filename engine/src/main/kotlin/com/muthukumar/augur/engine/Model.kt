package com.muthukumar.augur.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/**
 * The prediction rungs, each behind a flag that replay controls. L3 is a slot-4 policy (Thompson
 * sampling), not a blended scorer. NB is the notification boost, flagged and replayed the same way.
 */
enum class Rung(val bit: Int, val title: String) {
    L0(1, "Frequency and recency"), L1(2, "App sequences"), L2(4, "Time, place and motion"),
    L3(8, "Exploration slot"), L4(16, "Learned ranker"), NB(32, "Notification boost");

    companion object {
        fun mask(rungs: Collection<Rung>): Int = rungs.fold(0) { m, r -> m or r.bit }
    }
}

/**
 * The context a ranking is made in. [hourOfWeek] and [isWeekend] are for the moment of ranking;
 * place, motion, headphones and charging come from the screen session's snapshot; [prevPkg] is the
 * previous launch in this screen session, or null right after unlock.
 */
data class Ctx(
    val ts: Long,
    val hourOfWeek: Int,
    val isWeekend: Boolean,
    val placeId: Long?,
    val motion: String,
    val headphones: Boolean,
    val charging: Boolean,
    val prevPkg: String?,
    /** Apps the notification boost lifts right now, with the sender's follow rate ([BoostTracker.boosted]). */
    val boosted: Map<String, Double> = emptyMap(),
    /** A fresh clip's [ClipKind] name (copied within [ClipKind.FRESH_MS]), or null. */
    val clip: String? = null,
)

/**
 * A candidate: an app, an app shortcut (`pkg/shortcutId`) or a widget. Apps, shortcuts and
 * widgets share the scorers; only the candidate set and the feedback events differ.
 */
data class Cand(val pkg: String, val shortcutId: String? = null, val widgetId: Int? = null) {
    /** The key counts are stored under. */
    val key: String = when {
        widgetId != null -> "widget:$widgetId"
        shortcutId != null -> "$pkg/$shortcutId"
        else -> pkg
    }
}

/** One ranked candidate. [slot] is 1–4 when the row shows it, 0 otherwise. */
data class Ranked(val cand: Cand, val p: Double, val reason: Reason?, val slot: Int = 0)

interface Scorer {
    val rung: Rung

    /** `log p(cand | ctx)`, normalised over [cands]. */
    fun logProbs(ctx: Ctx, cands: List<Cand>): DoubleArray

    fun onLaunch(ctx: Ctx, launched: Cand, shown: List<Cand>)

    fun explain(ctx: Ctx, cand: Cand): Reason?
}

/** `dayOfWeek * 24 + hour` in the local zone, Monday 00:00 = 0, Sunday 23:00 = 167. */
object HourOfWeek {
    fun of(ts: Long, zone: ZoneId): Int {
        val t = Instant.ofEpochMilli(ts).atZone(zone)
        return (t.dayOfWeek.value - 1) * 24 + t.hour
    }

    fun isWeekend(ts: Long, zone: ZoneId): Boolean =
        Instant.ofEpochMilli(ts).atZone(zone).dayOfWeek.let { it == DayOfWeek.SATURDAY || it == DayOfWeek.SUNDAY }
}

/** The context bucket NOT_NOW and the L3 bandit use: the 4-hour block of the day × place. */
object ContextBucket {
    fun of(hourOfWeek: Int, placeId: Long?): String = "${(hourOfWeek % 24) / 4}:${placeId ?: "none"}"
}

/** Log-softmax: turns unnormalised log-scores into log-probabilities that sum to 1. */
internal fun logSoftmax(x: DoubleArray): DoubleArray {
    if (x.isEmpty()) return x
    val max = x.max()
    var sum = 0.0
    for (v in x) sum += Math.exp(v - max)
    val lse = max + Math.log(sum)
    return DoubleArray(x.size) { x[it] - lse }
}
