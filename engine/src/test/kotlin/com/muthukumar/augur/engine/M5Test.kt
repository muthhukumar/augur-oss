package com.muthukumar.augur.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

/** L3, L4, the notification boost and ModeDetector. */
class M5Test {
    private val zone = ZoneOffset.UTC
    private val min = 60_000L
    private val day = 24 * 60 * min

    /** 2026-11-02 is a Monday. */
    private fun at(d: Int, hour: Int, minute: Int = 0): Long = LocalDateTime.of(2026, 11, 2, hour, minute).toInstant(zone).toEpochMilli() + d * day

    private fun ctx(ts: Long, place: Long? = null, prev: String? = null, boosted: Map<String, Double> = emptyMap()) =
        Ctx(ts, HourOfWeek.of(ts, zone), HourOfWeek.isWeekend(ts, zone), place, "STILL", false, false, prev, boosted)

    // ------------------------------------------------------------------ L3

    @Test
    fun `Beta draws have the right mean and the same seed gives the same draws`() {
        val r = Random(1)
        val mean = (1..20_000).sumOf { BetaSampler.sample(3.0, 7.0, r) } / 20_000
        assertEquals(0.3, mean, 0.01)
        val a = (1..5).map { BetaSampler.sample(2.0, 2.0, Random(9)) }
        assertEquals(1, a.toSet().size)
    }

    @Test
    fun `L3 picks slot 4 from ranks 4-12, learns from rewards, and leaves slots 1-3 alone`() {
        val ranked = (1..20).map { Ranked(Cand("app%02d".format(it)), 0.5 / it, null) }
        val arms = BanditArms()
        // app09 has paid off in this bucket; the others have failed.
        repeat(30) { arms.reward("app09", "2:none", hit = true) }
        ranked.forEach { if (it.cand.key != "app09") repeat(30) { _ -> arms.reward(it.cand.key, "2:none", hit = false) } }
        val thompson = Thompson(arms, Random(5))
        val row = RowRanker().rank(ranked, Filters(), explore = { pool -> thompson.pick(pool, "2:none") })
        assertEquals(listOf("app01", "app02", "app03", "app09"), row.keys)
        assertEquals("app09", row.explored)
        assertTrue(row.slots[3]!!.reason is Reason.Explore)
        // Never from outside ranks 4–12.
        val wide = Thompson(BanditArms().apply { repeat(50) { reward("app15", "b", true) } }, Random(1))
        repeat(50) {
            val pick = RowRanker().rank(ranked, Filters(), explore = { pool -> wide.pick(pool, "b") }).explored!!
            assertTrue(pick.removePrefix("app").toInt() in 4..12, pick)
        }
    }

    // ------------------------------------------------------------------ L4

    @Test
    fun `L4 learns a place cross the counts can't separate, and its model round-trips`() {
        // "work" and "home" are launched equally often, each at its own place.
        val examples = ArrayList<L4Example>()
        for (i in 0 until 200) {
            val place = if (i % 2 == 0) 1L else 2L
            val c = ctx(at(i / 10, 9), place = place)
            val launched = if (place == 1L) "work" else "home"
            val other = if (place == 1L) "home" else "work"
            examples += L4Example(L4Features.crosses(c, launched), doubleArrayOf(-0.7, -0.7, -0.7), 1.0)
            examples += L4Example(L4Features.crosses(c, other), doubleArrayOf(-0.7, -0.7, -0.7), 0.0)
        }
        val model = L4Trainer.train(examples)
        val scorer = L4Scorer(emptyMap(), model)
        val cands = listOf(Cand("home"), Cand("work"))
        val lps = List(3) { doubleArrayOf(-0.7, -0.7) }
        val atWork = scorer.logProbsFrom(ctx(at(30, 9), place = 1L), cands, lps)
        val atHome = scorer.logProbsFrom(ctx(at(30, 9), place = 2L), cands, lps)
        assertTrue(atWork[1] > atWork[0] && atHome[0] > atHome[1])
        assertEquals(1.0, atWork.sumOf { exp(it) }, 1e-9)
        assertTrue(LinearModel.decode(model.encode()).encode().contentEquals(model.encode()))
        // No model yet: L4 scores everyone the same.
        val none = L4Scorer(emptyMap()).logProbsFrom(ctx(at(30, 9)), cands, lps)
        assertEquals(none[0], none[1], 1e-12)
    }

