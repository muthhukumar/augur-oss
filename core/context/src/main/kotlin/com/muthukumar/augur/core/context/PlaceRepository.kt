package com.muthukumar.augur.core.context

import androidx.room.withTransaction
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.PlaceObservation
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Stores place observations, keeps `Place` rows in step with [PlaceClusterer], resolves places. */
@Singleton
class PlaceRepository @Inject constructor(private val db: AugurDatabase, zone: ZoneId) {
    private val clusterer = PlaceClusterer(zone)

    suspend fun record(observation: PlaceObservation) {
        db.placeDao().insertObservation(observation)
    }

    /**
     * Re-clusters all observations. Existing places keep their id and name: a cluster updates the
     * place that shares a BSSID with it, or whose centroid is within its radius; otherwise it is a
     * new, unnamed place. Places are never deleted here (only from Settings, later).
     */
    suspend fun recluster() = db.withTransaction {
        val dao = db.placeDao()
        val clusters = clusterer.cluster(dao.allObservations())
        val places = dao.allPlaces().toMutableList()
        for (c in clusters) {
            val match = places.firstOrNull { p ->
                if (c.bssids.isNotEmpty()) {
                    p.bssids.any { it in c.bssids }
                } else {
                    p.centroidLat != null && p.centroidLng != null &&
                        PlaceClusterer.distanceM(p.centroidLat!!, p.centroidLng!!, c.centroidLat!!, c.centroidLng!!) <= maxOf(p.radiusM, c.radiusM)
                }
            }
            if (match == null) {
                val place = Place(0, null, c.bssids.sorted(), c.centroidLat, c.centroidLng, c.radiusM, c.visitCount)
                places += place.copy(id = dao.insertPlace(place))
            } else {
                val updated = match.copy(
                    bssids = (match.bssids + c.bssids).distinct().sorted(),
                    centroidLat = c.centroidLat ?: match.centroidLat,
                    centroidLng = c.centroidLng ?: match.centroidLng,
                    radiusM = if (c.bssids.isEmpty()) c.radiusM else match.radiusM,
                    visitCount = c.visitCount,
                )
                if (updated != match) {
                    dao.updatePlace(updated)
                    places[places.indexOf(match)] = updated
                }
            }
        }
    }

    suspend fun placeFor(bssid: String?, lat: Double?, lng: Double?): Long? {
        val places = db.placeDao().allPlaces()
        if (bssid != null) places.firstOrNull { bssid in it.bssids }?.let { return it.id }
        if (lat != null && lng != null) {
            return places
                .filter { it.centroidLat != null && it.centroidLng != null }
                .map { it to PlaceClusterer.distanceM(lat, lng, it.centroidLat!!, it.centroidLng!!) }
                .filter { (p, d) -> d <= p.radiusM }
                .minByOrNull { it.second }?.first?.id
        }
        return null
    }
}
