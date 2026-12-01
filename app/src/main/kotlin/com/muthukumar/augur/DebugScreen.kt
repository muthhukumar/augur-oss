package com.muthukumar.augur

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.LaunchWithContext
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.UsageEvent
import com.muthukumar.augur.core.data.UsageEventType
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.engine.render
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("HH:mm:ss")
private val DAY = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")
private val DOW = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/** M1 debug screen: permissions, ingestion status, gaps, then today's launches and raw events. */
@Composable
fun DebugScreen(
    permissions: Permissions,
    cursor: Long,
    lastResult: String?,
    motionNow: String,
    gaps: List<UsageEvent>,
    places: List<Place>,
    launches: List<LaunchWithContext>,
    events: List<UsageEvent>,
    engine: EngineUi,
    label: (String) -> String,
    placeName: (Long) -> String?,
    onRunReplay: () -> Unit,
    onSeed: () -> Unit,
    onProposeMode: () -> Unit,
    onGrantUsage: () -> Unit,
    onGrantRuntime: () -> Unit,
) {
    val zone = remember { ZoneId.systemDefault() }
    var showEvents by remember { mutableStateOf(false) }
    val c = Augur.colors
    val t = Augur.type
    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(c.canvas)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = AugurSize.gutter),
        verticalArrangement = Arrangement.spacedBy(AugurSpace.space2),
    ) {
        item {
            Column(Modifier.padding(top = AugurSpace.space6, bottom = AugurSpace.space2)) {
                Text("Augur logger", style = t.title1, color = c.text)
                Text("M1 · nothing leaves the phone", style = t.footnote, color = c.textSecondary)
            }
        }

        item { Overline("Permissions") }
        item {
            Group {
                PermissionRow("Usage access", permissions.usageAccess, onGrantUsage)
                PermissionRow("Activity recognition", permissions.activityRecognition, onGrantRuntime)
                PermissionRow("Precise location", permissions.preciseLocation, onGrantRuntime)
            }
        }

        item { Overline("Ingestion") }
        item {
            Group {
                KeyValue("Cursor", if (cursor == 0L) "never" else Instant.ofEpochMilli(cursor).atZone(zone).format(DAY))
                KeyValue("Last run", lastResult ?: "—")
                KeyValue("Today", "${launches.size} launches · ${events.count { it.type != UsageEventType.GAP }} events")
                KeyValue("Motion now", motionNow)
                KeyValue("Places", if (places.isEmpty()) "none yet" else places.joinToString { "#${it.id} (${it.visitCount} visits)" })
            }
        }

        item { Overline("Engine") }
        item { EnginePanel(engine, label, placeName, zone, onRunReplay, onSeed, onProposeMode) }

        if (gaps.isNotEmpty()) {
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(c.dangerSoft, RoundedCornerShape(AugurRadius.radiusMd))
                        .padding(AugurSpace.space4),
                ) {
                    Text("${gaps.size} gap${if (gaps.size == 1) "" else "s"} in the log", style = t.bodyStrong, color = c.danger)
                    Text(
                        gaps.take(5).joinToString { Instant.ofEpochMilli(it.ts).atZone(zone).format(DAY) },
                        style = t.footnote,
                        color = c.textSecondary,
                    )
                }
            }
        }

        item { Overline("Launches today") }
        if (launches.isEmpty()) {
            item { Text("No launches logged today yet.", style = t.callout, color = c.textSecondary) }
        }
        items(launches, key = { it.launchId }) { l -> LaunchRow(l, label, zone) }

        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = AugurSize.touchMin)
                    .clickable { showEvents = !showEvents },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Overline("Raw events today (${events.size})")
                Text(if (showEvents) "  Hide" else "  Show", style = t.caption, color = c.textSecondary)
            }
        }
        if (showEvents) {
            items(events, key = { it.id }) { e ->
                Row(Modifier.fillMaxWidth()) {
                    Text(Instant.ofEpochMilli(e.ts).atZone(zone).format(TIME), style = t.mono, color = c.textSecondary)
                    Text(
                        "  ${typeName(e.type)}  ${e.pkg}",
                        style = t.footnote,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        item { Column(Modifier.padding(bottom = AugurSpace.space8)) {} }
    }
}

@Composable
private fun LaunchRow(l: LaunchWithContext, label: (String) -> String, zone: ZoneId) {
    val c = Augur.colors
    val t = Augur.type
    Column(
        Modifier
            .fillMaxWidth()
            .background(c.surface, RoundedCornerShape(AugurRadius.radiusMd))
            .border(1.dp, c.line, RoundedCornerShape(AugurRadius.radiusMd))
            .padding(horizontal = AugurSpace.space4, vertical = AugurSpace.space3),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Instant.ofEpochMilli(l.ts).atZone(zone).format(TIME), style = t.mono, color = c.textSecondary)
            Text("  ${label(l.pkg)}", style = t.bodyStrong, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // The launch's own hour (what L2 counts), not the screen session's start hour.
        val how = HourOfWeek.of(l.ts, zone)
        val ctx = buildList {
            add("${DOW[how / 24]} ${how % 24}h")
            add(l.placeId?.let { "place #$it" } ?: "no place")
            add(l.motion.name.lowercase())
            if (l.headphones) add("headphones")
            if (l.charging) add("charging")
            add("after " + (l.prevPkg?.let(label) ?: "unlock"))
        }
        Text(ctx.joinToString(" · "), style = t.footnote, color = c.textSecondary)
        Text("${l.source.name.lowercase()} · screen-on #${l.screenOnId}", style = t.caption, color = c.textTertiary)
    }
}

/** M3: rung flags and reasons, the latest replay, and the row the ranker would build right now. */
@Composable
private fun EnginePanel(
    e: EngineUi,
    label: (String) -> String,
    placeName: (Long) -> String?,
    zone: ZoneId,
    onRunReplay: () -> Unit,
    onSeed: () -> Unit,
    onProposeMode: () -> Unit,
) {
    val c = Augur.colors
    val t = Augur.type
    Column(verticalArrangement = Arrangement.spacedBy(AugurSpace.space2)) {
        Group {
            KeyValue("Last replay", if (e.lastReplayTs == 0L) "never" else Instant.ofEpochMilli(e.lastReplayTs).atZone(zone).format(DAY))
            if (e.rungs.isEmpty()) KeyValue("Rungs", "L0 on (no replay yet)")
            e.rungs.forEach { r ->
                Column(Modifier.padding(vertical = AugurSpace.space1)) {
                    Text("${r.rung} ${if (r.on) "on" else "off"}" + if (r.on) " · w %.2f".format(r.weight) else "", style = t.bodyStrong, color = if (r.on) c.text else c.textSecondary)
                    Text(r.reason, style = t.footnote, color = c.textSecondary)
                }
            }
            e.status?.let { KeyValue("Status", it) }
            ActionText("Run weekly job now (export is in Settings → Data)", onRunReplay)
            ActionText("Seed from usage stats (first-run state)", onSeed)
            ActionText("Propose a mode for this context (mode card)", onProposeMode)
            if (e.notifications.isNotEmpty()) Text(e.notifications, style = t.footnote, color = c.textSecondary)
        }
        if (e.results.isNotEmpty()) {
            Group {
                val w = e.results.first()
                Text(
                    "Held-out ${Instant.ofEpochMilli(w.windowStart).atZone(zone).format(DAY)} → ${Instant.ofEpochMilli(w.windowEnd).atZone(zone).format(DAY)}",
                    style = t.footnote, color = c.textSecondary, modifier = Modifier.padding(vertical = AugurSpace.space2),
                )
                for (scope in listOf("HOME", "ALL")) {
                    Text(if (scope == "HOME") "Home-originated launches" else "All launches", style = t.caption, color = c.textTertiary)
                    e.results.filter { it.scope == scope }.forEach { r ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text(r.rung, style = t.footnote, color = c.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("%5.1f  %5.1f  %.3f  %d".format(r.top1, r.top4, r.mrr, r.nEvents), style = t.mono, color = c.textSecondary)
                        }
                    }
                }
                Text("top-1 %  top-4 %  MRR  n", style = t.caption, color = c.textTertiary, modifier = Modifier.padding(bottom = AugurSpace.space2))
            }
        }
        e.live?.let { live ->
            Group {
                val ctx = live.ctx
                Text(
                    "Now: ${DOW[ctx.hourOfWeek / 24]} ${ctx.hourOfWeek % 24}h · " + (ctx.placeId?.let { "place #$it" } ?: "no place") +
                        " · ${ctx.motion.lowercase()} · after " + (ctx.prevPkg?.let(label) ?: "unlock"),
                    style = t.footnote, color = c.textSecondary, modifier = Modifier.padding(vertical = AugurSpace.space2),
                )
                Text(
                    "Row: " + live.row.slots.joinToString("  ·  ") { it?.let { r -> label(r.cand.pkg) } ?: "—" },
                    style = t.bodyStrong, color = c.text,
                )
                live.ranked.take(8).forEachIndexed { i, r ->
                    Column(Modifier.padding(vertical = AugurSpace.space1)) {
                        Text("${i + 1}. ${label(r.cand.pkg)}  p=%.3f".format(r.p), style = t.body, color = c.text)
                        r.reason?.let { Text(it.render(label, placeName), style = t.footnote, color = c.textSecondary) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionText(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.heightIn(min = AugurSize.touchMin).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = Augur.type.bodyStrong, color = Augur.colors.accent)
    }
}

@Composable
private fun Overline(text: String) {
    Text(text.uppercase(), style = Augur.type.overline, color = Augur.colors.textTertiary, modifier = Modifier.padding(top = AugurSpace.space4))
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Augur.colors.surface, RoundedCornerShape(AugurRadius.radiusMd))
            .padding(horizontal = AugurSpace.space4, vertical = AugurSpace.space1),
    ) { content() }
}

@Composable
private fun PermissionRow(name: String, granted: Boolean, onGrant: () -> Unit) {
    val c = Augur.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = AugurSize.touchMin)
            .let { if (granted) it else it.clickable(onClick = onGrant) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, style = Augur.type.body, color = c.text, modifier = Modifier.weight(1f))
        Text(if (granted) "Granted" else "Grant", style = Augur.type.bodyStrong, color = if (granted) c.textSecondary else c.accent)
    }
}

@Composable
private fun KeyValue(key: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = AugurSpace.space10), verticalAlignment = Alignment.CenterVertically) {
        Text(key, style = Augur.type.body, color = Augur.colors.textSecondary, modifier = Modifier.width(AugurSpace.space18 + AugurSpace.space6))
        Text(value, style = Augur.type.body, color = Augur.colors.text)
    }
}

private fun typeName(type: Int) = when (type) {
    UsageEventType.ACTIVITY_RESUMED -> "RESUMED"
    UsageEventType.ACTIVITY_PAUSED -> "PAUSED"
    UsageEventType.SCREEN_INTERACTIVE -> "SCREEN_ON"
    UsageEventType.SCREEN_NON_INTERACTIVE -> "SCREEN_OFF"
    UsageEventType.KEYGUARD_HIDDEN -> "UNLOCK"
    UsageEventType.GAP -> "GAP"
    else -> "type $type"
}
