package com.muthukumar.augur.feature.settings

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.AugurNotificationListener
import com.muthukumar.augur.core.context.LogRetention
import com.muthukumar.augur.core.context.Permissions
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.data.IconSize
import com.muthukumar.augur.core.data.SearchPosition
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSheet
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.AugurTransitions
import com.muthukumar.augur.core.design.CardButton
import com.muthukumar.augur.core.design.Glyph
import com.muthukumar.augur.core.design.Overline
import com.muthukumar.augur.core.design.Toggle
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics

/** Intents between Settings and home. */
object SettingsLinks {
    const val EXTRA_OPEN = "augur.open"
    const val OPEN_WIDGET_PICKER = "widget_picker"
    const val OPEN_EDIT_HOME = "edit_home"
}

// ---------------------------------------------------------------- Home

@Composable
internal fun HomeGroup(vm: SettingsViewModel, onBack: () -> Unit, onWallpaper: () -> Unit) {
    val dock by vm.dock.collectAsStateWithLifecycle()
    val widgets by vm.widgets.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptics = rememberAugurHaptics()
    val layout by vm.layout.collectAsStateWithLifecycle()
    val locked by vm.rowSizeLocked.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<Int?>(null) }
    val tiles by vm.tiles.collectAsStateWithLifecycle()
    val moments by vm.moments.collectAsStateWithLifecycle()
    var capturing by remember { mutableStateOf(false) }
    val targets = remember(capturing) { if (capturing) vm.captureTargets() else emptyList() }
    val captureLabel = remember(tiles.capturePkg) { tiles.capturePkg.ifEmpty { null }?.let { p -> apps.firstOrNull { it.pkg == p }?.label ?: p } }
    fun openHome(what: String) = context.startActivity(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(SettingsLinks.EXTRA_OPEN, what),
    )
    Frame("Home", onBack) {
        ActionRow(AugurGlyphs.pencil, "Edit home", "Move, hide and resize each part, with a live preview") { openHome(SettingsLinks.OPEN_EDIT_HOME) }
        ActionRow(AugurGlyphs.image, "Wallpaper", "Your rhythm, a photo, or the system picker; home text over it") { onWallpaper() }

        Overline("Layout", Modifier.padding(top = AugurSpace.space4))
        Group {
            LayoutLine("Search bar") {
                val opts = listOf(SearchPosition.TOP, SearchPosition.BOTTOM, SearchPosition.HIDDEN)
                Segmented(listOf("Top", "Bottom", "Hidden"), opts.indexOf(layout.search), enabled = true, label = "Search bar") { i -> vm.setLayout { it.copy(search = opts[i]) } }
            }
            Divider()
            LayoutLine("Widgets") {
                Segmented(listOf("Show", "Hide"), if (layout.widgetsHidden) 1 else 0, enabled = true, label = "Widgets") { i -> vm.setLayout { it.copy(widgetsHidden = i == 1) } }
            }
            Divider()
            LayoutLine("Icon size") {
                Segmented(IconSize.entries.map { it.label }, layout.iconSize.ordinal, enabled = true, label = "Icon size") { i -> vm.setLayout { it.copy(iconSize = IconSize.entries[i]) } }
            }
        }

        Overline("Prediction row", Modifier.padding(top = AugurSpace.space4))
        Group {
            Stepper(
                "Slots", if (locked) "Fixed while the experiment runs, so its weeks compare" else if (layout.rowSlots == 0) "Off: no suggestions on home" else "Swipe the row for the next ${layout.rowSlots}",
                if (layout.rowSlots == 0) "Off" else "${layout.rowSlots}", enabled = !locked,
                onMinus = { vm.setLayout { it.copy(rowSlots = (it.rowSlots - 1).coerceAtLeast(0)) } },
                onPlus = { vm.setLayout { it.copy(rowSlots = (it.rowSlots + 1).coerceAtMost(HomeLayout.MAX_ROW)) } },
            )
            Divider()
            LayoutLine("Lines") {
                Segmented(listOf("1", "2"), layout.rowLines - 1, enabled = layout.rowSlots >= 2, label = "Row lines") { i -> vm.setLayout { it.copy(rowLines = i + 1) } }
            }
            Divider()
            SwitchLine("Labels", layout.rowLabels) { on -> vm.setLayout { it.copy(rowLabels = on) } }
        }

        Overline("Dock", Modifier.padding(top = AugurSpace.space4))
        Info("The dock never changes on its own. A mode can swap in its own dock under Places and modes.")
        Group {
            Stepper(
                "Slots", if (layout.dockSlots == 0) "Off" else "Apps one tap away", if (layout.dockSlots == 0) "Off" else "${layout.dockSlots}",
                onMinus = { vm.setLayout { it.copy(dockSlots = (it.dockSlots - 1).coerceAtLeast(0)) } },
                onPlus = { vm.setLayout { it.copy(dockSlots = (it.dockSlots + 1).coerceAtMost(HomeLayout.MAX_DOCK)) } },
            )
            Divider()
            SwitchLine("Labels", layout.dockLabels) { on -> vm.setLayout { it.copy(dockLabels = on) } }
        }
        if (dock.isNotEmpty()) Group(Modifier.padding(top = AugurSpace.space2)) {
            dock.forEachIndexed { slot, app ->
                if (slot > 0) Divider()
                OrderedRow(
                    leading = {
                        if (app != null) AppIcon(app.key, 32.dp, null) { vm.icon(app, it) }
                        else Box(Modifier.size(32.dp).clip(CircleShape).border(1.dp, Augur.colors.lineStrong, CircleShape))
                    },
                    title = app?.label ?: "Empty",
                    subtitle = "Slot ${slot + 1}",
                    dim = app == null,
                    canUp = slot > 0, canDown = slot < dock.lastIndex,
                    onUp = { haptics.detent(); vm.moveDock(slot, slot - 1) },
                    onDown = { haptics.detent(); vm.moveDock(slot, slot + 1) },
                    onRemove = app?.let { { haptics.toggleOff(); vm.setDockSlot(slot, null) } },
                    onClick = { picking = slot },
                )
            }
        }

        Overline("Moments", Modifier.padding(top = AugurSpace.space4))
        Info(
            if (moments.experimentLocked) "Slots that keep their place stays off while an experiment is scheduled or running."
            else "Slots that keep their place puts each app in its usual slot. Run an experiment with it on to see if it helps.",
        )
        Group {
            SwitchLine("Clipboard chip", moments.clipChip) { vm.setClipChip(it) }
            Divider()
            SwitchLine("Ongoing pill", moments.ongoingPill) { vm.setOngoingPill(it) }
            Divider()
            SwitchLine("Slots that keep their place", moments.stickySlots) { vm.setStickySlots(it) }
        }

        Overline("Actions", Modifier.padding(top = AugurSpace.space4))
        Info(vm.stripStatus(tiles))
        Group {
            SwitchLine("Suggested actions", !tiles.stripOff) { vm.setStrip(it) }
            Divider()
            SwitchLine("Double-tap to lock", !tiles.doubleTapOff) { vm.setDoubleTap(it) }
            Divider()
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).pressable(pressedScale = 0.99f) { capturing = true }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Capture sends to", style = Augur.type.bodyStrong, color = Augur.colors.text)
                    Text(captureLabel ?: "Ask the first time", style = Augur.type.footnote, color = Augur.colors.textSecondary)
                }
                Glyph(AugurGlyphs.chevR, 18.dp)
            }
        }
        if (tiles.hiddenCount > 0) Group(Modifier.padding(top = AugurSpace.space2)) {
            tiles.hiddenList.forEachIndexed { i, id ->
                if (i > 0) Divider()
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(com.muthukumar.augur.core.context.Tile.of(id)?.label ?: id, style = Augur.type.bodyStrong, color = Augur.colors.text)
                        Text("Never suggested", style = Augur.type.footnote, color = Augur.colors.textSecondary)
                    }
                    CardButton("Show again", primary = false) { haptics.toggleOn(); vm.showTile(id) }
                }
            }
        }

        Overline("Widgets", Modifier.padding(top = AugurSpace.space4))
        if (widgets.isEmpty()) Info("No widgets yet. Place several on the home grid, resize them, or stack them; a stack shows the one you need most.")
        else Group {
            widgets.forEachIndexed { i, w ->
                if (i > 0) Divider()
                OrderedRow(
                    leading = { Glyph(AugurGlyphs.bars, 20.dp) },
                    title = w.label,
                    subtitle = if (i == 0) "First in its stack when nothing is ranked" else "Position ${i + 1} in its stack",
                    canUp = i > 0, canDown = i < widgets.lastIndex,
                    onUp = { haptics.detent(); vm.moveWidget(w.id, -1) },
                    onDown = { haptics.detent(); vm.moveWidget(w.id, +1) },
                    onRemove = { haptics.correction(); vm.removeWidget(w.id) },
                    onClick = null,
                )
            }
        }
        ActionRow(AugurGlyphs.plus, "Add a widget", "Opens the widget picker on home") { openHome(SettingsLinks.OPEN_WIDGET_PICKER) }
        ActionRow(AugurGlyphs.pencil, "Move and resize widgets", "Opens Edit home") { openHome(SettingsLinks.OPEN_EDIT_HOME) }
    }
    if (capturing) {
        com.muthukumar.augur.core.design.AugurSheet(onDismiss = { capturing = false }) {
            Overline("Capture sends to")
            androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 460.dp)) {
                item { com.muthukumar.augur.core.design.SheetRow(AugurGlyphs.x, "Ask the first time", onClick = { vm.setCapture(null); capturing = false }) }
                items(targets.size) { i ->
                    val t = targets[i]
                    com.muthukumar.augur.core.design.SheetRow(AugurGlyphs.pencil, t.label, onClick = { haptics.toggleOn(); vm.setCapture(t.pkg); capturing = false }) {
                        if (t.pkg == tiles.capturePkg) Glyph(AugurGlyphs.check, 18.dp, Augur.colors.accent)
                    }
                }
            }
        }
    }
    picking?.let { slot ->
        AppPicker(
            title = "Dock slot ${slot + 1}",
            apps = apps,
            current = dock.getOrNull(slot)?.pkg,
            icon = vm::icon,
            onPick = { haptics.toggleOn(); vm.setDockSlot(slot, it); picking = null },
            onDismiss = { picking = null },
        )
    }
}

