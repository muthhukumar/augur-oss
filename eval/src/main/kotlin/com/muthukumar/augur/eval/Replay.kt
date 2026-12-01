package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.BanditArms
import com.muthukumar.augur.engine.BoostTracker
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.ContextBucket
import com.muthukumar.augur.engine.Counts
import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.Engine
import com.muthukumar.augur.engine.HourOfWeek
import com.muthukumar.augur.engine.L4Example
import com.muthukumar.augur.engine.L4Features
import com.muthukumar.augur.engine.L4Trainer
import com.muthukumar.augur.engine.LinearModel
import com.muthukumar.augur.engine.Note
import com.muthukumar.augur.engine.Ranked
import com.muthukumar.augur.engine.Rung
import com.muthukumar.augur.engine.Thompson
import com.muthukumar.augur.engine.Weights
import java.time.ZoneId
import kotlin.random.Random

/** One `Launch` row, as replay needs it. */
data class RLaunch(
    val id: Long,
    val ts: Long,
    val pkg: String,
    val screenOnId: Long,
    val homeOriginated: Boolean,
    /** Set for a shortcut launched through Augur: counted under `pkg/shortcutId`, like live. */
    val shortcutId: String? = null,
    /** `LaunchSource` name. ONGOING launches (the ongoing pill) are counted but never scored: they aren't guesses. */
    val source: String? = null,
) {
    val scored: Boolean get() = source != "ONGOING"
    val key: String get() = if (shortcutId == null) pkg else "$pkg/$shortcutId"
}

/** The screen session's context (`ScreenOn` → `ContextSnapshot`) a launch happened in. */
data class RContext(val placeId: Long?, val motion: String, val headphones: Boolean, val charging: Boolean)

/**
 * The raw tables replay reads. Only raw rows: derived (and seeded) counts are never read, so
 * seeding is excluded by construction. [notes] are `NotificationEvent` rows (the boost); [shown]
 * is each screen session's `Shown` ROW keys (L4's shown-but-not-launched negatives).
 */
class ReplayData(
    launches: List<RLaunch>,
    val contexts: Map<Long, RContext>,
    notes: List<Note> = emptyList(),
    val shown: Map<Long, List<String>> = emptyMap(),
    /** `ClipSeen` rows (step 5 idea 1): the clip feature of each launch. */
    clips: List<com.muthukumar.augur.engine.ClipMark> = emptyList(),
) {
    val clips: List<com.muthukumar.augur.engine.ClipMark> = clips.sortedWith(compareBy<com.muthukumar.augur.engine.ClipMark> { it.seenTs }.thenBy { it.clipTs })
    val launches: List<RLaunch> = launches.sortedWith(compareBy<RLaunch> { it.ts }.thenBy { it.id })
    val notes: List<Note> = notes.sortedWith(compareBy<Note> { it.ts }.thenBy { it.pkg }.thenBy { it.sender }.thenBy { it.conversation })
}

data class Window(val start: Long, val end: Long) {
    operator fun contains(ts: Long) = ts in start..end

    companion object {
        /** The held-out window: the [holdoutMs] before [end]. */
        fun endingAt(end: Long, holdoutMs: Long) = Window(end - holdoutMs, end)
    }
}

/** Which launches are scored. The spec scores home-originated launches; ALL also scores the rest. */
enum class Scope { HOME, ALL }

/** A configuration under test. */
sealed interface Config {
    val label: String

    /** [rungs] may include L3: slot 4 then comes from a simulated bandit. L3 has no weight. */
    data class Blend(val rungs: Set<Rung>, val weights: Weights = Weights.DEFAULT, val tuned: Boolean = false) : Config {
        override val label: String get() {
            val ordered = Rung.entries.filter { it in rungs }
            val name = ordered.joinToString("+")
            return if (!tuned) name else "TUNED $name (" + ordered.filter { it != Rung.L3 }.joinToString("/") { "%.2f".format(weights[it]) } + ")"
        }
    }

