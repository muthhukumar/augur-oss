package com.muthukumar.augur.core.context

import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.os.Trace
import com.muthukumar.augur.core.data.AppCount
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.FeedbackKind
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.Shown
import com.muthukumar.augur.core.data.ShownSurface
import com.muthukumar.augur.core.data.WidgetSlot
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.Counts
import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.Engine
import com.muthukumar.augur.engine.LaunchFeatures
import com.muthukumar.augur.engine.Ranked
import com.muthukumar.augur.engine.Rung
import com.muthukumar.augur.engine.render
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** One thing the row or the zero-query grid shows: an app, or a shortcut with its app, plus its "why". */
data class RowEntry(val ranked: Ranked, val app: AppEntry, val shortcut: ShortcutEntry?, val why: String?) {
    val key: String get() = ranked.cand.key
    val label: String get() = shortcut?.label ?: app.label
    val slot: Int get() = ranked.slot
}

/** A tile the actions strip offers, with its "why". */
data class TileSuggestion(val tile: Tile, val ranked: Ranked, val why: String?) {
    val key: String get() = ranked.cand.key
}

/** A widget in the stack, ranked for this moment. */
data class WidgetRank(val widgetId: Int, val pkg: String, val p: Double, val why: String?)

/**
 * Everything home shows for one moment: the 4 slots (null = empty), ranks 5–8 for the second page,
 * ranks 1–8 for the zero-query grid, `p` per candidate key (search ties), and the widget order.
 */
data class LiveRow(
    val slots: List<RowEntry?>,
    val more: List<RowEntry>,
    val top8: List<RowEntry>,
    val p: Map<String, Double>,
    val widgets: List<WidgetRank>,
    val ctx: Ctx,
    /** The context the row was ranked in; a correction stores it, so its bucket matches this row's. */
    val snapshot: ContextSnapshot,
    val contextId: Long,
    val placeName: String?,
    val rungMask: Int,
    val shown: List<Pair<Int, Ranked>>,
    /** The key L3 put in slot 4, if any, and the context bucket it was drawn for. */
    val explored: String? = null,
    val bucket: String = "",
    /** The confirmed mode this context matches (its chip, dock and widget), if any. */
    val mode: com.muthukumar.augur.core.data.Mode? = null,
    /** The actions strip (launcher step 4): up to 2 tiles, ranked with the row and frozen with it. */
    val tiles: List<TileSuggestion> = emptyList(),
) {
    val keys: List<String?> get() = slots.map { it?.key }
}

/**
 * When the row may change (spec: the row never changes while visible). Pure policy over a
 * [compute] function, so it can be tested without the engine:
 *
 * - [onHidden] (home went out of sight): the next row is worked out in the background.
 * - [onShown] (from `onResume`, on the main thread): that row is swapped in at once, so the first
 *   frame already has it. A second pass ([compute] with `refine = true`, after [beforeRefine]) then
 *   reads the fresh context. Its result replaces the row once, and only before the first touch and
 *   within [refineMs] of display (spec: place refinement); otherwise it waits for the next return.
 * - [clear] (a correction) empties only that slot.
 *
 * [row] is what home shows and emits only on those three events. [latest] is the freshest
 * ranking, for what isn't on screen (corrections' context, the search grid, widget order).
 */
