package com.muthukumar.augur.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.data.IconSize
import com.muthukumar.augur.core.data.SearchPosition
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.CardButton
import com.muthukumar.augur.core.design.Glyph
import com.muthukumar.augur.core.design.Toggle
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics
import kotlinx.coroutines.launch

/** What edit mode's controls change: the draft layout and the selection (HomeViewModel). */
interface EditControls {
    fun editLayout(f: (HomeLayout) -> HomeLayout)
    fun select(z: HomeZone?)
    fun cancelEdit()
    fun saveEdit()
}

/** Space between zones in edit mode: room for each zone's tab. */
internal val EDIT_GAP = 30.dp

/**
 * Drag-to-reorder for home's zones (edit mode). The dragged zone follows the finger; when it passes
 * half of a neighbour, the two swap in the draft (one detent) and the offset is corrected by the
 * neighbour's height, so the zone stays under the finger. Release settles it with the drag spring.
 */
class ZoneReorder internal constructor(private val vm: EditControls, private val gapPx: Float, private val onSwap: () -> Unit) {
    var zones: List<HomeZone> = emptyList()
    var dragging by mutableStateOf<HomeZone?>(null)
        private set
    val offset = Animatable(0f)
    internal val heights = HashMap<HomeZone, Float>()

    fun start(z: HomeZone) {
        dragging = z
        vm.select(z)
    }

    suspend fun drag(dy: Float) {
        val z = dragging ?: return
        var o = offset.value + dy
        val i = zones.indexOf(z)
        if (o < 0 && i > 0) {
            val a = zones[i - 1]
            val h = (heights[a] ?: 0f) + gapPx
            if (-o > h / 2) { vm.editLayout { it.movedNextTo(z, a, after = false) }; o += h; onSwap() }
        } else if (o > 0 && i in 0 until zones.lastIndex) {
            val b = zones[i + 1]
            val h = (heights[b] ?: 0f) + gapPx
            if (o > h / 2) { vm.editLayout { it.movedNextTo(z, b, after = true) }; o -= h; onSwap() }
        }
        offset.snapTo(o)
    }

    suspend fun end(spring: androidx.compose.animation.core.AnimationSpec<Float>) {
        offset.animateTo(0f, spring)
        dragging = null
    }
}

@Composable
internal fun rememberZoneReorder(vm: EditControls, zones: List<HomeZone>): ZoneReorder {
    val haptics = rememberAugurHaptics()
    val gap = with(LocalDensity.current) { EDIT_GAP.toPx() }
    val r = remember(vm) { ZoneReorder(vm, gap) { haptics.detent() } }
    r.zones = zones
    return r
}

/**
 * A zone in edit mode: dashed outline (solid accent when selected), a tab above it with the grip
 * and the zone's name. Tap selects; drag the tab, or hold and drag the zone, to move it. The
 * content underneath doesn't take touches, except where [passThrough] (the selected dock, whose
 * icons reorder by drag).
 */
