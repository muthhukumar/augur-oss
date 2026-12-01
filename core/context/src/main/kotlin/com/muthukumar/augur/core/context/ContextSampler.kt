package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.PlaceObservation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `ContextSampler.snapshot()` (spec: Data collection → Context sampling). [snapshot] is the
 * main-path call (30 ms budget): it only reads cached or cheap signals, and refreshes a place older
 * than 10 minutes in the background. [sampleAndStore] awaits the place and stores the sample.
 */
@Singleton
class ContextSampler @Inject constructor(
    private val wifi: WifiTracker,
    private val home: HomeVisibility,
    private val location: LocationReader,
    private val device: DeviceSignals,
    private val motion: MotionState,
    private val places: PlaceRepository,
    private val log: LogDao,
    private val modes: ModeMatcher,
    private val clock: Clock,
    private val zone: ZoneId,
    @AppScope private val scope: CoroutineScope,
) : LiveSampler {

    private data class CachedPlace(val placeId: Long?, val at: Long)
    @Volatile private var cached: CachedPlace? = null

    fun snapshot(prevPkg: String?): ContextSnapshot {
        val now = clock.millis()
        val place = cached?.takeIf { now - it.at < PLACE_CACHE_MS }
        if (place == null) scope.launch { refreshPlace() }
        return build(now, place?.placeId, prevPkg)
    }

    /** The place now: the cached one if under 10 minutes old, else resolved (Wi-Fi, then a fix). */
    suspend fun placeNow(): Long? {
        val now = clock.millis()
        return cached?.takeIf { now - it.at < PLACE_CACHE_MS }?.placeId ?: refreshPlace()
    }

    override suspend fun sampleAndStore(): ContextSnapshot {
        val now = clock.millis()
        val place = cached?.takeIf { now - it.at < PLACE_CACHE_MS }?.placeId ?: refreshPlace()
        val snapshot = build(now, place, prevPkg = null)
        return snapshot.copy(id = log.insertContext(snapshot))
    }

    /** Wi-Fi first; a fused fix only while home is visible. */
    suspend fun refreshPlace(): Long? {
        val now = clock.millis()
        val bssid = wifi.bssid
        val placeId = if (bssid != null) {
            places.record(PlaceObservation(0, now, bssid, null, null, null))
            places.placeFor(bssid, null, null)
        } else if (foreground()) {
            location.current()?.let { fix ->
                places.record(PlaceObservation(0, now, null, fix.latitude, fix.longitude, fix.accuracy))
                places.placeFor(null, fix.latitude, fix.longitude)
            }
        } else {
            null
        }
        // Only a resolved place is cached, so a foreground sample retries after a blind background one.
        if (placeId != null) cached = CachedPlace(placeId, now)
        return placeId
    }

    private fun build(now: Long, placeId: Long?, prevPkg: String?): ContextSnapshot {
        val how = HourOfWeek.of(now, zone)
        val m = motion.current()
        return ContextSnapshot(
            ts = now,
            hourOfWeek = how,
            isWeekend = HourOfWeek.isWeekend(now, zone),
            placeId = placeId,
            motion = m,
            headphones = device.headphones(),
            charging = device.charging(),
            ringer = device.ringer(),
            prevPkg = prevPkg,
            modeId = modes.match(how, placeId, m),
        )
    }

    private fun foreground() = home.visible

    private companion object { const val PLACE_CACHE_MS = 10 * 60 * 1000L }
}
