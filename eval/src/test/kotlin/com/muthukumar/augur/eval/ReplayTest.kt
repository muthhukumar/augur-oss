package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.Note
import com.muthukumar.augur.engine.Rung
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.random.Random

class ReplayTest {
    private val zone = ZoneOffset.UTC
    private val day = 24 * 3_600_000L

    /**
     * Six weeks of synthetic use with real structure: a morning app at home, a work app at the
     * office, chains (mail → calendar), evening apps, plus noise. Seeded, so always the same.
     */
    private fun synthetic(seed: Int = 7, weeks: Int = 6): ReplayData {
        val rnd = Random(seed)
        val start = LocalDateTime.of(2026, 10, 5, 0, 0).toInstant(zone).toEpochMilli() // a Monday
        val launches = ArrayList<RLaunch>()
        val contexts = HashMap<Long, RContext>()
        val notes = ArrayList<Note>()
        var id = 1L
        var session = 1L
        val noise = listOf("n1", "n2", "n3", "n4", "n5", "n6", "n7", "n8")
        for (d in 0 until weeks * 7) {
            val weekend = d % 7 >= 5
            for (hour in listOf(7, 9, 11, 13, 16, 19, 22)) {
                if (rnd.nextDouble() < 0.15) continue
                val place = when { weekend -> 1L; hour in 9..16 -> 2L; else -> 1L }
                contexts[session] = RContext(place, if (hour == 9 && !weekend) "VEHICLE" else "STILL", hour == 9, hour == 22)
                var ts = start + d * day + hour * 3_600_000L + rnd.nextLong(0, 40 * 60_000)
                val seq = when {
                    hour == 7 -> listOf("news", "weather")
                    hour == 9 && !weekend -> listOf("music")
                    hour in 11..16 && !weekend -> listOf("mail", "calendar")
                    hour == 22 -> listOf("reader")
                    else -> listOf("chat")
                } + (if (rnd.nextDouble() < 0.5) listOf(noise[rnd.nextInt(noise.size)]) else emptyList())
                // At work, Alice sometimes messages a few minutes before the session and it starts
                // with her chat ("talk" is never opened otherwise, so only the boost can see it
                // coming). Bob's notifications arrive half an hour early and never lead anywhere;
                // news notifications aren't conversations.
                val alice = hour in 11..16 && !weekend && rnd.nextDouble() < 0.35
                if (alice) notes += Note(ts - rnd.nextLong(60_000, 300_000), "talk", "alice", true)
                if (rnd.nextDouble() < 0.3) notes += Note(ts - 30 * 60_000, "talk", "bob", true)
                if (rnd.nextDouble() < 0.3) notes += Note(ts - 120_000, "news", null, false)
                for (pkg in (if (alice) listOf("talk") else emptyList()) + seq) {
                    launches += RLaunch(id++, ts, pkg, session, rnd.nextDouble() < 0.8)
                    ts += rnd.nextLong(30_000, 300_000)
                }
                session++
            }
        }
        return ReplayData(launches, contexts, notes)
    }

    private fun lastWeek(data: ReplayData) = Window.endingAt(data.launches.last().ts, 7 * day)

    @Test
    fun `replay is deterministic - same data and configuration give identical results`() {
        val data = synthetic()
        val a = ReplayRun(ReplayHarness(zone)).run(data, lastWeek(data))
        // Same rows, fed in a different order.
        val shuffled = ReplayData(data.launches.shuffled(Random(1)), data.contexts, data.notes.shuffled(Random(2)))
        val b = ReplayRun(ReplayHarness(zone)).run(shuffled, lastWeek(shuffled))
        assertEquals(a, b)
        fun bits(r: ReplayReport) = r.rows.map { listOf(it.label, it.scope, it.metrics.n, it.metrics.top1.toRawBits(), it.metrics.top4.toRawBits(), it.metrics.mrr.toRawBits()) }
        assertEquals(bits(a), bits(b))
        // HOME: 6 fixed + RECENT + FREQUENT (L1–NB off at < 300 launches: no tuned row); ALL: the same + tuned.
        assertEquals(20, a.rows.size) // 17 + step 5's three clip-check rows
        assertTrue(a.rows.any { it.label == "L0+L1+L2+L3" } && a.rows.any { it.label == "L0+L1+L2+L4" } && a.rows.any { it.label == "L0+L1+L2+NB" })
        assertTrue(a.l4Examples > 0)
    }

