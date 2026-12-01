package com.muthukumar.augur.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.Tuning
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.AugurTransitions
import com.muthukumar.augur.core.design.CardButton
import com.muthukumar.augur.core.design.Glyph
import com.muthukumar.augur.core.design.Overline
import com.muthukumar.augur.core.design.Toggle
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics
import kotlin.math.roundToInt

/** Where Settings is. Back pops one level; from the hub it closes Settings. */
sealed interface SettingsPage {
    data object Hub : SettingsPage
    data object Home : SettingsPage
    data object Wallpaper : SettingsPage
    data object Focus : SettingsPage
    data object Data : SettingsPage
    data object Permissions : SettingsPage
    data object Intelligence : SettingsPage
    data object PlacesModes : SettingsPage
    data object Experiment : SettingsPage
    data object Scorecard : SettingsPage
    data class ModeDetail(val id: Long) : SettingsPage
}

@Composable
fun SettingsScreen(vm: SettingsViewModel, start: SettingsPage = SettingsPage.Hub, onClose: () -> Unit) {
    val stack = remember { mutableStateListOf(start) }
    val page = stack.last()
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) else onClose() }
    BackHandler { back() }
    // Transitions are read in composition (they follow "Remove animations").
    val enter = AugurTransitions.screenEnter()
    val exit = AugurTransitions.fadeExit()
    Box(Modifier.fillMaxSize().background(Augur.colors.canvas)) {
        AnimatedContent(
            targetState = page,
            transitionSpec = { enter togetherWith exit },
            label = "settings",
        ) { p ->
            when (p) {
                SettingsPage.Hub -> Hub(vm, ::back) { stack += it }
                SettingsPage.Home -> HomeGroup(vm, ::back) { stack += SettingsPage.Wallpaper }
                SettingsPage.Wallpaper -> WallpaperPage(vm, ::back)
                SettingsPage.Focus -> FocusGroup(vm, ::back)
                SettingsPage.Data -> DataGroup(vm, ::back)
                SettingsPage.Permissions -> PermissionsGroup(vm, ::back)
                SettingsPage.Intelligence -> Intelligence(vm, ::back)
                SettingsPage.PlacesModes -> PlacesModes(vm, ::back) { stack += SettingsPage.ModeDetail(it) }
                is SettingsPage.ModeDetail -> ModeDetail(vm, p.id, ::back)
                SettingsPage.Experiment -> Experiment(vm, ::back)
                SettingsPage.Scorecard -> Scorecard(vm, ::back)
            }
        }
    }
}

/** The M0 settings frame: back chevron, large title, then the body, scrolling. */
@Composable
internal fun Frame(title: String, onBack: () -> Unit, body: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(bottom = AugurSpace.space8),
    ) {
        Box(
            Modifier.padding(start = 4.dp).size(48.dp).clip(CircleShape).pressable(onClick = onBack)
                .semantics { contentDescription = "Back" },
            contentAlignment = Alignment.Center,
        ) { Glyph(AugurGlyphs.chevL, 24.dp, Augur.colors.text) }
        Text(title, style = Augur.type.title1, color = Augur.colors.text, modifier = Modifier.padding(horizontal = AugurSize.gutter, vertical = AugurSpace.space2))
        Column(Modifier.padding(horizontal = AugurSize.gutter), verticalArrangement = Arrangement.spacedBy(AugurSpace.space2)) { body() }
    }
}

@Composable
internal fun Info(text: String) {
    Text(text, style = Augur.type.footnote, color = Augur.colors.textSecondary, modifier = Modifier.padding(bottom = AugurSpace.space1))
}

/** A bordered group on the surface colour (`.rung`, `.grp` in M0). */
@Composable
internal fun Group(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusMd)
    Column(
        modifier.fillMaxWidth().clip(shape).background(c.surface, shape).border(1.dp, c.line, shape).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
internal fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    val c = Augur.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(AugurRadius.radiusMd)).background(c.surface)
            .border(1.dp, c.line, RoundedCornerShape(AugurRadius.radiusMd)).pressable(pressedScale = 0.99f, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Augur.type.bodyStrong, color = c.text)
            Text(subtitle, style = Augur.type.footnote, color = c.textSecondary)
        }
        Glyph(AugurGlyphs.chevR, 18.dp)
    }
}

