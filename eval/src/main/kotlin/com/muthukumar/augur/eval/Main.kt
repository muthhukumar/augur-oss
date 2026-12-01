package com.muthukumar.augur.eval

import com.muthukumar.augur.engine.Note
import com.muthukumar.augur.engine.Rung
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.system.exitProcess

/**
 * The replay CLI, on a database exported from the phone (Debug → Export database):
 *
 *     ./gradlew :eval:run --args="--db augur.db --holdout 7d [--zone Asia/Kolkata]"
 *
 * Prints every configuration's results and the flag decision. If the database holds replay
 * results from the phone, it also re-runs the phone's latest window and checks the numbers match.
 */
fun main(args: Array<String>) {
    val opts = args.toList().chunked(2).associate { it[0].removePrefix("--") to it.getOrElse(1) { "" } }
    val db = opts["db"] ?: usage("--db is required")
    if (!File(db).isFile) usage("no such file: $db")
    val holdoutMs = parseDuration(opts["holdout"] ?: "7d")
    val zone = opts["zone"]?.let(ZoneId::of) ?: ZoneId.systemDefault()
    // Must match Settings → Intelligence → Advanced on the phone (default 7 days).
    val halfLifeMs = parseDuration(opts["half-life"] ?: "7d")

    DriverManager.getConnection("jdbc:sqlite:$db").use { conn ->
        val data = SqliteSource.read(conn)
        val run = ReplayRun(ReplayHarness(zone, halfLifeMs))
        val end = data.launches.lastOrNull()?.ts ?: usage("no launches in $db")
        println("Augur replay · ${data.launches.size} launches · ${data.notes.size} notifications · zone $zone · half-life ${halfLifeMs / 3_600_000} h")
        val report = run.run(data, Window.endingAt(end, holdoutMs))
        print(format(report, zone))

        val phone = SqliteSource.latestPhoneRun(conn)
        if (phone.isEmpty()) {
            println("\nNo replay results from the phone in this database; nothing to compare.")
            return
        }
        val w = phone.first().window
        println("\nPhone run ${fmt(phone.first().runTs, zone)}, window ${fmt(w.start, zone)} → ${fmt(w.end, zone)}: re-running on this machine")
        val again = run.run(data, w).rows.associateBy { it.scope to it.label }
        var mismatches = 0
        for (p in phone) {
            val mine = again[p.scope to p.label]
            val same = mine != null && mine.metrics.n == p.metrics.n &&
                close(mine.metrics.top1, p.metrics.top1) && close(mine.metrics.top4, p.metrics.top4) && close(mine.metrics.mrr, p.metrics.mrr)
            if (!same) mismatches++
            println("  %-5s %-34s phone %s | cli %s  %s".format(
                p.scope, p.label, cells(p.metrics), mine?.let { cells(it.metrics) } ?: "missing", if (same) "match" else "DIFF",
            ))
        }
        println(if (mismatches == 0) "All ${phone.size} rows match." else "$mismatches of ${phone.size} rows differ.")
        if (mismatches > 0) exitProcess(1)
    }
}

private fun close(a: Double, b: Double) = abs(a - b) < 1e-9

fun format(report: ReplayReport, zone: ZoneId): String = buildString {
    val w = report.window
    appendLine("Held-out window ${fmt(w.start, zone)} → ${fmt(w.end, zone)}")
    for (scope in Scope.entries) {
        val rows = report.rows.filter { it.scope == scope }
        appendLine()
        appendLine(if (scope == Scope.HOME) "Home-originated launches (spec; decides the flags)" else "All launches (home-originated or not; informational)")
        appendLine("  %-34s %7s %7s %6s %6s".format("configuration", "top-1", "top-4", "MRR", "n"))
        rows.forEach { appendLine("  %-34s %s".format(it.label, cells(it.metrics))) }
    }
    appendLine()
    appendLine("Flags")
    report.decision.rungs.forEach { appendLine("  ${it.rung} ${if (it.on) "on " else "off"}  ${it.reason}") }
    val on = report.decision.enabled.sorted()
    appendLine("  Live blend weights: " + on.filter { it != Rung.L3 }.joinToString("  ") { "%s %.2f".format(it, report.decision.weights[it]) })
    appendLine("  L4 trained on ${report.l4Examples} examples (the 8 weeks before the window)")
}

private fun cells(m: Metrics) = "%6.1f%% %6.1f%% %6.3f %6d".format(m.top1, m.top4, m.mrr, m.n)

