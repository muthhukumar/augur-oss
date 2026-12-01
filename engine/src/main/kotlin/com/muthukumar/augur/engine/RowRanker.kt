package com.muthukumar.augur.engine

data class RowConfig(
    /** Confidence τ: a slot is filled only by a candidate with p ≥ τ. */
    val tau: Double = 0.05,
    /** A challenger replaces an app that keeps its slot only if its p is more than this multiple. */
    val stickiness: Double = 1.15,
    /** L1's best candidate takes slot 1 when its L1 probability is at least this. */
    val followOnP: Double = 0.35,
    val slots: Int = 4,
    /** An app keeps its slot only while it stays in this many top ranks. */
    val stickyTop: Int = 8,
    /** `Shown` rows are written down to this rank (MRR and L4 negatives need them). */
    val logDepth: Int = 12,
)

/**
 * The corrections and guardrails that remove candidates. Keys are [Cand.key]s, except
 * [focusTagged], which holds packages: a tagged app's shortcuts are hidden with it.
 * - [focusTagged] only applies while [focusActive];
 * - [neverHere]: `NEVER_HERE` at the current place;
 * - [notNow]: `NOT_NOW` in this context bucket within the last 2 hours.
 */
data class Filters(
    val focusActive: Boolean = false,
    val focusTagged: Set<String> = emptySet(),
    val neverHere: Set<String> = emptySet(),
    val notNow: Set<String> = emptySet(),
) {
    fun removes(c: Cand) = (focusActive && c.pkg in focusTagged) || c.key in neverHere || c.key in notNow

    companion object {
        const val NOT_NOW_MS = 2 * 60 * 60 * 1000L
    }
}

/**
 * [slots]: what the row shows, null for an empty slot. [more]: ranks 5–8 for the row's second
 * page (slots 5–8). [shown]: everything to log as `Shown`, with its 1-based rank among the eligible.
 */
data class Row(
    val slots: List<Ranked?>,
    val more: List<Ranked>,
    val shown: List<Pair<Int, Ranked>>,
    /** The key L3 put in slot 4 (its reward is decided by what happens next), or null. */
    val explored: String? = null,
) {
    val keys: List<String?> get() = slots.map { it?.cand?.key }
}

/**
 * Builds the prediction row ([RowConfig.slots], 4 by default; 0–6 from the home layout) from a blended ranking (spec: `RowRanker`). Run on screen-on
 * and on return home only, never while the row is visible.
 */
class RowRanker(private val config: RowConfig = RowConfig()) {

    /**
     * @param ranked the blended ranking, best first ([Engine.rank]).
     * @param previous the keys the row showed last time, by slot (null = empty).
     * @param followOn L1's best candidate and its L1 probability, if L1 is on and prev is set.
     * @param explore L3, when it is on: picks slot 4 from the candidates ranked 4–12 that slots 1–3
     *   don't show ([Thompson.pick]). Slot 4 then isn't kept by stickiness or held to τ.
     */
    fun rank(
        ranked: List<Ranked>,
        filters: Filters,
        previous: List<String?> = emptyList(),
        followOn: Ranked? = null,
        explore: ((List<Ranked>) -> Ranked?)? = null,
    ): Row {
        // A row of 0 or 1 slots has no slot to spare for exploration.
        val explorer = explore?.takeIf { config.slots >= 2 }
        // 1. Filter.
        val eligible = ranked.filterNot { filters.removes(it.cand) }
        val byKey = eligible.associateBy { it.cand.key }
        val topKeys = eligible.take(config.stickyTop).map { it.cand.key }.toSet()
        val slots = arrayOfNulls<Ranked>(config.slots)
        val placed = HashSet<String>()

        // 2. Follow-on takes slot 1.
        if (config.slots > 0 && followOn != null && followOn.p >= config.followOnP) {
            byKey[followOn.cand.key]?.let { slots[0] = it; placed += it.cand.key }
        }

        // 4. Stickiness: an app still in the top 8 (and still confident) is reserved for its old slot.
        val chosen = if (explorer == null) config.slots else config.slots - 1 // slots ranked by blend
        val reserved = HashMap<Int, Ranked>()
        previous.forEachIndexed { i, key ->
            if (i >= chosen || key == null || key in placed || key !in topKeys) return@forEachIndexed
            val r = byKey.getValue(key)
            if (r.p >= config.tau) reserved[i] = r
        }

        // 3 + 5. Fill each slot with the best confident candidate, unless the reserved app holds it.
        for (i in 0 until chosen) {
            if (slots[i] != null) continue
            val reservedKeys = reserved.values.mapTo(HashSet()) { it.cand.key }
            val challenger = eligible.firstOrNull { it.p >= config.tau && it.cand.key !in placed && it.cand.key !in reservedKeys }
            val keeper = reserved.remove(i)
            val pick = when {
                keeper == null -> challenger
                challenger != null && challenger.p > config.stickiness * keeper.p -> challenger
                else -> keeper
            }
            if (pick != null) { slots[i] = pick; placed += pick.cand.key }
        }

        // 5. Exploration: L3 fills slot 4 from ranks 4–12.
        var explored: String? = null
        if (explorer != null && slots[config.slots - 1] == null) {
            val pool = eligible.withIndex().filter { (it.index + 1) in Thompson.pool(config.slots) && it.value.cand.key !in placed }.map { it.value }
            explorer(pool)?.let { pick ->
                slots[config.slots - 1] = pick.copy(reason = Reason.Explore(pick.reason))
                placed += pick.cand.key
                explored = pick.cand.key
            }
        }

        // Ranks 5–8, behind a horizontal swipe: the best four the row doesn't show. Asked for, so
        // the confidence rule doesn't apply.
        val more = eligible.filter { it.cand.key !in placed }.take(config.slots)
            .mapIndexed { i, r -> r.copy(slot = config.slots + i + 1) }

        // 6. Log every slot and every candidate down to rank 12.
        val slotOf = slots.withIndex().filter { it.value != null }.associate { it.value!!.cand.key to it.index + 1 } +
            more.associate { it.cand.key to it.slot }
        val rankOf = eligible.withIndex().associate { it.value.cand.key to it.index + 1 }
        val shown = (eligible.take(config.logDepth) + slots.filterNotNull() + more).distinctBy { it.cand.key }
            .map { rankOf.getValue(it.cand.key) to it.copy(slot = slotOf[it.cand.key] ?: 0) }
        return Row(slots.map { r -> r?.let { it.copy(slot = slotOf.getValue(it.cand.key)) } }, more, shown, explored)
    }
}