// ---------------------------------------------------------------- hub

@Composable
private fun Hub(vm: SettingsViewModel, onBack: () -> Unit, open: (SettingsPage) -> Unit) {
    val intel by vm.intelligence.collectAsStateWithLifecycle()
    val places by vm.places.collectAsStateWithLifecycle()
    val modes by vm.modes.collectAsStateWithLifecycle()
    val dock by vm.dock.collectAsStateWithLifecycle()
    val widgets by vm.widgets.collectAsStateWithLifecycle()
    val tagged by vm.tagged.collectAsStateWithLifecycle()
    val days by vm.focusDays.collectAsStateWithLifecycle()
    val perms by vm.permissions.collectAsStateWithLifecycle()
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { vm.refreshPermissions() }
    Frame("Settings", onBack) {
        val inDock = dock.count { it != null }
        NavRow("Home", "$inDock dock app${if (inDock == 1) "" else "s"} · ${widgets.size} widget${if (widgets.size == 1) "" else "s"}", onClick = { open(SettingsPage.Home) })
        val focusDays = days.count { it.enabled }
        NavRow("Focus", "${tagged.size} tagged app${if (tagged.size == 1) "" else "s"} · ${if (focusDays == 0) "no focus hours" else "$focusDays day${if (focusDays == 1) "" else "s"} a week"}", onClick = { open(SettingsPage.Focus) })
        NavRow(
            "Places and modes",
            "${places.size} place${if (places.size == 1) "" else "s"} · ${modes.count { it.mode.confirmed }} mode${if (modes.count { it.mode.confirmed } == 1) "" else "s"}",
            onClick = { open(SettingsPage.PlacesModes) },
        )
        val on = intel?.rungs?.filter { it.on }?.joinToString(", ") { it.rung.name } ?: "L0"
        NavRow("Intelligence", "On: $on", onClick = { open(SettingsPage.Intelligence) })
        val xp by vm.experimentState.collectAsStateWithLifecycle()
        NavRow("Experiment", xp?.let { if (it.weeks.isEmpty()) "ABAB over 4 weeks · not running" else "${it.status} · ${it.title}" } ?: "ABAB over 4 weeks", onClick = {
            vm.refresh()
            open(SettingsPage.Experiment)
        })
        val sc by vm.scorecardState.collectAsStateWithLifecycle()
        NavRow("Scorecard", sc?.headline ?: "This week's numbers", onClick = {
            vm.refresh()
            open(SettingsPage.Scorecard)
        })
        NavRow("Data", "Export, retention, erase", onClick = { open(SettingsPage.Data) })
        val missing = perms.count { !it.granted }
        NavRow("Permissions", if (missing == 0) "All granted" else "$missing missing", onClick = { open(SettingsPage.Permissions) })
    }
}

// ---------------------------------------------------------------- Experiment

@Composable
private fun Experiment(vm: SettingsViewModel, onBack: () -> Unit) {
    val s by vm.experimentState.collectAsStateWithLifecycle()
    Frame("Experiment", onBack) {
        val st = s ?: return@Frame
        ExperimentBody(st, onStart = vm::startExperiment, onStop = vm::stopExperiment)
    }
}

/** The M0 Experiment page: status card, the four weeks, the pass rule, Start or Stop. */
@Composable
internal fun ExperimentBody(st: ExperimentState, onStart: () -> Unit, onStop: () -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    Column(verticalArrangement = Arrangement.spacedBy(AugurSpace.space2)) {
        Group {
            StatusPill(st.status, st.active)
            Text(st.title, style = Augur.type.title3, color = c.text)
            Text(st.explainer, style = Augur.type.footnote, color = c.textSecondary)
        }
        if (st.weeks.isNotEmpty()) {
            Overline("Results so far", Modifier.padding(top = AugurSpace.space2))
            Column {
                WeekLine(listOf("Week", "Arm", "From", "Unlock→app", "Search", "Top-4"), header = true)
                st.weeks.forEach { w ->
                    WeekLine(listOf(w.week, w.arm, w.from, w.unlock, w.search, w.top4), current = w.current, armB = w.arm == "B")
                }
            }
        }
        Text(st.note, style = Augur.type.footnote, color = c.textSecondary, modifier = Modifier.padding(vertical = AugurSpace.space1))
        if (st.canStart) ActionRow(AugurGlyphs.sparkle, "Start experiment", "Weeks 1 and 3 rank with L0 only, weeks 2 and 4 with the rungs that are on") {
            haptics.correction()
            onStart()
        }
        if (st.canStop) ActionRow(AugurGlyphs.x, "Stop experiment", "Results so far are kept") {
            haptics.correction()
            onStop()
        }
    }
}