private fun fmt(ts: Long, zone: ZoneId) = Instant.ofEpochMilli(ts).atZone(zone).toLocalDateTime().toString().replace('T', ' ').take(16)

private fun parseDuration(s: String): Long {
    val n = s.dropLast(1).toLongOrNull() ?: usage("bad duration: $s (use e.g. 7d or 48h)")
    return when (s.last()) {
        'd' -> n * 24 * 3_600_000
        'h' -> n * 3_600_000
        else -> usage("bad duration: $s (use e.g. 7d or 48h)")
    }
}

private fun usage(msg: String): Nothing {
    System.err.println("$msg\nusage: ./gradlew :eval:run --args=\"--db augur.db --holdout 7d [--zone Area/City] [--half-life 7d]\"")
    exitProcess(2)
}

/** A `ReplayResult` row the phone wrote. */
data class PhoneRow(val runTs: Long, val label: String, val scope: Scope, val metrics: Metrics, val window: Window)

/** Reads the raw tables from a plain (exported, decrypted) copy of `augur.db`. */
object SqliteSource {
    private fun hasTable(conn: Connection, name: String) = conn.createStatement().use { st ->
        st.executeQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = '$name'").use { it.next() }
    }

    fun read(conn: Connection): ReplayData {
        val launches = ArrayList<RLaunch>()
        // Same rule as the phone's LogDao.allLaunches: launches of non-launch packages don't count.
        val skip = if (hasTable(conn, "NonLaunchPackage")) " WHERE pkg NOT IN (SELECT pkg FROM NonLaunchPackage)" else ""
        conn.createStatement().use { st ->
            st.executeQuery("SELECT id, ts, pkg, screenOnId, homeOriginated, shortcutId FROM Launch$skip").use { r ->
                while (r.next()) launches += RLaunch(r.getLong(1), r.getLong(2), r.getString(3), r.getLong(4), r.getInt(5) != 0, r.getString(6))
            }
        }
        val contexts = HashMap<Long, RContext>()
        val notes = ArrayList<Note>()
        if (hasTable(conn, "NotificationEvent")) conn.createStatement().use { st ->
            st.executeQuery("SELECT ts, pkg, isConversation, senderKey FROM NotificationEvent").use { r ->
                while (r.next()) notes += Note(r.getLong(1), r.getString(2), r.getString(4), r.getInt(3) != 0)
            }
        }
        val shown = HashMap<Long, MutableList<String>>()
        if (hasTable(conn, "Shown")) conn.createStatement().use { st ->
            st.executeQuery("SELECT screenOnId, pkg, shortcutId FROM Shown WHERE surface = 'ROW' ORDER BY id").use { r ->
                while (r.next()) {
                    val key = r.getString(3)?.let { "${r.getString(2)}/$it" } ?: r.getString(2)
                    shown.getOrPut(r.getLong(1)) { ArrayList() } += key
                }
            }
        }
        conn.createStatement().use { st ->
            st.executeQuery(
                "SELECT s.id, c.placeId, c.motion, c.headphones, c.charging FROM ScreenOn s JOIN ContextSnapshot c ON c.id = s.contextId",
            ).use { r ->
                while (r.next()) {
                    val place = r.getLong(2).takeUnless { r.wasNull() }
                    contexts[r.getLong(1)] = RContext(place, r.getString(3), r.getInt(4) != 0, r.getInt(5) != 0)
                }
            }
        }
        return ReplayData(launches, contexts, notes, shown)
    }

    fun latestPhoneRun(conn: Connection): List<PhoneRow> {
        if (!hasTable(conn, "ReplayResult")) return emptyList()
        val out = ArrayList<PhoneRow>()
        conn.createStatement().use { st ->
            st.executeQuery(
                "SELECT runTs, rung, scope, top1, top4, mrr, nEvents, windowStart, windowEnd FROM ReplayResult " +
                    "WHERE runTs = (SELECT MAX(runTs) FROM ReplayResult) ORDER BY id",
            ).use { r ->
                while (r.next()) {
                    out += PhoneRow(
                        r.getLong(1), r.getString(2), Scope.valueOf(r.getString(3)),
                        Metrics(r.getDouble(4), r.getDouble(5), r.getDouble(6), r.getInt(7)),
                        Window(r.getLong(8), r.getLong(9)),
                    )
                }
            }
        }
        return out
    }
}
