package com.muthukumar.augur.engine

import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * L3's Beta parameters per (candidate key, context bucket), prior Beta(1, 1) (spec: `BanditArm`).
 * Live, they are loaded from the database; in replay they start at the prior and learn in time order.
 */
class BanditArms {
    class Arm(var alpha: Double = 1.0, var beta: Double = 1.0)

    private val arms = HashMap<String, Arm>()

    fun arm(key: String, bucket: String): Arm = arms[id(key, bucket)] ?: PRIOR

    fun load(key: String, bucket: String, alpha: Double, beta: Double) { arms[id(key, bucket)] = Arm(alpha, beta) }

    /** Spec reward: launched from slot 4 within 30 s → α += 1, otherwise β += 1. */
    fun reward(key: String, bucket: String, hit: Boolean) {
        val a = arms.getOrPut(id(key, bucket)) { Arm() }
        if (hit) a.alpha += 1.0 else a.beta += 1.0
    }

    private fun id(key: String, bucket: String) = "$bucket\u0000$key"

    private companion object { val PRIOR = Arm() }
}

/**
 * L3, Thompson sampling for slot 4 only (spec): for the candidates ranked 4–12, draw
 * `θ ~ Beta(α, β)` for (key, bucket) and show the max. [random] is seeded in replay, so a replay
 * is deterministic; live it is unseeded.
 */
class Thompson(private val arms: BanditArms, private val random: Random) {

    /**
     * Picks from [pool] (the candidates ranked 4–12 that slots 1–3 don't show, best first). Draws
     * happen in pool order, so the same seed and pool always give the same pick. Ties go to the
     * better-ranked candidate.
     */
    fun pick(pool: List<Ranked>, bucket: String): Ranked? {
        var best: Ranked? = null
        var bestTheta = Double.NEGATIVE_INFINITY
        for (r in pool) {
            val a = arms.arm(r.cand.key, bucket)
            val theta = BetaSampler.sample(a.alpha, a.beta, random)
            if (theta > bestTheta) { bestTheta = theta; best = r }
        }
        return best
    }

    companion object {
        /** Ranks (1-based, among the eligible) L3 chooses from. */
        val POOL = 4..12

        /** The pool for a row of [slots] slots: the explored (last) slot's rank up to 8 ranks below it. */
        fun pool(slots: Int): IntRange = if (slots == 4) POOL else slots..(slots + 8)
        /** Spec: launched from slot 4 within 30 s of the row showing it. */
        const val REWARD_MS = 30_000L
    }
}

/** Beta(α, β) = X / (X + Y), X ~ Gamma(α), Y ~ Gamma(β). L3's α and β are always ≥ 1. */
object BetaSampler {
    fun sample(alpha: Double, beta: Double, random: Random): Double {
        val x = gamma(alpha, random)
        val y = gamma(beta, random)
        return x / (x + y)
    }

    /** Marsaglia–Tsang for shape ≥ 1, with a Box–Muller normal (pure Kotlin, so replay is reproducible). */
    fun gamma(shape: Double, random: Random): Double {
        require(shape >= 1.0) { "shape $shape < 1" }
        val d = shape - 1.0 / 3.0
        val c = 1.0 / sqrt(9.0 * d)
        while (true) {
            var x: Double
            var v: Double
            do {
                x = normal(random)
                v = 1.0 + c * x
            } while (v <= 0.0)
            v = v * v * v
            val u = random.nextDouble()
            if (u < 1.0 - 0.0331 * x * x * x * x) return d * v
            if (ln(u) < 0.5 * x * x + d * (1.0 - v + ln(v))) return d * v
        }
    }

    private fun normal(random: Random): Double {
        var u: Double
        do { u = random.nextDouble() } while (u <= 0.0)
        val v = random.nextDouble()
        return sqrt(-2.0 * ln(u)) * kotlin.math.cos(2.0 * Math.PI * v)
    }
}
