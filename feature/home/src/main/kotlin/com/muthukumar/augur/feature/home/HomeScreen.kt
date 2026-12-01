package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.data.SearchPosition
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSheet
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.AugurTransitions
import com.muthukumar.augur.core.design.Glyph
import com.muthukumar.augur.core.design.SheetRow
import com.muthukumar.augur.core.design.homeGlass
import com.muthukumar.augur.core.design.homeTextStyle
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** What home needs from its activity: things that start other screens or need activity results. */
interface HomeActions {
    /** Bind [info] and add it at [at] (dropped on the grid) or the first free spot, at [spans] cells. */
    fun addWidget(info: AppWidgetProviderInfo, at: com.muthukumar.augur.core.data.Cell? = null, spans: Pair<Int, Int>? = null)
    fun fixPermission(missing: MissingPermission)
    fun expandNotifications()
    fun openLogger()
    fun openSettings()
    /** The free band above home's zones (window px), for the rhythm wallpaper to fit into. */
    fun wallpaperSpace(top: Int, bottom: Int) = Unit
    /** Settings → Wallpaper (home menu). */
    fun openWallpaper() = openSettings()
    /** Settings → Scorecard: this week's numbers and corrections. */
    fun openScorecard()
    /** Starts [intent] from the activity (tiles: settings panels, clock, calendar, grant screens). False if nothing handles it. */
    fun startIntent(intent: android.content.Intent): Boolean
    /** Step 5, peek: bind [info] as [pkg]'s peek widget (asking for the bind if needed). */
    fun bindPeek(pkg: String, info: AppWidgetProviderInfo) = Unit
}

/**
 * Home: one screen, bottom-anchored so the row, dock and search never move (M0 layout):
 * mode chip → widget stack → 0–1 card → prediction row → dock → search.
 */