@Composable
internal fun EditFrame(
    zone: HomeZone,
    selected: Boolean,
    passThrough: Boolean,
    reorder: ZoneReorder,
    modifier: Modifier,
    onSelect: () -> Unit,
    content: @Composable () -> Unit,
) {
    val c = Augur.colors
    val scope = rememberCoroutineScope()
    val haptics = rememberAugurHaptics()
    val spring = Augur.motion.drag<Float>()
    val isDragged = reorder.dragging == zone
    val dragModifier = Modifier.pointerInput(zone) {
        detectDragGestures(
            onDragStart = { haptics.longPress(); reorder.start(zone) },
            onDrag = { change, d -> change.consume(); scope.launch { reorder.drag(d.y) } },
            onDragEnd = { scope.launch { reorder.end(spring) } },
            onDragCancel = { scope.launch { reorder.end(spring) } },
        )
    }
    Box(
        modifier
            .zIndex(if (isDragged) 2f else 0f)
            .graphicsLayer {
                translationY = if (isDragged) reorder.offset.value else 0f
                val s = if (isDragged) 1.02f else 1f
                scaleX = s; scaleY = s
            }
            .fillMaxWidth()
            .testTag("edit:${zone.name}"),
    ) {
        Box(Modifier.fillMaxWidth().onSizeChanged { reorder.heights[zone] = it.height.toFloat() }) {
            content()
            // The outline sits just outside the zone's own shape (inside the gutter).
            Box(
                Modifier
                    .matchParentSize()
                    .padding(horizontal = AugurSize.gutter - 6.dp)
                    .offset(y = 0.dp)
                    .drawBehind {
                        val r = CornerRadius(AugurRadius.radiusXl.toPx() + 4.dp.toPx())
                        if (selected) {
                            drawRoundRect(c.accent, cornerRadius = r, style = Stroke(2.dp.toPx()))
                        } else {
                            drawRoundRect(
                                c.homeText.copy(alpha = 0.55f), cornerRadius = r,
                                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
                            )
                        }
                    }
                    .let { m ->
                        if (passThrough) m
                        else m.pointerInput(zone) { detectTapGestures(onTap = { onSelect() }) }
                            .pointerInput(zone, "hold") {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { haptics.longPress(); reorder.start(zone) },
                                    onDrag = { change, d -> change.consume(); scope.launch { reorder.drag(d.y) } },
                                    onDragEnd = { scope.launch { reorder.end(spring) } },
                                    onDragCancel = { scope.launch { reorder.end(spring) } },
                                )
                            }
                    }
                    .semantics {
                        contentDescription = "${zone.title}. Tap to change it, drag to move it."
                        this.selected = selected
                        onClick { onSelect(); true }
                    },
            )
        }
        // The tab: grip + name, above the zone's top-left corner.
        Row(
            Modifier
                .padding(start = AugurSize.gutter)
                .offset(y = -(EDIT_GAP - 4.dp))
                .height(24.dp)
                .clip(RoundedCornerShape(AugurRadius.radiusFull))
                .background(if (selected) c.accent else c.raised)
                .then(dragModifier)
                .pressable(pressedScale = 0.96f, onClick = onSelect)
                .padding(start = 6.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Glyph(AugurGlyphs.grip, 14.dp, if (selected) c.onAccent else c.textSecondary)
            Text(zone.title, style = Augur.type.caption, color = if (selected) c.onAccent else c.text)
        }
    }
}

/** Cards show one at a time; in edit mode their place shows even when there is none. */
@Composable
internal fun EditCardPlaceholder() {
    val c = Augur.colors
    Box(
        Modifier
            .padding(horizontal = AugurSize.gutter)
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(AugurRadius.radiusMd))
            .background(c.homeText.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        Text("Warnings and suggestions show here", style = Augur.type.caption, color = Augur.colors.homeTextSecondary)
    }
}

/**
 * The top of the screen in edit mode: Cancel · Edit home · Done, then the options for the
 * selected zone (or, with none selected, icon size and the hidden zones to bring back).
 */
