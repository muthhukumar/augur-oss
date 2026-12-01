package com.muthukumar.augur.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.data.IconSize
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSheet
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.SheetRow
import com.muthukumar.augur.core.design.homeGlass
import com.muthukumar.augur.core.design.homeTextStyle
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics
import kotlinx.coroutines.launch

/** What the row needs from home: icons, and what a tap or long-press does. */
interface RowActions {
    suspend fun appIcon(app: AppEntry, px: Int): android.graphics.Bitmap?
    suspend fun entryIcon(e: RowEntry, px: Int): android.graphics.Bitmap?
    fun open(e: RowEntry, bounds: androidx.compose.ui.geometry.Rect?)
    fun menu(e: RowEntry)
    /** Held (step 5: peek): the card rises above the icon at [anchor] (window px). */
    fun peek(e: RowEntry, anchor: androidx.compose.ui.geometry.Rect?) = menu(e)
    /** The hold became a drag: no peek after all. */
    fun cancelPeek() = Unit
    /** A drag from the row ended: drop it on the dock slot under the finger, if any. */
    fun drop() = Unit
}

/** Icon size on home (row and dock) for the layout's S/M/L. */
fun homeIcon(size: IconSize): Dp = when (size) {
    IconSize.SMALL -> 48.dp
    IconSize.MEDIUM -> AugurSize.rowIcon
    IconSize.LARGE -> 64.dp
}

/**
 * What the row shows for a layout of [n] slots. The row is ranked for the saved size; right after
 * the size changes (before the next return home re-ranks it) it is cut down, or filled from the
 * ranks behind it.
 */
internal fun visibleSlots(row: LiveRow?, n: Int): List<RowEntry?> {
    val slots = row?.slots.orEmpty()
    val extra = row?.more.orEmpty()
    return List(n) { i -> if (i < slots.size) slots[i] else extra.getOrNull(i - slots.size) }
}

/**
 * The prediction row (spec: 56 dp icons + 12 sp label; tap = launch; long-press = action sheet;
 * horizontal swipe = the next ranks). Launcher step 2: 1–6 slots ([HomeLayout.rowSlots]) on 1 or 2
 * lines, labels on or off, S/M/L icons. Hold and drag an app onto the dock to pin it. Empty slots
 * stay empty and keep their places. A slot whose app changed cross-fades over 150 ms; a slot whose
 * app stayed doesn't animate. [visit] changes on every return home and brings back the first page.
 */
@Composable
fun PredictionRow(row: LiveRow?, visit: Int, actions: RowActions, layout: HomeLayout = HomeLayout.DEFAULT, modifier: Modifier = Modifier) {
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    LaunchedEffect(visit) { if (pager.currentPage != 0) pager.scrollToPage(0) }
    val n = layout.rowSlots
    val slots = visibleSlots(row, n)
    val shownKeys = slots.mapNotNull { it?.key }.toSet()
    val more = (row?.slots.orEmpty().filterNotNull() + row?.more.orEmpty()).filter { it.key !in shownKeys }.take(n)
    val count = slots.count { it != null }
    val motion = Augur.motion
    val lines = layout.rowLines
    val perLine = layout.rowPerLine
    val labels = layout.rowLabels
    BoxWithConstraints(modifier.padding(horizontal = AugurSize.gutter).fillMaxWidth()) {
        val cell = maxWidth / perLine.coerceAtLeast(1)
        val icon = minOf(homeIcon(layout.iconSize), cell - 14.dp)
        val lineHeight = icon + if (labels) 20.dp else 0.dp
        val height = 12.dp + lineHeight * lines + LINE_GAP * (lines - 1) + 24.dp
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .homeGlass(RoundedCornerShape(AugurRadius.radiusXl))
                .semantics { contentDescription = if (count == 0) "Suggested apps. None right now." else "Suggested apps, $count" }
                .testTag("row"),
        ) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { it }) { page ->
                val items = if (page == 0) slots else List(n) { more.getOrNull(it) }
                Column(Modifier.fillMaxSize().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(LINE_GAP)) {
                    items.chunked(perLine.coerceAtLeast(1)).forEachIndexed { line, chunk ->
                        Row(Modifier.fillMaxWidth().height(lineHeight)) {
                            // A short second line keeps the cell width of the first, centred.
                            val pad = perLine - chunk.size
                            if (pad > 0) Spacer(Modifier.weight(pad / 2f))
                            chunk.forEachIndexed { j, e ->
                                val i = line * perLine + j
                                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                                    AnimatedContent(
                                        targetState = e,
                                        contentKey = { it?.key },
                                        transitionSpec = { fadeIn(motion.slotCrossfade()) togetherWith fadeOut(motion.slotCrossfade()) },
                                        label = "slot${page * n + i + 1}",
                                    ) { entry ->
                                        if (entry != null) RowSlot(entry, actions, icon, labels, cell, n)
                                        else Spacer(Modifier.width(icon).height(lineHeight))
                                    }
                                }
                            }
                            if (pad > 0) Spacer(Modifier.weight(pad / 2f))
                        }
                    }
                }
            }
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp).height(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                repeat(2) { i ->
                    val a by animateFloatAsState(if (pager.currentPage == i) 1f else 0.4f, Augur.motion.snappy(), label = "page$i")
                    Box(
                        Modifier.size(AugurSize.stackDot).alpha(a).clip(CircleShape).background(Augur.colors.homeText)
                            .pressable { scope.launch { pager.animateScrollToPage(i) } },
                    )
                }
            }
        }
    }
}