@Composable
fun HomeScreen(vm: HomeViewModel, actions: HomeActions) {
    val apps by vm.apps.collectAsStateWithLifecycle()
    val dock by vm.dock.collectAsStateWithLifecycle()
    val widgetGroups by vm.widgetGroups.collectAsStateWithLifecycle()
    val card by vm.card.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val focusUntil by vm.focusUntil.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val overlay by vm.overlay.collectAsStateWithLifecycle()
    val refused by vm.bindRefused.collectAsStateWithLifecycle()
    val row by vm.row.collectAsStateWithLifecycle()
    val visit by vm.visit.collectAsStateWithLifecycle()
    val layout by vm.layout.collectAsStateWithLifecycle()
    val edit by vm.edit.collectAsStateWithLifecycle()
    val tileStates by vm.tileStates.collectAsStateWithLifecycle()
    val tileSettings by vm.tileSettings.collectAsStateWithLifecycle()
    val clipChip by vm.clip.collectAsStateWithLifecycle()
    val ongoing by vm.ongoing.collectAsStateWithLifecycle()
    val peek by vm.peek.collectAsStateWithLifecycle()
    val editing = edit != null
    val haptics = rememberAugurHaptics()
    val launchOptions = rememberLaunchOptions()
    val scope = rememberCoroutineScope()
    val swipe = with(LocalDensity.current) { 48.dp.toPx() }
    val drag = remember { DockDrag() }
    // A widget dragged out of the picker: released over the grid, it is bound and placed there.
    val widgetDrop = remember { WidgetDrop() }
    widgetDrop.onDrop = { item, cell ->
        if (cell != null) {
            haptics.correction()
            actions.addWidget(item.info, cell, item.spanX to item.spanY)
        }
    }
    drag.onDrop = {
        drag.end()?.let { (item, slot) ->
            if (slot != null) {
                haptics.correction()
                vm.drop(item, slot)
            }
            if (item.fromSearch) vm.closeOverlays()
        }
    }
    // Runs in the view model's scope: a tile can outlive the sheet or search it was tapped in.
    val useTile: (com.muthukumar.augur.core.context.Tile, com.muthukumar.augur.core.data.TileSource) -> Unit = { t, source ->
        vm.useTileAsync(t, source, actions::startIntent) { ok -> if (ok) haptics.correction() else haptics.reject() }
    }
    val rowActions = remember(vm, launchOptions) {
        object : RowActions {
            override suspend fun appIcon(app: AppEntry, px: Int) = vm.icon(app, px)
            override suspend fun entryIcon(e: com.muthukumar.augur.core.context.RowEntry, px: Int) =
                e.shortcut?.let { vm.icon(it, px) } ?: vm.icon(e.app, px)
            override fun open(e: com.muthukumar.augur.core.context.RowEntry, bounds: androidx.compose.ui.geometry.Rect?) {
                scope.launch {
                    if (!vm.launch(e, LaunchSource.PREDICTION_ROW, e.slot, launchOptions.rect(bounds), launchOptions.bundle(bounds))) haptics.reject()
                }
            }
            override fun menu(e: com.muthukumar.augur.core.context.RowEntry) = peek(e, null)
            override fun peek(e: com.muthukumar.augur.core.context.RowEntry, anchor: androidx.compose.ui.geometry.Rect?) {
                if (vm.peek.value?.entry?.key != e.key) vm.startPeek(HomeViewModel.Peek(e.app, e, null, anchor))
            }
            override fun cancelPeek() = vm.cancelPeek()
            override fun drop() = drag.onDrop()
        }
    }
    val peekStarter = remember(vm) {
        object : PeekStarter {
            override fun start(app: AppEntry, entry: com.muthukumar.augur.core.context.RowEntry?, anchor: androidx.compose.ui.geometry.Rect?) {
                if (vm.peek.value?.app?.pkg != app.pkg) vm.startPeek(HomeViewModel.Peek(app, entry, null, anchor, fromSearch = true))
            }
            override fun cancel() = vm.cancelPeek()
        }
    }

    // Pin countdown and focus hours move on while home is visible; ranking never does.
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            vm.tick()
        }
    }
    androidx.activity.compose.BackHandler(enabled = editing) { vm.cancelEdit() }

    CompositionLocalProvider(LocalDockDrag provides drag, LocalPeek provides peekStarter) {
    // The first touch anywhere freezes the row until home is left (no refinement after it).
    var root by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    var contentTop by remember { mutableStateOf(0) }
    var searchBottom by remember { mutableStateOf(0) }
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { root = it }.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    if (awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).type ==
                        androidx.compose.ui.input.pointer.PointerEventType.Press
                    ) vm.onTouch()
                }
            }
        },
    ) {
        HomeScrim()
        Column(
            Modifier
                .fillMaxSize()
                .pointerInput(editing) {
                    if (editing) return@pointerInput
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onVerticalDrag = { change, dy ->
                            total += dy
                            change.consume()
                        },
                        onDragEnd = {
                            when {
                                total < -swipe -> vm.show(Overlay.Search)
                                total > swipe -> actions.expandNotifications()
                            }
                        },
                    )
                }
                .pointerInput(editing) {
                    detectTapGestures(
                        onTap = { if (editing) vm.select(null) },
                        // Double-tap empty space to lock (on by default; needs the lock service).
                        onDoubleTap = if (editing || tileSettings.doubleTapOff) null else { _ -> vm.doubleTapLock() },
                        onLongPress = {
                            if (editing) return@detectTapGestures
                            haptics.longPress()
                            vm.show(Overlay.HomeMenu)
                        },
                    )
                }
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = AugurSpace.space4),
            verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Marks the top of the bottom-anchored zones: the free band ends here (rhythm wallpaper).
            Spacer(Modifier.fillMaxWidth().height(0.dp).onGloballyPositioned { contentTop = it.positionInWindow().y.toInt() })
            // Mode chip: the confirmed mode, plus the focus glyph and end time during focus hours.
            AnimatedVisibility(!editing && (mode != null || focusUntil != null), enter = AugurTransitions.cardEnter(), exit = AugurTransitions.fadeExit()) {
                Column {
                    ModeChip(mode, focusUntil) { vm.show(Overlay.Context) }
                    Spacer(Modifier.height(AugurSpace.space2))
                }
            }
            // Edit mode also frames the zones that are on screen but empty (cards); a top search bar stays at the top.
            val zones = if (editing) layout.order.filter { !layout.isHidden(it) && !(it == HomeZone.SEARCH && layout.search == SearchPosition.TOP) } else layout.visible
            val reorder = rememberZoneReorder(vm, zones)
            zones.forEachIndexed { index, zone ->
              // Keyed by zone: a reorder moves the zone's composition (and its drag) with it.
              androidx.compose.runtime.key(zone) {
                val gap = if (editing) EDIT_GAP else if (index == 0) 0.dp else ZONE_GAP
                val content: @Composable () -> Unit = {
                    when (zone) {
                        HomeZone.WIDGETS -> Box(Modifier.semantics { traversalIndex = 0f }) {
                            WidgetGridZone(
                                vm, widgetGroups, now, visit,
                                editing = edit?.selected == HomeZone.WIDGETS,
                                selected = edit?.widget,
                                drop = widgetDrop,
                                onAdd = { vm.show(Overlay.WidgetPicker) },
                            )
                        }
                        HomeZone.CARD -> if (editing) EditCardPlaceholder() else CardZone(vm, actions, card)
                        HomeZone.ROW -> Column {
                            // Step 5: the ongoing pill and the clipboard chip, above the strip.
                            AnimatedVisibility(!editing && (ongoing != null || clipChip != null), enter = AugurTransitions.cardEnter(), exit = AugurTransitions.fadeExit()) {
                                NowLine(
                                    ongoing, ongoing?.let(vm::ongoingApp), clipChip,
                                    appIcon = { a, px -> vm.icon(a, px) },
                                    onOngoing = { o -> vm.openOngoing(o) { ok -> if (ok) haptics.correction() else haptics.reject() } },
                                    onClip = { c -> vm.openClip(c, c.best, actions::startIntent) { ok -> if (ok) haptics.correction() else haptics.reject() } },
                                    onClipMenu = { c -> vm.show(Overlay.ClipMenu(c)) },
                                    modifier = Modifier.padding(bottom = AugurSpace.space2).semantics { traversalIndex = 0.4f },
                                )
                            }
                            // The actions strip sits above the row and is ranked with it (launcher step 4).
                            val strip = row?.tiles.orEmpty()
                            AnimatedVisibility(!editing && strip.isNotEmpty(), enter = AugurTransitions.cardEnter(), exit = AugurTransitions.fadeExit()) {
                                TileStrip(
                                    strip, tileStates,
                                    onUse = { useTile(it, com.muthukumar.augur.core.data.TileSource.STRIP) },
                                    onMenu = { vm.show(Overlay.TileMenu(it)) },
                                    modifier = Modifier.padding(bottom = AugurSpace.space2).semantics { traversalIndex = 0.5f },
                                )
                            }
                            PredictionRow(row, visit, rowActions, layout, Modifier.semantics { traversalIndex = 1f })
                        }
                        HomeZone.DOCK -> Dock(
                            dock = dock,
                            vm = vm,
                            layout = layout,
                            editing = edit?.selected == HomeZone.DOCK,
                            modifier = Modifier.semantics { traversalIndex = 2f },
                            onLaunch = { app, slot, bounds ->
                                scope.launch {
                                    if (!vm.launch(app, LaunchSource.DOCK, slot, launchOptions.rect(bounds), launchOptions.bundle(bounds))) haptics.reject()
                                }
                            },
                        )
                        HomeZone.SEARCH -> SearchPill(Modifier.semantics { traversalIndex = 3f }) { if (!editing) vm.show(Overlay.Search) }
                    }
                }
                if (editing) {
                    EditFrame(
                        zone = zone,
                        selected = edit?.selected == zone,
                        // The dock's icons take touches while it is selected (drag to reorder).
                        // So do the selected grid's widgets (drag to move, handles to resize).
                        passThrough = (zone == HomeZone.DOCK || zone == HomeZone.WIDGETS) && edit?.selected == zone,
                        reorder = reorder,
                        modifier = Modifier.padding(top = gap),
                        onSelect = { haptics.detent(); vm.select(zone) },
                        content = content,
                    )
                } else if (zone == HomeZone.CARD) {
                    if (card != null) Box(Modifier.padding(top = gap)) { content() }
                } else {
                    Box(Modifier.padding(top = gap)) { content() }
                }
              }
            }
        }

        // Search at the top of the screen (layout option); the bottom stack is unchanged by it.
        // Drawn after the full-screen gesture column, which would otherwise take its taps.
        // In edit mode the panel covers it; its position is in the panel.
        if (layout.search == SearchPosition.TOP && !editing) {
            SearchPill(
                Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = AugurSpace.space2)
                    .onGloballyPositioned { searchBottom = (it.positionInWindow().y + it.size.height).toInt() },
            ) { vm.show(Overlay.Search) }
        }
        val statusTop = WindowInsets.statusBars.getTop(androidx.compose.ui.platform.LocalDensity.current)
        val freeTop = if (layout.search == SearchPosition.TOP && !editing) maxOf(searchBottom, statusTop) else statusTop
        // Not while editing: the edit panel and frames come and go; the band settles on Done.
        LaunchedEffect(freeTop, contentTop, editing) {
            if (!editing && contentTop > freeTop) {
                delay(300) // let zone animations settle before the wallpaper redraws
                actions.wallpaperSpace(freeTop, contentTop)
            }
        }

        if (editing) EditPanel(
            vm, edit!!, layout, Modifier.align(if (edit?.selected == HomeZone.WIDGETS) Alignment.BottomCenter else Alignment.TopCenter), onAddWidget = { vm.show(Overlay.WidgetPicker) },
            widget = widgetGroups.firstOrNull { it.key == edit?.widget },
            onRemoveWidget = { haptics.correction(); vm.removeWidget(it) },
            onUnstack = { haptics.correction(); vm.unstack(it) },
        )

        AnimatedVisibility(
            visible = overlay == Overlay.Search,
            enter = AugurTransitions.screenEnter(),
            exit = AugurTransitions.screenExit(),
        ) {
            // While an app is dragged out of search, search fades away but stays composed (the drag lives in it).
            val hidden = drag.item?.fromSearch == true
            Box(Modifier.graphicsLayer { alpha = if (hidden) 0f else 1f }) {
                SearchScreen(vm, apps, launchOptions, onTile = { vm.closeOverlays(); useTile(it, com.muthukumar.augur.core.data.TileSource.SEARCH) }, onClose = vm::closeOverlays)
            }
        }

        // The dragged app follows the finger; the dock slot under it lights up.
        drag.item?.let { item ->
            val r = root
            val p = r?.windowToLocal(drag.pointer) ?: drag.pointer
            val half = with(LocalDensity.current) { (DRAG_ICON / 2).toPx() }
            Box(
                Modifier
                    .offset { IntOffset((p.x - half).roundToInt(), (p.y - half * 2.4f).roundToInt()) }
                    .graphicsLayer { scaleX = 1.1f; scaleY = 1.1f; shadowElevation = 12f; shape = CircleShape; clip = false },
            ) {
                AppIcon(item.app.key, DRAG_ICON, null) { vm.icon(item.app, it) }
            }
        }

        when (val o = overlay) {
            Overlay.HomeMenu -> HomeMenu(
                onActions = { vm.show(Overlay.Tiles) },
                onLock = { vm.closeOverlays(); useTile(com.muthukumar.augur.core.context.Tile.LOCK, com.muthukumar.augur.core.data.TileSource.MENU) },
                onEdit = { haptics.correction(); vm.startEdit() },
                onWhy = { vm.show(Overlay.Context) },
                onSettings = { vm.closeOverlays(); actions.openSettings() },
                onWallpaper = { vm.closeOverlays(); actions.openWallpaper() },
                onDismiss = vm::closeOverlays,
            )
            Overlay.Context -> ContextSheet(vm, onDismiss = vm::closeOverlays, onLogger = {
                vm.closeOverlays()
                actions.openLogger()
            }, onSettings = {
                vm.closeOverlays()
                actions.openSettings()
            }, onScorecard = {
                vm.closeOverlays()
                actions.openScorecard()
            })
            Overlay.WidgetPicker -> WidgetPicker(vm, refused, widgetDrop, onPick = { info, spans -> actions.addWidget(info, null, spans) }, onDismiss = vm::closeOverlays)
            is Overlay.DockPicker -> DockPicker(vm, apps, onPick = { if (editing) vm.editDockSlot(o.slot, it) else vm.pinToDock(it, o.slot) }, onDismiss = vm::closeOverlays)
            is Overlay.Action -> ActionSheet(
                e = o.entry,
                placeName = vm.placeNow().second,
                placeKnown = vm.placeNow().first,
                dockFull = dock.none { it == null },
                rowSize = layout.rowSlots,
                actions = rowActions,
                onNotNow = { vm.notNow(o.entry) },
                onNeverHere = { vm.neverHere(o.entry) },
                onPin = { vm.pinToDock(o.entry) },
                onAppInfo = { vm.appInfo(o.entry, null) },
                onDismiss = vm::closeOverlays,
            )
            is Overlay.DockReplace -> DockReplaceSheet(o.app, dock, rowActions, onPick = { slot -> vm.pinPredicted(o.app, slot) }, onDismiss = vm::closeOverlays)
            Overlay.Tiles -> TilesSheet(tileStates, tileSettings.hiddenList.toSet(), onUse = { useTile(it, com.muthukumar.augur.core.data.TileSource.SHEET) }, onDismiss = vm::closeOverlays)
            is Overlay.ClipMenu -> ClipMenuSheet(
                o.chip,
                onPick = { t -> vm.openClip(o.chip, t, actions::startIntent) { ok -> if (ok) haptics.correction() else haptics.reject() } },
                onDismissChip = { haptics.correction(); vm.dismissClip() },
                onDismiss = vm::closeOverlays,
            )
            is Overlay.TileMenu -> TileMenuSheet(
                o.s,
                onNotNow = { haptics.correction(); vm.notNowTile(o.s) },
                onHide = { haptics.correction(); vm.hideTile(o.s.tile) },
                onAll = { vm.show(Overlay.Tiles) },
                onDismiss = vm::closeOverlays,
            )
            is Overlay.TileSheet -> when (o.tile) {
                com.muthukumar.augur.core.context.Tile.TIMER -> TimerSheet(onStart = { m ->
                    vm.closeOverlays()
                    val ok = actions.startIntent(if (m == null) vm.tiles.timerAppIntent() else vm.tiles.timerIntent(m))
                    if (ok) haptics.correction() else haptics.reject()
                }, onDismiss = vm::closeOverlays)
                com.muthukumar.augur.core.context.Tile.BRIGHTNESS -> BrightnessSheet(
                    initial = remember { vm.tiles.brightness() }, adaptive = remember { vm.tiles.adaptiveBrightness() },
                    onLevel = vm.tiles::setBrightness, onAdaptive = vm.tiles::setAdaptive, onDismiss = vm::closeOverlays,
                )
                com.muthukumar.augur.core.context.Tile.CAPTURE -> CaptureSheet(remember { vm.tiles.captureTargets() }, onPick = { t ->
                    vm.closeOverlays()
                    vm.setCapture(t.pkg)
                    if (actions.startIntent(vm.tiles.captureIntent(t.pkg))) haptics.correction() else haptics.reject()
                }, onDismiss = vm::closeOverlays)
                else -> Unit
            }
            else -> Unit
        }

        // Step 5, peek: above everything but a drag; a drag from the hold closes it.
        peek?.let { p ->
            val origin = root?.let { r -> r.localToWindow(androidx.compose.ui.geometry.Offset.Zero) } ?: androidx.compose.ui.geometry.Offset.Zero
            val place = vm.placeNow()
            PeekLayer(
                vm, p, origin, place.second, place.first,
                actions = object : PeekActions {
                    override fun open(p: HomeViewModel.Peek) { vm.openFromPeek(p, launchOptions.rect(p.anchor), launchOptions.bundle(p.anchor)) { ok ->
                        if (!ok) haptics.reject()
                        if (p.fromSearch) vm.closeOverlays()
                    } }
                    override fun notNow(e: com.muthukumar.augur.core.context.RowEntry) { vm.endPeek(); vm.notNow(e) }
                    override fun neverHere(e: com.muthukumar.augur.core.context.RowEntry) { vm.endPeek(); vm.neverHere(e) }
                    override fun pin(e: com.muthukumar.augur.core.context.RowEntry) { vm.endPeek(); vm.pinToDock(e) }
                    override fun appInfo(app: AppEntry) { vm.endPeek(); vm.appInfo(app) }
                    override fun removeFromDock(app: AppEntry) { vm.endPeek(); vm.unpin(app) }
                    override fun replaceInDock(slot: Int) { vm.endPeek(); vm.show(Overlay.DockPicker(slot)) }
                    override fun bind(pkg: String, info: AppWidgetProviderInfo) = actions.bindPeek(pkg, info)
                },
                rowActions = rowActions,
                onDismiss = vm::endPeek,
            )
            androidx.activity.compose.BackHandler { vm.endPeek() }
        }

        // A widget dragged from the picker follows the finger at its size on the grid.
        widgetDrop.item?.let { item ->
            val spec = vm.grid.collectAsStateWithLifecycle().value
            if (spec != null) {
                val r = root
                val p = r?.windowToLocal(widgetDrop.pointer) ?: widgetDrop.pointer
                val wDp = item.spanX * spec.cellW - com.muthukumar.augur.core.data.WidgetGrid.CELL_PAD
                val hDp = item.spanY * spec.cellH - com.muthukumar.augur.core.data.WidgetGrid.CELL_PAD
                val d = LocalDensity.current
                Box(
                    Modifier
                        .offset { IntOffset((p.x - with(d) { wDp.dp.toPx() } / 2).roundToInt(), (p.y - with(d) { hDp.dp.toPx() } / 2).roundToInt()) }
                        .size(wDp.dp, hDp.dp)
                        .graphicsLayer { scaleX = 1.04f; scaleY = 1.04f; shadowElevation = 16f; shape = RoundedCornerShape(20.dp); clip = true; alpha = 0.92f }
                        .background(Augur.colors.raised),
                ) {
                    item.preview?.let { androidx.compose.foundation.Image(it, null, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(6.dp)) }
                }
            }
        }
    }
    }
}