    /** Reference: most recently launched first. */
    data object Recent : Config { override val label = "RECENT" }

    /** Reference: most launched first. */
    data object Frequent : Config { override val label = "FREQUENT" }
}

/** Top-1 and top-4 are percentages (points); MRR is 0–1. */
data class Metrics(val top1: Double, val top4: Double, val mrr: Double, val n: Int)

/**
 * One scored launch: every rung's log-probabilities over the candidates as they stood just
 * before it, plus what the two references and the L3 bandit need. The rungs' state never depends
 * on the blend weights, so one streaming pass serves every configuration and the whole weight grid.
 */
class EvalPoint(
    val launchId: Long,
    val ts: Long,
    val keys: List<String>,
    val target: Int,
    val logProbs: Map<Rung, DoubleArray>,
    val lastTs: LongArray,
    val launches: DoubleArray,
    /** L3's context bucket (4-hour block × place) at this launch. */
    val bucket: String,
    /** The fresh clip's type at this launch, if any (the clip check scores these on their own). */
    val clip: String? = null,
)

/**
 * The replay harness (spec: Evaluation tooling). Resets all derived state, streams launches in
 * time order and, at each scored launch in the held-out window, ranks the candidates with the
 * context as it was, records the launched candidate's rank, then applies the launch as an update.
 *
 * Leakage-free by construction: the ranking at a launch reads only counts built from earlier
 * launches, the candidates are the apps launched before it plus the launched app itself, the
 * boost reads only earlier notifications and launches, L4's model is trained on launches before
 * the window ([L4Training]), and the simulated bandit learns from earlier scored launches only.
 */