    @Test
    fun `leakage - deleting every event after the evaluation point changes nothing`() {
        val data = synthetic()
        val window = lastWeek(data)
        val harness = ReplayHarness(zone)
        val model = L4Training(harness).train(data, window.start)!!
        val full = harness.collect(data, window, Scope.ALL, model)
        val context = setOf(Rung.L0, Rung.L1, Rung.L2)
        val configs = listOf(
            Config.Blend(context), Config.Blend(setOf(Rung.L0)), Config.Blend(context + Rung.L3),
            Config.Blend(context + Rung.L4), Config.Blend(context + Rung.NB), Config.Recent, Config.Frequent,
        )
        val fullRanks = configs.associateWith { harness.ranks(full, it) }
        // Every 10th evaluation point: cut the log (launches and notifications) right after it and re-rank it.
        for (k in full.indices step 10) {
            val cut = data.launches.indexOfFirst { it.id == full[k].launchId }
            val cutTs = data.launches[cut].ts
            val truncated = ReplayData(data.launches.subList(0, cut + 1), data.contexts, data.notes.filter { it.ts <= cutTs })
            // L4 retrained from the truncated log: the window's data never reaches the model.
            val again = harness.collect(truncated, window, Scope.ALL, L4Training(harness).train(truncated, window.start))
            assertEquals(k + 1, again.size)
            for (c in configs) {
                assertEquals(fullRanks.getValue(c)[k], harness.ranks(again, c)[k], "point $k, ${c.label}")
            }
            for (r in ReplayHarness.SCORED_RUNGS) {
                assertTrue(full[k].logProbs.getValue(r).contentEquals(again[k].logProbs.getValue(r)), "point $k, $r")
            }
        }
        // And the whole run: the log cut at the window's end gives the same report.
        val endCut = ReplayData(data.launches.filter { it.ts <= window.end }, data.contexts, data.notes.filter { it.ts <= window.end })
        assertEquals(ReplayRun(harness).run(data, window), ReplayRun(harness).run(endCut, window))
    }

    @Test
    fun `replay finds the structure - context rungs beat L0 alone on patterned data`() {
        val data = synthetic()
        val report = ReplayRun(ReplayHarness(zone)).run(data, lastWeek(data))
        val home = report.rows.filter { it.scope == Scope.HOME }.associateBy { it.label }
        val l0 = home.getValue("L0").metrics
        val l012 = home.getValue("L0+L1+L2").metrics
        println(format(report, zone))
        assertTrue(l012.top4 > l0.top4, "L0+L1+L2 ${l012.top4} vs L0 ${l0.top4}")
        assertTrue(home.keys.containsAll(listOf("L0", "L0+L1", "L0+L1+L2", "L0+L1+L2+L3", "L0+L1+L2+L4", "L0+L1+L2+NB", "RECENT", "FREQUENT")))
        // Alice's messages precede her chats, so the boost lifts "talk" right when it's wanted.
        val all = report.rows.filter { it.scope == Scope.ALL }.associateBy { it.label }
        val nb = all.getValue("L0+L1+L2+NB").metrics
        val base = all.getValue("L0+L1+L2").metrics
        assertTrue(nb.top1 > base.top1 && nb.mrr > base.mrr, "NB $nb vs $base")
    }

    @Test
    fun `the L3 bandit only changes slot 4 and is the same on every run`() {
        val data = synthetic()
        val harness = ReplayHarness(zone)
        val points = harness.collect(data, lastWeek(data), Scope.ALL)
        val base = Config.Blend(setOf(Rung.L0, Rung.L1, Rung.L2))
        val l3 = Config.Blend(base.rungs + Rung.L3)
        val a = harness.ranks(points, base)
        val b = harness.ranks(points, l3)
        assertTrue(b.contentEquals(harness.ranks(points, l3)))
        for (i in a.indices) {
            // Ranks 1–3 never move; the rest shift by at most one (the pick moves up to 4).
            if (a[i] <= 3) assertEquals(a[i], b[i]) else assertTrue(b[i] == 4 || b[i] == a[i] || b[i] == a[i] + 1, "point $i: ${a[i]} → ${b[i]}")
        }
        assertEquals(harness.evaluate(points, base).top1, harness.evaluate(points, l3).top1)
    }

