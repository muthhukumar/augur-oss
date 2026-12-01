package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.Rung
import com.muthukumar.augur.engine.Weights

/**
 * One rung's decision. [auto] is what the +2-point rule says (an override can differ), and
 * [without]/[with] are the top-4 numbers it compared (null when there weren't enough launches).
 */
data class RungDecision(
    val rung: Rung,
    val on: Boolean,
    val reason: String,
    val overridden: Boolean = false,
    val auto: Boolean = on,
    val without: Double? = null,
    val with: Double? = null,
    val n: Int = 0,
)

/** Which rungs are on, why, and the blend weights to use live. */
data class FlagDecision(val enabled: Set<Rung>, val rungs: List<RungDecision>, val weights: Weights)

/**
 * Spec: a rung is on only if the latest replay shows `top4(with) − top4(without) ≥ 2.0` points
 * with at least 300 held-out home-originated launches. L0 is always on. Rungs are tried in order
 * (L1, then L2), each against the rungs already on, so "without" is always the live baseline.
 * A manual override wins and its reason says what the replay would have decided.
 */
class FlagController(private val minLaunches: Int = MIN_LAUNCHES, private val minGainPoints: Double = MIN_GAIN_POINTS) {

    fun decide(n: Int, evaluate: (Set<Rung>) -> Metrics, overrides: Map<Rung, Boolean> = emptyMap()): Pair<Set<Rung>, List<RungDecision>> {
        val enabled = linkedSetOf(Rung.L0)
        val out = mutableListOf(RungDecision(Rung.L0, true, "Baseline. Always on.", n = n))
        for (rung in LADDER) {
            var without: Double? = null
            var with: Double? = null
            val (auto, why) = if (n < minLaunches) {
                false to "Needs $minLaunches home launches in the held-out week; has $n"
            } else {
                without = evaluate(enabled).top4
                with = evaluate(enabled + rung).top4
                val gain = with - without
                (gain >= minGainPoints) to "Top-4 %.1f%% → %.1f%% (%+.1f points; needs +%.1f)".format(without, with, gain, minGainPoints)
            }
            val forced = overrides[rung]
            val on = forced ?: auto
            val reason = if (forced == null) why else overrideReason(forced, auto, why)
            if (on) enabled += rung
            out += RungDecision(rung, on, reason, overridden = forced != null, auto = auto, without = without, with = with, n = n)
        }
        return enabled to out
    }

    companion object {
        const val MIN_LAUNCHES = 300
        const val MIN_GAIN_POINTS = 2.0
        /** Tried in this order, each against the rungs already on. */
        val LADDER = listOf(Rung.L1, Rung.L2, Rung.L3, Rung.L4, Rung.NB)

        fun overrideReason(forced: Boolean, auto: Boolean, why: String) =
            "Manual override: ${if (forced) "on" else "off"}. Replay says ${if (auto) "on" else "off"}: $why"
    }
}

/** One `ReplayResult` row. */
data class ResultRow(val label: String, val scope: Scope, val metrics: Metrics, val window: Window)

/** [l4Examples]: how many training examples L4's model had (the 8 weeks before the window). */
data class ReplayReport(val window: Window, val rows: List<ResultRow>, val decision: FlagDecision, val l4Examples: Int = 0)

/**
 * One full replay run: every configuration for both scopes, the flag decision (home-originated
 * launches only, per spec), and the weight grid search over the rungs that are on.
 */
class ReplayRun(private val harness: ReplayHarness, private val flags: FlagController = FlagController()) {

    fun run(data: ReplayData, window: Window, overrides: Map<Rung, Boolean> = emptyMap()): ReplayReport {
        val rows = ArrayList<ResultRow>()

        // L4 as the weekly job would have trained it when the window began: no data from inside it.
        val training = L4Training(harness)
        val examples = training.examples(data, window.start)
        val model = if (examples.any { it.label > 0.0 }) com.muthukumar.augur.engine.L4Trainer.train(examples) else null

        // HOME: the spec's evaluation, and the only scope that switches rungs.
        val home = harness.collect(data, window, Scope.HOME, model)
        val memo = LinkedHashMap<Set<Rung>, Metrics>()
        fun blend(rungs: Set<Rung>) = memo.getOrPut(rungs) { harness.evaluate(home, Config.Blend(rungs)) }
        FIXED.forEach { blend(it) }
        val (enabled, decisions) = flags.decide(home.size, ::blend, overrides)
        memo.forEach { (rungs, m) -> rows += ResultRow(Config.Blend(rungs).label, Scope.HOME, m, window) }
        rows += ResultRow(Config.Recent.label, Scope.HOME, harness.evaluate(home, Config.Recent), window)
        rows += ResultRow(Config.Frequent.label, Scope.HOME, harness.evaluate(home, Config.Frequent), window)
        rows += clipCheck(data, window, model, home)
        var weights = Weights.DEFAULT
        if (enabled.size >= 2) {
            val (w, m) = harness.tune(home, enabled)
            weights = w
            rows += ResultRow(Config.Blend(enabled, w, tuned = true).label, Scope.HOME, m, window)
        }

        // ALL: every launch in the window, home-originated or not. Informational only.
        val all = harness.collect(data, window, Scope.ALL, model)
        for (c in FIXED.map { Config.Blend(it) } + Config.Recent + Config.Frequent) {
            rows += ResultRow(c.label, Scope.ALL, harness.evaluate(all, c), window)
        }
        val (w, m) = harness.tune(all, CONTEXT)
        rows += ResultRow(Config.Blend(CONTEXT, w, tuned = true).label, Scope.ALL, m, window)

        return ReplayReport(window, rows, FlagDecision(enabled, decisions, weights), examples.size)
    }

    /**
     * Step 5 idea 1's check: L0+L1+L2 with the clip feature off, over every home launch and over the
     * launches made with a fresh clip (CLIP), next to the same with it on. Informational: the
     * feature only acts while a clip is fresh, so it stays on unless these rows say otherwise.
     */
    private fun clipCheck(data: ReplayData, window: Window, model: com.muthukumar.augur.engine.LinearModel?, home: List<EvalPoint>): List<ResultRow> {
        val off = harness.withoutClip().collect(data, window, Scope.HOME, model)
        val config = Config.Blend(CONTEXT)
        val label = config.label
        return listOf(
            ResultRow("$label NO-CLIP", Scope.HOME, harness.evaluate(off, config), window),
            ResultRow("$label CLIP", Scope.HOME, harness.evaluate(home.filter { it.clip != null }, config), window),
            ResultRow("$label NO-CLIP CLIP", Scope.HOME, harness.evaluate(off.filter { it.clip != null }, config), window),
        )
    }

    companion object {
        private val CONTEXT = setOf(Rung.L0, Rung.L1, Rung.L2)
        /**
         * The spec's configurations: L0 alone, L0+L1, L0+L1+L2, +L3 (simulated), +L4, plus the
         * notification boost on the same base. RECENT and FREQUENT are added as references.
         */
        val FIXED = listOf(
            setOf(Rung.L0), setOf(Rung.L0, Rung.L1), CONTEXT,
            CONTEXT + Rung.L3, CONTEXT + Rung.L4, CONTEXT + Rung.NB,
        )
    }
}