/** The M0 `.pill.info` status: info-coloured while running or scheduled. */
@Composable
private fun StatusPill(text: String, active: Boolean) {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusFull)
    Row(
        Modifier.clip(shape).background(if (active) c.infoSoft else c.surface, shape).let { if (active) it else it.border(1.dp, c.lineStrong, shape) }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val fg = if (active) c.info else c.textSecondary
        Box(Modifier.size(6.dp).clip(CircleShape).background(fg))
        Text(text, style = Augur.type.caption, color = fg)
    }
}

/** One `.wk` row: Week 40 · Arm 40 · From 56 · Unlock→app flex · Search 56 · Top-4 52. */
@Composable
private fun WeekLine(cells: List<String>, header: Boolean = false, current: Boolean = false, armB: Boolean = false) {
    val c = Augur.colors
    val widths = listOf(40.dp, 40.dp, 56.dp, null, 56.dp, 52.dp)
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth().height(if (header) 32.dp else 44.dp)
            .let { if (current) it.clip(shape).background(c.accentSoft, shape) else it }
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        cells.forEachIndexed { i, t ->
            val m = widths[i]?.let { Modifier.width(it) } ?: Modifier.weight(1f)
            when {
                header -> Text(t.uppercase(), style = Augur.type.caption.copy(fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp), fontWeight = FontWeight(600)), color = c.textTertiary, modifier = m, maxLines = 1)
                i == 1 -> Box(m) {
                    val s = RoundedCornerShape(6.dp)
                    Box(
                        Modifier.size(24.dp).clip(s).background(if (armB) c.accent else Color.Transparent, s).let { if (armB) it else it.border(1.dp, c.lineStrong, s) },
                        contentAlignment = Alignment.Center,
                    ) { Text(t, style = Augur.type.caption.copy(fontWeight = FontWeight(600)), color = if (armB) c.onAccent else c.text) }
                }
                i >= 3 -> Text(t, style = Augur.type.footnote.copy(fontFamily = Augur.type.mono.fontFamily), color = c.text, modifier = m, maxLines = 1)
                else -> Text(t, style = Augur.type.footnote, color = c.text, modifier = m, maxLines = 1)
            }
        }
    }
    if (!current) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
}

/** The M0 `.xrow`: an outlined action row with an icon, title and hint. */
@Composable
internal fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, hint: String, onClick: () -> Unit) {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusMd)
    Row(
        Modifier.padding(top = AugurSpace.space1).fillMaxWidth().heightIn(min = 56.dp).clip(shape).border(1.dp, c.line, shape)
            .pressable(pressedScale = 0.99f, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Glyph(icon, 20.dp)
        Column {
            Text(title, style = Augur.type.bodyStrong, color = c.text)
            Text(hint, style = Augur.type.footnote, color = c.textSecondary)
        }
    }
}

// ---------------------------------------------------------------- Scorecard

@Composable
private fun Scorecard(vm: SettingsViewModel, onBack: () -> Unit) {
    val s by vm.scorecardState.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refresh() }
    Frame("Scorecard", onBack) {
        val st = s ?: return@Frame
        ScorecardBody(st)
    }
}