private val ZONE_GAP = 12.dp
private val DRAG_ICON = 56.dp

/** The one card (cards enter only on return home: the card flow changes then, never while visible). */
@Composable
private fun CardZone(vm: HomeViewModel, actions: HomeActions, card: HomeCard?) {
    val cardIn = AugurTransitions.cardEnter()
    val cardOut = AugurTransitions.fadeExit()
    AnimatedContent(
        targetState = card,
        transitionSpec = { cardIn togetherWith cardOut },
        contentKey = { it?.let { c -> c::class to (c as? HomeCard.Permission)?.missing } },
        label = "card",
    ) { c ->
        if (c != null) {
            HomeCardView(c, onClick = {
                when (c) {
                    is HomeCard.Permission -> actions.fixPermission(c.missing)
                    is HomeCard.ModeProposal -> vm.saveMode(c)
                    is HomeCard.Score -> actions.openScorecard()
                    is HomeCard.Gap -> vm.dismiss(c) // nothing to fix: a tap just clears it
                    else -> Unit
                }
            }, onDismiss = { vm.dismiss(c) }, onName = { name -> (c as? HomeCard.PlaceName)?.let { vm.namePlace(it, name) } })
        }
    }
}

/** Long-press on empty space: actions, lock, edit the layout, see why it looks like this, or open Settings. */
@Composable
private fun HomeMenu(onActions: () -> Unit, onLock: () -> Unit, onEdit: () -> Unit, onWhy: () -> Unit, onSettings: () -> Unit, onWallpaper: () -> Unit, onDismiss: () -> Unit) {
    AugurSheet(onDismiss = onDismiss) {
        SheetRow(AugurGlyphs.bolt, "Actions", "Flashlight, timer, Do Not Disturb and more", onClick = onActions) { Glyph(AugurGlyphs.chevR, 18.dp) }
        SheetRow(AugurGlyphs.lock, "Lock screen", "Or double-tap empty space", onClick = onLock)
        SheetRow(AugurGlyphs.pencil, "Edit home", "Move, resize and hide the row, dock, widgets and search", onClick = onEdit)
        SheetRow(AugurGlyphs.image, "Wallpaper", "Your rhythm, a photo, or the system picker", onClick = onWallpaper) { Glyph(AugurGlyphs.chevR, 18.dp) }
        SheetRow(AugurGlyphs.info, "Why this layout", "The context the row was ranked in", onClick = onWhy) { Glyph(AugurGlyphs.chevR, 18.dp) }
        SheetRow(AugurGlyphs.gear, "Settings", onClick = onSettings) { Glyph(AugurGlyphs.chevR, 18.dp) }
    }
}

