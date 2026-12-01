package com.muthukumar.augur.core.context

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.muthukumar.augur.core.data.AppMeta
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.Feedback
import com.muthukumar.augur.core.data.FeedbackKind
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.ReplayResult
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.Tuning
import com.muthukumar.augur.engine.Thompson
import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.core.data.settings.RungState
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.ContextBucket
import com.muthukumar.augur.engine.Counts
import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.Engine
import com.muthukumar.augur.engine.Filters
import com.muthukumar.augur.engine.Ranked
import com.muthukumar.augur.engine.Row
import com.muthukumar.augur.engine.RowRanker
import com.muthukumar.augur.engine.Rung
import com.muthukumar.augur.engine.Weights
import com.muthukumar.augur.eval.RContext
import com.muthukumar.augur.eval.RLaunch
import com.muthukumar.augur.eval.ReplayData
import com.muthukumar.augur.eval.ReplayHarness
import com.muthukumar.augur.eval.ReplayReport
import com.muthukumar.augur.eval.ReplayRun
import com.muthukumar.augur.eval.Window
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** The live flags: which rungs are on and their blend weights. Only L0 until the first replay. */
data class EngineFlags(val enabled: Set<Rung>, val weights: Weights) {
    companion object {
        fun of(s: AugurSettings): EngineFlags {
            if (s.rungsList.isEmpty()) return EngineFlags(setOf(Rung.L0), Weights.DEFAULT)
            val on = s.rungsList.filter { it.on }.mapNotNull { r -> Rung.entries.firstOrNull { it.name == r.rung } }.toSet() + Rung.L0
            val w = Weights.DEFAULT.w + s.rungsList.mapNotNull { r -> Rung.entries.firstOrNull { it.name == r.rung }?.let { it to r.weight } }
            return EngineFlags(on, Weights(w))
        }

        /**
         * What actually ranks at [now]: in an ABAB arm-A week, L0 alone with sticky slots (no
         * follow-on, L3, L4 or boost); otherwise [of] (arm B is the configuration FlagController enabled).
         */
        fun live(s: AugurSettings, now: Long): EngineFlags =
            if (s.armAt(now) == com.muthukumar.augur.core.data.ExperimentArm.A) EngineFlags(setOf(Rung.L0), Weights.DEFAULT) else of(s)

        /** Manual overrides from Settings: forced on / forced off. */
        fun overrides(s: AugurSettings): Map<Rung, Boolean> = s.rungsList.filter { it.override != 0 }
            .mapNotNull { r -> Rung.entries.firstOrNull { it.name == r.rung }?.let { it to (r.override == 1) } }.toMap()
    }
}

/**
 * The engine over the live count tables. The counts are loaded from the database into memory
 * once, and reloaded only when ingestion has added launches since.
 */