    @Test
    fun `L4 trains only on the 8 weeks before the cut, with shown and random negatives`() {
        val data = synthetic()
        val end = lastWeek(data).start
        val training = L4Training(ReplayHarness(zone))
        val ex = training.examples(data, end)
        val launches = data.launches.count { it.ts < end && it.ts >= end - com.muthukumar.augur.engine.L4Trainer.TRAIN_WINDOW_MS }
        assertEquals(launches, ex.count { it.label == 1.0 })
        assertTrue(ex.count { it.label == 0.0 } > launches * 5)
        // Same data, same model bytes.
        assertTrue(training.train(data, end)!!.encode().contentEquals(training.train(data, end)!!.encode()))
    }

    @Test
    fun `FlagController applies the +2 point rule with 300 launches`() {
        val top4 = mapOf(setOf(Rung.L0) to 50.0, setOf(Rung.L0, Rung.L1) to 52.0, setOf(Rung.L0, Rung.L1, Rung.L2) to 53.9)
        // L3, L4 and NB add 1.9, 2.5 and nothing on top of whatever is on.
        val extra = mapOf(Rung.L3 to 1.9, Rung.L4 to 2.5, Rung.NB to 0.0)
        val eval = { s: Set<Rung> ->
            Metrics(0.0, top4.getValue(s.filter { it !in extra }.toSet()) + s.sumOf { extra[it] ?: 0.0 }, 0.0, 300)
        }
        val fc = FlagController()

        val (on, reasons) = fc.decide(300, eval)
        // L1 +2.0 → on; L2 +1.9 over L0+L1 → off; L3 +1.9 → off; L4 +2.5 → on; NB +0.0 → off.
        assertEquals(setOf(Rung.L0, Rung.L1, Rung.L4), on)
        assertTrue(reasons.single { it.rung == Rung.L2 }.reason.contains("+1.9 points"))
        val l4 = reasons.single { it.rung == Rung.L4 }
        assertEquals(52.0, l4.without!!, 1e-9)
        assertEquals(54.5, l4.with!!, 1e-9)

        val (few, why) = fc.decide(299, eval)
        assertEquals(setOf(Rung.L0), few)
        assertTrue(why.last().reason.startsWith("Needs 300"))

        val (forced, r2) = fc.decide(299, eval, overrides = mapOf(Rung.L2 to true))
        assertEquals(setOf(Rung.L0, Rung.L2), forced)
        assertTrue(r2.single { it.rung == Rung.L2 }.overridden)
        assertFalse(r2.single { it.rung == Rung.L2 }.auto)
        assertFalse(r2[1].overridden)
    }