    @Test
    fun `L4 reuses the blend's L0-L2 log-probs and matches computing them itself`() {
        val engine = Engine(model = LinearModel(0.0, mapOf("pl:none|a" to 1.0), doubleArrayOf(0.5, 0.2, 0.3)))
        val c = ctx(at(3, 10))
        engine.onLaunch(c, Cand("a"))
        engine.onLaunch(c.copy(ts = c.ts + min), Cand("b"))
        val cands = listOf(Cand("a"), Cand("b"), Cand("c"))
        val viaBlend = engine.logProbs(listOf(Rung.L4), c, cands).getValue(Rung.L4)
        assertTrue(viaBlend.contentEquals(engine.logProbs(Rung.L4, c, cands)))
    }

    // ------------------------------------------------------------------ notification boost

    @Test
    fun `boost needs a frequent sender, ends on launch or after 10 minutes, and forgets after 30 days`() {
        val t = BoostTracker()
        val t0 = at(0, 9)
        // Alice messages and chat opens within 10 minutes, three times: she's now frequent.
        for (k in 0 until 3) {
            t.onNote(Note(t0 + k * day, "chat", "alice", true))
            assertTrue(t.boosted(t0 + k * day + min).isEmpty(), "not frequent yet at $k")
            t.onLaunch("chat", t0 + k * day + 2 * min)
        }
        val t4 = t0 + 4 * day
        t.onNote(Note(t4, "chat", "alice", true))
        assertEquals(setOf("chat"), t.boosted(t4 + min).keys)
        assertEquals(0.75, t.boosted(t4 + min).getValue("chat"), 1e-9) // 3 follows of 4 notes
        assertTrue(t.boosted(t4 + 11 * min).isEmpty(), "10-minute window")
        t.onNote(Note(t4 + 20 * min, "chat", "alice", true))
        t.onLaunch("chat", t4 + 21 * min)
        assertTrue(t.boosted(t4 + 22 * min).isEmpty(), "opened: boost over")
        // Bob, never followed; non-conversations and notes without a sender never boost.
        t.onNote(Note(t4 + 30 * min, "chat", "bob", true))
        t.onNote(Note(t4 + 30 * min, "news", null, false))
        assertTrue(t.boosted(t4 + 31 * min).isEmpty())
        // 30 days later Alice's follows have aged out.
        t.onNote(Note(t0 + 40 * day, "chat", "alice", true))
        assertTrue(t.boosted(t0 + 40 * day + min).isEmpty())
    }

    @Test
    fun `NB lifts a boosted app and its shortcuts, sums to 1, and is uniform with nothing boosted`() {
        val nb = NBScorer()
        val cands = listOf(Cand("chat"), Cand("chat", "alice"), Cand("mail"), Cand("maps"))
        val lp = nb.logProbs(ctx(at(0, 9), boosted = mapOf("chat" to 0.6)), cands)
        assertEquals(1.0, lp.sumOf { exp(it) }, 1e-9)
        assertEquals(0.3, exp(lp[0]), 1e-9)
        assertEquals(0.3, exp(lp[1]), 1e-9)
        assertEquals(0.2, exp(lp[2]), 1e-9)
        val flat = nb.logProbs(ctx(at(0, 9)), cands)
        assertTrue(flat.all { abs(it - flat[0]) < 1e-12 })
        assertEquals(Reason.Notified, nb.explain(ctx(at(0, 9), boosted = mapOf("chat" to 0.6)), Cand("chat")))
    }

    // ------------------------------------------------------------------ ModeDetector

    private fun sessions(weeks: Int, days: List<Int>, hour: Int, place: Long?, motion: String = "STILL", apps: (week: Int) -> List<String>): Pair<List<ModeSession>, List<ModeLaunch>> {
        val s = ArrayList<ModeSession>()
        val l = ArrayList<ModeLaunch>()
        var id = 1L
        for (w in 0 until weeks) for (d in days) {
            val ts = at(w * 7 + d, hour, 15)
            s += ModeSession(id, ts, HourOfWeek.of(ts, zone), place, motion)
            apps(w).forEach { l += ModeLaunch(id, it) }
            id++
        }
        return s to l
    }

