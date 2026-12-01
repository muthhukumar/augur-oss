package com.muthukumar.augur.core.context

import androidx.room.withTransaction
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.CountUpdater
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.Launch
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.NonLaunchPackage
import com.muthukumar.augur.core.data.RebuildCountsUseCase
import com.muthukumar.augur.core.data.ScreenOn
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageEvent
import com.muthukumar.augur.core.data.UsageEventType
import com.muthukumar.augur.core.data.settings.AugurSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** One event as `UsageStatsManager.queryEvents` returns it. */
data class RawUsageEvent(val ts: Long, val pkg: String, val cls: String?, val type: Int)

/** `UsageStatsManager.queryEvents(from, to)`, behind an interface so tests can feed synthetic logs. */
fun interface UsageEventSource {
    fun query(fromTs: Long, toTs: Long): List<RawUsageEvent>
}

/** Packages whose foreground time is not a launch: Augur itself and the current home app. */
fun interface ExcludedPackages {
    fun get(): Set<String>
}

/**
 * True for an installed package that has no launcher activity (System UI, permission dialogs, the
 * package installer). Its resumes are not launches and don't end the current app's run.
 */
fun interface NonLaunchPackages {
    fun isNonLaunch(pkg: String): Boolean
}

/** Live context signals the ingestor copies onto screen sessions it reconstructs. */
fun interface LiveSampler {
    /** Takes a live sample, stores it as a `ContextSnapshot` and returns it. */
    suspend fun sampleAndStore(): ContextSnapshot
}

data class IngestResult(val inserted: Int, val launches: Int, val gap: Boolean, val cursor: Long)

/**
 * Copies new usage events into the encrypted log (spec: Data collection → Event ingestion).
 *
 * Idempotent: events at or before the newest stored event are dropped inside the insert
 * transaction, so a repeated run, or a DataStore cursor that lags a committed insert, inserts
 * nothing twice. Launches and their L0–L2 count updates are written in the same transaction.
 *
 * Launches:
 * - Home-originated (M2): Augur writes the `Launch` row itself before starting the app
 *   ([LaunchRecorder]). Ingestion counts it in time order with the others, and the app's own
 *   `ACTIVITY_RESUMED` within [HOME_MATCH_MS] is not counted again.
 * - Everything else: an `ACTIVITY_RESUMED` of a package other than the excluded ones, when the
 *   previously resumed package in the session was a different one. `NOTIFICATION` if the
 *   listener saw that package's notification clicked within [NOTIFICATION_MATCH_MS] before,
 *   otherwise `OTHER`. `homeOriginated = false`.
 *
 * Counts for every launch are applied in `(ts, id)` order, with `prev` read the same way
 * `RebuildCountsUseCase` reads it, so rebuilt counts equal live counts.
 */
