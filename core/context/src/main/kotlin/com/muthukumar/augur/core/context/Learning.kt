package com.muthukumar.augur.core.context

import android.util.Log
import androidx.room.withTransaction
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.BanditArm
import com.muthukumar.augur.core.data.BanditTrial
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.LinearModelRow
import com.muthukumar.augur.core.data.Mode
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.Tuning
import com.muthukumar.augur.engine.BanditArms
import com.muthukumar.augur.engine.BoostTracker
import com.muthukumar.augur.engine.DaysKind
import com.muthukumar.augur.engine.L4Trainer
import com.muthukumar.augur.engine.LinearModel
import com.muthukumar.augur.engine.ModeDetector
import com.muthukumar.augur.engine.ModeLaunch
import com.muthukumar.augur.engine.ModeSession
import com.muthukumar.augur.engine.Note
import com.muthukumar.augur.engine.Signature
import com.muthukumar.augur.engine.Thompson
import com.muthukumar.augur.eval.L4Training
import com.muthukumar.augur.eval.RContext
import com.muthukumar.augur.eval.RLaunch
import com.muthukumar.augur.eval.ReplayData
import com.muthukumar.augur.eval.ReplayHarness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** `ModeDetector.match(snapshot)` for the context sampler and ingestion: confirmed modes only. */
fun interface ModeMatcher {
    fun match(hourOfWeek: Int, placeId: Long?, motion: Motion): Long?
}

/** Modes from the database, kept in memory so matching on the main path costs nothing. */
@Singleton
class ModeRepository @Inject constructor(db: AugurDatabase, @AppScope scope: CoroutineScope) : ModeMatcher {
    val modes: StateFlow<List<Mode>> = db.learnDao().modes().stateIn(scope, SharingStarted.Eagerly, emptyList())

    override fun match(hourOfWeek: Int, placeId: Long?, motion: Motion): Long? {
        val confirmed = modes.value.filter { it.confirmed }.mapNotNull { m -> Signature.parse(m.signature)?.let { m.id to it } }
        return ModeDetector.match(hourOfWeek, placeId, motion.name, confirmed)
    }

    fun mode(id: Long?): Mode? = id?.let { i -> modes.value.firstOrNull { it.id == i } }
}

/** Raw rows → replay's input, the same on the phone and in the CLI (`SqliteSource.read`). */
class ReplayInputs @Inject constructor(private val db: AugurDatabase) {
    suspend fun load(): ReplayData = withContext(Dispatchers.IO) {
        val log = db.logDao()
        val launches = log.allLaunches().map { RLaunch(it.id, it.ts, it.pkg, it.screenOnId, it.homeOriginated, it.shortcutId, it.source.name) }
        val contexts = log.sessionContexts().associate { it.screenOnId to RContext(it.placeId, it.motion.name, it.headphones, it.charging) }
        val notes = log.allNotifications().map { Note(it.ts, it.pkg, it.senderKey, it.isConversation) }
        val shown = log.shownRowKeys().groupBy({ it.screenOnId }, { it.key })
        val clips = log.allClips().map { com.muthukumar.augur.engine.ClipMark(it.ts, it.clipTs, it.kind) }
        ReplayData(launches, contexts, notes, shown, clips)
    }
}

/**
 * The live notification boost: a [BoostTracker] fed the last 30 days of notifications and
 * launches in time order (notes first on a tie, as in replay), rebuilt when either table grows.
 */
@Singleton
class BoostSource @Inject constructor(private val db: AugurDatabase, private val clock: Clock) {
    private val mutex = Mutex()
    private var tracker: BoostTracker? = null
    private var loadedAt = -1L

    suspend fun boosted(now: Long = clock.millis()): Map<String, Double> = tracker(now)?.boosted(now).orEmpty()

    /** (app, sender hash) pairs boosted at [now]: people (step 5) are boosted under their own key. */
    suspend fun boostedSenders(now: Long = clock.millis()): Map<Pair<String, String>, Double> = tracker(now)?.boostedSenders(now).orEmpty()

    private suspend fun tracker(now: Long): BoostTracker? = mutex.withLock {
        val log = db.logDao()
        val notes = log.notificationCount()
        if (notes == 0) return null
        val stamp = notes * 1_000_000L + log.launchCount()
        tracker?.takeIf { stamp == loadedAt } ?: build(now).also { tracker = it; loadedAt = stamp }
    }

    private suspend fun build(now: Long): BoostTracker = withContext(Dispatchers.IO) {
        val from = now - BoostTracker.LOOKBACK_MS - BoostTracker.WINDOW_MS
        val notes = db.logDao().notificationsSince(from).map { Note(it.ts, it.pkg, it.senderKey, it.isConversation) }
            .sortedWith(compareBy<Note> { it.ts }.thenBy { it.pkg }.thenBy { it.sender }.thenBy { it.conversation })
        val launches = db.logDao().launchTimesSince(from)
        val t = BoostTracker()
        var n = 0
        for (l in launches) {
            while (n < notes.size && notes[n].ts <= l.ts) t.onNote(notes[n++])
            t.onLaunch(l.pkg, l.ts)
        }
        while (n < notes.size) t.onNote(notes[n++])
        t
    }
}