@Composable
internal fun ScorecardBody(st: ScorecardState) {
    val c = Augur.colors
    Column(verticalArrangement = Arrangement.spacedBy(AugurSpace.space2)) {
        Group {
            Text(st.headline, style = Augur.type.title3, color = c.text)
            Text(st.detail, style = Augur.type.footnote, color = c.textSecondary)
        }
        Row(Modifier.padding(top = AugurSpace.space2, start = 12.dp, end = 12.dp)) {
            Overline("Metric", Modifier.weight(1f))
            Overline("This week", Modifier.width(104.dp))
            Overline("Last week", Modifier.width(104.dp))
        }
        Group {
            st.rows.forEachIndexed { i, r ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.name, style = Augur.type.bodyStrong, color = c.text)
                        Text(r.hint, style = Augur.type.caption.copy(fontWeight = FontWeight(400)), color = c.textTertiary)
                    }
                    Text(r.thisWeek, style = Augur.type.footnote.copy(fontFamily = Augur.type.mono.fontFamily), color = c.text, modifier = Modifier.width(104.dp))
                    Text(r.lastWeek, style = Augur.type.footnote.copy(fontFamily = Augur.type.mono.fontFamily), color = c.textSecondary, modifier = Modifier.width(104.dp))
                }
            }
        }
        Overline("Corrections this week (${st.corrections.size})", Modifier.padding(top = AugurSpace.space2))
        if (st.corrections.isEmpty()) Info("None. Long-press a suggestion for Not now or Never here.")
        else Group {
            st.corrections.forEach { r ->
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(r.app, style = Augur.type.body, color = c.text, modifier = Modifier.weight(1f))
                    Text("${r.kind} · ${r.time}", style = Augur.type.footnote, color = c.textSecondary)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Intelligence

@Composable
private fun Intelligence(vm: SettingsViewModel, onBack: () -> Unit) {
    val s by vm.intelligence.collectAsStateWithLifecycle()
    val rebuilding by vm.rebuilding.collectAsStateWithLifecycle()
    Frame("Intelligence", onBack) {
        val st = s ?: return@Frame
        IntelligenceBody(st, rebuilding, onOverride = vm::setOverride, onTuning = vm::setTuning)
    }
}

/** The Intelligence page's content, from plain state (tested on its own). */
@Composable
internal fun IntelligenceBody(st: IntelligenceState, rebuilding: Boolean, onOverride: (com.muthukumar.augur.engine.Rung, Int) -> Unit, onTuning: (Tuning) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AugurSpace.space2)) {
        Info(st.header)
        st.rungs.forEach { RungCard(it) { v -> onOverride(it.rung, v) } }
        Group {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RungId("M")
                Text("Modes", style = Augur.type.bodyStrong, color = Augur.colors.text, modifier = Modifier.weight(1f))
                Pill(st.modesOn)
            }
            Text(st.modesDetail, style = Augur.type.footnote, color = Augur.colors.textSecondary)
            Text(st.modes, style = Augur.type.caption.copy(fontFamily = Augur.type.mono.fontFamily), color = Augur.colors.textSecondary)
        }
        Advanced(st.tuning, rebuilding, onTuning)
    }
}

@Composable
private fun RungId(text: String) {
    val c = Augur.colors
    Text(
        text,
        style = Augur.type.caption.copy(fontFamily = Augur.type.mono.fontFamily, fontWeight = FontWeight(600)),
        color = c.text,
        modifier = Modifier.clip(RoundedCornerShape(AugurRadius.radiusXs)).background(c.canvas).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** The on/off pill: filled with a dot when on, outlined when off. */
@Composable
internal fun Pill(on: Boolean, text: String = if (on) "On" else "Off") {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusFull)
    val bg by animateColorAsState(if (on) c.accent else c.surface, Augur.motion.slotCrossfade(), label = "pill")
    Row(
        Modifier.clip(shape).background(bg, shape).border(1.dp, if (on) c.accent else c.lineStrong, shape).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(if (on) c.onAccent else c.text))
        Text(text, style = Augur.type.caption, color = if (on) c.onAccent else c.text)
    }
}