@Composable
internal fun EditPanel(
    vm: EditControls,
    edit: EditState,
    layout: HomeLayout,
    modifier: Modifier,
    onAddWidget: () -> Unit,
    widget: WidgetGroup? = null,
    onRemoveWidget: (Int) -> Unit = {},
    onUnstack: (Int) -> Unit = {},
) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    // With the widget grid selected the panel sits at the bottom, over the row and dock, so the grid stays in view.
    val atBottom = edit.selected == HomeZone.WIDGETS
    Column(
        modifier
            .windowInsetsPadding(if (atBottom) WindowInsets.navigationBars else WindowInsets.statusBars)
            .padding(horizontal = AugurSpace.space3, vertical = AugurSpace.space2)
            .fillMaxWidth()
            .clip(RoundedCornerShape(AugurRadius.radiusLg))
            .background(c.raised)
            .border(1.dp, c.line, RoundedCornerShape(AugurRadius.radiusLg))
            .padding(horizontal = AugurSpace.space4, vertical = AugurSpace.space2)
            .testTag("editPanel"),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CardButton("Cancel", primary = false) { haptics.correction(); vm.cancelEdit() }
            Text(
                edit.selected?.title ?: "Edit home",
                style = Augur.type.bodyStrong,
                color = c.text,
                modifier = Modifier.weight(1f).padding(horizontal = AugurSpace.space2),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            CardButton("Done", primary = true) { haptics.correction(); vm.saveEdit() }
        }
        val sel = edit.selected
        when (sel) {
            null -> {
                Hint("Tap a part to change it. Drag its tab to move it.")
                OptionLine("Icon size") {
                    Segments(IconSize.entries.map { it.label }, layout.iconSize.ordinal) { i -> vm.editLayout { it.copy(iconSize = IconSize.entries[i]) } }
                }
                // The bar may sit at the top under this panel, so its position is always here too.
                OptionLine("Search bar") { SearchSegments(layout, vm) }
                val hidden = HomeZone.entries.filter { layout.isHidden(it) && it != HomeZone.SEARCH }
                if (hidden.isNotEmpty()) {
                    OptionLine("Hidden") {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            hidden.forEach { z ->
                                CardButton("+ ${short(z)}", primary = false) { haptics.toggleOn(); vm.editLayout { it.withHidden(z, false) } }
                            }
                        }
                    }
                }
            }
            HomeZone.WIDGETS -> {
                if (widget == null) {
                    ShowLine(sel, layout, vm)
                    OptionLine("Widgets") { CardButton("Add a widget", primary = false, onClick = onAddWidget) }
                    Hint("Tap a widget to resize it. Drag to move it. Hold it over another widget to make a stack.")
                } else {
                    // One compact line per widget, so the grid under the panel stays in view.
                    val l = widget.limits
                    val size = "${widget.cell.spanX} × ${widget.cell.spanY}" + if (l.minX == l.maxX && l.minY == l.maxY) " · one size" else ""
                    widget.members.forEachIndexed { i, w ->
                        OptionLine(if (i == 0) "${w.label} · $size" else w.label) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (widget.isStack) CardButton("Take out", primary = false) { onUnstack(w.id) }
                                CardButton("Remove", primary = false) { onRemoveWidget(w.id) }
                            }
                        }
                    }
                }
            }
            HomeZone.CARD -> Hint("One card at a time: missing permissions, gaps, places to name, the weekly scorecard. Cards can't be hidden, so warnings always reach you.")
            HomeZone.ROW -> {
                ShowLine(sel, layout, vm)
                OptionLine("Slots") {
                    Stepper(layout.rowSlots, 1..HomeLayout.MAX_ROW, enabled = !edit.rowLocked) { n -> vm.editLayout { it.copy(rowSlots = n) } }
                }
                if (edit.rowLocked) Hint("The size is fixed while the experiment runs, so its weeks compare.")
                OptionLine("Lines") {
                    Segments(listOf("1", "2"), layout.rowLines - 1, enabled = layout.rowSlots >= 2) { i -> vm.editLayout { it.copy(rowLines = i + 1) } }
                }
                ToggleLine("Labels", layout.rowLabels) { on -> vm.editLayout { it.copy(rowLabels = on) } }
            }
            HomeZone.DOCK -> {
                ShowLine(sel, layout, vm)
                OptionLine("Slots") { Stepper(layout.dockSlots, 1..HomeLayout.MAX_DOCK) { n -> vm.editLayout { it.copy(dockSlots = n) } } }
                ToggleLine("Labels", layout.dockLabels) { on -> vm.editLayout { it.copy(dockLabels = on) } }
                Hint("Drag an icon sideways to reorder it. Tap an empty slot to add an app.")
                edit.modeDock?.let { Hint("This is your main dock. $it uses its own dock right now; change that one under Settings → Places and modes.") }
            }
            HomeZone.SEARCH -> {
                OptionLine("Position") { SearchSegments(layout, vm) }
                Hint("Swipe up anywhere opens search wherever the bar is.")
            }
        }
    }
}

