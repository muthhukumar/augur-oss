package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.data.Cell
import com.muthukumar.augur.core.data.WidgetGrid
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.CardButton
import com.muthukumar.augur.core.design.Glyph
import com.muthukumar.augur.core.design.homeGlass
import com.muthukumar.augur.core.design.homeTextStyle
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

private val WIDGET_RADIUS = 20.dp
/** Half of [WidgetGrid.CELL_PAD]: the space around a widget inside its cells. */
private val CELL_INSET = 4.dp

/**
 * A widget dragged out of the picker onto the grid. The picker sets [item] and moves [pointer]
 * (window coordinates); the grid reports where it is ([gridBounds]) and turns the pointer into a
 * cell; [onDrop] (set by home) binds and places it.
 */
@Stable
class WidgetDrop {
    data class Item(val info: AppWidgetProviderInfo, val spanX: Int, val spanY: Int, val preview: ImageBitmap?)

    var item by mutableStateOf<Item?>(null)
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set
    var gridBounds: Rect? = null
    /** The cell under the finger, set by the grid while a drop is over it. */
    var target by mutableStateOf<Cell?>(null)
    var onDrop: (Item, Cell?) -> Unit = { _, _ -> }

    fun start(i: Item, at: Offset) { item = i; pointer = at }
    fun move(at: Offset) { pointer = at }
    fun drop() {
        val i = item ?: return
        val t = target
        item = null
        target = null
        onDrop(i, t)
    }
    fun cancel() { item = null; target = null }
}

/** Edit mode on the grid: the group being moved or resized, and where it would land. */
@Stable
private class GridEdit {
    var moving by mutableStateOf<Int?>(null)
    var offset by mutableStateOf(Offset.Zero)
    /** Where a move or resize would land. */
    var preview by mutableStateOf<Cell?>(null)
    /** The group under the finger during a move; held there, the two become a stack. */
    var hover by mutableStateOf<Int?>(null)
    var stackOn by mutableStateOf<Int?>(null)
    var resizing by mutableStateOf<Int?>(null)

    fun reset() { moving = null; offset = Offset.Zero; preview = null; hover = null; stackOn = null; resizing = null }
}

/**
 * Home's widget grid: cells sized from the screen width (4 columns under 400 dp, else 5), each
 * group at its cell and span. A stack swipes between its widgets; on each return home ([visit]) it
 * shows its best widget for the moment. In edit mode ([editing], the widgets zone selected) groups
 * move by drag, resize by their handles, and become a stack when held over another group.
 */