class RowGate(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val compute: suspend (refine: Boolean) -> LiveRow?,
    private val beforeRefine: suspend () -> Unit = {},
    private val onPublish: (LiveRow) -> Unit = {},
    private val refineMs: Long = 300L,
) {
    private val _row = MutableStateFlow<LiveRow?>(null)
    val row: StateFlow<LiveRow?> = _row.asStateFlow()

    @Volatile var latest: LiveRow? = null
        private set

    @Volatile private var pending: LiveRow? = null
    @Volatile private var visible = false
    @Volatile private var visibleSince = 0L
    @Volatile private var touched = false
    private var job: Job? = null

    fun onHidden() {
        visible = false
        job?.cancel()
        job = scope.launch { compute(false)?.let { latest = it; pending = it } }
    }

    /**
     * [bounced] (step 5 idea 2): the key of a row app that was tapped and left at once. On this
     * return its slot goes to the next candidate the row doesn't show, before the first frame.
     */
    fun onShown(bounced: String? = null) {
        visible = true
        touched = false
        visibleSince = now()
        val next = pending ?: _row.value?.takeIf { bounced != null }
        // The bounced app's slot (0-based), so the refinement below fills it too.
        val bouncedSlot = bounced?.let { b -> next?.slots?.indexOfFirst { it?.key == b }?.takeIf { it >= 0 } }
        next?.let { publish(if (bounced == null) it else it.replacing(bounced)) }
        pending = null
        job?.cancel()
        job = scope.launch {
            beforeRefine()
            val fresh = compute(true)?.let { f -> bouncedSlot?.let { f.filling(it) } ?: f } ?: return@launch
            latest = fresh
            val current = _row.value
            when {
                current == null -> publish(fresh) // first fill after the process started: nothing to keep still
                !visible -> pending = fresh
                !touched && now() - visibleSince <= refineMs && fresh.keys != current.keys -> publish(fresh)
            }
        }
    }

    fun onTouch() {
        touched = true
    }

    fun clear(key: String) {
        _row.update { it?.without(key) }
        latest = latest?.without(key)
    }

    private fun publish(r: LiveRow) {
        _row.value = r
        latest = r
        onPublish(r)
    }

    /** [key]'s slot goes to the best candidate behind the row (ranks 5–8 first); the rest stay put. */
    private fun LiveRow.replacing(key: String): LiveRow {
        val i = slots.indexOfFirst { it?.key == key }
        if (i < 0) return without(key)
        val onRow = slots.mapNotNull { it?.key }.toSet()
        val next = more.firstOrNull { it.key != key && it.key !in onRow }
        val moved = next?.let { it.copy(ranked = it.ranked.copy(slot = i + 1)) }
        return copy(
            slots = slots.mapIndexed { j, e -> if (j == i) moved else e },
            more = more.filter { it.key != key && it.key != next?.key },
            top8 = top8.filter { it.key != key },
            shown = shown.map { (rank, r) ->
                rank to when (r.cand.key) {
                    key -> r.copy(slot = 0)
                    next?.key -> r.copy(slot = i + 1)
                    else -> r
                }
            },
        )
    }

    /** Slot [i] (0-based), if the ranking left it empty, takes the best of ranks 5–8 (a bounce's slot is never left blank). */
    private fun LiveRow.filling(i: Int): LiveRow {
        if (i >= slots.size || slots[i] != null) return this
        val next = more.firstOrNull() ?: return this
        return copy(
            slots = slots.mapIndexed { j, e -> if (j == i) next.copy(ranked = next.ranked.copy(slot = i + 1)) else e },
            more = more.drop(1),
            shown = shown.map { (rank, r) -> rank to if (r.cand.key == next.key) r.copy(slot = i + 1) else r },
        )
    }

    private fun LiveRow.without(key: String) = copy(
        slots = slots.map { e -> e?.takeIf { it.key != key } },
        more = more.filter { it.key != key },
        top8 = top8.filter { it.key != key },
        tiles = tiles.filter { it.key != key },
    )
}

/**
 * Owns the prediction row: ranks on screen-on and on return home only ([RowGate]), logs `Shown`
 * for every row that is displayed, and resolves candidates to apps and shortcuts.
 */