@Composable
private fun SearchSegments(layout: HomeLayout, vm: EditControls) {
    val opts = listOf(SearchPosition.TOP, SearchPosition.BOTTOM, SearchPosition.HIDDEN)
    Segments(listOf("Top", "Bottom", "Hidden"), opts.indexOf(layout.search)) { i ->
        vm.editLayout { it.copy(search = opts[i]) }
        if (opts[i] != SearchPosition.BOTTOM) vm.select(null) // it leaves the stack, so its frame goes
    }
}

private fun short(z: HomeZone) = when (z) {
    HomeZone.WIDGETS -> "Widgets"
    HomeZone.CARD -> "Cards"
    HomeZone.ROW -> "Row"
    HomeZone.DOCK -> "Dock"
    HomeZone.SEARCH -> "Search"
}

@Composable
private fun ShowLine(z: HomeZone, layout: HomeLayout, vm: EditControls) {
    ToggleLine("Show", !layout.isHidden(z)) { on ->
        vm.editLayout { it.withHidden(z, !on) }
        if (!on) vm.select(null)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = Augur.type.footnote, color = Augur.colors.textSecondary, modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
private fun OptionLine(label: String, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Augur.type.body, color = Augur.colors.text, modifier = Modifier.weight(1f))
        control()
    }
}

@Composable
private fun ToggleLine(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = rememberAugurHaptics()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(AugurRadius.radiusSm))
            .pressable(pressedScale = 0.99f) { if (on) haptics.toggleOff() else haptics.toggleOn(); onChange(!on) }
            .semantics { stateDescription = if (on) "On" else "Off" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Augur.type.body, color = Augur.colors.text, modifier = Modifier.weight(1f))
        Toggle(on)
    }
}

/** − n + within [range]; each step is a detent. */
@Composable
private fun Stepper(value: Int, range: IntRange, enabled: Boolean = true, onChange: (Int) -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton("−", enabled && value > range.first, "Fewer") { haptics.detent(); onChange(value - 1) }
        Text("$value", style = Augur.type.bodyStrong.copy(fontFeatureSettings = "tnum"), color = if (enabled) c.text else c.textDisabled,
            modifier = Modifier.width(28.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        StepButton("+", enabled && value < range.last, "More") { haptics.detent(); onChange(value + 1) }
    }
}

@Composable
private fun StepButton(text: String, enabled: Boolean, label: String, onClick: () -> Unit) {
    val c = Augur.colors
    Box(
        Modifier.size(40.dp).clip(CircleShape).border(1.dp, if (enabled) c.lineStrong else c.line, CircleShape)
            .let { if (enabled) it.pressable(onClick = onClick) else it }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Augur.type.title3, color = if (enabled) c.text else c.textDisabled)
    }
}

/** A small segmented control. */
@Composable
private fun Segments(options: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    val shape = RoundedCornerShape(AugurRadius.radiusFull)
    Row(Modifier.clip(shape).border(1.dp, c.line, shape).padding(2.dp)) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            Box(
                Modifier
                    .heightIn(min = 36.dp)
                    .clip(shape)
                    .background(if (on) (if (enabled) c.accent else c.line) else Color.Transparent)
                    .let { if (enabled && !on) it.pressable(pressedScale = 0.96f) { haptics.detent(); onSelect(i) } else it }
                    .semantics { this.selected = on; contentDescription = o }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(o, style = Augur.type.caption.copy(fontWeight = FontWeight(600)), color = if (on) c.onAccent else if (enabled) c.text else c.textDisabled)
            }
        }
    }
}