@Composable
internal fun LayoutLine(label: String, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Augur.type.bodyStrong, color = Augur.colors.text, modifier = Modifier.weight(1f))
        control()
    }
}

@Composable
internal fun SwitchLine(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = rememberAugurHaptics()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).pressable(pressedScale = 0.99f) { if (on) haptics.toggleOff() else haptics.toggleOn(); onChange(!on) }
            .semantics { stateDescription = if (on) "On" else "Off" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Augur.type.bodyStrong, color = Augur.colors.text, modifier = Modifier.weight(1f))
        Toggle(on)
    }
}

@Composable
internal fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(Augur.colors.line))

/** A row with move up / move down / remove buttons. */
@Composable
private fun OrderedRow(
    leading: @Composable () -> Unit,
    title: String,
    subtitle: String,
    dim: Boolean = false,
    canUp: Boolean,
    canDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: (() -> Unit)?,
    onClick: (() -> Unit)?,
) {
    val c = Augur.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(AugurRadius.radiusSm))
                .let { m -> onClick?.let { m.pressable(pressedScale = 0.99f, onClick = it) } ?: m },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            leading()
            Column(Modifier.weight(1f)) {
                Text(title, style = Augur.type.bodyStrong, color = if (dim) c.textTertiary else c.text, maxLines = 1)
                Text(subtitle, style = Augur.type.footnote, color = c.textSecondary, maxLines = 1)
            }
        }
        IconButton(AugurGlyphs.chevD, "Move $title up", canUp, Modifier.rotate(180f), onUp)
        IconButton(AugurGlyphs.chevD, "Move $title down", canDown, Modifier, onDown)
        if (onRemove != null) IconButton(AugurGlyphs.x, "Remove $title", true, Modifier, onRemove)
        else Spacer(Modifier.width(40.dp))
    }
}

