package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.PlaceObservation
import java.time.Instant
import java.time.ZoneId
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Turns place observations into place clusters (spec: Data collection → Place clustering).
 * Pure Kotlin; `PlaceRepository` maps clusters onto stored `Place` rows.
 *
 * - **Wi-Fi.** Observations of connected BSSIDs no more than [VISIT_GAP_MS] apart form one visit.
 *   A BSSID seen on 2+ separate days is a place; BSSIDs seen together in visits on 2+ separate
 *   days merge into one place.
 * - **Location stays.** Consecutive fixes (no more than [VISIT_GAP_MS] apart) within [STAY_RADIUS_M]
 *   of the stay's first fix that span
 *   [STAY_MIN_MS] or more form a stay. Stays whose centres lie within [STAY_RADIUS_M] of each other
 *   on 2+ separate days become a place with a centroid and a radius.
 */
class PlaceClusterer(private val zone: ZoneId) {

    data class Cluster(
        val bssids: Set<String>,
        val centroidLat: Double?,
        val centroidLng: Double?,
        val radiusM: Float,
        val visitCount: Int,
    )

    fun cluster(observations: List<PlaceObservation>): List<Cluster> =
        wifi(observations.filter { it.bssid != null }) +
            stays(observations.filter { it.bssid == null && it.lat != null && it.lng != null })

    // ---------------------------------------------------------------- Wi-Fi

    private fun wifi(obs: List<PlaceObservation>): List<Cluster> {
        val visits = runs(obs.sortedBy { it.ts }) { prev, next -> next.ts - prev.ts <= VISIT_GAP_MS }
            .map { run -> day(run.first().ts) to run.mapNotNull { it.bssid }.toSet() }

        val days = HashMap<String, MutableSet<Long>>()
        val pairDays = HashMap<Pair<String, String>, MutableSet<Long>>()
        for ((day, set) in visits) {
            for (b in set) days.getOrPut(b) { HashSet() } += day
            val sorted = set.sorted()
            for (i in sorted.indices) for (j in i + 1 until sorted.size) {
                pairDays.getOrPut(sorted[i] to sorted[j]) { HashSet() } += day
            }
        }
        val qualified = days.filterValues { it.size >= 2 }.keys
        val parent = qualified.associateWith { it }.toMutableMap()
        fun find(x: String): String {
            var r = x
            while (parent.getValue(r) != r) r = parent.getValue(r)
            return r
        }
        for ((pair, d) in pairDays) {
            if (d.size >= 2 && pair.first in qualified && pair.second in qualified) {
                val a = find(pair.first); val b = find(pair.second)
                if (a != b) parent[maxOf(a, b)] = minOf(a, b)
            }
        }
        return qualified.groupBy(::find).values.map { members ->
            val set = members.toSet()
            Cluster(
                bssids = set,
                centroidLat = null,
                centroidLng = null,
                radiusM = 0f,
                visitCount = visits.count { (_, v) -> v.any { it in set } },
            )
        }.sortedBy { it.bssids.min() }
    }

    // ---------------------------------------------------------------- location stays

    private data class Stay(val day: Long, val lat: Double, val lng: Double, val fixes: List<PlaceObservation>)

    private fun stays(fixes: List<PlaceObservation>): List<Cluster> {
        val stays = ArrayList<Stay>()
        val sorted = fixes.sortedBy { it.ts }
        var i = 0
        while (i < sorted.size) {
            val anchor = sorted[i]
            var j = i + 1
            while (
                j < sorted.size &&
                sorted[j].ts - sorted[j - 1].ts <= VISIT_GAP_MS &&
                distanceM(anchor.lat!!, anchor.lng!!, sorted[j].lat!!, sorted[j].lng!!) <= STAY_RADIUS_M
            ) j++
            val run = sorted.subList(i, j)
            if (run.last().ts - run.first().ts >= STAY_MIN_MS) {
                stays += Stay(day(anchor.ts), run.map { it.lat!! }.average(), run.map { it.lng!! }.average(), run.toList())
            }
            i = j
        }

        // Group stays by proximity (single linkage within STAY_RADIUS_M).
        val groups = ArrayList<MutableList<Stay>>()
        for (stay in stays) {
            val hits = groups.filter { g -> g.any { distanceM(it.lat, it.lng, stay.lat, stay.lng) <= STAY_RADIUS_M } }
            if (hits.isEmpty()) {
                groups += mutableListOf(stay)
            } else {
                val into = hits.first()
                into += stay
                for (other in hits.drop(1)) { into += other; groups.remove(other) }
            }
        }
        return groups.filter { g -> g.map { it.day }.toSet().size >= 2 }.map { g ->
            val lat = g.map { it.lat }.average()
            val lng = g.map { it.lng }.average()
            val radius = g.flatMap { it.fixes }.maxOf { distanceM(lat, lng, it.lat!!, it.lng!!) }
            Cluster(emptySet(), lat, lng, max(radius, MIN_RADIUS_M).toFloat(), g.size)
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun day(ts: Long): Long = Instant.ofEpochMilli(ts).atZone(zone).toLocalDate().toEpochDay()

    private inline fun <T> runs(items: List<T>, joins: (T, T) -> Boolean): List<List<T>> {
        val out = ArrayList<List<T>>()
        var cur = ArrayList<T>()
        for (item in items) {
            if (cur.isNotEmpty() && !joins(cur.last(), item)) { out += cur; cur = ArrayList() }
            cur += item
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    companion object {
        const val VISIT_GAP_MS = 30 * 60 * 1000L
        const val STAY_RADIUS_M = 150.0
        const val STAY_MIN_MS = 10 * 60 * 1000L
        const val MIN_RADIUS_M = 50.0

        /** Haversine distance in metres. */
        fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2).let { it * it } +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).let { it * it }
            return 2 * r * atan2(sqrt(a), sqrt(1 - a))
        }
    }
}