@Singleton
class RowController @Inject constructor(
    private val predictor: Predictor,
    private val corrections: Corrections,
    private val widgetRanker: WidgetRanker,
    private val catalog: AppCatalog,
    private val sampler: ContextSampler,
    private val session: HomeSession,
    private val db: AugurDatabase,
    private val boost: BoostSource,
    private val bandit: BanditStore,
    private val modes: ModeRepository,
    private val settings: com.muthukumar.augur.core.data.SettingsStore,
    private val tileRanker: TileRanker,
    private val tileController: TileController,
    private val clips: ClipWatcher,
    private val people: PeopleSource,
    @AppScope private val scope: CoroutineScope,
    private val clock: Clock,
) {
    private val computing = Mutex()

    /** The row app launched last from the row (step 5 idea 2: a quick return is a bounce). */
    private data class RowLaunch(val key: String, val slot: Int, val ts: Long)
    @Volatile private var lastRowLaunch: RowLaunch? = null
    @Volatile private var bounceWrite: Job? = null
    /** Slots that keep their place: each key's usual slot, and the hour it was read. */
    @Volatile private var usual: Pair<Long, Map<String, Int>>? = null

    /** L3's open trial: the displayed row's slot-4 pick, resolved when home is left. */
    private data class Trial(val key: String, val bucket: String, val shownAt: Long, val slot: Int)
    @Volatile private var trial: Trial? = null
    private val gate = RowGate(
        scope = scope,
        now = clock::millis,
        compute = { refine -> runCatching { compute(refine) }.onFailure { android.util.Log.w("AugurRow", "compute", it) }.getOrNull() },
        beforeRefine = { session.awaitIngest(INGEST_WAIT_MS) },
        onPublish = ::logShown,
    )

    val row: StateFlow<LiveRow?> = gate.row

    /** The freshest ranking (context, grid, widget order); the visible slots are [row]'s. */
    fun latest(): LiveRow? = gate.latest

    /** Home went out of sight (`onStop`, which includes the screen turning off). */
    fun onHidden() {
        trial?.let { t -> scope.launch { runCatching { bandit.resolve(t.key, t.bucket, t.shownAt, t.slot) } } }
        trial = null
        clips.onHidden()
        gate.onHidden()
    }

    /** A row app was tapped in [slot] (1–8). */
    fun launched(key: String, slot: Int) {
        lastRowLaunch = RowLaunch(key, slot, clock.millis())
    }

    /** Home is visible again. Call on the main thread from `onResume`, before the first frame. */
    fun onShown() {
        Trace.beginSection("Augur.rowSwap")
        try {
            val now = clock.millis()
            val b = lastRowLaunch?.takeIf { com.muthukumar.augur.engine.Bounce.isBounce(it.ts, now) }
            lastRowLaunch = null
            val ctx = gate.latest?.snapshot
            if (b != null && ctx != null) {
                // Written before the refinement reads the filters, so the bounced app stays out of it.
                bounceWrite = scope.launch { runCatching { corrections.bounce(b.key, b.slot, ctx) } }
                android.util.Log.i("AugurBounce", "bounce ${b.key} slot ${b.slot} after ${now - b.ts} ms")
            }
            gate.onShown(bounced = b?.key)
        } finally {
            Trace.endSection()
        }
    }

    /** The first touch on home: from now on the row stays as it is until home is left. */
    fun onTouch() = gate.onTouch()

    /** A correction on [key]: its slot clears now; the rest of the row waits for the next return home. */
    fun clear(key: String) = gate.clear(key)

    /** Search opened with an empty query: log the grid it shows. */
    fun zeroQueryShown() {
        val r = gate.latest ?: return
        scope.launch {
            val id = session.screenOnId()
            db.logDao().insertShown(
                r.top8.mapIndexed { i, e ->
                    Shown(0, id, ShownSurface.SEARCH_ZERO, i + 1, e.ranked.cand.pkg, e.ranked.cand.shortcutId, null, e.ranked.p.toFloat(), r.rungMask, MODEL_VERSION)
                },
            )
        }
    }

    private fun logShown(r: LiveRow) {
        // A refinement that replaces the row replaces its trial too: only the row you saw counts.
        trial = r.explored?.let { Trial(it, r.bucket, clock.millis(), r.slots.size) }
        scope.launch {
            val id = session.screenOnId() // waits briefly for ingestion, so the row is filed under this session
            val rows = r.shown.map { (rank, x) ->
                Shown(0, id, ShownSurface.ROW, rank, x.cand.pkg, x.cand.shortcutId, null, x.p.toFloat(), r.rungMask, MODEL_VERSION, slot = x.slot.takeIf { it > 0 })
            } + r.widgets.mapIndexed { i, w ->
                Shown(0, id, ShownSurface.STACK, i + 1, w.pkg, null, w.widgetId, w.p.toFloat(), r.rungMask, MODEL_VERSION)
            } + r.tiles.mapIndexed { i, t ->
                Shown(0, id, ShownSurface.TILES, i + 1, t.ranked.cand.pkg, t.ranked.cand.shortcutId, null, t.ranked.p.toFloat(), TILE_RUNG_MASK, MODEL_VERSION, slot = i + 1)
            }
            runCatching { db.logDao().insertShown(rows) }
        }
    }

    private suspend fun compute(refine: Boolean): LiveRow = computing.withLock {
        // Right after the process starts the catalog may still be loading: an empty row isn't a prediction.
        withTimeoutOrNull(CATALOG_WAIT_MS) { catalog.apps.first { it.isNotEmpty() } }
        val log = db.logDao()
        val screenOn = log.latestScreenOn()
        val prev = screenOn?.let { log.lastLaunchPkg(it.id) }
        if (refine) withTimeoutOrNull(PLACE_WAIT_MS) { sampler.placeNow() }
        val snapshot = sampler.snapshot(prev)
        val persons = runCatching { people.all() }.getOrDefault(emptyList())
        val personBoost = runCatching { people.boosted(persons, snapshot.ts) }.getOrDefault(emptyMap())
        val ctx = snapshot.toCtx().let {
            it.copy(
                boosted = runCatching { boost.boosted(it.ts) }.getOrDefault(emptyMap()) + personBoost,
                clip = clips.freshKind(it.ts),
            )
        }
        val mode = modes.mode(snapshot.modeId)

        val apps = catalog.apps.value.distinctBy { it.pkg }
        val byPkg = apps.associateBy { it.pkg }
        // Docked apps are one tap away, so they aren't candidates: the mode's own dock while it applies.
        // Only the slots the layout shows: an app pinned past the dock's size isn't one tap away.
        val dockSlots = com.muthukumar.augur.core.data.HomeLayouts.of(settings.data.first()).dockSlots
        val docked = mode?.dockPkgs?.takeIf { it.isNotEmpty() }?.take(dockSlots)?.toSet()
            ?: db.homeDao().appMetaList().filter { (it.pinnedSlot ?: Int.MAX_VALUE) < dockSlots }.map { it.pkg }.toSet()
        val shortcuts = shortcutCandidates() + personCandidates(persons, personBoost.keys)
        val cands = (apps.filter { it.pkg !in docked }.map { Cand(it.pkg) } + shortcuts.values.map { Cand(it.pkg, it.id) })
            .sortedBy { it.key }
        bounceWrite?.join()
        val filters = corrections.filters(ctx)
        val flags = predictor.flags()
        val stored = settings.data.first()
        val (ranked, ranker) = predictor.row(ctx, cands, filters, previous = gate.row.value?.keys.orEmpty())
        // Slots that keep their place (idea 5): behind its flag, never during an experiment.
        val assign = stored.stickySlots && !stored.rowSizeLocked(snapshot.ts)
        val row = if (!assign) ranker else com.muthukumar.augur.engine.SlotAssigner.apply(ranker, usualSlots(snapshot.ts, ranker.slots.size))

        val places = db.placeDao().allPlaces().associate { it.id to it.name }
        val labels = apps.associate { it.pkg to it.label }
        fun why(r: Ranked) = r.reason?.render({ labels[it.substringBefore('/')] ?: it }, { places[it] })
        fun entry(r: Ranked): RowEntry? {
            val app = byPkg[r.cand.pkg] ?: return null
            val s = if (r.cand.shortcutId == null) null else shortcuts[r.cand.key] ?: return null
            return RowEntry(r, app, s, why(r))
        }

        val widgets = widgetRanker.rank(ctx, db.homeDao().widgetList(), flags.enabled) { places[it] }
        // The strip: tile state first (what's playing, the next event decide which tiles are candidates).
        runCatching { tileController.refresh() }
        val tiles = runCatching { tileRanker.strip(ctx, tileController.states.value, filters) }
            .onFailure { android.util.Log.w("AugurTiles", "strip", it) }.getOrDefault(emptyList())
            .mapNotNull { r -> com.muthukumar.augur.engine.TileModel.tileOf(r.cand.key)?.let(Tile::of)?.let { TileSuggestion(it, r, r.reason?.render({ k -> labels[k.substringBefore('/')] ?: k }, { places[it] }, tile = true)) } }
        LiveRow(
            slots = row.slots.map { it?.let(::entry) },
            more = row.more.mapNotNull(::entry),
            top8 = ranked.filterNot { filters.removes(it.cand) }.take(8).mapNotNull(::entry),
            p = ranked.associate { it.cand.key to it.p },
            widgets = widgets,
            ctx = ctx,
            snapshot = snapshot,
            contextId = screenOn?.contextId ?: 0L,
            placeName = ctx.placeId?.let { places[it] },
            rungMask = Rung.mask(flags.enabled) or (if (assign) SLOT_ASSIGN_BIT else 0),
            shown = row.shown,
            explored = row.explored,
            bucket = com.muthukumar.augur.engine.ContextBucket.of(ctx.hourOfWeek, ctx.placeId),
            mode = mode,
            tiles = tiles,
        )
    }

    /**
     * People (idea 3) who are row candidates: opened through Augur at least once (their counts then
     * say when), or boosted right now by a fresh message.
     */
    private suspend fun personCandidates(persons: List<Person>, boosted: Set<String>): Map<String, ShortcutEntry> {
        if (persons.isEmpty()) return emptyMap()
        val opened = db.logDao().frequentShortcuts(PERSON_MIN_LAUNCHES).map { "${it.pkg}/${it.shortcutId}" }.toSet()
        return persons.filter { it.key in opened || it.key in boosted }.associate { it.key to it.shortcut }
    }

    /** Each key's usual 0-based slot over the last 8 weeks of displayed rows, read at most hourly. */
    private suspend fun usualSlots(now: Long, slots: Int): Map<String, Int> {
        val hour = now / HOUR_MS
        usual?.takeIf { it.first == hour }?.let { return it.second }
        val counts = db.logDao().slotCounts(now - USUAL_WINDOW_MS, slots).map { Triple(it.key, it.slot, it.n) }
        return com.muthukumar.augur.engine.SlotAssigner.usual(counts).also { usual = hour to it }
    }

    /** Shortcuts launched through Augur 3+ times that still exist, by `pkg/shortcutId`. */
    private suspend fun shortcutCandidates(): Map<String, ShortcutEntry> {
        val frequent = db.logDao().frequentShortcuts(SHORTCUT_MIN_LAUNCHES).map { "${it.pkg}/${it.shortcutId}" }.toSet()
        if (frequent.isEmpty()) return emptyMap()
        return catalog.shortcuts().filter { "${it.pkg}/${it.id}" in frequent }.associateBy { "${it.pkg}/${it.id}" }
    }

    companion object {
        /** Bumped when the scoring changes in a way that makes old `Shown` scores incomparable. */
        const val MODEL_VERSION = 1
        const val INGEST_WAIT_MS = 250L
        const val PLACE_WAIT_MS = 200L
        const val CATALOG_WAIT_MS = 2_000L
        const val SHORTCUT_MIN_LAUNCHES = 3
        const val PERSON_MIN_LAUNCHES = 1
        /** Set in `Shown.rungMask` when slots that keep their place arranged the row (bits 1–32 are rungs). */
        const val SLOT_ASSIGN_BIT = 128
        const val HOUR_MS = 60 * 60 * 1000L
        const val USUAL_WINDOW_MS = 8L * 7 * 24 * HOUR_MS
        val TILE_RUNG_MASK = Rung.mask(com.muthukumar.augur.engine.TileModel.RUNGS)
    }
}

