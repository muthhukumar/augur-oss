package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.Counts
import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.HourOfWeek
import com.muthukumar.augur.engine.TileModel
import java.time.ZoneId

/** One `TileUse` row, as replay needs it. */
data class RTile(val id: Long, val ts: Long, val tile: String, val screenOnId: Long)

/**
 * Feeds launches and tile uses to a [TileModel] in time order. Live (`TileRanker`)
 * and replay both go through [feed], so live tile counts equal replayed ones.
 *
 * - A home app launch counts for [TileModel.APP]; a tile use for its tile; other launches only move `prev`.
 * - `prev` is the previous app launched in the screen session (any source), as for the app row.
 * - A launch and a tile use with the same ts: the launch goes first.
 */
class TileStream(private val zone: ZoneId, halfLifeMs: Long = Counts.DEFAULT_HALF_LIFE_MS) {
    val model = TileModel(halfLifeMs)
    private val prev = HashMap<Long, String>()

    /** [contexts] must cover the sessions in [launches] and [tiles]. [before] sees each home action before it is applied. */
    fun feed(
        launches: List<RLaunch>,
        tiles: List<RTile>,
        contexts: Map<Long, RContext>,
        before: ((ctx: Ctx, ts: Long, tile: String?) -> Unit)? = null,
    ) {
        val events = launches.map { Event(it.ts, 0, it.id, it, null) } + tiles.map { Event(it.ts, 1, it.id, null, it) }
        for (e in events.sortedWith(compareBy<Event> { it.ts }.thenBy { it.kind }.thenBy { it.id })) {
            val session = e.launch?.screenOnId ?: e.tile!!.screenOnId
            val home = e.tile != null || e.launch!!.homeOriginated
            if (home) {
                val ctx = ctx(e.ts, contexts[session], prev[session])
                before?.invoke(ctx, e.ts, e.tile?.tile)
                if (e.tile != null) model.onTile(e.tile.tile, ctx) else model.onApp(ctx)
            }
            e.launch?.let { prev[session] = it.pkg }
        }
    }

    fun ctx(ts: Long, c: RContext?, prevPkg: String?) = Ctx(
        ts = ts,
        hourOfWeek = HourOfWeek.of(ts, zone),
        isWeekend = HourOfWeek.isWeekend(ts, zone),
        placeId = c?.placeId,
        motion = c?.motion ?: "UNKNOWN",
        headphones = c?.headphones ?: false,
        charging = c?.charging ?: false,
        prevPkg = prevPkg,
    )

    private class Event(val ts: Long, val kind: Int, val id: Long, val launch: RLaunch?, val tile: RTile?)
}

/**
 * The strip's replay numbers over the held-out window. A "home action" is a home app launch or a
 * tile use; before each one, the strip is worked out as it would have been shown.
 * - [uses]: tile uses in the window; [hits]: those the strip offered just before.
 * - [actions]: home actions in the window; [shows]: those the strip was non-empty for.
 */
data class TileReport(val uses: Int, val hits: Int, val actions: Int, val shows: Int) {
    /** Share of tile uses the strip offered (recall). */
    val hitRate: Double get() = if (uses == 0) 0.0 else hits.toDouble() / uses
    /** Share of strip shows that were followed by a use of a shown tile. */
    val precision: Double get() = if (shows == 0) 0.0 else hits.toDouble() / shows
}

/** The strip's gate: whether predicted tiles are shown, and why. [judged] = replay had enough data to decide. */
data class TileDecision(val on: Boolean, val judged: Boolean, val reason: String)

/**
 * Replays home app launches and tile uses through a fresh [TileModel], the same way
 * [ReplayHarness] replays app launches: each strip reads only earlier events, then the event is
 * applied. Leakage-free by construction.
 */
class TileReplay(private val zone: ZoneId, private val halfLifeMs: Long = Counts.DEFAULT_HALF_LIFE_MS) {

    fun run(data: ReplayData, tiles: List<RTile>, catalog: List<String>, window: Window, tau: Double): TileReport {
        val stream = TileStream(zone, halfLifeMs)
        var uses = 0; var hits = 0; var actions = 0; var shows = 0
        stream.feed(data.launches, tiles, data.contexts) { ctx, ts, tile ->
            if (ts !in window) return@feed
            val strip = stream.model.strip(ctx, catalog, tau).map { TileModel.tileOf(it.cand.key) }
            actions++
            if (strip.isNotEmpty()) shows++
            if (tile != null) {
                uses++
                if (tile in strip) hits++
            }
        }
        return TileReport(uses, hits, actions, shows)
    }

    companion object {
        /** Held-out tile uses needed before replay judges the strip; below it the strip stays on (τ keeps it quiet). */
        const val MIN_USES = 5
        /** The strip must offer at least this share of tile uses … */
        const val MIN_HIT_RATE = 0.25
        /** … and at least this share of its shows must be used. */
        const val MIN_PRECISION = 0.10

        fun decide(r: TileReport): TileDecision {
            val numbers = "offered ${pct(r.hitRate)} of ${r.uses} tile uses; ${pct(r.precision)} of ${r.shows} shows were used"
            return when {
                r.uses < MIN_USES -> TileDecision(true, false, "Learning: ${r.uses} tile uses in the last week (replay judges at $MIN_USES)")
                r.hitRate < MIN_HIT_RATE -> TileDecision(false, true, "Off: $numbers (needs ${pct(MIN_HIT_RATE)} offered)")
                r.precision < MIN_PRECISION -> TileDecision(false, true, "Off: $numbers (needs ${pct(MIN_PRECISION)} used)")
                else -> TileDecision(true, true, "On: $numbers")
            }
        }

        private fun pct(x: Double) = "${Math.round(x * 100)} %"
    }
}