/**
 * L3 live: the Beta arms (derived from `BanditTrial`, cached in memory) and the reward rule: a
 * row's slot-4 pick is a hit if it was launched from slot 4 within 30 s of the row showing.
 */
@Singleton
class BanditStore @Inject constructor(private val db: AugurDatabase, private val clock: Clock) {
    private val mutex = Mutex()
    private var arms: BanditArms? = null

    suspend fun arms(): BanditArms = mutex.withLock {
        arms ?: withContext(Dispatchers.IO) {
            BanditArms().also { a -> db.learnDao().arms().forEach { a.load(it.pkg, it.contextBucket, it.alpha, it.beta) } }
        }.also { arms = it }
    }

    /** Resolves the trial of a row that showed [key] in its explored [slot] (the last; 4 by default) from [shownAt], now that home was left. */
    suspend fun resolve(key: String, bucket: String, shownAt: Long, slot: Int = 4) {
        val learn = db.learnDao()
        val last = db.logDao().latestHomeLaunch()
        val hit = last != null && last.source == LaunchSource.PREDICTION_ROW && last.slot == slot && last.key == key &&
            last.ts - shownAt in 0..Thompson.REWARD_MS
        val now = clock.millis()
        db.withTransaction {
            learn.insertTrial(BanditTrial(0, now, key, bucket, hit))
            val old = learn.arm(key, bucket) ?: BanditArm(key, bucket, 1.0, 1.0)
            learn.upsertArm(if (hit) old.copy(alpha = old.alpha + 1) else old.copy(beta = old.beta + 1))
        }
        mutex.withLock { arms?.reward(key, bucket, hit) }
    }

    /** Rebuilds `BanditArm` from the raw trials (the derived-table rule). */
    suspend fun rebuild() = db.withTransaction {
        val learn = db.learnDao()
        learn.clearArms()
        val a = HashMap<Pair<String, String>, BanditArm>()
        for (t in learn.allTrials()) {
            val k = t.pkg to t.contextBucket
            val old = a[k] ?: BanditArm(t.pkg, t.contextBucket, 1.0, 1.0)
            a[k] = if (t.reward) old.copy(alpha = old.alpha + 1) else old.copy(beta = old.beta + 1)
        }
        a.values.forEach { learn.upsertArm(it) }
        mutex.withLock { arms = null }
    }
}

/** L4's latest trained model, cached by version. */
@Singleton
class ModelStore @Inject constructor(private val db: AugurDatabase) {
    private val mutex = Mutex()
    private var cached: Pair<Long, LinearModel>? = null

    suspend fun latest(): LinearModel? = mutex.withLock {
        val v = db.learnDao().latestModelVersion() ?: return null
        cached?.takeIf { it.first == v }?.second ?: withContext(Dispatchers.IO) {
            db.learnDao().latestModel()?.let { LinearModel.decode(it.weights) }
        }?.also { cached = v to it }
    }

    suspend fun version(): Long = db.learnDao().latestModelVersion() ?: 0L
}

/**
 * L4's weekly training (spec: SGD over the last 8 weeks, weekly while charging + idle). Same
 * examples as replay's: [L4Training] over the raw rows.
 */
class L4TrainingJob @Inject constructor(
    private val db: AugurDatabase,
    private val inputs: ReplayInputs,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    suspend fun run(data: ReplayData? = null): LinearModelRow? = withContext(Dispatchers.Default) {
        val now = clock.millis()
        val halfLife = Tuning.of(settings.data.first()).halfLifeMs
        val examples = L4Training(ReplayHarness(zone, halfLife)).examples(data ?: inputs.load(), now)
        if (examples.none { it.label > 0.0 }) return@withContext null
        val model = L4Trainer.train(examples)
        val row = LinearModelRow(0, model.encode(), now, null, examples.size)
        row.copy(version = db.learnDao().insertModel(row)).also { Log.i(TAG, "L4 trained on ${examples.size} examples, v${it.version}") }
    }

    private companion object { const val TAG = "AugurL4" }
}

/**
 * The weekly `ModeDetector` run: qualifying routines become proposals (unless declined or already
 * modes), proposals that no longer qualify are dropped, and the summary goes to Settings.
 */
