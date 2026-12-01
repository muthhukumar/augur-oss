package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.PlaceObservation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class PlaceClustererTest {
    private val clusterer = PlaceClusterer(ZoneOffset.UTC)
    private val day = 24 * 60 * 60 * 1000L
    private val min = 60_000L
    private val t0 = 1_795_000_000_000L - (1_795_000_000_000L % day) // midnight UTC
    private var id = 0L

    private fun wifi(ts: Long, bssid: String) = PlaceObservation(++id, ts, bssid, null, null, null)
    private fun fix(ts: Long, lat: Double, lng: Double) = PlaceObservation(++id, ts, null, lat, lng, 20f)

    @Test fun bssidSeenOnOneDayIsNotAPlace() {
        val obs = listOf(wifi(t0 + 9 * 60 * min, "aa"), wifi(t0 + 10 * 60 * min, "aa"))
        assertTrue(clusterer.cluster(obs).isEmpty())
    }

    @Test fun bssidsSeenTogetherOnTwoDaysMergeIntoOnePlace() {
        val obs = (0..1).flatMap { d ->
            val t = t0 + d * day + 8 * 60 * min
            listOf(wifi(t, "aa"), wifi(t + 10 * min, "bb"))
        } + listOf(wifi(t0 + 3 * day, "cc"), wifi(t0 + 4 * day, "cc"))
        val clusters = clusterer.cluster(obs)
        assertEquals(listOf(setOf("aa", "bb"), setOf("cc")), clusters.map { it.bssids })
        assertEquals(2, clusters[0].visitCount)
    }

    @Test fun bssidsTogetherOnOnlyOneDayStaySeparate() {
        val obs = listOf(
            wifi(t0, "aa"), wifi(t0 + 5 * min, "bb"), // together on day 0
            wifi(t0 + day, "aa"), wifi(t0 + 2 * day, "bb"), // each alone on other days
        )
        assertEquals(listOf(setOf("aa"), setOf("bb")), clusterer.cluster(obs).map { it.bssids })
    }

    @Test fun locationStaysOnTwoDaysBecomeAPlace() {
        val lat = 12.9716; val lng = 77.5946
        val obs = (0..1).flatMap { d ->
            val t = t0 + d * day + 9 * 60 * min
            listOf(fix(t, lat, lng), fix(t + 6 * min, lat + 0.0002, lng), fix(t + 12 * min, lat, lng + 0.0002))
        }
        val c = clusterer.cluster(obs).single()
        assertEquals(lat, c.centroidLat!!, 0.001)
        assertTrue(c.radiusM >= PlaceClusterer.MIN_RADIUS_M.toFloat())
        assertEquals(2, c.visitCount)
    }

    @Test fun shortStopIsNotAStay() {
        val obs = (0..1).flatMap { d ->
            val t = t0 + d * day
            listOf(fix(t, 1.0, 1.0), fix(t + 5 * min, 1.0, 1.0)) // 5 min < 10 min
        }
        assertTrue(clusterer.cluster(obs).isEmpty())
    }
}
