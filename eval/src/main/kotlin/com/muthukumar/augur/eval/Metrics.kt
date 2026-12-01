package com.muthukumar.augur.eval

/** A `Launch` row, as the live metrics need it. [key] is `pkg` or `pkg/shortcutId`. */
data class MLaunch(
    val id: Long,
    val ts: Long,
    val pkg: String,
    val source: String,
    val slot: Int?,
    val screenOnId: Long,
    val homeOriginated: Boolean,
)

/** A `ScreenOn` row. [arm] is the experiment arm it was stamped with ("A", "B" or null). */
data class MSession(val id: Long, val ts: Long, val unlockTs: Long?, val homeShownTs: Long?, val arm: String? = null)

/** An `ACTIVITY_RESUMED` usage event: the moment an app actually came to the front. */
data class MResume(val sessionId: Long, val ts: Long, val pkg: String)

/** One `Shown` ROW entry that sat in a visible slot (1–4), in insertion (id) order. */
data class MShown(val id: Long, val screenOnId: Long, val slot: Int, val key: String)

/** A correction (`Feedback` NOT_NOW or NEVER_HERE). */
data class MCorrection(val ts: Long)

class MetricsData(
    launches: List<MLaunch>,
    sessions: List<MSession>,
    resumes: List<MResume>,
    shown: List<MShown> = emptyList(),
    val corrections: List<MCorrection> = emptyList(),
) {
    val launches = launches.sortedWith(compareBy<MLaunch> { it.ts }.thenBy { it.id })
    val sessions = sessions.sortedWith(compareBy<MSession> { it.ts }.thenBy { it.id })
    val resumesBySession: Map<Long, List<MResume>> = resumes.sortedBy { it.ts }.groupBy { it.sessionId }
    val shown = shown.sortedBy { it.id }
}

/**
 * The spec's live metrics over a time window (computed from the raw tables):
 * - [top4]: home-originated launches from the prediction row (any rank, including 5–8 behind the
 *   swipe), over all home-originated launches except returns through the ongoing pill (step 5:
 *   those aren't guesses; they are counted on their own as [ongoingLaunches]);
 * - unlock-to-app ([unlockMedianMs], [unlockP75Ms]): `KEYGUARD_HIDDEN` → the target's
 *   `ACTIVITY_RESUMED` in the same session, for sessions whose first launch after unlock was
 *   home-originated;
 * - [searchShare]: home-originated launches from search or the A–Z list, over all of them;
 * - [churn]: changed visible slots per screen-on with a displayed row;
 * - [correctionRate]: corrections per screen-on where home was shown.
 * A ratio is null when its denominator is 0.
 */
data class LiveStats(
    val homeLaunches: Int,
    val rowLaunches: Int,
    val searchLaunches: Int,
    val unlockN: Int,
    val unlockMedianMs: Long?,
    val unlockP75Ms: Long?,
    val rowSessions: Int,
    val changedSlots: Int,
    val homeSessions: Int,
    val corrections: Int,
    /** Step 5: returns to a task in progress through the ongoing pill, and launches from the clipboard chip. */
    val ongoingLaunches: Int = 0,
    val clipLaunches: Int = 0,
) {
    val top4: Double? get() = ratio(rowLaunches, homeLaunches)
    val searchShare: Double? get() = ratio(searchLaunches, homeLaunches)
    val churn: Double? get() = ratio(changedSlots, rowSessions)
    val correctionRate: Double? get() = ratio(corrections, homeSessions)

    private fun ratio(a: Int, b: Int) = if (b == 0) null else a.toDouble() / b
}

object LiveMetrics {
    const val SLOTS = 4
    private val SEARCH_SOURCES = setOf("SEARCH", "APP_LIST")

    /**
     * Metrics for the screen sessions that started in `[start, end)` and pass [session] (an
     * experiment arm, which is stamped at the session's start). Launches and rows count through
     * their session, so a session that crosses a week boundary stays in the week it started in;
     * corrections count by their own time.
     */
    fun compute(d: MetricsData, start: Long, end: Long, session: (MSession) -> Boolean = { true }): LiveStats {
        val inWindow = d.sessions.filter { it.ts in start until end && session(it) }
        val ids = inWindow.mapTo(HashSet()) { it.id }

        val fromHome = d.launches.filter { it.homeOriginated && it.screenOnId in ids }
        val home = fromHome.filter { it.source != "ONGOING" }
        val row = home.count { it.source == "PREDICTION_ROW" }
        val search = home.count { it.source in SEARCH_SOURCES }

        // Unlock-to-app: the session's first launch after unlock, if home started it.
        val bySession = d.launches.groupBy { it.screenOnId }
        val times = ArrayList<Long>()
        for (s in inWindow) {
            val unlock = s.unlockTs ?: continue
            val first = bySession[s.id]?.firstOrNull { it.ts >= unlock } ?: continue
            if (!first.homeOriginated) continue
            val resumed = d.resumesBySession[s.id]?.firstOrNull { it.pkg == first.pkg && it.ts >= first.ts } ?: continue
            times += resumed.ts - unlock
        }
        times.sort()

        // Churn: each displayed row against the one displayed before it (in any earlier session).
        val displays = displays(d.shown)
        var changed = 0
        val rowSessions = HashSet<Long>()
        var prev: Array<String?>? = null
        for ((sid, slots) in displays) {
            if (sid in ids) {
                rowSessions += sid
                if (prev != null) changed += (0 until SLOTS).count { prev!![it] != slots[it] }
            }
            prev = slots
        }

        val corrections = d.corrections.count { it.ts in start until end }
        return LiveStats(
            homeLaunches = home.size,
            rowLaunches = row,
            searchLaunches = search,
            unlockN = times.size,
            unlockMedianMs = percentile(times, 0.5),
            unlockP75Ms = percentile(times, 0.75),
            rowSessions = rowSessions.size,
            changedSlots = changed,
            homeSessions = inWindow.count { it.homeShownTs != null },
            corrections = corrections,
            ongoingLaunches = fromHome.count { it.source == "ONGOING" },
            clipLaunches = fromHome.count { it.source == "CLIP" },
        )
    }

    /**
     * The displayed rows in order, as (screen session, slots 1–4). One display is one batch of
     * `Shown` rows; a new one starts when the session changes or a slot repeats.
     */
    fun displays(shown: List<MShown>): List<Pair<Long, Array<String?>>> {
        val out = ArrayList<Pair<Long, Array<String?>>>()
        var sid = Long.MIN_VALUE
        var cur: Array<String?>? = null
        val seen = HashSet<Int>()
        for (s in shown) {
            if (s.slot !in 1..SLOTS) continue
            if (cur == null || s.screenOnId != sid || s.slot in seen) {
                cur = arrayOfNulls(SLOTS)
                sid = s.screenOnId
                seen.clear()
                out += sid to cur
            }
            cur[s.slot - 1] = s.key
            seen += s.slot
        }
        return out
    }

    /** Nearest-rank percentile of sorted values; null when empty. */
    fun percentile(sorted: List<Long>, q: Double): Long? {
        if (sorted.isEmpty()) return null
        val rank = kotlin.math.ceil(q * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }
}
