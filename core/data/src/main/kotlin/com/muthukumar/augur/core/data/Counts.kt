package com.muthukumar.augur.core.data

import androidx.room.withTransaction
import com.muthukumar.augur.engine.Features
import com.muthukumar.augur.engine.LaunchFeatures
import java.time.ZoneId
import javax.inject.Inject
import kotlin.math.pow

/**
 * L0–L2 count updates for one launch. Live ingestion and [RebuildCountsUseCase] both go through
 * [apply], in `(ts, id)` order, so rebuilt counts equal live counts exactly.
 *
 * - L0 `AppCount`: `c ← c·2^(−Δt/H) + 1`, H = 7 days (Settings → Intelligence → Advanced; a change rebuilds the counts).
 * - L1 `TransitionCount`: prev → next, prev = the previous launch in the same screen session, or
 *   `__UNLOCK__` for the first.
 * - L2 `FeatureCount`: one count per feature value; the launch hour adds 1 and its neighbouring
 *   hours (±1 h) add 0.5. Key `n` holds n(a).
 */
class CountUpdater(private val zone: ZoneId, private val halfLife: suspend () -> Long = { DEFAULT_HALF_LIFE_MS }) {

    /** [clip]: the fresh clip's type at the launch (`engine.ClipFeature.at`), or null. */
    suspend fun apply(dao: CountDao, launch: Launch, ctx: ContextSnapshot, prevPkg: String?, clip: String? = null) {
        val pkg = launch.key // a shortcut counts under pkg/shortcutId; prev stays the app package
        val old = dao.appCount(pkg)
        val halfLifeMs = halfLife()
        val decayed = if (old == null) 0.0 else old.decayedCount * 2.0.pow(-(launch.ts - old.lastTs).toDouble() / halfLifeMs)
        dao.upsertAppCount(AppCount(pkg, decayed + 1.0, launch.ts))

        dao.addTransition(prevPkg ?: TransitionCount.UNLOCK, pkg, 1.0)

        for ((key, delta) in features(launch.ts, ctx, prevPkg, clip)) dao.addFeature(key, pkg, delta)
    }

    /** The same keys the in-memory engine counts and replay use (`:engine` `Features`). */
    fun features(ts: Long, ctx: ContextSnapshot, prevPkg: String?, clip: String? = null): List<Pair<String, Double>> =
        Features.forLaunch(
            LaunchFeatures(
                hourOfWeek = HourOfWeek.of(ts, zone),
                isWeekend = HourOfWeek.isWeekend(ts, zone),
                placeId = ctx.placeId,
                motion = ctx.motion.name,
                headphones = ctx.headphones,
                charging = ctx.charging,
                prevPkg = prevPkg,
                clip = clip,
            ),
        )

    companion object {
        const val DEFAULT_HALF_LIFE_MS = com.muthukumar.augur.engine.Counts.DEFAULT_HALF_LIFE_MS
    }
}

/** Throws away the derived count tables and replays every `Launch` into them. */
class RebuildCountsUseCase @Inject constructor(
    private val db: AugurDatabase,
    private val updater: CountUpdater,
) {
    suspend operator fun invoke() = db.withTransaction {
        val counts = db.countDao()
        val log = db.logDao()
        counts.clearAppCounts()
        counts.clearTransitions()
        counts.clearFeatures()
        val screenOns = log.allScreenOns().associateBy { it.id }
        val contexts = log.allContexts().associateBy { it.id }
        val lastInSession = HashMap<Long, String>()
        val clips = log.allClips().map { com.muthukumar.augur.engine.ClipMark(it.ts, it.clipTs, it.kind) }
        for (launch in log.allLaunches()) {
            val ctx = contexts.getValue(screenOns.getValue(launch.screenOnId).contextId)
            updater.apply(counts, launch, ctx, lastInSession[launch.screenOnId], com.muthukumar.augur.engine.ClipFeature.at(launch.ts, clips))
            lastInSession[launch.screenOnId] = launch.pkg
        }
    }
}