/** Spec: wallpaper shows through, with a subtle scrim behind the bottom zones (from 52% down). */
@Composable
private fun HomeScrim() {
    val scrim = Augur.colors.homeScrim
    Box(
        Modifier.fillMaxSize().drawBehind {
            val top = size.height * 0.52f
            drawRect(
                Brush.verticalGradient(0f to Color.Transparent, 0.42f to scrim, 1f to scrim, startY = top, endY = size.height),
                topLeft = androidx.compose.ui.geometry.Offset(0f, top),
            )
        },
    )
}

/**
 * The 32 dp mode chip (M0): the confirmed mode with its glyph, and during focus hours a divider,
 * the focus glyph and the end time. With no mode it shows only "Focus until 13:00".
 */
@Composable
private fun ModeChip(mode: com.muthukumar.augur.core.data.Mode?, focusUntil: String?, onClick: () -> Unit) {
    val text = Augur.colors.homeText
    val label = listOfNotNull(mode?.let { "Mode ${it.name}" }, focusUntil?.let { "focus hours until $it" }).joinToString(", ")
    Box(Modifier.fillMaxWidth().padding(horizontal = AugurSize.gutter), contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier
                .height(AugurSize.modeChipHeight)
                .homeGlass(RoundedCornerShape(AugurRadius.radiusFull))
                .pressable(onClick = onClick)
                .semantics { contentDescription = "$label. Opens the context sheet." },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (mode != null) {
                    Glyph(modeGlyph(mode), AugurSize.iconSm, text)
                    Text(mode.name, style = homeTextStyle(Augur.type.caption))
                }
                if (focusUntil != null) {
                    if (mode != null) Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(14.dp).background(text.copy(alpha = 0.4f)))
                    Glyph(AugurGlyphs.focus, AugurSize.iconSm, text)
                    Text(if (mode != null) "until $focusUntil" else "Focus until $focusUntil", style = homeTextStyle(Augur.type.caption))
                }
            }
        }
    }
}