class ReplayHarness(
    private val zone: ZoneId,
    private val halfLifeMs: Long = Counts.DEFAULT_HALF_LIFE_MS,
    /** L2 reads the clip feature; the clip on/off check runs the harness both ways. */
    private val useClip: Boolean = true,
) {

    /** The same harness with L2's clip feature off (the clip on/off check). */
    fun withoutClip() = ReplayHarness(zone, halfLifeMs, useClip = false)

    /** One launch in the stream: its context (with the boost as of just before it) and the keys seen before it. */
    class Step(val launch: RLaunch, val ctx: Ctx, val seen: Set<String>, val engine: Engine)

    /**
     * Streams [data] in time order up to [until], calling [visit] before each launch is applied.
     * Launches without a session context can't be replayed and are skipped.
     */
    fun stream(data: ReplayData, until: Long, model: LinearModel? = null, visit: (Step) -> Unit) {
        val engine = Engine(Counts(halfLifeMs), model, useClip = useClip)
        val seen = sortedSetOf<String>()
        val lastInSession = HashMap<Long, String>()
        val boost = BoostTracker()
        var nextNote = 0
        for (l in data.launches) {
            if (l.ts > until) break
            while (nextNote < data.notes.size && data.notes[nextNote].ts <= l.ts) boost.onNote(data.notes[nextNote++])
            val c = data.contexts[l.screenOnId]
            if (c != null) {
                val ctx = Ctx(
                    ts = l.ts,
                    hourOfWeek = HourOfWeek.of(l.ts, zone),
                    isWeekend = HourOfWeek.isWeekend(l.ts, zone),
                    placeId = c.placeId,
                    motion = c.motion,
                    headphones = c.headphones,
                    charging = c.charging,
                    prevPkg = lastInSession[l.screenOnId],
                    boosted = boost.boosted(l.ts),
                    clip = com.muthukumar.augur.engine.ClipFeature.at(l.ts, data.clips),
                )
                visit(Step(l, ctx, seen, engine))
                engine.onLaunch(ctx, Cand(l.pkg, l.shortcutId))
                seen += l.key
                lastInSession[l.screenOnId] = l.pkg
            }
            boost.onLaunch(l.pkg, l.ts)
        }
    }

    fun collect(data: ReplayData, window: Window, scope: Scope, model: LinearModel? = null, rungs: List<Rung> = SCORED_RUNGS): List<EvalPoint> {
        val points = ArrayList<EvalPoint>()
        stream(data, window.end, model) { s ->
            val l = s.launch
            if (l.ts !in window || !l.scored || (scope == Scope.HOME && !l.homeOriginated)) return@stream
            val keys = (s.seen + l.key).sorted()
            val cands = keys.map { Cand(it) }
            points += EvalPoint(
                launchId = l.id,
                ts = l.ts,
                keys = keys,
                target = keys.indexOf(l.key),
                logProbs = s.engine.logProbs(rungs, s.ctx, cands),
                lastTs = LongArray(keys.size) { s.engine.counts.lastTs(keys[it]) ?: Long.MIN_VALUE },
                launches = DoubleArray(keys.size) { s.engine.counts.launches(keys[it]) },
                bucket = ContextBucket.of(s.ctx.hourOfWeek, s.ctx.placeId),
                clip = s.ctx.clip,
            )
        }
        return points
    }

    /**
     * The launched candidate's rank (1-based) at each point under [config]; ties go to the smaller
     * key, as in `Engine.rank`. With L3, slot 4 is the bandit's pick from ranks 4–12 (seeded, and
     * learning in point order: a hit only when the launched app is the pick), so ranks depend on
     * the points before.
     */
    fun ranks(points: List<EvalPoint>, config: Config): IntArray {
        if (config is Config.Blend && Rung.L3 in config.rungs) return banditRanks(points, config)
        return IntArray(points.size) { rank(points[it], config) }
    }

    /** One point's rank without L3. */
    fun rank(p: EvalPoint, config: Config): Int {
        val score = scorer(p, config)
        val t = score(p.target)
        var rank = 1
        for (i in p.keys.indices) {
            if (i == p.target) continue
            val s = score(i)
            if (s > t || (s == t && i < p.target)) rank++ // keys are sorted, so a smaller index is a smaller key
        }
        return rank
    }

    private fun scorer(p: EvalPoint, config: Config): (Int) -> Double = when (config) {
        is Config.Blend -> {
            val rungs = config.rungs.filter { it != Rung.L3 }
            val lps = rungs.map { p.logProbs.getValue(it) }
            val w = DoubleArray(rungs.size) { config.weights[rungs[it]] }
            val f: (Int) -> Double = { i -> var s = 0.0; for (r in lps.indices) s += w[r] * lps[r][i]; s }
            f
        }
        Config.Recent -> { i -> p.lastTs[i].toDouble() }
        Config.Frequent -> { i -> p.launches[i] }
    }

    private fun banditRanks(points: List<EvalPoint>, config: Config.Blend): IntArray {
        val arms = BanditArms()
        val thompson = Thompson(arms, Random(L3_SEED))
        return IntArray(points.size) { k ->
            val p = points[k]
            val score = scorer(p, config)
            val s = DoubleArray(p.keys.size) { score(it) }
            val order = p.keys.indices.sortedWith(compareByDescending<Int> { s[it] }.thenBy { it })
            val pool = order.withIndex().filter { (it.index + 1) in Thompson.POOL }.map { Ranked(Cand(p.keys[it.value]), 0.0, null) }
            val pick = thompson.pick(pool, p.bucket)?.cand?.key
            val final = if (pick == null) order else {
                val pi = p.keys.indexOf(pick)
                order.take(3) + pi + order.drop(3).filter { it != pi }
            }
            if (pick != null) arms.reward(pick, p.bucket, hit = p.keys[p.target] == pick)
            final.indexOf(p.target) + 1
        }
    }

    fun evaluate(points: List<EvalPoint>, config: Config): Metrics {
        if (points.isEmpty()) return Metrics(0.0, 0.0, 0.0, 0)
        var top1 = 0
        var top4 = 0
        var rr = 0.0
        for (r in ranks(points, config)) {
            if (r == 1) top1++
            if (r <= 4) top4++
            rr += 1.0 / r
        }
        val n = points.size
        return Metrics(100.0 * top1 / n, 100.0 * top4 / n, rr / n, n)
    }

    /**
     * Grid search over the blend weights of [rungs] (step 0.25, range 0–2), maximising top-4 on
     * the held-out window. Ties: higher MRR, then the first in grid order. A single weighted rung
     * has nothing to tune (scaling it doesn't change the order), so it keeps its default weight.
     * L3 has no weight; when it is in [rungs], every grid point is evaluated with the bandit slot.
     */
    fun tune(points: List<EvalPoint>, rungs: Set<Rung>): Pair<Weights, Metrics> {
        val ordered = Rung.entries.filter { it in rungs && it != Rung.L3 }
        val default = Config.Blend(rungs)
        if (ordered.size < 2 || points.isEmpty()) return Weights.DEFAULT to evaluate(points, default)
        val steps = (0..8).map { it * 0.25 }
        var best: Pair<Weights, Metrics>? = null
        fun visit(i: Int, acc: List<Double>) {
            if (i == ordered.size) {
                if (acc.all { it == 0.0 }) return
                val w = Weights(Weights.DEFAULT.w + ordered.zip(acc).toMap())
                val m = evaluate(points, Config.Blend(rungs, w))
                val b = best
                if (b == null || m.top4 > b.second.top4 || (m.top4 == b.second.top4 && m.mrr > b.second.mrr)) best = w to m
                return
            }
            for (s in steps) visit(i + 1, acc + s)
        }
        visit(0, emptyList())
        return best!!
    }

    companion object {
        /** The blended rungs replay scores (L3 is simulated on top of them). */
        val SCORED_RUNGS = listOf(Rung.L0, Rung.L1, Rung.L2, Rung.L4, Rung.NB)
        /** Spec: "L3 uses a seeded RNG in replay". */
        const val L3_SEED = 3L
    }
}