/**
 * Ranks the widgets in the stack (spec: Widgets). Candidates are the stack's widgets; their counts
 * come from widget feedback with weights tap 1.0, pin 2.0, dwell 0.3, swipe-away −0.5, through the
 * same L0/L2 machinery as apps. With no feedback yet, the stack keeps its own order.
 */
@Singleton
class WidgetRanker @Inject constructor(private val db: AugurDatabase, private val zone: ZoneId) {
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var loadedAt = -1

    suspend fun rank(ctx: Ctx, stack: List<WidgetSlot>, enabled: Set<Rung>, placeName: (Long) -> String?): List<WidgetRank> {
        if (stack.isEmpty()) return emptyList()
        val e = engine()
        val order = stack.withIndex().associate { it.value.appWidgetId to it.index }
        val cands = stack.map { Cand(WIDGET_PKG, widgetId = it.appWidgetId) }
        val rungs = enabled.intersect(setOf(Rung.L0, Rung.L2)) + Rung.L0 // no "previous app" for a widget
        val ranked = withContext(Dispatchers.Default) { e.rank(ctx.copy(prevPkg = null), cands, rungs) }
            .sortedWith(compareByDescending<Ranked> { it.p }.thenBy { order.getValue(it.cand.widgetId!!) })
        val pkgs = stack.associate { it.appWidgetId to (ComponentName.unflattenFromString(it.provider)?.packageName ?: it.provider) }
        return ranked.map { r ->
            val id = r.cand.widgetId!!
            WidgetRank(id, pkgs.getValue(id), r.p, r.reason?.render({ it }, placeName, widget = true))
        }
    }

