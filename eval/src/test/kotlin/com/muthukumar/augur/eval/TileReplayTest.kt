package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.HourOfWeek
import com.muthukumar.augur.engine.TileModel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.random.Random

class TileReplayTest {
    private val zone = ZoneOffset.UTC
    private val day = 24 * 3_600_000L
    private val start = LocalDateTime.of(2026, 10, 5, 0, 0).toInstant(zone).toEpochMilli() // a Monday
    private val catalog = listOf("flashlight", "lock", "dnd", "timer", "alarm", "wifi")

    /**
     * Four weeks: apps through the day; at 23:00 at home the flashlight after the reader app (most
     * nights), and Do Not Disturb at 09:00 in the office on weekdays. [randomTiles] instead uses
     * tiles at random hours and places.
     */
    private fun history(randomTiles: Boolean = false, seed: Int = 3): Pair<ReplayData, List<RTile>> {
        val rnd = Random(seed)
        val launches = ArrayList<RLaunch>()
        val tiles = ArrayList<RTile>()
        val contexts = HashMap<Long, RContext>()
        var id = 1L
        var session = 1L
        for (d in 0 until 28) {
            val weekday = d % 7 < 5
            for (hour in listOf(7, 9, 12, 15, 19, 23)) {
                val place = if (weekday && hour in 9..15) 2L else 1L
                contexts[session] = RContext(place, "STILL", false, hour == 23)
                var ts = start + d * day + hour * 3_600_000L + rnd.nextLong(0, 20 * 60_000)
                val apps = when (hour) { 7 -> listOf("news"); 23 -> listOf("reader"); else -> listOf("mail", "chat").shuffled(rnd).take(1 + rnd.nextInt(2)) }
                for (pkg in apps) {
                    launches += RLaunch(id++, ts, pkg, session, true)
                    ts += rnd.nextLong(30_000, 120_000)
                }
                val tile = when {
                    randomTiles -> if (rnd.nextDouble() < 0.25) catalog[rnd.nextInt(catalog.size)] else null
                    hour == 23 && rnd.nextDouble() < 0.85 -> "flashlight"
                    hour == 9 && weekday && rnd.nextDouble() < 0.8 -> "dnd"
                    else -> null
                }
                if (tile != null) tiles += RTile(id++, ts, tile, session)
                session++
            }
        }
        return ReplayData(launches, contexts) to tiles
    }

    private val lastWeek = Window(start + 21 * day, start + 28 * day)

    @Test fun routineTilesArePredictedFromHistory() {
        val (data, tiles) = history()
        val r = TileReplay(zone).run(data, tiles, catalog, lastWeek, tau = 0.05)
        println("routine: $r hit=${r.hitRate} precision=${r.precision} → ${TileReplay.decide(r).reason}")
        assertTrue(r.uses >= 8, "uses ${r.uses}")
        // The strip offers most routine tile uses and is mostly quiet otherwise.
        assertTrue(r.hitRate >= 0.7, "hit rate ${r.hitRate}")
        assertTrue(r.precision >= 0.3, "precision ${r.precision}")
        assertTrue(r.shows < r.actions / 2, "shows ${r.shows} of ${r.actions}")
        val d = TileReplay.decide(r)
        assertTrue(d.on && d.judged, d.reason)
    }

    @Test fun randomTileUseTurnsTheStripOff() {
        val (data, tiles) = history(randomTiles = true)
        val r = TileReplay(zone).run(data, tiles, catalog, lastWeek, tau = 0.05)
        val d = TileReplay.decide(r)
        println("random: $r → ${d.reason}")
        assertTrue(r.uses >= TileReplay.MIN_USES)
        assertFalse(d.on, "random tiles should not pass: ${d.reason}")
        assertTrue(d.judged)
    }

    @Test fun fewUsesKeepTheStripOnButUnjudged() {
        val d = TileReplay.decide(TileReport(uses = 3, hits = 0, actions = 100, shows = 0))
        assertTrue(d.on)
        assertFalse(d.judged)
    }

    @Test fun noTileHistoryMeansAnEmptyStrip() {
        val (data, _) = history()
        val r = TileReplay(zone).run(data, emptyList(), catalog, lastWeek, tau = 0.05)
        assertEquals(0, r.shows)
        assertEquals(0, r.uses)
    }

    @Test fun firstUseIsNeverAHit() {
        // Leakage check: a tile used once, for the first time, can't have been offered before it.
        val (data, _) = history()
        val first = RTile(9_999, start + 22 * day + 23 * 3_600_000L + 30 * 60_000, "timer", 1)
        val r = TileReplay(zone).run(data, listOf(first), catalog, lastWeek, tau = 0.05)
        assertEquals(1, r.uses)
        assertEquals(0, r.hits)
    }

    @Test fun stripFollowsContextLive() {
        // The same stream, then a live ranking: the flashlight at 23:00 at home, DND at 09:00 at work.
        val (data, tiles) = history()
        val stream = TileStream(zone)
        stream.feed(data.launches, tiles, data.contexts)
        val night = start + 28 * day + 23 * 3_600_000L
        val morning = start + 29 * day + 9 * 3_600_000L
        fun ctx(ts: Long, place: Long, prev: String?) = Ctx(ts, HourOfWeek.of(ts, zone), HourOfWeek.isWeekend(ts, zone), place, "STILL", false, false, prev)
        val atNight = stream.model.strip(ctx(night, 1, "reader"), catalog, 0.05).map { TileModel.tileOf(it.cand.key) }
        val atWork = stream.model.strip(ctx(morning, 2, "mail"), catalog, 0.05).map { TileModel.tileOf(it.cand.key) }
        assertEquals("flashlight", atNight.firstOrNull(), "night strip $atNight")
        assertEquals("dnd", atWork.firstOrNull(), "work strip $atWork")
        assertTrue(atNight.size <= TileModel.STRIP_MAX)
    }
}