@Composable
private fun RungCard(r: RungRow, onOverride: (Int) -> Unit) {
    val c = Augur.colors
    Group(Modifier.semantics { stateDescription = if (r.on) "On" else "Off" }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RungId(r.rung.name)
            Text(r.rung.title, style = Augur.type.bodyStrong, color = c.text, modifier = Modifier.weight(1f))
            Pill(r.on)
        }
        Text(r.reason, style = Augur.type.footnote, color = c.textSecondary)
        r.detail?.let { Text(it, style = Augur.type.caption.copy(fontWeight = FontWeight(400)), color = c.textTertiary) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.numbers, style = Augur.type.caption.copy(fontFamily = Augur.type.mono.fontFamily), color = c.textSecondary, modifier = Modifier.weight(1f))
            Segmented(listOf("Auto", "On", "Off"), r.override, enabled = !r.fixed, label = "${r.rung.name} override", onSelect = onOverride)
        }
    }
}

/** Auto · On · Off (M0 `.seg`). */
@Composable
internal fun Segmented(options: List<String>, selected: Int, enabled: Boolean, label: String, onSelect: (Int) -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    val shape = RoundedCornerShape(AugurRadius.radiusSm)
    Row(Modifier.clip(shape).border(1.dp, c.lineStrong, shape).padding(2.dp)) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            val bg by animateColorAsState(if (on) c.accent else c.surface, Augur.motion.slotCrossfade(), label = "seg")
            Box(
                Modifier
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(AugurRadius.radiusXs))
                    .background(bg)
                    .let { m -> if (enabled && !on) m.pressable { haptics.detent(); onSelect(i) } else m }
                    .padding(horizontal = 12.dp)
                    .semantics { role = Role.RadioButton; this.selected = on; contentDescription = "$label: $o" },
                contentAlignment = Alignment.Center,
            ) {
                Text(o, style = Augur.type.caption, color = if (on) c.onAccent else if (enabled) c.text else c.textTertiary)
            }
        }
    }
}

/** τ, stickiness margin and half-life, folded (M0 "Advanced"). */
@Composable
private fun Advanced(t: Tuning, rebuilding: Boolean, onChange: (Tuning) -> Unit) {
    val c = Augur.colors
    var open by rememberSaveable { mutableStateOf(false) }
    Group {
        Row(Modifier.fillMaxWidth().pressable(pressedScale = 1f) { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Advanced", style = Augur.type.bodyStrong, color = c.text)
                Text(
                    "τ %.2f · stickiness %.2f× · half-life %d d".format(t.tau, t.stickiness, t.halfLifeDays),
                    style = Augur.type.caption.copy(fontFamily = Augur.type.mono.fontFamily), color = c.textSecondary,
                )
            }
            Glyph(AugurGlyphs.chevD, 20.dp, modifier = Modifier.rotate(if (open) 180f else 0f))
        }
        AnimatedVisibility(open, enter = AugurTransitions.cardEnter(), exit = AugurTransitions.fadeExit()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
                Stepper("Confidence τ", "A slot shows an app only if p ≥ τ", "%.2f".format(t.tau),
                    onMinus = { onChange(t.copy(tau = ((t.tau - 0.01) * 100).roundToInt() / 100.0).coerceTau()) },
                    onPlus = { onChange(t.copy(tau = ((t.tau + 0.01) * 100).roundToInt() / 100.0).coerceTau()) })
                Stepper("Stickiness", "A new app takes a slot only above this × the old one's p", "%.2f×".format(t.stickiness),
                    onMinus = { onChange(t.copy(stickiness = ((t.stickiness - 0.05) * 100).roundToInt() / 100.0).coerceSticky()) },
                    onPlus = { onChange(t.copy(stickiness = ((t.stickiness + 0.05) * 100).roundToInt() / 100.0).coerceSticky()) })
                Stepper("Half-life", if (rebuilding) "Rebuilding counts…" else "How fast old opens fade (rebuilds the counts)", "${t.halfLifeDays} d",
                    enabled = !rebuilding,
                    onMinus = { onChange(t.copy(halfLifeDays = (t.halfLifeDays - 1).coerceIn(1, 60))) },
                    onPlus = { onChange(t.copy(halfLifeDays = (t.halfLifeDays + 1).coerceIn(1, 60))) })
            }
        }
    }
}

private fun Tuning.coerceTau() = copy(tau = tau.coerceIn(0.0, 0.5))
private fun Tuning.coerceSticky() = copy(stickiness = stickiness.coerceIn(1.0, 3.0))

