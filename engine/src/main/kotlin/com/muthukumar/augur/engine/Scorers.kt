package com.muthukumar.augur.engine

import kotlin.math.exp
import kotlin.math.ln

/**
 * L0, recency-weighted frequency: `logit = ln(c_now + 0.1) + β·e^(−age/τ)`, softmax over the
 * candidates. `c` decays with half-life H and gains 1 per launch ([Counts.apply]).
 */
class L0Scorer(
    private val counts: Counts,
    private val beta: Double = 1.0,
    private val tauMs: Long = 30 * 60 * 1000L,
) : Scorer {
    override val rung = Rung.L0

    override fun logProbs(ctx: Ctx, cands: List<Cand>): DoubleArray =
        logSoftmax(DoubleArray(cands.size) { logit(ctx.ts, cands[it].key) })

    fun logit(now: Long, key: String): Double = ln(counts.decayedAt(key, now) + 0.1) + recency(now, key)

    private fun recency(now: Long, key: String): Double {
        val last = counts.lastTs(key) ?: return 0.0
        return beta * exp(-(now - last).coerceAtLeast(0).toDouble() / tauMs)
    }

    override fun onLaunch(ctx: Ctx, launched: Cand, shown: List<Cand>) = Unit // shared Counts, updated by Engine

    override fun explain(ctx: Ctx, cand: Cand): Reason? {
        val last = counts.lastTs(cand.key) ?: return null
        if (recency(ctx.ts, cand.key) >= RECENT_TERM) return Reason.Recent((ctx.ts - last).coerceAtLeast(0))
        val c = counts.decayedAt(cand.key, ctx.ts)
        return if (c >= 1.0) Reason.Frequent(c) else null
    }

    private companion object {
        /** The recency term outweighs typical count differences: opened within about 70 minutes. */
        const val RECENT_TERM = 0.1
    }
}

/**
 * L1, Markov transitions: `p(next | prev) = (n(prev,next) + α) / (n(prev) + α·|A|)`, prev =
 * `__UNLOCK__` at session start. `n(prev)` is summed over the candidates, so the probabilities
 * sum to exactly 1 over them.
 */
class L1Scorer(private val counts: Counts, private val alpha: Double = 1.0) : Scorer {
    override val rung = Rung.L1

    override fun logProbs(ctx: Ctx, cands: List<Cand>): DoubleArray {
        val prev = ctx.prevPkg ?: Features.UNLOCK
        val n = DoubleArray(cands.size) { counts.transition(prev, cands[it].key) }
        val denom = n.sum() + alpha * cands.size
        return DoubleArray(cands.size) { ln((n[it] + alpha) / denom) }
    }

    override fun onLaunch(ctx: Ctx, launched: Cand, shown: List<Cand>) = Unit

    override fun explain(ctx: Ctx, cand: Cand): Reason? {
        val prev = ctx.prevPkg ?: Features.UNLOCK
        val times = counts.transition(prev, cand.key)
        if (times < 2.0) return null
        val total = counts.transitions[prev]?.values?.sum() ?: return null
        return Reason.After(prev, times, total)
    }
}

/**
 * L2, naive Bayes over context features: `ln p(a) + Σ_f ln p(f | a)`, with
 * `p(f | a) = (n(f,a) + 1) / (n(a) + |V_f|)`. Normalised over the candidates.
 */
class L2Scorer(private val counts: Counts, private val useClip: Boolean = true) : Scorer {
    override val rung = Rung.L2

    override fun logProbs(ctx: Ctx, cands: List<Cand>): DoubleArray {
        val keys = Features.forQuery(ctx, useClip)
        val vocab = keys.map { vocab(Family.of(it)!!, ctx, cands.size) }
        val out = DoubleArray(cands.size)
        for (i in cands.indices) {
            val a = cands[i].key
            val na = counts.launches(a)
            var s = ln(na + 1.0) // prior; its denominator is the same for every candidate
            for (k in keys.indices) s += ln((counts.feature(keys[k], a) + 1.0) / (na + vocab[k]))
            out[i] = s
        }
        return logSoftmax(out)
    }

    /** `|V_f|`: hour-of-week 168; binary features 2; motion 6; places seen (+ this one); prev = apps + unlock. */
    private fun vocab(f: Family, ctx: Ctx, nCands: Int): Double = when (f) {
        Family.HOUR -> 168.0
        Family.WEEKEND, Family.HEADPHONES, Family.CHARGING -> 2.0
        Family.MOTION -> 6.0
        Family.PLACE -> (counts.placeKeys + Features.place(ctx.placeId)).size.toDouble()
        Family.PREV -> nCands + 1.0
        Family.CLIP -> ClipKind.entries.size.toDouble()
    }

    override fun onLaunch(ctx: Ctx, launched: Cand, shown: List<Cand>) = Unit

    /** The context feature with the largest log-likelihood ratio `ln p(f|a) − ln p(f)`. */
    override fun explain(ctx: Ctx, cand: Cand): Reason? {
        val a = cand.key
        val na = counts.launches(a)
        if (na < 1.0) return null
        val total = counts.totalLaunches()
        val nApps = counts.apps.size
        var best: Reason.Feature? = null
        var bestLlr = 0.0
        for (key in Features.forQuery(ctx, useClip)) {
            val family = Family.of(key)!!
            if (key in UNINFORMATIVE) continue
            val hits = counts.feature(key, a)
            if (hits < 1.0) continue
            val v = vocab(family, ctx, nApps)
            val llr = ln((hits + 1.0) / (na + v)) - ln((counts.featureTotal(key) + 1.0) / (total + v))
            if (llr > bestLlr) {
                bestLlr = llr
                best = Reason.Feature(family, key.removePrefix(family.prefix), hits, na)
            }
        }
        return best
    }

    private companion object {
        /** Values that make a poor "why": no known place, unknown motion, and the absence of a signal. */
        val UNINFORMATIVE = setOf("place:none", "motion:UNKNOWN", "headphones:0", "charging:0")
    }
}