@Composable
fun WidgetGridZone(
    vm: HomeViewModel,
    groups: List<WidgetGroup>,
    now: Long,
    visit: Int,
    editing: Boolean,
    selected: Int?,
    drop: WidgetDrop,
    onAdd: () -> Unit,
) {
    val spec by vm.grid.collectAsStateWithLifecycle()
    val conf = LocalConfiguration.current
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = AugurSize.gutter - CELL_INSET)) {
        val widthDp = maxWidth.value
        LaunchedEffect(widthDp, conf.screenWidthDp, conf.screenHeightDp) {
            vm.gridMeasured(widthDp, conf.screenWidthDp.toFloat(), conf.screenHeightDp.toFloat())
        }
        val g = spec ?: return@BoxWithConstraints
        val dropping = drop.item != null
        if (groups.isEmpty() && !editing && !dropping) {
            Box(Modifier.padding(horizontal = CELL_INSET)) { EmptyGrid(onAdd) }
            return@BoxWithConstraints
        }
        val cw = with(density) { g.cellW.dp.toPx() }
        val ch = with(density) { g.cellH.dp.toPx() }
        val used = WidgetGrid.rowsUsed(groups.map { com.muthukumar.augur.core.data.GridItem(it.key, it.cell) })
        // Edit mode and a drop show one more row, so there is room to move into.
        val extra = if (dropping) (drop.item?.spanY ?: 1) else if (editing) 1 else 0
        val rows = maxOf(1, minOf(g.maxRows, used + extra), used)
        val edit = remember { GridEdit() }
        val haptics = rememberAugurHaptics()
        var origin by remember { mutableStateOf(Offset.Zero) }

        // Picker drop: the finger's cell, kept inside the grid.
        if (dropping) {
            val i = drop.item!!
            val b = drop.gridBounds
            val p = drop.pointer
            val t = if (b != null && b.inflate(ch).contains(p)) {
                val c = ((p.x - b.left) / cw - i.spanX / 2f).roundToInt().coerceIn(0, g.cols - i.spanX.coerceAtMost(g.cols))
                val r = ((p.y - b.top) / ch - i.spanY / 2f).roundToInt().coerceIn(0, (g.maxRows - i.spanY).coerceAtLeast(0))
                Cell(c, r, i.spanX.coerceAtMost(g.cols), i.spanY)
            } else null
            if (t != drop.target) {
                drop.target = t
                if (t != null) haptics.detent()
            }
        }

        // Held over another group for a moment: drop there to make a stack.
        LaunchedEffect(edit.hover) {
            val h = edit.hover ?: return@LaunchedEffect
            delay(STACK_HOLD_MS)
            if (edit.hover == h) { edit.stackOn = h; haptics.longPress() }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .height((g.cellH * rows).dp)
                .onGloballyPositioned { origin = it.boundsInWindow().topLeft; drop.gridBounds = it.boundsInWindow() }
                .testTag("widgetGrid"),
        ) {
            if (editing || dropping) CellGuides(g.cols, rows, g.cellW, g.cellH)
            val shadow = edit.preview ?: drop.target
            if (shadow != null && edit.stackOn == null) TargetCell(shadow, g)

            for (group in groups) {
                androidx.compose.runtime.key(group.key) {
                    val isMoving = edit.moving == group.key
                    val shown = if (edit.resizing == group.key) edit.preview ?: group.cell else group.cell
                    val x by animateFloatAsState(shown.col * cw, Augur.motion.drag(), label = "x")
                    val y by animateFloatAsState(shown.row * ch, Augur.motion.drag(), label = "y")
                    val w by animateFloatAsState(shown.spanX * g.cellW, Augur.motion.drag(), label = "w")
                    val h by animateFloatAsState(shown.spanY * g.cellH, Augur.motion.drag(), label = "h")
                    Box(
                        Modifier
                            .zIndex(if (isMoving) 2f else if (selected == group.key) 1f else 0f)
                            .offset {
                                val o = if (isMoving) edit.offset else Offset.Zero
                                val bx = if (isMoving) group.cell.col * cw else x
                                val by = if (isMoving) group.cell.row * ch else y
                                IntOffset((bx + o.x).roundToInt(), (by + o.y).roundToInt())
                            }
                            .size(w.dp, h.dp)
                            // Over another group the dragged one turns see-through, so "Make a stack" shows.
                            .alpha(if (isMoving && edit.hover != null) 0.55f else 1f)
                            .padding(CELL_INSET),
                    ) {
                        GroupView(vm, group, now, visit, editing, sizeDp = shown.spanX * g.cellW - WidgetGrid.CELL_PAD to shown.spanY * g.cellH - WidgetGrid.CELL_PAD, onAdd = onAdd)
                        if (editing) {
                            EditOverlay(
                                group = group,
                                selected = selected == group.key,
                                stackTarget = edit.stackOn == group.key || (edit.hover == group.key && edit.moving != null),
                                onSelect = { haptics.detent(); vm.selectWidget(group.key) },
                                onMoveStart = {
                                    haptics.longPress()
                                    vm.selectWidget(group.key)
                                    edit.moving = group.key
                                },
                                onMove = { d, finger ->
                                    edit.offset += d
                                    val c = group.cell
                                    val col = ((c.col * cw + edit.offset.x) / cw).roundToInt().coerceIn(0, g.cols - c.spanX)
                                    val row = ((c.row * ch + edit.offset.y) / ch).roundToInt().coerceIn(0, (g.maxRows - c.spanY).coerceAtLeast(0))
                                    val next = Cell(col, row, c.spanX, c.spanY)
                                    if (next != edit.preview) { edit.preview = next; haptics.detent() }
                                    // The finger in grid cells: is it over another group?
                                    val fx = c.col * cw + edit.offset.x + finger.x
                                    val fy = c.row * ch + edit.offset.y + finger.y
                                    val over = groups.firstOrNull { it.key != group.key && it.cell.contains((fx / cw).toInt(), (fy / ch).toInt()) }?.key
                                    if (over != edit.hover) { edit.hover = over; edit.stackOn = null }
                                },
                                onMoveEnd = {
                                    val on = edit.stackOn
                                    val p = edit.preview
                                    if (on != null) { haptics.correction(); vm.stackOnto(group.key, on) }
                                    else if (p != null && p != group.cell) vm.placeGroup(group.key, p)
                                    edit.reset()
                                },
                            )
                            if (selected == group.key && edit.moving == null) {
                                ResizeHandles(group, onResize = { edge, total ->
                                    edit.resizing = group.key
                                    val next = WidgetGrid.resize(
                                        group.cell, edge, (total.x / cw).roundToInt(), (total.y / ch).roundToInt(), group.limits, g.cols,
                                    ).let { if (it.bottom > g.maxRows) it.copy(spanY = g.maxRows - it.row) else it }
                                    if (next != edit.preview) { edit.preview = next; haptics.detent() }
                                }, onResizeEnd = {
                                    edit.preview?.let { if (it != group.cell) vm.placeGroup(group.key, it) }
                                    edit.reset()
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A group's widgets: one hosted widget, a stack that swipes, or the "App removed" cell. */
@Composable
private fun GroupView(vm: HomeViewModel, g: WidgetGroup, now: Long, visit: Int, editing: Boolean, sizeDp: Pair<Float, Float>, onAdd: () -> Unit) {
    val haptics = rememberAugurHaptics()
    var menu by remember { mutableStateOf<Pair<StackWidget, Offset>?>(null) }
    val live = g.members.filter { it.info != null }
    if (live.isEmpty()) {
        RemovedCell(g.members.first(), onRemove = { haptics.correction(); vm.removeWidget(g.members.first().id) })
        return
    }
    Box(Modifier.fillMaxSize()) {
        if (live.size == 1) {
            val w = live.single()
            LaunchedEffect(w.id) { vm.widgetShown(g.key, w) }
            DisposableEffect(g.key) { onDispose { vm.widgetShown(g.key, null) } }
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(WIDGET_RADIUS)).semantics {
                    contentDescription = "${w.label} widget"
                    customActions = listOf(CustomAccessibilityAction("Widget menu") { menu = w to Offset.Zero; true })
                },
            ) {
                HostedWidget(w, vm, sizeDp, swipes = false, gestures = gesturesFor(w, haptics, vm, onMenu = { at -> menu = w to at }))
            }
        } else {
            StackPager(vm, g, live, now, visit, sizeDp, onMenu = { w, at -> menu = w to at })
        }
        val until = live.mapNotNull { it.pinnedUntil }.maxOrNull()?.takeIf { it > now && g.isStack }
        if (until != null && !editing) PinBadge(((until - now) / 60_000L + 1).toInt(), Modifier.align(Alignment.TopEnd))

        // The menu opens under the finger (a zero-size anchor where the long-press was).
        val m = menu
        Box(Modifier.offset { IntOffset(m?.second?.x?.roundToInt() ?: 0, m?.second?.y?.roundToInt() ?: 0) }.size(0.dp)) {
            WidgetMenu(
                w = m?.first,
                stack = g.isStack,
                pinned = m?.first?.pinnedUntil?.let { it > now } == true,
                why = { vm.widgetWhy(it) },
                onDismiss = { menu = null },
                onPin = { haptics.correction(); vm.pinWidget(it) },
                onUnpin = { vm.unpinWidget(it) },
                onResize = { vm.startEdit(g.key) },
                onUnstack = { haptics.correction(); vm.unstack(it.id) },
                onAdd = onAdd,
                onRemove = { haptics.correction(); vm.removeWidget(it.id) },
                offset = DpOffset.Zero,
            )
        }
    }
}

private fun gesturesFor(w: StackWidget, haptics: com.muthukumar.augur.core.design.AugurHaptics, vm: HomeViewModel, onMenu: (Offset) -> Unit) =
    object : WidgetGestures {
        override fun onLongPress(appWidgetId: Int, x: Float, y: Float) { haptics.longPress(); onMenu(Offset(x, y)) }
        override fun onDrag(dx: Float) = Unit
        override fun onDragEnd(velocityX: Float) = Unit
        override fun onTap(appWidgetId: Int) { vm.widgetTapped(w) }
    }

/**
 * A smart stack. Every member stays composed and laid out side by side, so a swipe never shows a
 * blank frame: the strip follows the finger 1:1, rubber-bands past the first and last widget and
 * settles with the drag spring, carrying the finger's velocity.
 */
@Composable
private fun StackPager(vm: HomeViewModel, g: WidgetGroup, members: List<StackWidget>, now: Long, visit: Int, sizeDp: Pair<Float, Float>, onMenu: (StackWidget, Offset) -> Unit) {
    val haptics = rememberAugurHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val wPx = with(density) { sizeDp.first.dp.toPx() }
    var index by rememberSaveable(g.key) { mutableIntStateOf(0) }
    val ids = members.map { it.id }
    val pinned = members.indexOfFirst { (it.pinnedUntil ?: 0) > now }
    // A pinned widget shows until its pin runs out; otherwise the best one, chosen on return home only.
    LaunchedEffect(pinned, now) { if (pinned >= 0) index = pinned }
    LaunchedEffect(visit, ids) {
        val best = vm.bestIn(g.copy(members = members))
        if (pinned < 0) ids.indexOf(best).takeIf { it >= 0 }?.let { index = it }
    }
    if (index > members.lastIndex) index = 0
    val current = members[index]
    LaunchedEffect(current.id) { vm.widgetShown(g.key, current) }
    DisposableEffect(g.key) { onDispose { vm.widgetShown(g.key, null) } }

    val offset = remember { Animatable(0f) }
    var touching by remember { mutableStateOf(false) }
    val motion = Augur.motion
    val gestures = remember(members, wPx) {
        object : WidgetGestures {
            override fun onLongPress(appWidgetId: Int, x: Float, y: Float) {
                haptics.longPress()
                members.firstOrNull { it.id == appWidgetId }?.let { onMenu(it, Offset(x, y)) }
            }

            override fun onDrag(dx: Float) {
                touching = true
                val past = (index == 0 && dx > 0) || (index == members.lastIndex && dx < 0)
                scope.launch { offset.snapTo(if (past) rubber(dx, wPx) else dx) }
            }

            override fun onDragEnd(velocityX: Float) {
                scope.launch {
                    val o = offset.value
                    val dir = when {
                        o < -wPx * 0.35f || velocityX < -FLING -> 1
                        o > wPx * 0.35f || velocityX > FLING -> -1
                        else -> 0
                    }
                    val to = index + dir
                    if (dir != 0 && to in members.indices) {
                        val leaving = members[index]
                        offset.animateTo(-dir * wPx, motion.drag(), initialVelocity = velocityX)
                        // Same frame: the strip moves one page and the offset resets, so nothing jumps.
                        index = to
                        offset.snapTo(0f)
                        haptics.detent()
                        vm.widgetSwiped(leaving)
                    } else {
                        offset.animateTo(0f, motion.drag(), initialVelocity = velocityX)
                    }
                    touching = false
                }
            }

            override fun onTap(appWidgetId: Int) { members.firstOrNull { it.id == appWidgetId }?.let { vm.widgetTapped(it) } }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(WIDGET_RADIUS))
            .semantics {
                contentDescription = "${current.label} widget, ${index + 1} of ${members.size}"
                customActions = listOf(
                    CustomAccessibilityAction("Next widget") { index = (index + 1) % members.size; true },
                    CustomAccessibilityAction("Previous widget") { index = (index - 1 + members.size) % members.size; true },
                    CustomAccessibilityAction("Widget menu") { onMenu(current, Offset.Zero); true },
                )
            },
    ) {
        members.forEachIndexed { i, w ->
            androidx.compose.runtime.key(w.id) {
                Box(Modifier.fillMaxSize().offset { IntOffset(((i - index) * wPx + offset.value).roundToInt(), 0) }) {
                    HostedWidget(w, vm, sizeDp, swipes = true, gestures = gestures)
                }
            }
        }
        // Dots while the stack moves (and briefly after), so they don't sit on the widget.
        val dots by animateFloatAsState(if (touching || offset.isRunning) 1f else 0f, Augur.motion.snappy(), label = "dots")
        if (dots > 0f) StackDots(members.size, index, Modifier.align(Alignment.BottomCenter).alpha(dots))
    }
}

/** Past the ends the strip moves less and less: at most 30 % of a page. */
private fun rubber(dx: Float, w: Float): Float {
    val f = abs(dx) / w
    return sign(dx) * w * 0.3f * (1f - 1f / (f * 3f + 1f))
}

@Composable
private fun HostedWidget(w: StackWidget, vm: HomeViewModel, sizeDp: Pair<Float, Float>, swipes: Boolean, gestures: WidgetGestures) {
    val activity = LocalContext.current
    val info = w.info ?: return
    // One view per widget id, created with the activity context (widgets inflate with its theme).
    val view = remember(w.id) { vm.widgetHost.createView(activity, w.id, info) }
    // The widget's real size on the grid (spec: updateAppWidgetSize with real size options).
    LaunchedEffect(view, sizeDp) { view.fitTo(sizeDp.first, sizeDp.second) }
    AndroidView(
        factory = { view.also { (it.parent as? android.view.ViewGroup)?.removeView(it) } },
        update = {
            it.gestures = gestures
            it.swipes = swipes
        },
        modifier = Modifier.fillMaxSize(),
    )
}

// ---------------------------------------------------------------- edit mode

/** Faint cells behind the grid in edit mode, so it's clear where things snap. */
@Composable
private fun CellGuides(cols: Int, rows: Int, cellW: Float, cellH: Float) {
    val c = Augur.colors
    Box(
        Modifier.fillMaxSize().drawBehind {
            val w = cellW.dp.toPx()
            val h = cellH.dp.toPx()
            val inset = CELL_INSET.toPx()
            val r = CornerRadius(12.dp.toPx())
            for (y in 0 until rows) for (x in 0 until cols) {
                drawRoundRect(
                    c.homeText.copy(alpha = 0.08f),
                    topLeft = Offset(x * w + inset, y * h + inset),
                    size = androidx.compose.ui.geometry.Size(w - 2 * inset, h - 2 * inset),
                    cornerRadius = r,
                )
            }
        },
    )
}

/** Where a move, resize or drop lands. */
@Composable
private fun TargetCell(cell: Cell, g: GridSpec) {
    val c = Augur.colors
    Box(
        Modifier
            .offset((cell.col * g.cellW).dp, (cell.row * g.cellH).dp)
            .size((cell.spanX * g.cellW).dp, (cell.spanY * g.cellH).dp)
            .padding(CELL_INSET)
            .clip(RoundedCornerShape(WIDGET_RADIUS))
            .background(c.accent.copy(alpha = 0.22f))
            .drawBehind {
                drawRoundRect(c.accent, cornerRadius = CornerRadius(WIDGET_RADIUS.toPx()), style = Stroke(2.dp.toPx()))
            },
    )
}

/**
 * Over a group in edit mode: takes every touch (the widget gets none). Tap selects; drag moves.
 * The outline is dashed, solid accent when selected, and filled when a dragged group would stack here.
 */
@Composable
private fun EditOverlay(
    group: WidgetGroup,
    selected: Boolean,
    stackTarget: Boolean,
    onSelect: () -> Unit,
    onMoveStart: () -> Unit,
    onMove: (Offset, Offset) -> Unit,
    onMoveEnd: () -> Unit,
) {
    val c = Augur.colors
    Box(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(WIDGET_RADIUS))
            .background(if (stackTarget) c.accent.copy(alpha = 0.30f) else c.homeText.copy(alpha = 0.06f))
            .drawBehind {
                val r = CornerRadius(WIDGET_RADIUS.toPx())
                if (selected || stackTarget) drawRoundRect(c.accent, cornerRadius = r, style = Stroke(2.dp.toPx()))
                else drawRoundRect(
                    c.homeText.copy(alpha = 0.55f), cornerRadius = r,
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
                )
            }
            .pointerInputTap(group.key, onSelect)
            .pointerInputDrag(group.key, onMoveStart, onMove, onMoveEnd)
            .semantics { contentDescription = "${group.members.first().label}${if (group.isStack) " stack" else ""}. Tap to select, drag to move." }
            .testTag("widget:${group.key}"),
        contentAlignment = Alignment.Center,
    ) {
        if (stackTarget) {
            Text("Make a stack", style = homeTextStyle(Augur.type.caption.copy(fontWeight = FontWeight(600))))
        } else if (group.isStack) {
            Row(
                Modifier.align(Alignment.TopStart).padding(8.dp).homeGlass(RoundedCornerShape(AugurRadius.radiusFull)).padding(horizontal = 8.dp, vertical = 2.dp),
            ) { Text("Stack · ${group.members.size}", style = homeTextStyle(Augur.type.caption)) }
        }
    }
}

private fun Modifier.pointerInputTap(key: Int, onTap: () -> Unit) =
    this.then(Modifier.pointerInput(key) { detectTapGestures(onTap = { onTap() }) })

private fun Modifier.pointerInputDrag(key: Int, onStart: () -> Unit, onMove: (Offset, Offset) -> Unit, onEnd: () -> Unit) =
    this.then(
        Modifier.pointerInput(key) {
            detectDragGestures(
                onDragStart = { onStart() },
                onDrag = { change, d -> change.consume(); onMove(d, change.position) },
                onDragEnd = onEnd,
                onDragCancel = onEnd,
            )
        },
    )

/**
 * Handles on the selected group's edges, only on the axes its widgets can resize. Dragging one
 * reports the total movement; the grid snaps it to cells within the widget's limits.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ResizeHandles(
    group: WidgetGroup,
    onResize: (WidgetGrid.Edge, Offset) -> Unit,
    onResizeEnd: () -> Unit,
) {
    val l = group.limits
    val edges = buildList {
        if (l.minX < l.maxX) { add(WidgetGrid.Edge.LEFT); add(WidgetGrid.Edge.RIGHT) }
        if (l.minY < l.maxY) { add(WidgetGrid.Edge.TOP); add(WidgetGrid.Edge.BOTTOM) }
    }
    for (e in edges) {
        val align = when (e) {
            WidgetGrid.Edge.LEFT -> Alignment.CenterStart
            WidgetGrid.Edge.RIGHT -> Alignment.CenterEnd
            WidgetGrid.Edge.TOP -> Alignment.TopCenter
            WidgetGrid.Edge.BOTTOM -> Alignment.BottomCenter
        }
        val shift = when (e) {
            WidgetGrid.Edge.LEFT -> IntOffset(-1, 0)
            WidgetGrid.Edge.RIGHT -> IntOffset(1, 0)
            WidgetGrid.Edge.TOP -> IntOffset(0, -1)
            WidgetGrid.Edge.BOTTOM -> IntOffset(0, 1)
        }
        val vertical = e == WidgetGrid.Edge.LEFT || e == WidgetGrid.Edge.RIGHT
        var total by remember { mutableStateOf(Offset.Zero) }
        // A 40 dp touch area centred on the edge, with a small pill drawn in it.
        Box(
            Modifier
                .align(align)
                .offset { val p = 20.dp.roundToPx(); IntOffset(shift.x * p, shift.y * p) }
                .size(40.dp)
                .zIndex(3f)
                .pointerInput("resize:${group.key}:$e") {
                    detectDragGestures(
                        onDragStart = { total = Offset.Zero },
                        onDrag = { change, d -> change.consume(); total += d; onResize(e, total) },
                        onDragEnd = onResizeEnd,
                        onDragCancel = onResizeEnd,
                    )
                }
                .semantics { contentDescription = "Resize ${e.name.lowercase()} edge" }
                .testTag("resize:${e.name}"),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(if (vertical) 8.dp else 28.dp, if (vertical) 28.dp else 8.dp)
                    .clip(CircleShape)
                    .background(Augur.colors.accent),
            )
        }
    }
}

// ---------------------------------------------------------------- small parts

@Composable
private fun RemovedCell(w: StackWidget, onRemove: () -> Unit) {
    val c = Augur.colors
    Column(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(WIDGET_RADIUS))
            .background(c.homeGlass)
            .drawBehind {
                drawRoundRect(
                    c.homeText.copy(alpha = 0.55f), cornerRadius = CornerRadius(WIDGET_RADIUS.toPx()),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
                )
            }
            .padding(10.dp)
            .semantics { contentDescription = "${w.appLabel} widget. App removed." },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("App removed", style = homeTextStyle(Augur.type.caption.copy(fontWeight = FontWeight(600))))
        CardButton("Remove", primary = false, onClick = onRemove)
    }
}

@Composable
private fun PinBadge(minutesLeft: Int, modifier: Modifier) {
    Row(
        modifier
            .offset(x = 4.dp, y = (-10).dp)
            .height(24.dp)
            .homeGlass(RoundedCornerShape(AugurRadius.radiusFull))
            .padding(horizontal = 8.dp)
            .semantics { contentDescription = "Pinned, $minutesLeft minutes left" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Glyph(AugurGlyphs.pushpin, 12.dp, Augur.colors.homeText)
        Text("$minutesLeft min", style = homeTextStyle(Augur.type.caption.copy(fontWeight = FontWeight(600))))
    }
}

@Composable
fun StackDots(count: Int, active: Int, modifier: Modifier = Modifier) {
    Row(
        modifier
            .padding(bottom = 6.dp)
            .homeGlass(RoundedCornerShape(AugurRadius.radiusFull))
            .padding(horizontal = 8.dp)
            .height(AugurSize.stackDotsHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(count) { i ->
            val a by animateFloatAsState(if (i == active) 1f else 0.4f, Augur.motion.snappy(), label = "dot")
            Box(Modifier.size(AugurSize.stackDot).alpha(a).clip(CircleShape).background(Augur.colors.homeText))
        }
    }
}

@Composable
private fun EmptyGrid(onAdd: () -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    val shape = RoundedCornerShape(WIDGET_RADIUS)
    Row(
        Modifier
            .fillMaxWidth()
            .height(96.dp)
            .clip(shape)
            .background(c.homeGlass, shape)
            .drawBehind {
                val r = WIDGET_RADIUS.toPx()
                drawRoundRect(
                    color = c.homeText.copy(alpha = 0.45f),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
                )
            }
            .pressable(pressedScale = 0.98f, onLongClick = { haptics.longPress(); onAdd() }, onClick = onAdd)
            .padding(horizontal = AugurSpace.space5),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Glyph(AugurGlyphs.plus, AugurSize.iconMd, c.homeText)
        Column {
            Text("Add a widget", style = homeTextStyle(Augur.type.bodyStrong.copy(fontWeight = FontWeight(600))))
            Text("Place several, resize them, or stack them. A stack shows the one you need most.", style = Augur.type.footnote, color = c.homeTextSecondary)
        }
    }
}

@Composable
private fun WidgetMenu(
    w: StackWidget?,
    stack: Boolean,
    pinned: Boolean,
    why: (StackWidget) -> String,
    onDismiss: () -> Unit,
    onPin: (StackWidget) -> Unit,
    onUnpin: (StackWidget) -> Unit,
    onResize: () -> Unit,
    onUnstack: (StackWidget) -> Unit,
    onAdd: () -> Unit,
    onRemove: (StackWidget) -> Unit,
    offset: DpOffset,
) {
    val c = Augur.colors
    // "Why this?" shows its one line in place of the item (M0 widget menu).
    var showWhy by remember(w?.id) { mutableStateOf(false) }
    DropdownMenu(
        expanded = w != null,
        onDismissRequest = onDismiss,
        containerColor = c.overlay,
        shape = RoundedCornerShape(AugurRadius.radiusMd),
        offset = offset,
    ) {
        if (w == null) return@DropdownMenu
        Text(
            "${w.label} · ${w.appLabel}",
            style = Augur.type.caption,
            color = c.textTertiary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
        )
        if (stack) {
            MenuItem(AugurGlyphs.pushpin, if (pinned) "Unpin" else "Pin for 1 hour") {
                onDismiss()
                if (pinned) onUnpin(w) else onPin(w)
            }
        }
        if (showWhy) {
            Text(why(w), style = Augur.type.footnote, color = c.text, modifier = Modifier.widthIn(max = 260.dp).padding(horizontal = 16.dp, vertical = 12.dp))
        } else {
            MenuItem(AugurGlyphs.info, "Why this?") { showWhy = true }
        }
        MenuItem(AugurGlyphs.pencil, "Move and resize") { onDismiss(); onResize() }
        if (stack) MenuItem(AugurGlyphs.grip, "Take out of stack") { onDismiss(); onUnstack(w) }
        MenuItem(AugurGlyphs.plus, "Add widget") { onDismiss(); onAdd() }
        MenuItem(AugurGlyphs.trash, "Remove") { onDismiss(); onRemove(w) }
    }
}

@Composable
fun MenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, style = Augur.type.body, color = Augur.colors.text) },
        leadingIcon = { Glyph(icon) },
        onClick = onClick,
        modifier = Modifier.heightIn(min = AugurSize.touchMin).padding(end = 24.dp),
    )
}

private const val STACK_HOLD_MS = 450L
private const val FLING = 900f