    @Test
    fun `CLI reads an exported database and matches the in-memory replay`() {
        val data = synthetic(weeks = 3)
        val file = kotlin.io.path.createTempFile("augur", ".db").toFile().apply { deleteOnExit() }
        DriverManager.getConnection("jdbc:sqlite:${file.path}").use { c ->
            c.createStatement().use { st ->
                st.execute("CREATE TABLE Launch (id INTEGER PRIMARY KEY, ts INTEGER, pkg TEXT, shortcutId TEXT, source TEXT, slot INTEGER, screenOnId INTEGER, homeOriginated INTEGER)")
                st.execute("CREATE TABLE ScreenOn (id INTEGER PRIMARY KEY, ts INTEGER, unlockTs INTEGER, homeShownTs INTEGER, contextId INTEGER, experimentArm TEXT)")
                st.execute("CREATE TABLE ContextSnapshot (id INTEGER PRIMARY KEY, ts INTEGER, hourOfWeek INTEGER, isWeekend INTEGER, placeId INTEGER, motion TEXT, headphones INTEGER, charging INTEGER, ringer INTEGER, prevPkg TEXT, modeId INTEGER)")
            }
            c.prepareStatement("INSERT INTO Launch VALUES (?, ?, ?, NULL, 'OTHER', NULL, ?, ?)").use { ps ->
                for (l in data.launches) { ps.setLong(1, l.id); ps.setLong(2, l.ts); ps.setString(3, l.pkg); ps.setLong(4, l.screenOnId); ps.setInt(5, if (l.homeOriginated) 1 else 0); ps.executeUpdate() }
            }
            for ((sid, ctx) in data.contexts) {
                c.createStatement().use { st ->
                    st.execute("INSERT INTO ContextSnapshot VALUES ($sid, 0, 0, 0, ${ctx.placeId ?: "NULL"}, '${ctx.motion}', ${if (ctx.headphones) 1 else 0}, ${if (ctx.charging) 1 else 0}, -1, NULL, NULL)")
                    st.execute("INSERT INTO ScreenOn VALUES ($sid, 0, NULL, NULL, $sid, NULL)")
                }
            }
            val read = SqliteSource.read(c)
            assertEquals(data.launches, read.launches)
            assertEquals(data.contexts, read.contexts)
            assertTrue(SqliteSource.latestPhoneRun(c).isEmpty())
            // Launches of non-launch packages (System UI) are skipped, as on the phone.
            c.createStatement().use { st ->
                st.execute("CREATE TABLE NonLaunchPackage (pkg TEXT PRIMARY KEY, firstSeenTs INTEGER)")
                st.execute("INSERT INTO NonLaunchPackage VALUES ('chat', 0)")
            }
            assertEquals(data.launches.filter { it.pkg != "chat" }, SqliteSource.read(c).launches)
            // Notifications (the boost) and Shown ROW keys (L4 negatives) come along.
            c.createStatement().use { st ->
                st.execute("CREATE TABLE NotificationEvent (id INTEGER PRIMARY KEY, ts INTEGER, pkg TEXT, isConversation INTEGER, senderKey TEXT)")
                st.execute("INSERT INTO NotificationEvent VALUES (1, 5, 'chat', 1, 'h1'), (2, 6, 'news', 0, NULL)")
                st.execute("CREATE TABLE Shown (id INTEGER PRIMARY KEY, screenOnId INTEGER, surface TEXT, rank INTEGER, pkg TEXT, shortcutId TEXT, widgetId INTEGER, score REAL, rungMask INTEGER, modelVersion INTEGER)")
                st.execute("INSERT INTO Shown VALUES (1, 9, 'ROW', 1, 'mail', NULL, NULL, 0.5, 1, 1), (2, 9, 'ROW', 2, 'chat', 'c1', NULL, 0.2, 1, 1), (3, 9, 'STACK', 1, 'w', NULL, 7, 1.0, 1, 1)")
            }
            val withNotes = SqliteSource.read(c)
            assertEquals(listOf(Note(5, "chat", "h1", true), Note(6, "news", null, false)), withNotes.notes)
            assertEquals(mapOf(9L to listOf("mail", "chat/c1")), withNotes.shown)
        }
    }
}

class Step5ReplayTest {
    private val zone = ZoneOffset.UTC
    private val day = 24 * 3_600_000L
    private val start = LocalDateTime.of(2026, 10, 5, 0, 0).toInstant(zone).toEpochMilli() // a Monday

    /**
     * Five weeks: an address copied a minute before opening "ride" (never opened otherwise), plus
     * everyday apps. Seeded. With the clip feature on, replay should rank "ride" higher on clip launches.
     */
    private fun clipData(): ReplayData {
        val rnd = Random(11)
        val launches = ArrayList<RLaunch>()
        val contexts = HashMap<Long, RContext>()
        val clips = ArrayList<com.muthukumar.augur.engine.ClipMark>()
        var id = 1L
        var session = 1L
        for (d in 0 until 35) {
            for (hour in listOf(8, 12, 15, 18, 21)) {
                contexts[session] = RContext(1L, "STILL", false, false)
                var ts = start + d * day + hour * 3_600_000L + rnd.nextLong(0, 30 * 60_000)
                val clip = rnd.nextDouble() < 0.3
                if (clip) clips += com.muthukumar.augur.engine.ClipMark(ts - 30_000, ts - 60_000, "ADDRESS")
                val seq = (if (clip) listOf("ride") else emptyList()) + listOf(listOf("mail", "chat", "news", "music")[rnd.nextInt(4)])
                for (pkg in seq) {
                    launches += RLaunch(id++, ts, pkg, session, true, source = if (clip && pkg == "ride") "CLIP" else "PREDICTION_ROW")
                    ts += rnd.nextLong(60_000, 300_000)
                }
                session++
            }
        }
        return ReplayData(launches, contexts, clips = clips)
    }

