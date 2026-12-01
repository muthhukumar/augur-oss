package com.muthukumar.augur.engine

import kotlin.math.exp
import kotlin.math.ln

/** Blend weights per rung. Defaults from the spec; the replay grid search tunes them. */
data class Weights(val w: Map<Rung, Double>) {
    operator fun get(r: Rung): Double = w[r] ?: 0.0

    companion object {
        /** Spec defaults (w0 1.0, w1 0.5, w2 1.0, w4 1.0); the notification boost starts at 1.0. L3 has no weight. */
        val DEFAULT = Weights(mapOf(Rung.L0 to 1.0, Rung.L1 to 0.5, Rung.L2 to 1.0, Rung.L4 to 1.0, Rung.NB to 1.0))
    }
}

/**
 * The scorers over one shared [Counts], plus the blender. Live, the counts are loaded from the
 * database; in replay they are built by streaming launches through [onLaunch]. [model] is L4's
 * trained weights (none yet: L4 scores every candidate the same).
 */
class Engine(
    val counts: Counts = Counts(),
    model: LinearModel? = null,
    beta: Double = 1.0,
    tauMs: Long = 30 * 60 * 1000L,
    alpha: Double = 1.0,
    /** L2 reads the fresh clip's type (step 5 idea 1). Replay runs it off too, to compare. */
    useClip: Boolean = true,
) {
    private val base: Map<Rung, Scorer> = linkedMapOf(
        Rung.L0 to L0Scorer(counts, beta, tauMs),
        Rung.L1 to L1Scorer(counts, alpha),
        Rung.L2 to L2Scorer(counts, useClip),
    )
    val l4 = L4Scorer(base, model)
    val scorers: Map<Rung, Scorer> = base + (Rung.L4 to l4) + (Rung.NB to NBScorer())

    fun logProbs(rung: Rung, ctx: Ctx, cands: List<Cand>): DoubleArray = scorers.getValue(rung).logProbs(ctx, cands)

    /** Every rung in [rungs], with L0–L2 worked out once and reused by L4. */
    fun logProbs(rungs: Collection<Rung>, ctx: Ctx, cands: List<Cand>): Map<Rung, DoubleArray> {
        val out = LinkedHashMap<Rung, DoubleArray>()
        val needBase = if (Rung.L4 in rungs) L4Features.DENSE else emptyList()
        for (r in (rungs.filter { it in base } + needBase).distinct()) out[r] = logProbs(r, ctx, cands)
        if (Rung.L4 in rungs) out[Rung.L4] = l4.logProbsFrom(ctx, cands, L4Features.DENSE.map { out.getValue(it) })
        if (Rung.NB in rungs) out[Rung.NB] = logProbs(Rung.NB, ctx, cands)
        return out
    }

    /**
     * Ranks [cands] by `score = Σ w_r · logProb_r` over the [enabled] rungs; `p` is the softmax of
     * the score. Ties go to the smaller key, so a ranking is deterministic. Reasons are worked out
     * for the first [explainTop] only.
     */
    fun rank(ctx: Ctx, cands: List<Cand>, enabled: Set<Rung>, weights: Weights = Weights.DEFAULT, explainTop: Int = 12): List<Ranked> {
        if (cands.isEmpty()) return emptyList()
        val rungs = scorers.keys.filter { it in enabled } // L3 is a slot policy, not a scorer
        val all = logProbs(rungs, ctx, cands)
        val lps = rungs.map { all.getValue(it) }
        val score = DoubleArray(cands.size) { i -> rungs.indices.sumOf { r -> weights[rungs[r]] * lps[r][i] } }
        val p = softmax(score)
        val order = cands.indices.sortedWith(compareByDescending<Int> { score[it] }.thenBy { cands[it].key })
        val uniform = ln(1.0 / cands.size)
        return order.mapIndexed { pos, i ->
            val reason = if (pos >= explainTop) null else {
                // The rung with the largest blended contribution (lift over uniform) that has a reason.
                rungs.indices.sortedByDescending { r -> weights[rungs[r]] * (lps[r][i] - uniform) }
                    .firstNotNullOfOrNull { r -> scorers.getValue(rungs[r]).explain(ctx, cands[i]) }
            }
            Ranked(cands[i], p[i], reason)
        }
    }

    /** Applies one launch to the shared counts. [ctx] is the context it happened in. */
    fun onLaunch(ctx: Ctx, launched: Cand, shown: List<Cand> = emptyList()) {
        counts.apply(launched.key, ctx.ts, ctx.toLaunchFeatures())
        scorers.values.forEach { it.onLaunch(ctx, launched, shown) }
    }
}

fun Ctx.toLaunchFeatures() = LaunchFeatures(hourOfWeek, isWeekend, placeId, motion, headphones, charging, prevPkg, clip)

internal fun softmax(x: DoubleArray): DoubleArray {
    val lp = logSoftmax(x)
    return DoubleArray(lp.size) { exp(lp[it]) }
}
