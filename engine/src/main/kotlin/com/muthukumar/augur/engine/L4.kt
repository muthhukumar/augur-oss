package com.muthukumar.augur.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.exp
import kotlin.random.Random

/**
 * L4's features for one candidate (spec): the crosses pkg×hour-block, pkg×place, pkg×motion,
 * pkg×prev and pkg×headphones (one-hot), plus the L0–L2 log-probabilities as dense features.
 * The hour block is the 4-hour block of the day, the same block as the context bucket.
 */
object L4Features {
    val DENSE = listOf(Rung.L0, Rung.L1, Rung.L2)

    fun crosses(ctx: Ctx, key: String): List<String> = listOf(
        "hb:${(ctx.hourOfWeek % 24) / 4}|$key",
        "pl:${ctx.placeId ?: "none"}|$key",
        "mo:${ctx.motion}|$key",
        "pv:${ctx.prevPkg ?: Features.UNLOCK}|$key",
        "hp:${if (ctx.headphones) 1 else 0}|$key",
    )
}

/** The trained weights: a bias, one weight per cross seen in training, and one per dense feature. */
class LinearModel(val bias: Double, val sparse: Map<String, Double>, val dense: DoubleArray) {

    fun logit(ctx: Ctx, key: String, lp: DoubleArray): Double {
        var z = bias
        for (f in L4Features.crosses(ctx, key)) z += sparse[f] ?: 0.0
        for (j in dense.indices) z += dense[j] * lp[j]
        return z
    }

    /** Stored as `LinearModel.weights`: sorted, so the same model always gives the same bytes. */
    fun encode(): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(FORMAT)
            out.writeDouble(bias)
            out.writeInt(dense.size)
            dense.forEach(out::writeDouble)
            val keys = sparse.keys.sorted()
            out.writeInt(keys.size)
            for (k in keys) { out.writeUTF(k); out.writeDouble(sparse.getValue(k)) }
        }
        return bytes.toByteArray()
    }

    companion object {
        private const val FORMAT = 1

        fun decode(bytes: ByteArray): LinearModel = DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            check(input.readInt() == FORMAT) { "unknown L4 model format" }
            val bias = input.readDouble()
            val dense = DoubleArray(input.readInt()) { input.readDouble() }
            val n = input.readInt()
            val sparse = HashMap<String, Double>(n * 2)
            repeat(n) { sparse[input.readUTF()] = input.readDouble() }
            LinearModel(bias, sparse, dense)
        }
    }
}

/**
 * L4, the learned ranker: the logistic model's logits, softmaxed over the candidates. Without a
 * trained model every candidate gets the same score, so L4 changes nothing. It gives no reason of
 * its own (the spec's templates are L1's and L2's); the blended reason comes from another rung.
 */
class L4Scorer(private val base: Map<Rung, Scorer>, var model: LinearModel? = null) : Scorer {
    override val rung = Rung.L4

    override fun logProbs(ctx: Ctx, cands: List<Cand>): DoubleArray =
        logProbsFrom(ctx, cands, L4Features.DENSE.map { base.getValue(it).logProbs(ctx, cands) })

    /** With the L0–L2 log-probabilities already worked out ([lps] in [L4Features.DENSE] order). */
    fun logProbsFrom(ctx: Ctx, cands: List<Cand>, lps: List<DoubleArray>): DoubleArray {
        val m = model ?: return logSoftmax(DoubleArray(cands.size))
        val lp = DoubleArray(lps.size)
        return logSoftmax(DoubleArray(cands.size) { i ->
            for (j in lps.indices) lp[j] = lps[j][i]
            m.logit(ctx, cands[i].key, lp)
        })
    }

    override fun onLaunch(ctx: Ctx, launched: Cand, shown: List<Cand>) = Unit // trained weekly, not online

    override fun explain(ctx: Ctx, cand: Cand): Reason? = null
}

/** One training example: the crosses that fire, the L0–L2 log-probabilities, launched (1) or not (0). */
class L4Example(val sparse: List<String>, val dense: DoubleArray, val label: Double)

/**
 * SGD on the logistic loss (spec: lr 0.05, L2 1e-4, 5 epochs over the last 8 weeks, weekly).
 * Each epoch visits the examples in a seeded shuffle, so the same examples give the same model.
 */
object L4Trainer {
    const val LR = 0.05
    const val L2 = 1e-4
    const val EPOCHS = 5
    const val SEED = 4L
    /** Spec: 10 random candidates per launch join the shown-but-not-launched negatives. */
    const val RANDOM_NEGATIVES = 10
    const val TRAIN_WINDOW_MS = 8L * 7 * 24 * 60 * 60 * 1000

    fun train(examples: List<L4Example>, epochs: Int = EPOCHS, lr: Double = LR, l2: Double = L2, seed: Long = SEED): LinearModel {
        val sparse = HashMap<String, Double>()
        val dense = DoubleArray(L4Features.DENSE.size)
        var bias = 0.0
        val order = IntArray(examples.size) { it }
        for (epoch in 0 until epochs) {
            val rnd = Random(seed * 31 + epoch)
            for (i in order.indices.reversed()) { // Fisher–Yates
                val j = rnd.nextInt(i + 1)
                val t = order[i]; order[i] = order[j]; order[j] = t
            }
            for (idx in order) {
                val ex = examples[idx]
                var z = bias
                for (f in ex.sparse) z += sparse[f] ?: 0.0
                for (j in dense.indices) z += dense[j] * ex.dense[j]
                val g = sigmoid(z) - ex.label
                bias -= lr * g
                for (f in ex.sparse) {
                    val w = sparse[f] ?: 0.0
                    sparse[f] = w - lr * (g + l2 * w)
                }
                for (j in dense.indices) dense[j] -= lr * (g * ex.dense[j] + l2 * dense[j])
            }
        }
        return LinearModel(bias, sparse, dense)
    }

    private fun sigmoid(z: Double): Double {
        val c = z.coerceIn(-30.0, 30.0)
        return 1.0 / (1.0 + exp(-c))
    }
}