@Singleton
class EventIngestor @Inject constructor(
    private val db: AugurDatabase,
    private val settings: SettingsStore,
    private val source: UsageEventSource,
    private val excludedPackages: ExcludedPackages,
    private val sampler: LiveSampler,
    private val counts: CountUpdater,
    private val clock: Clock,
    private val zone: ZoneId,
    private val nonLaunch: NonLaunchPackages,
    private val modes: ModeMatcher,
) {
    private val mutex = Mutex()

    /**
     * One-time repairs of the existing log; the raw `Launch` rows stay.
     * 1: record the non-launch packages that were logged as launches, then rebuild without them.
     * 2 (M4): rebuild so shortcut launches count under `pkg/shortcutId` instead of their app.
     */
    private suspend fun repairOnce() {
        val version = settings.data.first().launchRepairVersion
        if (version >= REPAIR_VERSION) return
        if (version < 1) {
            val log = db.logDao()
            for (pkg in log.otherLaunchPackages()) {
                if (nonLaunch.isNonLaunch(pkg)) log.insertNonLaunch(NonLaunchPackage(pkg, clock.millis()))
            }
        }
        RebuildCountsUseCase(db, counts)()
        settings.updateData { it.toBuilder().setLaunchRepairVersion(REPAIR_VERSION).build() }
    }

    suspend fun ingest(): IngestResult = mutex.withLock {
        repairOnce()
        val now = clock.millis()
        val cursor = settings.data.first().lastIngestedTs
        val from = if (cursor == 0L) now - FIRST_RUN_LOOKBACK_MS else cursor + 1
        val raw = source.query(from, now)
            .filter { it.type in UsageEventType.KEPT }
            .sortedBy { it.ts } // stable: keeps the system's order for equal timestamps
        val excluded = excludedPackages.get()
        sampler.sampleAndStore()
        val stored = settings.data.first()

        var result = IngestResult(0, 0, false, cursor)
        var countedHomeId = stored.lastCountedHomeLaunchId
        db.withTransaction {
            val log = db.logDao()
            val newest = log.maxEventTs()
            val events = if (newest == null) raw else raw.filter { it.ts > newest }
            val pendingHome = ArrayDeque(log.homeLaunchesAfter(stored.lastCountedHomeLaunchId))
            if (events.isEmpty() && pendingHome.isEmpty()) return@withTransaction

            // Session state, rebuilt from the log itself rather than from DataStore.
            var session = log.latestScreenOn()
            var open = session != null && log.lastScreenEventType(session.id) != UsageEventType.SCREEN_NON_INTERACTIVE
            var lastResumed = session?.let { log.lastResumedPkg(it.id) }
            var ctx = session?.let { log.context(it.contextId) }
            val contexts = HashMap<Long, com.muthukumar.augur.core.data.ContextSnapshot?>()
            val clicks = if (events.isEmpty()) emptyList()
            else log.notificationClicks(events.first().ts - NOTIFICATION_MATCH_MS, events.last().ts)
            val homeSeen = ArrayList<Launch>()
            val nonLaunchMemo = HashMap<String, Boolean>()
            var launches = 0

            suspend fun count(launch: Launch) {
                val c = if (launch.screenOnId == session?.id) ctx
                else contexts.getOrPut(launch.screenOnId) {
                    log.screenOn(launch.screenOnId)?.let { log.context(it.contextId) }
                }
                if (c != null) {
                    val clip = log.clipAt(launch.ts)?.let { com.muthukumar.augur.engine.ClipFeature.at(launch.ts, listOf(com.muthukumar.augur.engine.ClipMark(it.ts, it.clipTs, it.kind))) }
                    counts.apply(db.countDao(), launch, c, log.prevLaunchPkg(launch.screenOnId, launch.ts, launch.id), clip)
                }
                launches++
            }

            // Home launches up to [ts] are counted at their place in time.
            suspend fun drainHome(ts: Long) {
                while (pendingHome.isNotEmpty() && pendingHome.first().ts <= ts) {
                    val h = pendingHome.removeFirst()
                    count(h)
                    homeSeen += h
                    countedHomeId = maxOf(countedHomeId, h.id)
                }
            }

            // A hole: the screen was off, then activity resumed with no screen-on near it. An app
            // (an alarm, a call) can resume a moment before SCREEN_INTERACTIVE is logged, so any
            // screen-on within GAP_SCREEN_WINDOW_MS counts. A screen-on with no screen-off before
            // it is a shutdown or a dead battery: the phone was off, nothing went unrecorded.
            val gap = events.isNotEmpty() && cursor > 0 && !open && events.first().ts - cursor > GAP_MS &&
                events.none {
                    it.type == UsageEventType.SCREEN_INTERACTIVE && it.ts - events.first().ts <= GAP_SCREEN_WINDOW_MS
                }
            if (gap) {
                log.insertEvent(UsageEvent(0, cursor, UsageEventType.GAP_PKG, null, UsageEventType.GAP, session?.id ?: 0))
            }

            suspend fun openSession(ts: Long) {
                val snapshot = sessionContext(ts, stored, log)
                val contextId = log.insertContext(snapshot)
                val arm = stored.armAt(ts)
                val rowSize = com.muthukumar.augur.core.data.HomeLayouts.of(stored).rowSlots
                val id = log.insertScreenOn(ScreenOn(0, ts, null, null, contextId, arm, rowSize))
                session = ScreenOn(id, ts, null, null, contextId, arm, rowSize)
                ctx = snapshot.copy(id = contextId)
                open = true
                lastResumed = null
            }

            // A resume that Augur's own launch caused: same package, within the match window.
            suspend fun fromHome(e: RawUsageEvent): Boolean {
                val i = homeSeen.indexOfLast { it.pkg == e.pkg && e.ts - it.ts in 0..HOME_MATCH_MS }
                if (i >= 0) {
                    homeSeen.removeAt(i)
                    return true
                }
                // Counted by an earlier run whose events stopped before this resume.
                return log.countedHomeLaunches(e.pkg, e.ts - HOME_MATCH_MS, e.ts, stored.lastCountedHomeLaunchId) > 0
            }

            val rows = ArrayList<UsageEvent>(events.size)
            for (e in events) {
                drainHome(e.ts)
                when (e.type) {
                    UsageEventType.SCREEN_INTERACTIVE -> openSession(e.ts)
                    UsageEventType.SCREEN_NON_INTERACTIVE -> if (session == null) openSession(e.ts)
                    else -> if (!open || session == null) openSession(e.ts)
                }
                val s = session!!
                rows += UsageEvent(0, e.ts, e.pkg, e.cls, e.type, s.id)
                when (e.type) {
                    UsageEventType.SCREEN_NON_INTERACTIVE -> open = false
                    UsageEventType.KEYGUARD_HIDDEN -> log.setUnlockTs(s.id, e.ts)
                    UsageEventType.ACTIVITY_RESUMED -> if (e.pkg !in excluded && nonLaunchMemo.getOrPut(e.pkg) { nonLaunch.isNonLaunch(e.pkg) }) {
                        // Transparent: not a launch, and the app underneath is still the last resumed one.
                        log.insertNonLaunch(NonLaunchPackage(e.pkg, e.ts))
                    } else {
                        if (e.pkg !in excluded && e.pkg != lastResumed && !fromHome(e)) {
                            val clicked = clicks.any { it.pkg == e.pkg && e.ts - it.ts in 0..NOTIFICATION_MATCH_MS }
                            val source = if (clicked) LaunchSource.NOTIFICATION else LaunchSource.OTHER
                            val launch = Launch(0, e.ts, e.pkg, null, source, null, s.id, false)
                            count(launch.copy(id = log.insertLaunch(launch)))
                        }
                        lastResumed = e.pkg
                    }
                }
            }
            drainHome(Long.MAX_VALUE)
            log.insertEvents(rows)
            result = IngestResult(rows.size, launches, gap, maxOf(cursor, events.lastOrNull()?.ts ?: cursor))
        }
        // Advance the cursors only after the commit.
        if (result.cursor != cursor || countedHomeId != stored.lastCountedHomeLaunchId) {
            settings.updateData {
                it.toBuilder().setLastIngestedTs(result.cursor).setLastCountedHomeLaunchId(countedHomeId).build()
            }
        }
        result
    }
    /**
     * Context for a screen session found in the log. Time fields come from the session start;
     * motion from the stored transitions; place, headphones, charging and ringer from the nearest
     * live sample within 15 minutes, if there is one.
     */
    private suspend fun sessionContext(ts: Long, s: AugurSettings, log: com.muthukumar.augur.core.data.LogDao): ContextSnapshot {
        val live = log.nearestContext(ts, LIVE_SAMPLE_WINDOW_MS)
        val how = HourOfWeek.of(ts, zone)
        val motion = motionAt(ts, s)
        return ContextSnapshot(
            ts = ts,
            hourOfWeek = how,
            isWeekend = HourOfWeek.isWeekend(ts, zone),
            placeId = live?.placeId,
            motion = motion,
            headphones = live?.headphones ?: false,
            charging = live?.charging ?: false,
            ringer = live?.ringer ?: RINGER_UNKNOWN,
            prevPkg = null,
            modeId = modes.match(how, live?.placeId, motion),
        )
    }

    companion object {
        const val GAP_MS = 60 * 60 * 1000L
        const val GAP_SCREEN_WINDOW_MS = 60_000L
        const val REPAIR_VERSION = 2
        const val FIRST_RUN_LOOKBACK_MS = 7L * 24 * 60 * 60 * 1000
        const val LIVE_SAMPLE_WINDOW_MS = 15 * 60 * 1000L
        const val RINGER_UNKNOWN = -1
        /** A resume this soon after Augur launched the same package is that launch, not a new one. */
        const val HOME_MATCH_MS = 10_000L
        /** Spec: a notification clicked within 3 s before the resume makes it a NOTIFICATION launch. */
        const val NOTIFICATION_MATCH_MS = 3_000L

        fun motionAt(ts: Long, s: AugurSettings): Motion {
            val current = s.motion.toMotion()
            if (s.motionSinceTs == 0L) return Motion.UNKNOWN
            return if (ts >= s.motionSinceTs) current else s.previousMotion.toMotion()
        }

        private fun String.toMotion(): Motion = Motion.entries.firstOrNull { it.name == this } ?: Motion.UNKNOWN
    }
}