@Singleton
class Predictor @Inject constructor(
    private val db: AugurDatabase,
    private val settings: SettingsStore,
    private val models: ModelStore,
    private val bandit: BanditStore,
    private val clock: Clock,
) {
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var loadedAt = ""

    suspend fun engine(): Engine = mutex.withLock {
        // Reload when launches were added, packages stopped counting as launches, seeds changed,
        // L4 was retrained or the half-life changed.
        val log = db.logDao()
        val tuning = Tuning.of(settings.data.first())
        val stamp = "${log.launchCount()}/${log.nonLaunchCount()}/${db.countDao().seedCount()}/${models.version()}/${tuning.halfLifeDays}"
        engine?.takeIf { stamp == loadedAt } ?: load(tuning).also { engine = it; loadedAt = stamp }
    }

    /** Forget the in-memory counts (after a rebuild). */
    suspend fun invalidate() = mutex.withLock { engine = null; loadedAt = "" }

    suspend fun flags(): EngineFlags = EngineFlags.live(settings.data.first(), clock.millis())

    suspend fun rank(ctx: Ctx, cands: List<Cand>): List<Ranked> {
        val f = flags()
        return withContext(Dispatchers.Default) { engine().rank(ctx, cands, f.enabled, f.weights) }
    }

    /** L1's best candidate and its L1 probability, for the follow-on slot. Null when L1 is off or prev is unset. */
    suspend fun followOn(ctx: Ctx, cands: List<Cand>): Ranked? {
        val f = flags()
        val e = engine()
        return followOn(e, f, ctx, cands)
    }

    private fun followOn(e: Engine, f: EngineFlags, ctx: Ctx, cands: List<Cand>): Ranked? {
        if (ctx.prevPkg == null || Rung.L1 !in f.enabled || cands.isEmpty()) return null
        val lp = e.logProbs(Rung.L1, ctx, cands)
        val best = lp.indices.maxWith(compareBy<Int> { lp[it] }.thenByDescending { cands[it].key })
        return Ranked(cands[best], Math.exp(lp[best]), null)
    }

    /**
     * Scoring + ranking for the row, in one trace section (`Augur.rank`, the 8 ms budget the
     * Macrobenchmark measures). Returns the blended ranking and the row built from it.
     */
    suspend fun row(ctx: Ctx, cands: List<Cand>, filters: Filters, previous: List<String?>): Pair<List<Ranked>, Row> {
        val f = flags()
        val e = engine()
        val stored = settings.data.first()
        val config = Tuning.of(stored).rowConfig.copy(slots = com.muthukumar.augur.core.data.HomeLayouts.of(stored).rowSlots)
        // L3 on: slot 4 is a Thompson draw for this context bucket (live: unseeded).
        val explore: ((List<Ranked>) -> Ranked?)? = if (Rung.L3 !in f.enabled) null else {
            val thompson = Thompson(bandit.arms(), kotlin.random.Random.Default)
            val bucket = ContextBucket.of(ctx.hourOfWeek, ctx.placeId);
            { pool -> thompson.pick(pool, bucket) }
        }
        return withContext(Dispatchers.Default) {
            android.os.Trace.beginSection("Augur.rank")
            try {
                val ranked = e.rank(ctx, cands, f.enabled, f.weights)
                ranked to RowRanker(config).rank(ranked, filters, previous, followOn(e, f, ctx, cands), explore)
            } finally {
                android.os.Trace.endSection()
            }
        }
    }

    private suspend fun load(tuning: Tuning): Engine {
        val model = models.latest()
        return withContext(Dispatchers.IO) {
            val c = db.countDao()
            val counts = Counts(tuning.halfLifeMs)
            c.allAppCounts().forEach { if (it.seeded) counts.loadSeed(it.pkg, it.decayedCount, it.lastTs) else counts.loadApp(it.pkg, it.decayedCount, it.lastTs) }
            c.allTransitions().forEach { counts.addTransition(it.prevPkg, it.nextPkg, it.count) }
            c.allFeatures().forEach { counts.addFeature(it.featureKey, it.pkg, it.count) }
            Engine(counts, model)
        }
    }
}

/**
 * Settings → Intelligence: a manual override per rung (Auto · On · Off). It applies at once (the
 * rung's `on` becomes the override, or the replay's own decision for Auto), is logged in
 * `override_log`, and the next replay keeps it.
 */
class RungOverrides @Inject constructor(private val settings: SettingsStore, private val clock: Clock) {
    suspend fun set(rung: Rung, override: Int) {
        val now = clock.millis()
        settings.updateData { s ->
            val b = s.toBuilder()
            val i = s.rungsList.indexOfFirst { it.rung == rung.name }
            val old = if (i >= 0) s.rungsList[i] else RungState.newBuilder().setRung(rung.name).setOn(rung == Rung.L0).setAutoOn(rung == Rung.L0)
                .setWeight(Weights.DEFAULT[rung]).setTop4Without(-1.0).setReason("Not replayed yet").build()
            val auto = old.autoOn
            // The replay's own reason, without a previous override's prefix ("Manual override: on. Replay says off: …").
            val why = if (old.override == 0) old.reason else old.reason.substringAfter("Replay says ").substringAfter(": ")
            val forced = when (override) { 1 -> true; 2 -> false; else -> null }
            val reason = if (forced == null) why else com.muthukumar.augur.eval.FlagController.overrideReason(forced, auto, why)
            val next = old.toBuilder().setOverride(override).setOverrideTs(now).setOn(forced ?: auto).setReason(reason).build()
            if (i >= 0) b.setRungs(i, next) else b.addRungs(next)
            b.addOverrideLog(com.muthukumar.augur.core.data.settings.OverrideEntry.newBuilder().setRung(rung.name).setOverride(override).setTs(now))
            b.build()
        }
        Log.i("AugurFlags", "override $rung = $override")
    }
}

