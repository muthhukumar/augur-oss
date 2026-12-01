package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TileModelTest {
    private val hour = 3_600_000L
    private fun ctx(ts: Long, how: Int, place: Long? = 1, prev: String? = null) = Ctx(ts, how, false, place, "STILL", false, false, prev)
    private val tiles = listOf("flashlight", "dnd", "timer")

    @Test fun noTileUsesMeansNoStrip() {
        val m = TileModel()
        repeat(50) { m.onApp(ctx(it * hour, it % 168)) }
        assertEquals(emptyList<Ranked>(), m.strip(ctx(51 * hour, 3), tiles, tau = 0.05))
    }

    @Test fun probabilityIsAgainstOpeningAnApp() {
        // 1 flashlight use per 4 home actions: p sits near 0.2, well above τ, and APP is never shown.
        val m = TileModel()
        var ts = 0L
        repeat(40) {
            repeat(3) { m.onApp(ctx(ts, 22)); ts += 60_000 }
            m.onTile("flashlight", ctx(ts, 22)); ts += 60_000
        }
        val r = m.rank(ctx(ts, 22), tiles)
        assertEquals(tiles.size, r.size)
        assertEquals(TileModel.key("flashlight"), r.first().cand.key)
        assertTrue(r.first().p in 0.1..0.6, "p ${r.first().p}")
        assertTrue(r.none { it.cand.key == TileModel.APP })
        assertEquals(listOf(TileModel.key("flashlight")), m.strip(ctx(ts, 22), tiles, 0.05).map { it.cand.key })
    }

    @Test fun stripHoldsAtMostTwo() {
        val m = TileModel()
        var ts = 0L
        repeat(30) { for (t in tiles) { m.onTile(t, ctx(ts, 10)); ts += 60_000 } }
        assertEquals(TileModel.STRIP_MAX, m.strip(ctx(ts, 10), tiles, 0.01).size)
    }

    @Test fun keys() {
        assertEquals("tile/dnd", TileModel.key("dnd"))
        assertEquals("tile/dnd", TileModel.cand("dnd").key)
        assertEquals("dnd", TileModel.tileOf("tile/dnd"))
        assertEquals(null, TileModel.tileOf("com.example.app"))
    }
}
