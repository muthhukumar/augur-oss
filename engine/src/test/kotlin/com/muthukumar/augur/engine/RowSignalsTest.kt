package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.random.Random

class RowSignalsTest {

    // ---------------------------------------------------------------- slots that keep their place

    private fun brute(cost: Array<DoubleArray>): Double {
        val n = cost.size
        val m = cost[0].size
        var best = Double.MAX_VALUE
        fun go(i: Int, used: BooleanArray, acc: Double) {
            if (i == n) { best = minOf(best, acc); return }
            for (j in 0 until m) if (!used[j]) { used[j] = true; go(i + 1, used, acc + cost[i][j]); used[j] = false }
        }
        go(0, BooleanArray(m), 0.0)
        return best
    }

    @Test
    fun `hungarian finds the optimal assignment, square and rectangular`() {
        val rnd = Random(5)
        repeat(300) {
            val n = rnd.nextInt(1, 7)
            val m = rnd.nextInt(n, 7)
            val cost = Array(n) { DoubleArray(m) { rnd.nextInt(0, 9).toDouble() } }
            val a = SlotAssigner.hungarian(cost)
            assertEquals(n, a.toSet().size, "distinct columns")
            assertEquals(brute(cost), a.indices.sumOf { cost[it][a[it]] }, 1e-9)
        }
    }

    @Test
    fun `apps go to their usual slots, rank 1 stays in the first two`() {
        // Ranked a, b, c, d. Usually: d in slot 1, c in slot 2, b in slot 3, a in slot 4.
        val at = SlotAssigner.assign(listOf("a", "b", "c", "d"), listOf(0, 1, 2, 3), mapOf("a" to 3, "b" to 2, "c" to 1, "d" to 0))
        assertTrue(at[0] <= 1, "rank 1 in slot 1 or 2, got ${at[0] + 1}")
        assertEquals(4, at.toSet().size)
        assertEquals(0, at[3], "d gets its usual slot 1")
        // The least total distance from the usual slots that keeps rank 1 in front (4 here).
        val usual = listOf(3, 2, 1, 0)
        assertEquals(4, at.indices.sumOf { abs(at[it] - usual[it]) })
    }

    @Test
    fun `without history the ranked order is kept`() {
        assertEquals(listOf(0, 1, 2, 3), SlotAssigner.assign(listOf("a", "b", "c", "d"), listOf(0, 1, 2, 3), emptyMap()))
        assertEquals(listOf(0, 1, 2), SlotAssigner.assign(listOf("a", "b", "c"), listOf(0, 1, 2, 3), emptyMap()))
    }

    @Test
    fun `an app predicted again sits where it usually does`() {
        // Instagram usually in slot 3: ranked second today, it still goes to slot 3.
        val at = SlotAssigner.assign(listOf("mail", "insta", "maps"), listOf(0, 1, 2, 3), mapOf("insta" to 2, "mail" to 0))
        assertEquals(0, at[0])
        assertEquals(2, at[1])
    }

    @Test
    fun `apply keeps the exploration slot and renumbers the rest`() {
        fun r(k: String, slot: Int) = Ranked(Cand(k), 0.2, null, slot)
        val row = Row(listOf(r("a", 1), r("b", 2), r("c", 3), r("x", 4)), emptyList(), listOf(1 to r("a", 1), 2 to r("b", 2), 3 to r("c", 3), 9 to r("x", 4)), explored = "x")
        val out = SlotAssigner.apply(row, mapOf("c" to 0, "a" to 1, "x" to 0))
        assertEquals("x", out.slots[3]!!.cand.key, "L3's slot stays")
        assertEquals(listOf("c", "a", "b", "x"), out.keys)
        assertEquals(listOf(1, 2, 3, 4), out.slots.map { it!!.slot })
        assertEquals(mapOf("a" to 2, "b" to 3, "c" to 1, "x" to 4), out.shown.associate { it.second.cand.key to it.second.slot })
    }

