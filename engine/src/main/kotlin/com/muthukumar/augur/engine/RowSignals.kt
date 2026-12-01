package com.muthukumar.augur.engine

import kotlin.math.abs

/**
 * What a copied clip is (step 5 idea 1), from `ClipDescription.getConfidenceScore` on the system's
 * own classification: Augur never reads the text to decide this. OTP and tracking numbers have no
 * TextClassifier entity type, so they can't be told apart without reading the text and aren't here.
 */
enum class ClipKind(val noun: String) {
    ADDRESS("an address"), PHONE("a phone number"), URL("a link"), EMAIL("an email address");

    companion object {
        /** A clip counts as fresh, for the chip and for L2's clip feature, this long after it was copied. */
        const val FRESH_MS = 10 * 60 * 1000L

        fun of(name: String?): ClipKind? = entries.firstOrNull { it.name == name }
    }
}

/** One clip home saw: when ([seenTs]), when it was copied ([clipTs]) and its [kind]. Never its text. */
data class ClipMark(val seenTs: Long, val clipTs: Long, val kind: String)

object ClipFeature {
    /**
     * The clip type a launch at [ts] happened with: the newest clip home had seen by then that was
     * copied within [ClipKind.FRESH_MS]. [clips] sorted by [ClipMark.seenTs]. The same rule counts
     * live launches, rebuilds the counts and replays, so they agree.
     */
    fun at(ts: Long, clips: List<ClipMark>): String? {
        var lo = 0
        var hi = clips.size
        while (lo < hi) { // first index with seenTs > ts
            val mid = (lo + hi) ushr 1
            if (clips[mid].seenTs <= ts) lo = mid + 1 else hi = mid
        }
        val c = clips.getOrNull(lo - 1) ?: return null
        return c.kind.takeIf { ts - c.clipTs in 0..ClipKind.FRESH_MS }
    }
}

/**
 * Bounce detection (step 5 idea 2): a predicted app that was tapped and left almost at once (home
 * is back within [BOUNCE_MS] of the tap). [BOUNCE_MS] is the ~2.5 s resumed-to-paused window plus
 * the open and close animations. A bounce is a strong NOT_NOW for that context.
 */
object Bounce {
    const val BOUNCE_MS = 3_000L

    fun isBounce(launchTs: Long, backTs: Long): Boolean = backTs - launchTs in 0..BOUNCE_MS

    /** Bounce rate per visible slot: bounces ÷ row launches from that slot. Slots without launches are left out. */
    fun ratePerSlot(rowLaunchSlots: List<Int>, bounceSlots: List<Int>): Map<Int, Double> {
        val launches = rowLaunchSlots.groupingBy { it }.eachCount()
        val bounces = bounceSlots.groupingBy { it }.eachCount()
        return launches.toSortedMap().mapValues { (slot, n) -> (bounces[slot] ?: 0).toDouble() / n }
    }
}

/**
 * Slots that keep their place (step 5 idea 5). After ranking, the row's apps are assigned to slots
 * so each lands as near as it can to its usual slot (the slot it was shown in most over the last
 * weeks), with rank 1 always in the first two slots. A small assignment problem, solved exactly
 * with the Hungarian algorithm (n ≤ 6).
 */
object SlotAssigner {
    /** Keeps the ranked order when nothing else decides; small enough never to outweigh one slot of distance. */
    private const val RANK_TIE = 0.01
    private const val FORBIDDEN = 1e6

    /**
     * [keys] are the row's apps in the row's own order (index 0 = rank 1: the follow-on or the best). [positions] are the 0-based slots
     * they may take (the row's slots, minus any held by exploration). [usual] maps a key to its usual
     * 0-based slot. Returns, per key in [keys], the position it takes.
     */
    fun assign(keys: List<String>, positions: List<Int>, usual: Map<String, Int>): List<Int> {
        require(keys.size <= positions.size) { "more apps than slots" }
        if (keys.isEmpty()) return emptyList()
        val cost = Array(keys.size) { i ->
            DoubleArray(positions.size) { j ->
                val pos = positions[j]
                if (i == 0 && pos > 1) FORBIDDEN
                else (usual[keys[i]]?.let { abs(pos - it).toDouble() } ?: 0.0) + RANK_TIE * abs(j - i)
            }
        }
        return hungarian(cost).map { positions[it] }
    }

    /**
     * Minimum-cost assignment of every row to a distinct column (rows ≤ columns), O(n²m). Returns the
     * column per row. The classic potentials formulation (e-maxx), 1-indexed internally.
     */
    fun hungarian(cost: Array<DoubleArray>): IntArray {
        val n = cost.size
        val m = cost.firstOrNull()?.size ?: 0
        require(n <= m)
        val u = DoubleArray(n + 1)
        val v = DoubleArray(m + 1)
        val p = IntArray(m + 1) // p[j] = row matched to column j (0 = none)
        val way = IntArray(m + 1)
        for (i in 1..n) {
            p[0] = i
            var j0 = 0
            val minv = DoubleArray(m + 1) { Double.POSITIVE_INFINITY }
            val used = BooleanArray(m + 1)
            do {
                used[j0] = true
                val i0 = p[j0]
                var delta = Double.POSITIVE_INFINITY
                var j1 = 0
                for (j in 1..m) {
                    if (used[j]) continue
                    val cur = cost[i0 - 1][j - 1] - u[i0] - v[j]
                    if (cur < minv[j]) { minv[j] = cur; way[j] = j0 }
                    if (minv[j] < delta) { delta = minv[j]; j1 = j }
                }
                for (j in 0..m) {
                    if (used[j]) { u[p[j]] += delta; v[j] -= delta } else minv[j] -= delta
                }
                j0 = j1
            } while (p[j0] != 0)
            do {
                val j1 = way[j0]
                p[j0] = p[j1]
                j0 = j1
            } while (j0 != 0)
        }
        val out = IntArray(n)
        for (j in 1..m) if (p[j] != 0) out[p[j] - 1] = j - 1
        return out
    }

    /**
     * The [row] with its apps moved to their assigned slots. The L3 slot ([Row.explored]) stays where
     * it is (its reward is measured there); empty slots fill what is left.
     */
    fun apply(row: Row, usual: Map<String, Int>): Row {
        val n = row.slots.size
        val fixed = row.slots.indexOfFirst { it != null && it.cand.key == row.explored }.takeIf { it >= 0 }
        val movable = row.slots.withIndex().filter { it.value != null && it.index != fixed }.map { it.value!! }
        if (movable.size < 2 && usual.isEmpty()) return row
        val positions = (0 until n).filter { it != fixed }
        val at = assign(movable.map { it.cand.key }, positions, usual)
        val slots = arrayOfNulls<Ranked>(n)
        if (fixed != null) slots[fixed] = row.slots[fixed]
        movable.forEachIndexed { i, r -> slots[at[i]] = r.copy(slot = at[i] + 1) }
        val slotOf = slots.withIndex().filter { it.value != null }.associate { it.value!!.cand.key to it.index + 1 }
        return row.copy(
            slots = slots.toList(),
            shown = row.shown.map { (rank, r) -> rank to (slotOf[r.cand.key]?.let { r.copy(slot = it) } ?: r) },
        )
    }

    /** The usual 0-based slot per key from (key, 1-based slot, times shown) rows: the slot shown most, lower on a tie. */
    fun usual(counts: List<Triple<String, Int, Int>>): Map<String, Int> =
        counts.groupBy { it.first }.mapValues { (_, l) -> l.sortedWith(compareByDescending<Triple<String, Int, Int>> { it.third }.thenBy { it.second }).first().second - 1 }
}