/** M0's mode glyphs: building (office), car (commute), moon (night), home; a clock otherwise. */
private fun modeGlyph(m: com.muthukumar.augur.core.data.Mode): androidx.compose.ui.graphics.vector.ImageVector {
    val sig = com.muthukumar.augur.engine.Signature.parse(m.signature)
    val name = m.name.lowercase()
    return when {
        sig?.motion == "VEHICLE" || "commute" in name -> AugurGlyphs.car
        "office" in name || "work" in name -> AugurGlyphs.building
        "home" in name -> AugurGlyphs.home
        "night" in name || (sig != null && (sig.block >= 11 || sig.block <= 2)) -> AugurGlyphs.moon
        else -> AugurGlyphs.clock
    }
}

/**
 * The dock: 0–7 slots, optional labels, S/M/L icons. Long-press → Remove / Replace; an app dragged
 * from the row or search drops onto a slot. In edit mode with the dock selected ([editing]), drag
 * an icon sideways to reorder (the draft, saved with Done).
 */
@Composable
private fun Dock(
    dock: List<AppEntry?>,
    vm: HomeViewModel,
    layout: com.muthukumar.augur.core.data.HomeLayout,
    editing: Boolean,
    modifier: Modifier,
    onLaunch: (AppEntry, Int, androidx.compose.ui.geometry.Rect?) -> Unit,
) {
    val haptics = rememberAugurHaptics()
    val drag = LocalDockDrag.current
    val hover = drag?.hover()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.padding(horizontal = AugurSize.gutter).fillMaxWidth()) {
        val cell = maxWidth / dock.size.coerceAtLeast(1)
        val icon = minOf(homeIcon(layout.iconSize), cell - 8.dp)
        val height = maxOf(AugurSize.dockHeight, icon + 16.dp) + if (layout.dockLabels) 18.dp else 0.dp
        val cellPx = with(density) { cell.toPx() }
        var dragging by remember { mutableStateOf<Int?>(null) }
        var dx by remember { mutableStateOf(0f) }
        Row(Modifier.fillMaxWidth().height(height)) {
            dock.forEachIndexed { slot, app ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .dockTarget(drag, slot)
                        .zIndex(if (dragging == slot) 1f else 0f)
                        .graphicsLayer { translationX = if (dragging == slot) dx else 0f },
                    contentAlignment = Alignment.Center,
                ) {
                    val lit = hover == slot
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .size(icon + 8.dp)
                                .clip(CircleShape)
                                .background(if (lit) Augur.colors.homeText.copy(alpha = 0.22f) else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (app == null) {
                                EmptyDockSlot(slot, icon) { vm.show(Overlay.DockPicker(slot)) }
                            } else if (editing) {
                                // Edit mode: drag sideways to reorder; each slot passed is one detent.
                                AppIcon(
                                    key = app.key,
                                    size = icon,
                                    contentDescription = "${app.label}, dock slot ${slot + 1}. Drag to reorder.",
                                    modifier = Modifier.pointerInput(slot, dock.size) {
                                        detectDragGestures(
                                            onDragStart = { dragging = slot; dx = 0f; haptics.longPress() },
                                            onDrag = { change, d ->
                                                change.consume()
                                                dx += d.x
                                                val from = dragging ?: return@detectDragGestures
                                                val to = (from + (dx / cellPx).roundToInt()).coerceIn(0, dock.lastIndex)
                                                if (to != from) {
                                                    vm.editDockMove(from, to)
                                                    dx -= (to - from) * cellPx
                                                    dragging = to
                                                    haptics.detent()
                                                }
                                            },
                                            onDragEnd = { dragging = null; dx = 0f },
                                            onDragCancel = { dragging = null; dx = 0f },
                                        )
                                    },
                                ) { vm.icon(app, it) }
                            } else {
                                val bounds = rememberBounds()
                                AppIcon(
                                    key = app.key,
                                    size = icon,
                                    contentDescription = "${app.label}, dock",
                                    modifier = Modifier
                                        .trackBounds(bounds)
                                        // Hold: peek (its widget, then Remove, Replace and App info).
                                        .pressable(onLongClick = {
                                            haptics.longPress()
                                            vm.startPeek(HomeViewModel.Peek(app, null, slot, bounds.value))
                                        }) { onLaunch(app, slot, bounds.value) },
                                ) { vm.icon(app, it) }
                            }
                        }
                        if (layout.dockLabels) {
                            Text(
                                app?.label.orEmpty(),
                                style = homeTextStyle(Augur.type.caption),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(cell).padding(horizontal = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDockSlot(slot: Int, iconSize: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val c = Augur.colors
    Box(
        Modifier
            .size(iconSize)
            .drawBehind {
                drawRoundRect(
                    color = c.homeText.copy(alpha = 0.35f),
                    cornerRadius = CornerRadius(size.minDimension / 2),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .clip(CircleShape)
            .pressable(onClick = onClick)
            .semantics { contentDescription = "Empty dock slot ${slot + 1}. Add an app." },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(AugurGlyphs.plus, AugurSize.iconMd, c.homeText.copy(alpha = 0.7f))
    }
}

@Composable
private fun SearchPill(modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .padding(horizontal = AugurSize.gutter)
            .fillMaxWidth()
            .height(AugurSize.searchHeight)
            .homeGlass(RoundedCornerShape(AugurRadius.radiusFull))
            .pressable(pressedScale = 0.98f, onClick = onClick, onClickLabel = "Search")
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Glyph(AugurGlyphs.search, AugurSize.iconMd, Augur.colors.homeText)
        Text("Search", style = Augur.type.body, color = Augur.colors.homeTextSecondary)
    }
}

// ---------------------------------------------------------------- cards

/** One 72 dp card. Tap acts on it; a sideways swipe past 40% of its width dismisses it. */
@Composable
private fun HomeCardView(card: HomeCard, onClick: () -> Unit, onDismiss: () -> Unit, onName: (String) -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var past by remember { mutableStateOf(false) }
    val motion = Augur.motion
    val (icon, title, body, tone) = when (card) {
        is HomeCard.Permission -> CardContent(AugurGlyphs.alert, card.missing.title, card.missing.body, Tone.DANGER)
        is HomeCard.Gap -> CardContent(AugurGlyphs.alert, "Some activity wasn't recorded", "${card.range}. Suggestions may be less sure today.", Tone.INFO)
        is HomeCard.Message -> CardContent(AugurGlyphs.alert, card.text, "Tap to dismiss.", Tone.PLAIN)
        is HomeCard.PlaceName -> CardContent(AugurGlyphs.pin, "Name this place? ${ordinal(card.visits)} visit", "", Tone.PLAIN)
        HomeCard.FirstRun -> CardContent(AugurGlyphs.sparkle, "Suggestions get better this week", "Started from 30 days of usage history. Swipe to dismiss.", Tone.PLAIN)
        is HomeCard.ModeProposal -> CardContent(AugurGlyphs.clock, "Save this routine as a mode?", card.label, Tone.PLAIN)
        is HomeCard.Score -> CardContent(AugurGlyphs.bars, "Your next app was in the row ${card.inTen} times in 10", scoreBody(card), Tone.PLAIN)
    }
    val (well, glyph) = when (tone) {
        Tone.DANGER -> c.dangerSoft to c.danger
        Tone.INFO -> c.infoSoft to c.info
        Tone.PLAIN -> c.accentSoft to c.text
    }
    BoxWithConstraints(Modifier.padding(horizontal = AugurSize.gutter).fillMaxWidth()) {
        val width = constraints.maxWidth.toFloat()
        val shape = RoundedCornerShape(AugurRadius.radiusMd)
        Row(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .graphicsLayer { alpha = 1f - (abs(offset.value) / width).coerceIn(0f, 1f) }
                .fillMaxWidth()
                .height(AugurSize.cardHeight)
                .clip(shape)
                .background(c.raised, shape)
                .border(1.dp, c.line, shape)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { d ->
                        scope.launch { offset.snapTo(offset.value + d) }
                        val now = abs(offset.value) > width * 0.4f
                        if (now != past) {
                            past = now
                            if (now) haptics.threshold() else haptics.thresholdCancel()
                        }
                    },
                    onDragStopped = { v ->
                        if (abs(offset.value) > width * 0.4f || abs(v) > 2000f) {
                            val dir = if (offset.value + v * 0.05f < 0) -1 else 1
                            offset.animateTo(dir * width, motion.drag())
                            onDismiss()
                        } else {
                            offset.animateTo(0f, motion.drag())
                        }
                        past = false
                    },
                )
                .let { m ->
                    when (card) {
                        is HomeCard.PlaceName, HomeCard.FirstRun, is HomeCard.ModeProposal -> m // acted on by its chips or buttons, or a swipe
                        else -> m.pressable(pressedScale = 0.98f) { if (card is HomeCard.Message) onDismiss() else onClick() }
                    }
                }
                .semantics {
                    customActions = listOf(CustomAccessibilityAction("Dismiss card") { onDismiss(); true })
                }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (card is HomeCard.Score) {
                // The M0 scorecard: "7/10" in place of the icon well.
                Text(
                    buildAnnotatedString {
                        append("${card.inTen}")
                        withStyle(SpanStyle(fontSize = 14.sp, fontWeight = FontWeight(500), color = c.textSecondary)) { append("/10") }
                    },
                    style = Augur.type.title1.copy(fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight(600), letterSpacing = (-0.6).sp, fontFeatureSettings = "tnum"),
                    color = c.text,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(56.dp).clearAndSetSemantics { },
                )
            } else {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(AugurRadius.radiusSm)).background(well), contentAlignment = Alignment.Center) {
                    Glyph(icon, AugurSize.iconMd, glyph)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = Augur.type.footnote.copy(fontWeight = FontWeight(600)), color = c.text, maxLines = if (card is HomeCard.ModeProposal) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (card is HomeCard.PlaceName) {
                    // Home / Office / Skip (asked once; a swipe is Skip).
                    Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Home", "Office").forEach { name ->
                            NameChip(name, ghost = false) {
                                haptics.correction()
                                onName(name)
                            }
                        }
                        NameChip("Skip", ghost = true, onClick = onDismiss)
                    }
                } else if (card is HomeCard.Score) {
                    // "Corrections (4)" is the link (the whole card opens the scorecard).
                    val link = "Corrections (${card.corrections})"
                    Text(
                        buildAnnotatedString {
                            append(body.removeSuffix(link))
                            withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append(link) }
                        },
                        style = Augur.type.caption.copy(fontWeight = FontWeight(400)), color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(body, style = Augur.type.caption.copy(fontWeight = FontWeight(400)), color = c.textSecondary, maxLines = if (card is HomeCard.ModeProposal) 1 else 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (card is HomeCard.Permission) Glyph(AugurGlyphs.chevR, AugurSize.iconMd)
            if (card is HomeCard.ModeProposal) {
                // Save confirms the mode; Not now asks again next week.
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.muthukumar.augur.core.design.CardButton("Save", primary = true) {
                        haptics.correction()
                        onClick()
                    }
                    com.muthukumar.augur.core.design.CardButton("Not now", primary = false, onClick = onDismiss)
                }
            }
        }
    }
}

/** A 28 dp chip on the place-naming card, inside a 48 dp touch target. */
@Composable
private fun NameChip(text: String, ghost: Boolean, onClick: () -> Unit) {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusFull)
    Box(Modifier.height(36.dp).pressable(onClick = onClick), contentAlignment = Alignment.Center) {
        Box(
            Modifier.height(28.dp).clip(shape).let { if (ghost) it else it.border(1.dp, c.lineStrong, shape) }.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = Augur.type.caption, color = if (ghost) c.textSecondary else c.text)
        }
    }
}

internal fun scoreBody(card: HomeCard.Score): String {
    val change = when {
        card.lastInTen == null -> "This week"
        card.inTen > card.lastInTen -> "This week · up from ${card.lastInTen} in 10"
        card.inTen < card.lastInTen -> "This week · down from ${card.lastInTen} in 10"
        else -> "This week · same as last week"
    }
    return "$change · Corrections (${card.corrections})"
}

private fun ordinal(n: Int): String {
    val suffix = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
    return "$n$suffix"
}

private enum class Tone { DANGER, INFO, PLAIN }
private data class CardContent(val icon: androidx.compose.ui.graphics.vector.ImageVector, val title: String, val body: String, val tone: Tone)

// ---------------------------------------------------------------- sheets

/** Long-press on empty home space: the context the layout was read in. */
@Composable
private fun ContextSheet(vm: HomeViewModel, onDismiss: () -> Unit, onLogger: () -> Unit, onSettings: () -> Unit, onScorecard: () -> Unit) {
    val c = Augur.colors
    val info by produceState<ContextInfo?>(null) { value = vm.contextInfo() }
    AugurSheet(onDismiss = onDismiss) {
        Text("Why this layout", style = Augur.type.title2, color = c.text)
        Text("Read when the screen turned on at ${info?.readAt ?: "…"}", style = Augur.type.footnote, color = c.textSecondary)
        Spacer(Modifier.height(AugurSpace.space2))
        val i = info
        KeyValue(AugurGlyphs.pin, "Place", i?.place ?: "…", i?.placeDetail.orEmpty())
        KeyValue(AugurGlyphs.clock, "Hour block", i?.hourBlock ?: "…", i?.hourDetail.orEmpty())
        KeyValue(AugurGlyphs.walk, "Motion", i?.motion ?: "…", i?.motionDetail.orEmpty())
        KeyValue(AugurGlyphs.building, "Mode", i?.mode ?: "…", i?.modeDetail.orEmpty())
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Glyph(AugurGlyphs.bars)
            Text("Rungs on", style = Augur.type.footnote, color = c.textSecondary, modifier = Modifier.width(84.dp))
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("L0", "L1", "L2", "L3", "L4").forEach { RungChip(it, on = i != null && it in i.rungsOn) }
                }
                Text(if (i == null || i.rungsOn.size <= 1) "Context rungs switch on once replay shows they help." else "Switched on by the weekly replay.", style = Augur.type.caption.copy(fontWeight = FontWeight(400)), color = c.textTertiary, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Box(Modifier.padding(top = 12.dp, bottom = 4.dp).fillMaxWidth().height(1.dp).background(c.line))
        SheetRow(AugurGlyphs.gear, "Settings", "Intelligence, experiment, places and modes", onClick = onSettings) {
            Glyph(AugurGlyphs.chevR, 18.dp)
        }
        SheetRow(AugurGlyphs.bars, "Scorecard", "This week's hit rate, unlock-to-app time and corrections", onClick = onScorecard) {
            Glyph(AugurGlyphs.chevR, 18.dp)
        }
        SheetRow(AugurGlyphs.database, "Logger", "Ingestion status, gaps and today's launches", onClick = onLogger) {
            Glyph(AugurGlyphs.chevR, 18.dp)
        }
    }
}

@Composable
private fun KeyValue(icon: androidx.compose.ui.graphics.vector.ImageVector, key: String, value: String, detail: String) {
    val c = Augur.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).drawBehind {
            drawLine(c.line, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), 1.dp.toPx())
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Glyph(icon)
        Text(key, style = Augur.type.footnote, color = c.textSecondary, modifier = Modifier.width(84.dp))
        Column {
            Text(value, style = Augur.type.bodyStrong, color = c.text)
            if (detail.isNotEmpty()) Text(detail, style = Augur.type.caption.copy(fontWeight = FontWeight(400)), color = c.textTertiary)
        }
    }
}

@Composable
private fun RungChip(name: String, on: Boolean) {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusXs)
    Text(
        name,
        style = Augur.type.caption.copy(fontFamily = Augur.type.mono.fontFamily),
        color = if (on) c.onAccent else c.textTertiary,
        modifier = Modifier
            .clip(shape)
            .background(if (on) c.accent else Color.Transparent, shape)
            .border(1.dp, if (on) c.accent else c.line, shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** Choose the app for a dock slot (empty slot tap, or Replace). */
@Composable
private fun DockPicker(vm: HomeViewModel, apps: List<AppEntry>, onPick: (AppEntry) -> Unit, onDismiss: () -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    AugurSheet(onDismiss = onDismiss) {
        Text("Choose a dock app", style = Augur.type.title2, color = c.text)
        Text("The dock never changes on its own.", style = Augur.type.footnote, color = c.textSecondary)
        LazyColumn(Modifier.padding(top = AugurSpace.space2).heightIn(max = 560.dp)) {
            items(apps, key = { it.key }) { app ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(AugurRadius.radiusSm))
                        .pressable(pressedScale = 0.98f) {
                            haptics.correction()
                            onPick(app)
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AppIcon(app.key, 36.dp, null) { vm.icon(app, it) }
                    Text(app.label, style = Augur.type.body, color = c.text)
                }
            }
        }
    }
}