    private suspend fun engine(): Engine = mutex.withLock {
        val n = db.logDao().feedbackCount()
        engine?.takeIf { n == loadedAt } ?: load().also { engine = it; loadedAt = n }
    }

    private suspend fun load(): Engine = withContext(Dispatchers.IO) {
        val counts = Counts()
        for (f in db.logDao().widgetFeedback()) {
            val w = WEIGHTS[f.kind] ?: continue
            val features = LaunchFeatures(
                hourOfWeek = HourOfWeek.of(f.ts, zone),
                isWeekend = HourOfWeek.isWeekend(f.ts, zone),
                placeId = f.placeId,
                motion = f.motion?.name ?: "UNKNOWN",
                headphones = f.headphones ?: false,
                charging = f.charging ?: false,
                prevPkg = null,
            )
            counts.apply("widget:${f.widgetId}", f.ts, features, w)
        }
        Engine(counts)
    }

    companion object {
        const val WIDGET_PKG = "__widget__"
        val WEIGHTS = mapOf(
            FeedbackKind.WIDGET_TAP to 1.0,
            FeedbackKind.WIDGET_PIN to 2.0,
            FeedbackKind.WIDGET_DWELL to 0.3,
            FeedbackKind.WIDGET_SWIPE to -0.5,
        )
    }
}

