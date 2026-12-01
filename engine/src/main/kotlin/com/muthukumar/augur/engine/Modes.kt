package com.muthukumar.augur.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** A mode's signature (spec: `ModeDetector` groups by 2-hour block × place × motion). */
data class Signature(val block: Int, val placeId: Long?, val motion: String) {
    /** Stored as `Mode.signature`. */
    fun encode() = "b:$block|p:${placeId ?: "none"}|m:$motion"

    fun matches(hourOfWeek: Int, placeId: Long?, motion: String) =
        block == blockOf(hourOfWeek) && placeId == this.placeId && motion == this.motion

    /** "09–11". */
    fun hours() = "%02d–%02d".format(block * 2, (block * 2 + 2) % 24)

    companion object {
        fun blockOf(hourOfWeek: Int) = (hourOfWeek % 24) / 2

        fun parse(s: String): Signature? {
            val parts = s.split('|').associate { it.substringBefore(':') to it.substringAfter(':') }
            val b = parts["b"]?.toIntOrNull() ?: return null
            val m = parts["m"] ?: return null
            return Signature(b, parts["p"]?.takeIf { it != "none" }?.toLongOrNull(), m)
        }
    }
}

/** Which days a routine happened on, for its label: "Weekdays 09–11 · Office". */
enum class DaysKind(val label: String) { WEEKDAYS("Weekdays"), WEEKENDS("Weekends"), DAILY("Daily") }

data class ModeSession(val screenOnId: Long, val ts: Long, val hourOfWeek: Int, val placeId: Long?, val motion: String)
data class ModeLaunch(val screenOnId: Long, val key: String)

/** One group the detector looked at: per-week distinct days, week-over-week Jaccard of the top-4 set. */
data class ModeCandidate(
    val signature: Signature,
    val days: DaysKind,
    val daysPerWeek: List<Int>,
    val jaccard: List<Double>,
    val top4: List<String>,
    val qualifies: Boolean,
    val reason: String,
)

data class Detection(val ranTs: Long, val completeWeeks: Int, val candidates: List<ModeCandidate>, val summary: String) {
    val qualifying: List<ModeCandidate> get() = candidates.filter { it.qualifies }
}

/**
 * `ModeDetector` (spec, weekly): group screen-ons by (2-hour block × place × motion). A group
 * becomes a proposed mode if it occurs at least 3 times a week for 3 weeks and its top-4 set is
 * stable (Jaccard ≥ 0.6 week over week).
 *
 * - "Occurs" counts distinct days, so one long evening of screen-ons is one occurrence.
 * - The 3 weeks are the last 3 complete Monday–Sunday weeks before the run.
 * - The top-4 set is the 4 most-launched apps (ties by key) in the group's sessions that week.
 * - A group with no place and no motion signal (still or unknown) describes nothing and is skipped.
 */
class ModeDetector(private val zone: ZoneId, private val weeks: Int = WEEKS, private val minDays: Int = MIN_DAYS, private val minJaccard: Double = MIN_JACCARD) {

    fun detect(sessions: List<ModeSession>, launches: List<ModeLaunch>, now: Long): Detection {
        val thisMonday = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekStarts = (weeks downTo 1).map { thisMonday.minusWeeks(it.toLong()) }
        // A week counts once the log covers it from its Monday on.
        val firstFullMonday = sessions.minOfOrNull { it.ts }?.let { date(it).with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY)) }
        val complete = if (firstFullMonday == null) 0 else weekStarts.count { !it.isBefore(firstFullMonday) }
        if (complete < weeks) {
            return Detection(now, complete, emptyList(), "Needs $weeks complete weeks of screen sessions; has $complete")
        }

        val keysBySession = launches.groupBy({ it.screenOnId }, { it.key })
        val groups = sessions
            .filter { s -> date(s.ts).let { d -> !d.isBefore(weekStarts.first()) && d.isBefore(thisMonday) } }
            .groupBy { Signature(Signature.blockOf(it.hourOfWeek), it.placeId, it.motion) }
            .filterKeys { it.placeId != null || it.motion !in VAGUE_MOTION }

        val out = groups.map { (sig, list) ->
            val byWeek = weekStarts.map { start -> list.filter { s -> date(s.ts).let { !it.isBefore(start) && it.isBefore(start.plusWeeks(1)) } } }
            val days = byWeek.map { w -> w.map { date(it.ts) }.toSet().size }
            val tops = byWeek.map { w -> top4(w.flatMap { keysBySession[it.screenOnId].orEmpty() }) }
            val jac = tops.zipWithNext { a, b -> jaccard(a, b) }
            val allDates = list.map { date(it.ts) }
            val kind = when {
                allDates.all { it.dayOfWeek.value <= 5 } -> DaysKind.WEEKDAYS
                allDates.all { it.dayOfWeek.value >= 6 } -> DaysKind.WEEKENDS
                else -> DaysKind.DAILY
            }
            val fewDays = days.withIndex().firstOrNull { it.value < minDays }
            val unstable = jac.withIndex().firstOrNull { it.value < minJaccard }
            val reason = when {
                fewDays != null -> "Week ${fewDays.index + 1} has ${fewDays.value} days; needs $minDays"
                unstable != null -> "Top 4 changed between weeks ${unstable.index + 1} and ${unstable.index + 2} (Jaccard %.2f; needs %.1f)".format(unstable.value, minJaccard)
                else -> "Days per week ${days.joinToString("/")}, Jaccard ${jac.joinToString("/") { "%.2f".format(it) }}"
            }
            ModeCandidate(sig, kind, days, jac, tops.last(), fewDays == null && unstable == null, reason)
        }.sortedWith(compareByDescending<ModeCandidate> { it.qualifies }.thenByDescending { it.daysPerWeek.sum() }.thenBy { it.signature.encode() })

        val n = out.count { it.qualifies }
        val summary = "${out.size} routines checked over the last $weeks weeks; $n qualify" +
            (if (n == 0 && out.isNotEmpty()) ". Closest: ${out.first().reason}" else "")
        return Detection(now, complete, out, summary)
    }

    private fun date(ts: Long): LocalDate = Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()

    companion object {
        const val WEEKS = 3
        const val MIN_DAYS = 3
        const val MIN_JACCARD = 0.6
        val VAGUE_MOTION = setOf("STILL", "UNKNOWN")

        fun top4(keys: List<String>): List<String> =
            keys.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(4).map { it.key }

        /** Two empty sets are not "stable": a group with no launches proposes nothing. */
        fun jaccard(a: List<String>, b: List<String>): Double {
            val union = (a + b).toSet()
            if (union.isEmpty()) return 0.0
            return a.toSet().intersect(b.toSet()).size.toDouble() / union.size
        }

        /** Spec: `ModeDetector.match(snapshot)` — confirmed modes only; the first match wins. */
        fun match(hourOfWeek: Int, placeId: Long?, motion: String, confirmed: List<Pair<Long, Signature>>): Long? =
            confirmed.firstOrNull { it.second.matches(hourOfWeek, placeId, motion) }?.first
    }
}