/**
 * One-tap corrections and the filters they produce (spec: `RowRanker` step 1). NOT_NOW hides an
 * app in this context bucket for 2 hours, and so does a BOUNCE (step 5); NEVER_HERE hides it at
 * this place for good.
 */
class Corrections @Inject constructor(
    private val db: AugurDatabase,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /**
     * [key] is the candidate key (a package, or `pkg/shortcutId`). [ctx] is the context the row was
     * ranked in: it is stored and the `Feedback` row points at it, so the NOT_NOW bucket is the
     * row's own (the screen session's stored context can name a different place).
     */
    suspend fun notNow(key: String, ctx: ContextSnapshot) {
        val id = db.logDao().insertContext(ctx.copy(id = 0))
        db.logDao().insertFeedback(Feedback(0, clock.millis(), FeedbackKind.NOT_NOW, key, null, id))
    }

    /** "Pin to dock" from the row: a PIN row for the app (the dock slot itself is the caller's). */
    suspend fun pin(pkg: String, ctx: ContextSnapshot) {
        val id = db.logDao().insertContext(ctx.copy(id = 0))
        db.logDao().insertFeedback(Feedback(0, clock.millis(), FeedbackKind.PIN, pkg, null, id))
    }

    /** Step 5 idea 2: [key] was tapped in [slot] and left at once. A strong NOT_NOW, with its slot. */
    suspend fun bounce(key: String, slot: Int, ctx: ContextSnapshot) {
        val id = db.logDao().insertContext(ctx.copy(id = 0))
        db.logDao().insertFeedback(Feedback(0, clock.millis(), FeedbackKind.BOUNCE, key, null, id, slot = slot))
    }

    suspend fun neverHere(key: String, ctx: ContextSnapshot) {
        val id = db.logDao().insertContext(ctx.copy(id = 0))
        db.logDao().insertFeedback(Feedback(0, clock.millis(), FeedbackKind.NEVER_HERE, key, null, id))
        val pkg = key
        val placeId = ctx.placeId ?: return
        val home = db.homeDao()
        val meta = home.appMeta(pkg) ?: AppMeta(pkg, pkg, 0L, null, false, emptyList())
        if (placeId !in meta.excludedPlaces) home.upsertAppMeta(meta.copy(excludedPlaces = meta.excludedPlaces + placeId))
    }

    suspend fun filters(ctx: Ctx): Filters {
        val log = db.logDao()
        val meta = db.homeDao().appMetaList()
        val bucket = ContextBucket.of(ctx.hourOfWeek, ctx.placeId)
        val notNow = log.feedbackSince(ctx.ts - Filters.NOT_NOW_MS)
            .filter { (it.kind == FeedbackKind.NOT_NOW || it.kind == FeedbackKind.BOUNCE) && it.pkg != null }
            .filter { f -> log.context(f.contextId)?.let { ContextBucket.of(HourOfWeek.of(f.ts, zone), it.placeId) } == bucket }
            .mapNotNull { it.pkg }.toSet()
        return Filters(
            focusActive = focusActive(settings.data.first(), ctx.ts),
            focusTagged = meta.filter { it.focusTagged }.map { it.pkg }.toSet(),
            neverHere = if (ctx.placeId == null) emptySet() else meta.filter { ctx.placeId in it.excludedPlaces }.map { it.pkg }.toSet(),
            notNow = notNow,
        )
    }

    private fun focusActive(s: AugurSettings, ts: Long): Boolean {
        val t = Instant.ofEpochMilli(ts).atZone(zone)
        val f = s.focusDaysList.firstOrNull { it.day == t.dayOfWeek.value - 1 && it.enabled } ?: return false
        return t.hour * 60 + t.minute in f.startMin until f.endMin
    }
}