/**
 * L4's training set (spec): positives are launches; negatives are the shown-but-not-launched
 * candidates of that screen session plus 10 random candidates, over the last 8 weeks before
 * [end]. The L0–L2 features are computed from the counts as they stood just before each launch,
 * so the phone's weekly job and replay build the same examples from the same raw rows.
 */
class L4Training(private val harness: ReplayHarness) {

    fun examples(data: ReplayData, end: Long, windowMs: Long = L4Trainer.TRAIN_WINDOW_MS): List<L4Example> {
        val out = ArrayList<L4Example>()
        val from = end - windowMs
        harness.stream(data, end - 1) { s ->
            val l = s.launch
            if (l.ts < from) return@stream
            val keys = (s.seen + l.key).sorted()
            val cands = keys.map { Cand(it) }
            val lps = L4Features.DENSE.map { s.engine.logProbs(it, s.ctx, cands) }
            val index = keys.withIndex().associate { it.value to it.index }
            fun example(key: String, label: Double) {
                val i = index.getValue(key)
                out += L4Example(L4Features.crosses(s.ctx, key), DoubleArray(lps.size) { lps[it][i] }, label)
            }
            example(l.key, 1.0)
            val negatives = LinkedHashSet<String>()
            data.shown[l.screenOnId].orEmpty().forEach { if (it != l.key && it in index) negatives += it }
            val others = keys.filter { it != l.key && it !in negatives }
            val rnd = Random(L4Trainer.SEED xor l.id)
            others.shuffled(rnd).take(L4Trainer.RANDOM_NEGATIVES).forEach { negatives += it }
            negatives.forEach { example(it, 0.0) }
        }
        return out
    }

    /** The model as the weekly job would have trained it at [end]. Null when there is nothing to learn from. */
    fun train(data: ReplayData, end: Long): LinearModel? {
        val ex = examples(data, end)
        if (ex.none { it.label > 0.0 }) return null
        return L4Trainer.train(ex)
    }
}