@Composable
internal fun Stepper(title: String, hint: String, value: String, enabled: Boolean = true, onMinus: () -> Unit, onPlus: () -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Augur.type.footnote.copy(fontWeight = FontWeight(600)), color = c.text)
            Text(hint, style = Augur.type.caption.copy(fontWeight = FontWeight(400)), color = c.textTertiary)
        }
        StepButton("−", "Decrease $title", enabled) { haptics.detent(); onMinus() }
        Text(value, style = Augur.type.footnote.copy(fontFamily = Augur.type.mono.fontFamily), color = c.text, modifier = Modifier.width(56.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        StepButton("+", "Increase $title", enabled) { haptics.detent(); onPlus() }
    }
}

@Composable
internal fun StepButton(text: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = Augur.colors
    Box(
        Modifier.size(48.dp).let { if (enabled) it.pressable(onClick = onClick) else it }.semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(32.dp).clip(CircleShape).border(1.dp, c.lineStrong, CircleShape), contentAlignment = Alignment.Center) {
            Text(text, style = Augur.type.bodyStrong, color = if (enabled) c.text else c.textTertiary)
        }
    }
}

// ---------------------------------------------------------------- Places and modes

@Composable
private fun PlacesModes(vm: SettingsViewModel, onBack: () -> Unit, openMode: (Long) -> Unit) {
    val places by vm.places.collectAsStateWithLifecycle()
    val modes by vm.modes.collectAsStateWithLifecycle()
    val detection by vm.detection.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf<Place?>(null) }
    Frame("Places and modes", onBack) {
        Overline("Places", Modifier.padding(top = AugurSpace.space2))
        if (places.isEmpty()) Info("No places yet. A place is learned once you've been there on 2 separate days.")
        if (places.isNotEmpty()) Group {
            places.forEach { p ->
                val editing = renaming?.id == p.id
                if (editing) {
                    NameField(p.name.orEmpty(), "Name this place", onDone = { vm.renamePlace(p, it); renaming = null })
                } else {
                    ListRow(
                        title = p.name ?: "Place ${p.id}",
                        subtitle = (if (p.bssids.isNotEmpty()) "Wi-Fi" else "Location") + " · ${p.visitCount} visits",
                        trailing = { Glyph(AugurGlyphs.pencil, 18.dp) },
                        onClick = { renaming = p },
                    )
                }
            }
        }

        Overline("Modes", Modifier.padding(top = AugurSpace.space4))
        Info(detection)
        if (modes.isNotEmpty()) Group {
            modes.forEach { m ->
                ListRow(
                    title = m.mode.name,
                    subtitle = m.label + if (m.mode.confirmed) "" else " · proposed",
                    trailing = { Glyph(AugurGlyphs.chevR, 18.dp) },
                    onClick = { openMode(m.mode.id) },
                )
            }
        }
    }
}

@Composable
internal fun ListRow(title: String, subtitle: String, trailing: @Composable RowScope.() -> Unit = {}, onClick: () -> Unit) {
    val c = Augur.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(AugurRadius.radiusSm)).pressable(pressedScale = 0.99f, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Augur.type.bodyStrong, color = c.text)
            Text(subtitle, style = Augur.type.footnote, color = c.textSecondary)
        }
        trailing()
    }
}

@Composable
private fun NameField(initial: String, placeholder: String, onDone: (String) -> Unit) {
    val c = Augur.colors
    var text by remember { mutableStateOf(initial) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(AugurRadius.radiusSm)).border(1.dp, c.lineStrong, RoundedCornerShape(AugurRadius.radiusSm))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (text.isEmpty()) Text(placeholder, style = Augur.type.body, color = c.textTertiary)
            BasicTextField(
                value = text,
                onValueChange = { text = it.take(32) },
                singleLine = true,
                textStyle = Augur.type.body.copy(color = c.text),
                cursorBrush = SolidColor(c.text),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone(text) }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        CardButton("Save", primary = true) { onDone(text) }
    }
}

// ---------------------------------------------------------------- one mode