@Composable
private fun IconButton(icon: ImageVector, label: String, enabled: Boolean, glyphModifier: Modifier, onClick: () -> Unit) {
    val c = Augur.colors
    Box(
        Modifier.size(40.dp, 48.dp).clip(CircleShape).let { if (enabled) it.pressable(onClick = onClick) else it }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, 18.dp, if (enabled) c.textSecondary else c.textDisabled, modifier = glyphModifier) }
}

/** Pick one app (A–Z) for a dock slot. */
@Composable
private fun AppPicker(
    title: String,
    apps: List<AppEntry>,
    current: String?,
    icon: suspend (AppEntry, Int) -> android.graphics.Bitmap?,
    onPick: (AppEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Augur.colors
    val sorted = remember(apps) { apps.distinctBy { it.pkg }.sortedBy { it.label.lowercase() } }
    AugurSheet(onDismiss = onDismiss) {
        Text(title, style = Augur.type.title2, color = c.text, modifier = Modifier.padding(bottom = AugurSpace.space2))
        LazyColumn(Modifier.heightIn(max = 520.dp)) {
            items(sorted, key = { it.pkg }) { a ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(AugurRadius.radiusSm)).pressable(pressedScale = 0.99f) { onPick(a) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppIcon(a.key, 32.dp, null) { icon(a, it) }
                    Text(a.label, style = Augur.type.body, color = c.text, modifier = Modifier.weight(1f))
                    if (a.pkg == current) Glyph(AugurGlyphs.check, 18.dp, c.accent)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Focus

@Composable
internal fun FocusGroup(vm: SettingsViewModel, onBack: () -> Unit) {
    val days by vm.focusDays.collectAsStateWithLifecycle()
    val tagged by vm.tagged.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val haptics = rememberAugurHaptics()
    var open by rememberSaveable { mutableStateOf(-1) }
    // Tagged apps first, then A–Z. Sorted once per visit so a toggled row doesn't jump away.
    val order = remember(apps) { apps.distinctBy { it.pkg }.sortedWith(compareBy<AppEntry> { it.pkg !in tagged }.thenBy { it.label.lowercase() }) }
    Frame("Focus", onBack) {
        Info("Tagged apps are never suggested during focus hours and need a search to open.")
        Overline("Focus hours", Modifier.padding(top = AugurSpace.space2))
        Group {
            days.forEach { d ->
                if (d.day > 0) Divider()
                FocusDayLine(d, expanded = open == d.day, onClick = { open = if (open == d.day) -1 else d.day }) { vm.setFocusDay(it) }
            }
        }
        Overline("Tagged apps (${tagged.size})", Modifier.padding(top = AugurSpace.space4))
        Group {
            order.forEach { a ->
                val on = a.pkg in tagged
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(pressedScale = 0.99f) {
                        if (on) haptics.toggleOff() else haptics.toggleOn()
                        vm.setTagged(a, !on)
                    }.semantics { stateDescription = if (on) "Tagged" else "Not tagged" },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppIcon(a.key, 32.dp, null) { vm.icon(a, it) }
                    Text(a.label, style = Augur.type.body, color = Augur.colors.text, modifier = Modifier.weight(1f))
                    Toggle(on)
                }
            }
        }
    }
}

@Composable
private fun FocusDayLine(d: FocusDayRow, expanded: Boolean, onClick: () -> Unit, onChange: (FocusDayRow) -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    val name = FocusDayRow.DAYS[d.day]
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(pressedScale = 0.99f, onClick = onClick)
                .semantics { contentDescription = "$name, ${d.window}" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, style = Augur.type.bodyStrong, color = c.text, modifier = Modifier.width(56.dp))
            Text(d.window, style = Augur.type.mono, color = if (d.enabled) c.text else c.textTertiary, modifier = Modifier.weight(1f))
            Glyph(AugurGlyphs.chevD, 16.dp, modifier = Modifier.rotate(if (expanded) 180f else -90f))
        }
        AnimatedVisibility(expanded, enter = AugurTransitions.cardEnter(), exit = AugurTransitions.fadeExit()) {
            Column(Modifier.padding(bottom = 8.dp)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(pressedScale = 1f) {
                        if (d.enabled) haptics.toggleOff() else haptics.toggleOn()
                        onChange(d.copy(enabled = !d.enabled))
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Focus on $name", style = Augur.type.body, color = c.text, modifier = Modifier.weight(1f))
                    Toggle(d.enabled)
                }
                if (d.enabled) {
                    TimeStepper("Starts", d.startMin, onChange = { onChange(d.copy(startMin = it.coerceAtMost(d.endMin - 30))) })
                    TimeStepper("Ends", d.endMin, onChange = { onChange(d.copy(endMin = it.coerceAtLeast(d.startMin + 30))) })
                }
            }
        }
    }
}

@Composable
private fun TimeStepper(label: String, minutes: Int, onChange: (Int) -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Augur.type.body, color = c.textSecondary, modifier = Modifier.weight(1f))
        StepButton("−", "$label earlier", minutes > 0) { haptics.detent(); onChange((minutes - 30).coerceAtLeast(0)) }
        Text(
            "%02d:%02d".format(minutes / 60, minutes % 60),
            style = Augur.type.mono.copy(fontWeight = FontWeight(600)), color = c.text,
            modifier = Modifier.width(64.dp), textAlign = TextAlign.Center,
        )
        StepButton("+", "$label later", minutes < 24 * 60) { haptics.detent(); onChange((minutes + 30).coerceAtMost(24 * 60)) }
    }
}