/** What the row would show right now, for the debug screen until the row itself arrives (M4). */
data class LiveRanking(val ctx: Ctx, val flags: EngineFlags, val ranked: List<Ranked>, val row: Row, val filters: Filters)

class LivePrediction @Inject constructor(
    private val predictor: Predictor,
    private val corrections: Corrections,
    private val catalog: AppCatalog,
    private val sampler: ContextSampler,
    private val db: AugurDatabase,
) {
    suspend fun now(): LiveRanking {
        val session = db.logDao().latestScreenOn()
        val prev = session?.let { db.logDao().lastLaunchPkg(it.id) }
        val ctx = sampler.snapshot(prev).toCtx()
        val docked = db.homeDao().appMetaList().filter { it.pinnedSlot != null }.map { it.pkg }.toSet()
        val cands = catalog.apps.value.map { it.pkg }.distinct().filter { it !in docked }.sorted().map { Cand(it) }
        val filters = corrections.filters(ctx)
        val (ranked, row) = predictor.row(ctx, cands, filters, previous = emptyList())
        return LiveRanking(ctx, predictor.flags(), ranked, row, filters)
    }
}

fun ContextSnapshot.toCtx() = Ctx(ts, hourOfWeek, isWeekend, placeId, motion.name, headphones, charging, prevPkg)

/**
 * Runs the replay harness over the raw tables on the phone, stores a `ReplayResult` row per
 * configuration, and applies `FlagController`'s decision and the tuned weights to DataStore.
 */
@Singleton
class ReplayRunner @Inject constructor(
    private val db: AugurDatabase,
    private val inputs: ReplayInputs,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private val mutex = Mutex()

    suspend fun run(holdoutMs: Long = HOLDOUT_MS, data: ReplayData? = null): ReplayReport = mutex.withLock {
        val input = data ?: inputs.load()
        val now = clock.millis()
        val current = settings.data.first()
        val halfLife = Tuning.of(current).halfLifeMs
        val report = withContext(Dispatchers.Default) {
            ReplayRun(ReplayHarness(zone, halfLife)).run(input, Window.endingAt(now, holdoutMs), EngineFlags.overrides(current))
        }
        db.evalDao().insertResults(
            report.rows.map {
                ReplayResult(0, now, it.label, it.scope.name, it.metrics.top1, it.metrics.top4, it.metrics.mrr, it.metrics.n, it.window.start, it.window.end)
            },
        )
        settings.updateData { s ->
            val old = s.rungsList.associateBy { it.rung }
            s.toBuilder().clearRungs().addAllRungs(
                report.decision.rungs.map { d ->
                    RungState.newBuilder()
                        .setRung(d.rung.name).setOn(d.on).setReason(d.reason).setWeight(report.decision.weights[d.rung])
                        .setOverride(old[d.rung.name]?.override ?: 0).setOverrideTs(old[d.rung.name]?.overrideTs ?: 0L)
                        .setAutoOn(d.auto).setTop4Without(d.without ?: -1.0).setTop4With(d.with ?: -1.0).setN(d.n)
                        .build()
                },
            ).setLastReplayTs(now).build()
        }
        Log.i(TAG, "replay: ${report.rows.size} rows, on=${report.decision.enabled}")
        report
    }

    companion object {
        private const val TAG = "AugurReplay"
        /** "the latest held-out week". */
        const val HOLDOUT_MS = 7L * 24 * 60 * 60 * 1000
    }
}

/** The weekly job on the phone, while charging and idle (spec): L4 training, replay, mode detection. */
@HiltWorker
class ReplayWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val weekly: WeeklyLearning,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        weekly.run()
        return Result.success()
    }

    companion object {
        private const val NAME = "replay-weekly"
        fun schedule(context: Context) {
            val constraints = Constraints.Builder().setRequiresCharging(true).setRequiresDeviceIdle(true).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ReplayWorker>(7, TimeUnit.DAYS).setConstraints(constraints).build(),
            )
        }
    }
}