@Composable
private fun ModeDetail(vm: SettingsViewModel, id: Long, onBack: () -> Unit) {
    val modes by vm.modes.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val widgets by vm.widgets.collectAsStateWithLifecycle()
    val row = modes.firstOrNull { it.mode.id == id }
    val haptics = rememberAugurHaptics()
    var pickingDock by remember { mutableStateOf(false) }
    Frame(row?.mode?.name ?: "Mode", onBack) {
        val m = row?.mode ?: return@Frame
        Info(row.label + if (m.confirmed) "" else " · proposed by the weekly routine check")
        if (!m.confirmed) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardButton("Save as a mode", primary = true) { haptics.correction(); vm.confirm(m) }
            }
        }
        Overline("Name", Modifier.padding(top = AugurSpace.space2))
        NameField(m.name, "Mode name", onDone = { vm.rename(m, it) })

        Overline("Dock", Modifier.padding(top = AugurSpace.space4))
        val byPkg = apps.associateBy { it.pkg }
        Group {
            if (m.dockPkgs.isEmpty()) {
                Text("Uses your main dock", style = Augur.type.footnote, color = Augur.colors.textSecondary)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    m.dockPkgs.mapNotNull { byPkg[it] }.forEach { a -> AppIcon(a.key, 40.dp, a.label) { vm.icon(a, it) } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardButton(if (m.dockPkgs.isEmpty()) "Set a dock for this mode" else "Edit", primary = false) { pickingDock = !pickingDock }
                if (m.dockPkgs.isNotEmpty()) CardButton("Use main dock", primary = false) { vm.setDock(m, emptyList()) }
            }
            AnimatedVisibility(pickingDock, enter = AugurTransitions.cardEnter(), exit = AugurTransitions.fadeExit()) {
                DockPicker(apps, m.dockPkgs, vm) { vm.setDock(m, it) }
            }
        }

        Overline("Widget", Modifier.padding(top = AugurSpace.space4))
        Group {
            Choice("Ranked (no default)", m.widgetId == null) { vm.setWidget(m, null) }
            widgets.forEach { w -> Choice(w.label, m.widgetId == w.id) { vm.setWidget(m, w.id) } }
            if (widgets.isEmpty()) Text("Add widgets to the home stack first.", style = Augur.type.footnote, color = Augur.colors.textSecondary)
        }

        Spacer(Modifier.height(AugurSpace.space4))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).pressable(pressedScale = 0.99f) { haptics.correction(); vm.delete(m); onBack() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Glyph(AugurGlyphs.trash, 20.dp, Augur.colors.danger)
            Column {
                Text("Delete mode", style = Augur.type.bodyStrong, color = Augur.colors.danger)
                Text("It won't be proposed again.", style = Augur.type.footnote, color = Augur.colors.textSecondary)
            }
        }
    }
}

@Composable
internal fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = Augur.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(pressedScale = 0.99f, onClick = onClick)
            .semantics { role = Role.RadioButton; this.selected = selected },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(20.dp).clip(CircleShape).border(1.5.dp, if (selected) c.accent else c.lineStrong, CircleShape), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(c.accent))
        }
        Text(label, style = Augur.type.body, color = c.text)
    }
}

/** Up to 5 apps for the mode's dock, in the order picked. */
@Composable
private fun DockPicker(apps: List<AppEntry>, chosen: List<String>, vm: SettingsViewModel, onChange: (List<String>) -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    Column(Modifier.padding(top = 8.dp).heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
        Text("${chosen.size} of 5", style = Augur.type.caption, color = c.textTertiary)
        apps.distinctBy { it.pkg }.sortedBy { it.label.lowercase() }.forEach { a ->
            val on = a.pkg in chosen
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(pressedScale = 0.99f) {
                    when {
                        on -> { haptics.toggleOff(); onChange(chosen - a.pkg) }
                        chosen.size < 5 -> { haptics.toggleOn(); onChange(chosen + a.pkg) }
                        else -> haptics.reject()
                    }
                }.semantics { stateDescription = if (on) "In the dock" else "Not in the dock" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppIcon(a.key, 32.dp, null) { vm.icon(a, it) }
                Text(a.label, style = Augur.type.body, color = c.text, modifier = Modifier.weight(1f))
                Toggle(on)
            }
        }
    }
}