// ---------------------------------------------------------------- Data

@Composable
internal fun DataGroup(vm: SettingsViewModel, onBack: () -> Unit) {
    val s by vm.data.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptics = rememberAugurHaptics()
    var retentionOpen by rememberSaveable { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.refreshData() }
    Frame("Data", onBack) {
        Info(s.summary)
        Group {
            DataRow(AugurGlyphs.share, "Export database", "Sends a decrypted copy through the share sheet. Anyone with the file can read your history.") {
                vm.export { share(context, it) }
            }
            Divider()
            DataRow(AugurGlyphs.clock, "Event-log retention", retentionLabel(s.retentionDays), chevron = if (retentionOpen) 180f else 0f, chevronGlyph = AugurGlyphs.chevD) {
                retentionOpen = !retentionOpen
            }
            AnimatedVisibility(retentionOpen, enter = AugurTransitions.cardEnter(), exit = AugurTransitions.fadeExit()) {
                Column(Modifier.padding(start = 34.dp)) {
                    (listOf(0) + LogRetention.OPTIONS).forEach { days ->
                        Choice(retentionLabel(days), s.retentionDays == days) {
                            if (s.retentionDays != days) { haptics.detent(); vm.setRetention(days) }
                        }
                    }
                    Text(
                        "Older usage events, launches, corrections, notifications and place fixes are deleted daily. What Augur learned from them stays.",
                        style = Augur.type.caption.copy(fontWeight = FontWeight(400)), color = Augur.colors.textTertiary,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
        }
        Group {
            DataRow(AugurGlyphs.trash, "Erase all learning", "Deletes everything Augur has learned. This can’t be undone.", danger = true, chevron = null) {
                haptics.reject()
                confirming = true
            }
        }
        s.busy?.let { Info(it) }
    }
    if (confirming) {
        AugurSheet(onDismiss = { confirming = false }) {
            val c = Augur.colors
            Text("Erase all learning?", style = Augur.type.title2, color = c.text)
            Text(
                "Deletes the event log, counts, places, modes, replay results and the L4 model. Your dock, focus settings and widgets stay. Predictions start again from nothing.",
                style = Augur.type.footnote, color = c.textSecondary, modifier = Modifier.padding(vertical = AugurSpace.space2),
            )
            Row(Modifier.fillMaxWidth().padding(top = AugurSpace.space2), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                CardButton("Cancel", primary = false) { confirming = false }
                DangerButton("Erase") {
                    haptics.correction()
                    confirming = false
                    vm.eraseAll()
                }
            }
        }
    }
}

internal fun retentionLabel(days: Int) = when (days) {
    0 -> "Keep forever"
    365 -> "1 year"
    180 -> "6 months"
    else -> "$days days"
}

@Composable
private fun DataRow(
    icon: ImageVector,
    title: String,
    hint: String,
    danger: Boolean = false,
    chevron: Float? = 0f,
    chevronGlyph: ImageVector = AugurGlyphs.chevR,
    onClick: () -> Unit,
) {
    val c = Augur.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(AugurRadius.radiusSm)).pressable(pressedScale = 0.99f, onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Glyph(icon, 20.dp, if (danger) c.danger else c.textSecondary)
        Column(Modifier.weight(1f)) {
            Text(title, style = Augur.type.bodyStrong, color = if (danger) c.danger else c.text)
            Text(hint, style = Augur.type.footnote, color = c.textSecondary)
        }
        if (chevron != null) Glyph(chevronGlyph, 18.dp, modifier = Modifier.rotate(chevron))
    }
}

@Composable
private fun DangerButton(text: String, onClick: () -> Unit) {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusSm)
    Box(
        Modifier.heightIn(min = 40.dp).clip(shape).background(c.danger, shape).pressable(onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Augur.type.bodyStrong, color = c.onAccent) }
}

private fun share(context: Context, file: java.io.File) {
    val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.export", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/vnd.sqlite3")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Export augur.db"))
}