class ModeDetectionJob @Inject constructor(
    private val db: AugurDatabase,
    private val settings: SettingsStore,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    suspend fun run() = withContext(Dispatchers.Default) {
        val now = clock.millis()
        val from = now - LOOKBACK_MS
        val log = db.logDao()
        val sessions = log.sessionsSince(from).map { ModeSession(it.screenOnId, it.ts, it.hourOfWeek, it.placeId, it.motion.name) }
        val launches = log.launchKeysSince(from).map { ModeLaunch(it.screenOnId, it.key) }
        val detection = ModeDetector(zone).detect(sessions, launches, now)
        val declined = settings.data.first().modeDeclinedList.toSet()
        val places = db.placeDao().allPlaces().associate { it.id to it.name }
        val learn = db.learnDao()
        val qualifying = detection.qualifying.filter { it.signature.encode() !in declined }
        db.withTransaction {
            for (c in qualifying) {
                val sig = c.signature.encode()
                if (learn.modeBySignature(sig) == null) {
                    learn.insertMode(Mode(0, defaultName(c.signature, places), sig, c.days.name, emptyList(), null, false, now, null))
                }
            }
            learn.deleteStaleProposals(qualifying.map { it.signature.encode() } + "")
        }
        settings.updateData { it.toBuilder().setModeDetectionTs(now).setModeDetectionSummary(detection.summary).build() }
        Log.i(TAG, "modes: ${detection.summary}")
        detection
    }

    companion object {
        private const val TAG = "AugurModes"
        /** The 3 complete weeks plus the current one. */
        const val LOOKBACK_MS = 4L * 7 * 24 * 60 * 60 * 1000

        /** A starting name; editable in Settings → Places and modes. */
        fun defaultName(sig: Signature, places: Map<Long, String?>): String {
            sig.placeId?.let { places[it] }?.let { return it }
            return when (sig.motion) {
                "VEHICLE" -> "Commute"
                "WALKING", "RUNNING", "BICYCLE" -> "On the move"
                else -> when (sig.block * 2) {
                    in 5..10 -> "Morning"
                    in 11..16 -> "Daytime"
                    in 17..20 -> "Evening"
                    else -> "Night"
                }
            }
        }

        /** "Weekdays 09–11 · Office". */
        fun label(mode: Mode, placeName: (Long) -> String?): String {
            val sig = Signature.parse(mode.signature) ?: return mode.name
            val days = runCatching { DaysKind.valueOf(mode.daysKind).label }.getOrDefault("Daily")
            val where = sig.placeId?.let { placeName(it) ?: "Place $it" } ?: motionLabel(sig.motion)
            return "$days ${sig.hours()} · $where"
        }

        private fun motionLabel(m: String) = when (m) {
            "VEHICLE" -> "In a vehicle"
            "WALKING" -> "Walking"
            "RUNNING" -> "Running"
            "BICYCLE" -> "On a bike"
            else -> "Anywhere"
        }
    }
}

/**
 * The weekly job (charging + idle): train L4 on the last 8 weeks, replay (which decides every
 * flag and tunes the weights), then look for routines. "Run now" in the logger runs the same.
 */
class WeeklyLearning @Inject constructor(
    private val inputs: ReplayInputs,
    private val l4: L4TrainingJob,
    private val replay: ReplayRunner,
    private val modes: ModeDetectionJob,
    private val tiles: TileReplayJob,
    private val db: AugurDatabase,
) {
    suspend fun run() {
        val data = inputs.load()
        val model = runCatching { l4.run(data) }.onFailure { Log.e(TAG, "L4 training failed", it) }.getOrNull()
        val report = replay.run(data = data)
        if (model != null) {
            val top4 = report.rows.firstOrNull { it.scope == com.muthukumar.augur.eval.Scope.HOME && it.label == "L0+L1+L2+L4" }?.metrics?.takeIf { it.n > 0 }?.top4
            db.learnDao().setReplayTop4(model.version, top4)
        }
        runCatching { tiles.run(data) }.onFailure { Log.e(TAG, "tile replay failed", it) }
        runCatching { modes.run() }.onFailure { Log.e(TAG, "mode detection failed", it) }
    }

    private companion object { const val TAG = "AugurWeekly" }
}

/**
 * The strip's gate (launcher step 4): replays the strip over the held-out week ([TileReplay]) and
 * stores the decision. Until 5 held-out tile uses exist the strip stays on (τ keeps it empty
 * without history); after that it is on only while it offers enough of your tile uses and enough
 * of its shows are used.
 */
class TileReplayJob @Inject constructor(
    private val db: AugurDatabase,
    private val settings: com.muthukumar.augur.core.data.SettingsStore,
    private val clock: java.time.Clock,
    private val zone: java.time.ZoneId,
) {
    suspend fun run(data: ReplayData): com.muthukumar.augur.eval.TileDecision = withContext(Dispatchers.Default) {
        val s = settings.data.first()
        val tuning = com.muthukumar.augur.core.data.Tuning.of(s)
        val uses = db.logDao().tileUsesAfter(0).map { com.muthukumar.augur.eval.RTile(it.id, it.ts, it.tile, it.screenOnId) }
        val now = clock.millis()
        val catalog = Tile.entries.map { it.id }.filter { it !in s.tiles.hiddenList }
        val report = com.muthukumar.augur.eval.TileReplay(zone, tuning.halfLifeMs)
            .run(data, uses, catalog, com.muthukumar.augur.eval.Window.endingAt(now, ReplayRunner.HOLDOUT_MS), tuning.tau)
        val d = com.muthukumar.augur.eval.TileReplay.decide(report)
        settings.updateData { st ->
            st.toBuilder().setTiles(
                st.tiles.toBuilder().setJudged(d.judged).setGateOn(d.on).setReason(d.reason)
                    .setHitRate(report.hitRate).setPrecision(report.precision).setUses(report.uses).setReplayTs(now),
            ).build()
        }
        Log.i("AugurTiles", "tile replay: $report → ${d.reason}")
        d
    }
}