    @Test
    fun `the clip feature on beats it off on clip launches`() {
        val data = clipData()
        val window = Window.endingAt(data.launches.last().ts, 7 * day)
        val report = ReplayRun(ReplayHarness(zone)).run(data, window)
        val rows = report.rows.filter { it.scope == Scope.HOME }.associateBy { it.label }
        val on = rows.getValue("L0+L1+L2 CLIP").metrics
        val off = rows.getValue("L0+L1+L2 NO-CLIP CLIP").metrics
        assertTrue(on.n > 5, "clip launches in the window: ${on.n}")
        assertTrue(on.top1 > off.top1, "clip on ${on.top1} vs off ${off.top1}")
        // The full home window has both rows too.
        assertTrue("L0+L1+L2 NO-CLIP" in rows)
    }

    @Test
    fun `ongoing returns are counted but never scored`() {
        val l = listOf(
            RLaunch(1, start + 1000, "maps", 1, true, source = "ONGOING"),
            RLaunch(2, start + 2000, "mail", 1, true, source = "PREDICTION_ROW"),
        )
        val data = ReplayData(l, mapOf(1L to RContext(null, "STILL", false, false)))
        val points = ReplayHarness(zone).collect(data, Window(start, start + day), Scope.HOME)
        assertEquals(listOf(2L), points.map { it.launchId })
        // The ongoing launch still taught the counts: maps is a candidate at mail's launch.
        assertTrue("maps" in points.single().keys)
    }

    @Test
    fun `a person opened on Sunday nights is predicted then`() {
        // "wa/amma" (a conversation shortcut, launched through Augur) every Sunday 21:00; eight
        // other apps at random through the week.
        val launches = ArrayList<RLaunch>()
        val contexts = HashMap<Long, RContext>()
        var id = 1L
        var session = 1L
        val rnd = Random(3)
        val others = listOf("wa", "mail", "news", "chat", "maps", "music", "bank", "photos")
        for (d in 0 until 42) {
            val sunday = d % 7 == 6
            for (hour in listOf(9, 13, 21)) {
                contexts[session] = RContext(1L, "STILL", false, false)
                val ts = start + d * day + hour * 3_600_000L + rnd.nextLong(0, 20 * 60_000)
                val (pkg, sc) = if (sunday && hour == 21) "wa" to "amma" else others[rnd.nextInt(others.size)] to null
                launches += RLaunch(id++, ts, pkg, session, true, shortcutId = sc)
                session++
            }
        }
        val data = ReplayData(launches, contexts)
        val window = Window.endingAt(launches.last().ts, 7 * day)
        val harness = ReplayHarness(zone)
        val points = harness.collect(data, window, Scope.HOME)
        // With the weights replay tunes (what runs live once replay turns L1 and L2 on). With the
        // defaults (L0 1.0, L2 1.0) a once-a-week person still ranks behind apps opened daily.
        val rungs = setOf(Rung.L0, Rung.L1, Rung.L2)
        val config = Config.Blend(rungs, harness.tune(points, rungs).first)
        fun rankOf(p: EvalPoint, key: String): Int {
            val rungs = config.rungs.toList()
            val score = { i: Int -> rungs.sumOf { r -> config.weights[r] * p.logProbs.getValue(r)[i] } }
            val k = p.keys.indexOf(key)
            return 1 + p.keys.indices.count { it != k && score(it) > score(k) }
        }
        val sunday = points.single { it.keys[it.target] == "wa/amma" }
        val wednesday = points.first { java.time.Instant.ofEpochMilli(it.ts).atZone(zone).dayOfWeek == java.time.DayOfWeek.WEDNESDAY }
        val then = rankOf(sunday, "wa/amma")
        assertTrue(then <= 4, "Amma is in a 4-slot row on Sunday night (rank $then)")
        assertTrue(rankOf(wednesday, "wa/amma") > then, "and lower midweek")
    }
}