// ---------------------------------------------------------------- Permissions

@Composable
internal fun PermissionsGroup(vm: SettingsViewModel, onBack: () -> Unit) {
    val rows by vm.permissions.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshPermissions() }
    fun appDetails() = context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:${context.packageName}")))
    val runtime = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        vm.refreshPermissions()
        // Denied twice: Android stops asking, so the app's own settings page is the way.
        if (r.values.any { !it }) appDetails()
    }
    val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.refreshPermissions() }
    Frame("Permissions", onBack) {
        val missing = rows.count { !it.granted }
        Info(if (missing == 0) "Everything Augur uses is granted." else "$missing missing. Tap Fix to open the right screen.")
        Group {
            rows.forEachIndexed { i, r ->
                if (i > 0) Divider()
                PermissionLine(r) {
                    when (r.key) {
                        PERM_USAGE -> context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(Uri.parse("package:${context.packageName}")))
                        PERM_ACTIVITY, PERM_LOCATION -> runtime.launch(Permissions.RUNTIME)
                        PERM_NOTIFICATIONS -> context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                ComponentName(context, AugurNotificationListener::class.java).flattenToString(),
                            ),
                        )
                        PERM_HOME -> role.launch(context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME))
                        PERM_LOCK -> context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        PERM_DND -> context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                        PERM_WRITE_SETTINGS -> context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).setData(Uri.parse("package:${context.packageName}")))
                        PERM_CALENDAR -> runtime.launch(arrayOf(android.Manifest.permission.READ_CALENDAR))
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionLine(r: PermissionRow, onFix: () -> Unit) {
    val c = Augur.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 6.dp)
            .semantics { stateDescription = if (r.granted) "Granted" else "Missing" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (r.granted) c.accent else c.danger))
        Column(Modifier.weight(1f)) {
            Text(r.title + if (r.required) "" else " · optional", style = Augur.type.bodyStrong, color = c.text)
            Text(r.disables, style = Augur.type.footnote, color = c.textSecondary)
        }
        if (r.granted) Text("Granted", style = Augur.type.caption, color = c.textSecondary)
        else CardButton("Fix", primary = true, onClick = onFix)
    }
}