private val LINE_GAP = 8.dp

@Composable
private fun RowSlot(e: RowEntry, actions: RowActions, icon: Dp, labels: Boolean, cell: Dp, n: Int) {
    val haptics = rememberAugurHaptics()
    val bounds = rememberBounds()
    val drag = LocalDockDrag.current
    Column(
        Modifier
            .width(cell)
            .trackBounds(bounds)
            .holdToDrag(
                onTap = { actions.open(e, bounds.value) },
                onHold = { actions.peek(e, bounds.value) },
                onHoldStart = { haptics.longPress(); actions.peek(e, bounds.value) },
                onDragStart = drag?.let { d -> { at -> actions.cancelPeek(); d.start(DragItem(e.app, e, fromSearch = false), at) } },
                onDrag = { drag?.move(it) },
                onDrop = { actions.drop() },
            )
            .semantics { contentDescription = "${e.label}, suggested, slot ${e.slot} of $n" }
            .testTag("slot:${e.key}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PredictedIcon(e, icon, actions)
        if (labels) {
            Text(
                e.label,
                style = homeTextStyle(Augur.type.caption),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
            )
        }
    }
}

/** An app icon, or a shortcut's icon with its app as a badge (spec: "badge with the app icon"). */
@Composable
fun PredictedIcon(e: RowEntry, size: Dp, actions: RowActions) {
    Box(Modifier.size(size)) {
        AppIcon(e.key, size, null) { actions.entryIcon(e, it) }
        if (e.shortcut != null) {
            val badge = AugurSize.badge * (size / AugurSize.rowIcon)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(3.dp, 3.dp)
                    .size(badge + 4.dp)
                    .clip(CircleShape)
                    .background(Augur.colors.surface),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(e.app.key, badge, null) { actions.appIcon(e.app, it) }
            }
        }
    }
}

/**
 * Long-press on a predicted app (M0 "Prediction action sheet"): the one-line "Why this?", then
 * Not now, Never here, Pin to dock and App info. Corrections apply at once with the CONFIRM haptic.
 */
@Composable
fun ActionSheet(
    e: RowEntry,
    placeName: String?,
    placeKnown: Boolean,
    dockFull: Boolean,
    rowSize: Int = 4,
    actions: RowActions,
    onNotNow: () -> Unit,
    onNeverHere: () -> Unit,
    onPin: () -> Unit,
    onAppInfo: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    AugurSheet(onDismiss = onDismiss) {
        Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PredictedIcon(e, 44.dp, actions)
            Column {
                Text(e.label, style = Augur.type.title3, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val where = if (e.slot in 1..rowSize) "slot ${e.slot} of $rowSize" else "rank ${e.slot}"
                Text(if (e.shortcut != null) "Shortcut · ${e.app.label} · $where" else "Suggested · $where", style = Augur.type.footnote, color = c.textSecondary)
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.accentSoft).padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("why"),
        ) {
            Text("WHY THIS?", style = Augur.type.overline, color = c.textSecondary)
            Text(e.why ?: "You open it often, and opened it recently", style = Augur.type.callout, color = c.text, modifier = Modifier.padding(top = 4.dp))
        }
        Box(Modifier.padding(vertical = AugurSpace.space2).fillMaxWidth().height(1.dp).background(c.line))
        SheetRow(AugurGlyphs.eyeOff, "Not now", "Hide for 2 hours in this context", onClick = {
            haptics.correction()
            onNotNow()
        })
        if (placeKnown) {
            SheetRow(AugurGlyphs.pinOff, "Never here", "Never suggest at ${placeName ?: "this place"}", onClick = {
                haptics.correction()
                onNeverHere()
            })
        } else {
            SheetRow(AugurGlyphs.pinOff, "Never here", "Place not known yet", titleColor = c.textDisabled, onClick = { haptics.reject() })
        }
        SheetRow(AugurGlyphs.dock, "Pin to dock", if (dockFull) "Dock is full: pick one to replace" else "Keep it one tap away", onClick = {
            if (!dockFull) haptics.correction()
            onPin()
        })
        SheetRow(AugurGlyphs.appInfo, "App info", onClick = onAppInfo)
    }
}

/** "Pin to dock" with a full dock: tap the dock app to swap out. */
@Composable
fun DockReplaceSheet(app: AppEntry, dock: List<AppEntry?>, actions: RowActions, onPick: (slot: Int) -> Unit, onDismiss: () -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    AugurSheet(onDismiss = onDismiss) {
        Text("Replace a dock app", style = Augur.type.title2, color = c.text)
        Text("${app.label} takes its place. The dock never changes on its own.", style = Augur.type.footnote, color = c.textSecondary)
        Row(Modifier.padding(top = AugurSpace.space4, bottom = AugurSpace.space2).fillMaxWidth()) {
            dock.forEachIndexed { slot, d ->
                Column(
                    Modifier.weight(1f).pressable {
                        haptics.correction()
                        onPick(slot)
                    }.semantics { contentDescription = "Replace ${d?.label ?: "empty slot ${slot + 1}"}" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (d != null) AppIcon(d.key, 48.dp, null) { actions.appIcon(d, it) }
                    else Box(Modifier.size(48.dp).clip(CircleShape).background(c.accentSoft))
                    Text(
                        d?.label ?: "Empty",
                        style = Augur.type.caption.copy(fontWeight = FontWeight(400)),
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}