    @Test
    fun `a routine on 3+ days a week for 3 weeks with a stable top 4 becomes a mode`() {
        val (s, l) = sessions(3, listOf(0, 1, 2, 3), 9, place = 2L) { listOf("mail", "calendar", "chat", "docs") }
        val now = at(21, 12) // Monday of week 4
        val d = ModeDetector(zone).detect(s, l, now)
        val m = d.qualifying.single()
        assertEquals(Signature(4, 2L, "STILL"), m.signature)
        assertEquals(DaysKind.WEEKDAYS, m.days)
        assertEquals(listOf(4, 4, 4), m.daysPerWeek)
        assertEquals("08–10", m.signature.hours())
        assertEquals(m.signature, Signature.parse(m.signature.encode()))
        assertEquals(7L, ModeDetector.match(HourOfWeek.of(at(22, 9), zone), 2L, "STILL", listOf(7L to m.signature)))
        assertNull(ModeDetector.match(HourOfWeek.of(at(22, 9), zone), 3L, "STILL", listOf(7L to m.signature)))
    }

    @Test
    fun `too few days, an unstable top 4, too little history or no context signal propose nothing`() {
        val now = at(21, 12)
        val twoDays = sessions(3, listOf(0, 1), 9, place = 2L) { listOf("mail") }
        assertTrue(ModeDetector(zone).detect(twoDays.first, twoDays.second, now).qualifying.isEmpty())

        val drifting = sessions(3, listOf(0, 1, 2), 9, place = 2L) { w -> listOf("a$w", "b$w", "c", "d") } // Jaccard 2/6
        val d = ModeDetector(zone).detect(drifting.first, drifting.second, now)
        assertTrue(d.qualifying.isEmpty())
        assertTrue(d.candidates.single().reason.startsWith("Top 4 changed"), d.candidates.single().reason)

        val short = sessions(2, listOf(0, 1, 2), 9, place = 2L) { listOf("mail") }
        val early = ModeDetector(zone).detect(short.first.map { it.copy(ts = it.ts + 7 * day, hourOfWeek = it.hourOfWeek) }, short.second, now)
        assertEquals(2, early.completeWeeks)
        assertTrue(early.summary.startsWith("Needs 3 complete weeks"))

        val vague = sessions(3, listOf(0, 1, 2, 3), 22, place = null) { listOf("reader") }
        assertTrue(ModeDetector(zone).detect(vague.first, vague.second, now).candidates.isEmpty())
        // No place, but in a vehicle: that's a commute.
        val commute = sessions(3, listOf(0, 1, 2, 3), 18, place = null, motion = "VEHICLE") { listOf("maps", "music") }
        assertNotNull(ModeDetector(zone).detect(commute.first, commute.second, now).qualifying.singleOrNull())
        assertFalse(ModeDetector.jaccard(emptyList(), emptyList()) >= ModeDetector.MIN_JACCARD)
    }
}

/** Launcher step 2: the row has 0–6 slots from the home layout. */
class RowSizeTest {
    private val ranked = (1..20).map { Ranked(Cand("app%02d".format(it)), 0.5 / it, null) }

    @Test fun `six slots fill six and the second page has the next six`() {
        val row = RowRanker(RowConfig(slots = 6, tau = 0.0)).rank(ranked, Filters())
        assertEquals((1..6).map { "app%02d".format(it) }, row.keys)
        assertEquals((7..12).map { "app%02d".format(it) }, row.more.map { it.cand.key })
        assertEquals((7..12).toList(), row.more.map { it.slot })
    }

    @Test fun `a one-slot row never explores and a row of zero still logs shown`() {
        var asked = false
        val one = RowRanker(RowConfig(slots = 1, tau = 0.0)).rank(ranked, Filters(), explore = { asked = true; it.last() })
        assertEquals(listOf("app01"), one.keys)
        assertNull(one.explored)
        assertFalse(asked)

        val none = RowRanker(RowConfig(slots = 0)).rank(ranked, Filters(), followOn = ranked[3].copy(p = 0.9))
        assertTrue(none.slots.isEmpty())
        assertTrue(none.more.isEmpty())
        assertEquals(12, none.shown.size) // the search grid and L4 negatives still need them
    }

    @Test fun `exploration takes the last slot from the ranks below it`() {
        assertEquals(4..12, Thompson.pool(4))
        assertEquals(6..14, Thompson.pool(6))
        val row = RowRanker(RowConfig(slots = 6, tau = 0.0)).rank(ranked, Filters(), explore = { pool ->
            assertEquals((6..14).map { "app%02d".format(it) }, pool.map { it.cand.key })
            pool.last()
        })
        assertEquals("app14", row.keys[5])
        assertEquals("app14", row.explored)
    }
}
