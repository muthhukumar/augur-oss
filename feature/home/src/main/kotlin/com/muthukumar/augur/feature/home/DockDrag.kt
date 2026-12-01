package com.muthukumar.augur.feature.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.design.pressScale
import kotlinx.coroutines.withTimeoutOrNull

/** An app being dragged towards the dock: from the row ([entry] set) or from search. */
data class DragItem(val app: AppEntry, val entry: RowEntry?, val fromSearch: Boolean)

/**
 * Drag an app onto the dock (launcher step 2): hold an icon in the row or in search, then move.
 * Dock slots register where they are; the slot under the finger takes the app on release.
 */
class DockDrag {
    var item by mutableStateOf<DragItem?>(null)
        private set
    /** The finger, in window coordinates. */
    var pointer by mutableStateOf(Offset.Zero)
        private set
    val slots = mutableStateMapOf<Int, Rect>()
    /** What a release does (home sets it: pin to the slot under the finger). */
    var onDrop: () -> Unit = {}

    fun start(i: DragItem, at: Offset) { item = i; pointer = at }
    fun move(at: Offset) { pointer = at }
    fun end(): Pair<DragItem, Int?>? {
        val i = item ?: return null
        val slot = hover()
        item = null
        return i to slot
    }

    fun hover(): Int? = if (item == null) null else slots.entries.firstOrNull { it.value.inflate(SLOP_PX).contains(pointer) }?.key

    private companion object { const val SLOP_PX = 24f }
}

val LocalDockDrag = staticCompositionLocalOf<DockDrag?> { null }

/** A dock slot that apps can be dropped on. */
fun Modifier.dockTarget(drag: DockDrag?, slot: Int): Modifier =
    if (drag == null) this else onGloballyPositioned { drag.slots[slot] = it.boundsInWindow() }

/**
 * Tap, hold, or hold-and-drag. A hold that doesn't move calls [onHold] on release (the menu); a hold
 * that moves past the touch slop calls [onDragStart] and then [onDrag]/[onDrop] with window
 * positions. [onHoldStart] fires when the hold is recognised (the haptic). Before the hold, a
 * scroll (a pager or list taking the movement) cancels it, so rows and lists still scroll.
 */
@Composable
fun Modifier.holdToDrag(
    onTap: () -> Unit,
    onHold: () -> Unit,
    onHoldStart: () -> Unit,
    onDragStart: ((Offset) -> Unit)?,
    onDrag: (Offset) -> Unit = {},
    onDrop: () -> Unit = {},
    pressedScale: Float = 0.94f,
    tapLabel: String? = null,
): Modifier {
    val source = remember { MutableInteractionSource() }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val holdStart by rememberUpdatedState(onHoldStart)
    val start by rememberUpdatedState(onDragStart)
    val drag by rememberUpdatedState(onDrag)
    val drop by rememberUpdatedState(onDrop)
    return this
        .onGloballyPositioned { coords = it }
        .pressScale(source, pressedScale)
        .semantics {
            onClick(label = tapLabel) { tap(); true }
            onLongClick { hold(); true }
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume() // like clickable: home's long-press-on-empty-space doesn't see it
                val press = PressInteraction.Press(down.position)
                source.tryEmit(press)
                val slop = viewConfiguration.touchSlop
                // Before the hold: an up is a tap; movement (or a parent scrolling) cancels.
                val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    var result: Early? = null
                    while (result == null) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        result = when {
                            c == null -> Early.CANCEL
                            c.changedToUp() -> { c.consume(); Early.TAP }
                            c.isConsumed || (c.position - down.position).getDistance() > slop -> Early.CANCEL
                            else -> null
                        }
                    }
                    result
                }
                when (early) {
                    Early.TAP -> { source.tryEmit(PressInteraction.Release(press)); tap(); return@awaitEachGesture }
                    Early.CANCEL -> { source.tryEmit(PressInteraction.Cancel(press)); return@awaitEachGesture }
                    null -> Unit // held
                }
                holdStart()
                var dragging = false
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    val window = coords?.localToWindow(c.position) ?: c.position
                    if (c.changedToUp()) {
                        c.consume()
                        source.tryEmit(PressInteraction.Release(press))
                        if (dragging) drop() else hold()
                        return@awaitEachGesture
                    }
                    if (!dragging && start != null && (c.position - down.position).getDistance() > slop) {
                        dragging = true
                        source.tryEmit(PressInteraction.Cancel(press))
                        start?.invoke(window)
                    }
                    if (dragging) { c.consume(); drag(window) }
                }
                source.tryEmit(PressInteraction.Cancel(press))
                if (dragging) drop()
            }
        }
}

private enum class Early { TAP, CANCEL }