/**
 * Cold-start seeding (spec: onboarding). `queryUsageStats(INTERVAL_BEST, now − 30 d, now)`, summed
 * per package, becomes a seeded L0 count: the app with the most foreground time gets [SCALE]
 * (about what a once-a-day app settles at under a 7-day half-life), others in proportion to their
 * foreground time, and each count decays from the app's last use with L0's half-life. Seeds sit in
 * their own `AppCount` rows (`seeded = 1`), never touch L1/L2, and replay never reads them.
 */
class ColdStartSeeder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AugurDatabase,
    private val catalog: AppCatalog,
    private val clock: Clock,
) {
    suspend fun seed(): Int = withContext(Dispatchers.IO) {
        val now = clock.millis()
        val usm = context.getSystemService(UsageStatsManager::class.java)
        val stats = runCatching { usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - THIRTY_DAYS_MS, now) }.getOrNull().orEmpty()
        val launchable = catalog.apps.value.map { it.pkg }.toSet()
        val fg = HashMap<String, Long>()
        val last = HashMap<String, Long>()
        for (s in stats) {
            if (s.packageName !in launchable || s.totalTimeInForeground <= 0) continue
            fg[s.packageName] = (fg[s.packageName] ?: 0L) + s.totalTimeInForeground
            last[s.packageName] = maxOf(last[s.packageName] ?: 0L, s.lastTimeUsed)
        }
        val max = fg.values.maxOrNull() ?: return@withContext 0
        val rows = fg.map { (pkg, t) -> AppCount(pkg, SCALE * t / max, last.getValue(pkg).coerceAtMost(now), seeded = true) }
        val dao = db.countDao()
        dao.clearSeeds()
        dao.insertAppCounts(rows)
        rows.size
    }

    companion object {
        const val SCALE = 10.0
        const val THIRTY_DAYS_MS = 30L * 24 * 60 * 60 * 1000
    }
}