    @Test
    fun `usual slot is the one shown most`() {
        val u = SlotAssigner.usual(listOf(Triple("a", 1, 5), Triple("a", 3, 9), Triple("b", 2, 4), Triple("b", 4, 4)))
        assertEquals(mapOf("a" to 2, "b" to 1), u)
    }

    // ---------------------------------------------------------------- bounce detection

    @Test
    fun `a quick return is a bounce, a real use isn't`() {
        assertTrue(Bounce.isBounce(1_000, 3_500))
        assertTrue(Bounce.isBounce(1_000, 4_000))
        assertFalse(Bounce.isBounce(1_000, 4_001))
        assertFalse(Bounce.isBounce(5_000, 4_000))
    }

    @Test
    fun `bounce rate per slot`() {
        val r = Bounce.ratePerSlot(rowLaunchSlots = listOf(1, 1, 1, 1, 2, 2, 3), bounceSlots = listOf(1, 1, 3))
        assertEquals(mapOf(1 to 0.5, 2 to 0.0, 3 to 1.0), r)
    }

    // ---------------------------------------------------------------- the clip feature

    @Test
    fun `a launch has the clip type only while the clip is fresh and was seen before it`() {
        val clips = listOf(ClipMark(seenTs = 1_000, clipTs = 900, kind = "ADDRESS"), ClipMark(50_000, 49_000, "PHONE"))
        assertNull(ClipFeature.at(999, clips), "not seen yet")
        assertEquals("ADDRESS", ClipFeature.at(1_000, clips))
        assertEquals("ADDRESS", ClipFeature.at(900 + ClipKind.FRESH_MS, clips.take(1)))
        assertNull(ClipFeature.at(901 + ClipKind.FRESH_MS, clips.take(1)), "too old")
        assertEquals("PHONE", ClipFeature.at(60_000, clips), "the newest clip wins")
    }

    @Test
    fun `L2 learns where you take a clip type, and nothing changes without a clip`() {
        val counts = Counts()
        val t = 1_000_000L
        fun ctx(ts: Long, clip: String?) = Ctx(ts, 10, false, 1L, "STILL", false, false, null, clip = clip)
        // Maps opened 6 times plain; Uber 5 times, always right after copying an address.
        repeat(6) { counts.apply("maps", t + it, ctx(t + it, null).toLaunchFeatures()) }
        repeat(5) { counts.apply("uber", t + 10 + it, ctx(t + 10 + it, "ADDRESS").toLaunchFeatures()) }
        val e = Engine(counts)
        val cands = listOf(Cand("maps"), Cand("uber"))
        val plain = e.rank(ctx(t + 100, null), cands, setOf(Rung.L2)).map { it.cand.key }
        val clipped = e.rank(ctx(t + 100, "ADDRESS"), cands, setOf(Rung.L2))
        assertEquals("maps", plain.first())
        assertEquals("uber", clipped.first().cand.key)
        assertEquals(Family.CLIP, (clipped.first().reason as Reason.Feature).family)
        // Off, the fresh clip is ignored.
        assertEquals("maps", Engine(counts, useClip = false).rank(ctx(t + 100, "ADDRESS"), cands, setOf(Rung.L2)).first().cand.key)
        // Without a clip the clip family isn't in the query at all: L2 equals the old L2.
        assertEquals(Features.forQuery(ctx(t, null)).size, Features.forQuery(ctx(t, "ADDRESS"), clip = false).size)
    }

    // ---------------------------------------------------------------- people: boost by key

    @Test
    fun `a person with a fresh message is boosted on their own, not their whole app`() {
        val cands = listOf(Cand("wa"), Cand("wa", "amma"), Cand("wa", "ravi"), Cand("mail"))
        val lp = NBScorer().logProbs(Ctx(0, 0, false, null, "STILL", false, false, null, boosted = mapOf("wa/amma" to 0.6)), cands)
        val p = lp.map { Math.exp(it) }
        assertEquals(1.0, p.sum(), 1e-9)
        assertTrue(p[1] > p[0] && p[1] > p[2] && p[1] > p[3], "Amma is the boosted one: $p")
        assertEquals(p[0], p[2], 1e-12)
    }
}
