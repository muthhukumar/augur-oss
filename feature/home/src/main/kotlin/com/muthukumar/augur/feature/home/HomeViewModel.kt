package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.AppLauncher
import com.muthukumar.augur.core.context.EventIngestor
import com.muthukumar.augur.core.context.HomeSession
import com.muthukumar.augur.core.context.Corrections
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.context.Permissions
import com.muthukumar.augur.core.context.RowController
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.data.AppMeta
import com.muthukumar.augur.core.data.Feedback
import com.muthukumar.augur.core.data.FeedbackKind
import com.muthukumar.augur.core.data.HomeDao
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.LearnDao
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.Mode
import com.muthukumar.augur.core.context.ModeDetectionJob
import com.muthukumar.augur.core.context.ModeRepository
import com.muthukumar.augur.core.data.PlaceDao
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.Cell
import com.muthukumar.augur.core.data.ProviderSize
import com.muthukumar.augur.core.data.SpanLimits
import com.muthukumar.augur.core.data.WidgetGrid
import com.muthukumar.augur.core.data.WidgetSlot
import com.muthukumar.augur.core.data.WidgetSlots
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.data.HomeLayouts
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.data.settings.AugurSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/** A widget on the grid. [info] is null when its app is gone: the cell shows "App removed". */
data class StackWidget(
    val id: Int,
    val info: AppWidgetProviderInfo?,
    val pkg: String,
    val label: String,
    val appLabel: String,
    val pinnedUntil: Long?,
    /** Sizes it may take on this grid, in cells. */
    val limits: SpanLimits,
)

/** One place on the grid: a widget alone, or a smart stack ([members] > 1) that shares [cell]. */
data class WidgetGroup(val key: Int, val cell: Cell, val members: List<StackWidget>) {
    val isStack get() = members.size > 1
    val limits: SpanLimits get() = members.drop(1).fold(members.first().limits) { a, w -> a.intersect(w.limits) }
}

/** The grid as measured on this screen: [cols] columns of [cellW] × [cellH] dp, at most [maxRows] rows. */
data class GridSpec(val cols: Int, val cellW: Float, val cellH: Float, val maxRows: Int)

/** A required permission that is off, and the feature it disables (spec: permission-missing state). */
enum class MissingPermission(val title: String, val body: String) {
    USAGE("Usage access is off", "No suggestions until it's back. Tap to turn it on."),
    ACTIVITY("Physical activity is off", "Augur can't tell walking from driving. Tap to turn it on."),
    LOCATION("Precise location is off", "Augur can't tell your places apart. Tap to turn it on."),
}

sealed interface HomeCard {
    data class Permission(val missing: MissingPermission) : HomeCard
    data class Gap(val gapTs: Long, val range: String) : HomeCard
    data class Message(val text: String) : HomeCard
    /** After the 5th visit to an unnamed place; asked once per place. */
    data class PlaceName(val placeId: Long, val visits: Int) : HomeCard
    /** The first week after onboarding: the row started from seeded usage history. */
    data object FirstRun : HomeCard
    /** ModeDetector found a routine: "Save this routine as a mode?" with its label ("Weekdays 09–11 · Office"). */
    data class ModeProposal(val modeId: Long, val label: String) : HomeCard
    /**
     * Sunday evening: this week's top-4 hit rate as "N times in 10", the change from last week
     * ([lastInTen] null when last week had too few launches) and this week's corrections.
     */
    data class Score(val weekStart: Long, val inTen: Int, val lastInTen: Int?, val corrections: Int) : HomeCard
}

/** What covers home right now. Home (the button) closes all of them. */
sealed interface Overlay {
    data object None : Overlay
    data object Search : Overlay
    data object Context : Overlay
    data object WidgetPicker : Overlay
    data class DockPicker(val slot: Int) : Overlay
    /** Long-press on a predicted app or shortcut. */
    data class Action(val entry: RowEntry) : Overlay
    /** "Pin to dock" with a full dock: tap the dock app to replace. */
    data class DockReplace(val app: AppEntry) : Overlay
    /** Long-press on empty space: Edit home, Why this layout, Settings. */
    data object HomeMenu : Overlay
    /** Every tile (launcher step 4), from the home menu or the strip's menu. */
    data object Tiles : Overlay
    /** Hold on the clipboard chip: the other apps that take the clip (step 5). */
    data class ClipMenu(val chip: com.muthukumar.augur.core.context.ClipChip) : Overlay
    /** Long-press on a strip chip: why, Not now, hide. */
    data class TileMenu(val s: com.muthukumar.augur.core.context.TileSuggestion) : Overlay
    /** A tile that needs a small sheet: timer lengths, brightness, the Capture app. */
    data class TileSheet(val tile: com.muthukumar.augur.core.context.Tile) : Overlay
}

/**
 * Edit mode: a draft of the layout and of the main dock (all 7 slots, so shrinking the dock and
 * growing it again loses nothing). Done saves both; Cancel and Back drop them.
 */
data class EditState(
    val layout: HomeLayout,
    val dock: List<String?>,
    val selected: HomeZone? = null,
    /** An ABAB experiment is scheduled or running: the row's size stays as it is. */
    val rowLocked: Boolean = false,
    /** A mode with its own dock applies now (its name): edit mode shows and edits the main dock. */
    val modeDock: String? = null,
    /** The widget group (its key) selected on the grid: it shows resize handles. */
    val widget: Int? = null,
)

private const val PEOPLE_LINE = 4
private val RowControllerVersion = com.muthukumar.augur.core.context.RowController.MODEL_VERSION

data class ContextInfo(
    val readAt: String,
    val place: String,
    val placeDetail: String,
    val hourBlock: String,
    val hourDetail: String,
    val motion: String,
    val motionDetail: String,
    /** Rungs FlagController (or an override) has on; L0 until the first replay. */
    val rungsOn: Set<String> = setOf("L0"),
    val mode: String = "None",
    val modeDetail: String = "No routines detected yet",
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: AppCatalog,
    private val launcher: AppLauncher,
    private val session: HomeSession,
    private val permissionsReader: Permissions,
    private val homeDao: HomeDao,
    private val log: LogDao,
    private val placeDao: PlaceDao,
    private val settings: SettingsStore,
    val widgetHost: WidgetHost,
    private val rows: RowController,
    private val corrections: Corrections,
    private val scorecard: com.muthukumar.augur.core.context.Scorecard,
    private val modes: ModeRepository,
    private val learn: LearnDao,
    private val dockStore: com.muthukumar.augur.core.context.DockStore,
    val tiles: com.muthukumar.augur.core.context.TileController,
    private val clips: com.muthukumar.augur.core.context.ClipWatcher,
    private val ongoingStore: com.muthukumar.augur.core.context.OngoingStore,
    private val people: com.muthukumar.augur.core.context.PeopleSource,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModel(), EditControls {

    val apps: StateFlow<List<AppEntry>> = catalog.apps

    /** The prediction row and everything ranked with it. Changes only on return home (and the one allowed refinement). */
    val row: StateFlow<LiveRow?> = rows.row

    private val _permissions = MutableStateFlow(permissionsReader.read())
    val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

    /** Ticks on every return home, and each minute while home is visible (pin countdown, focus). */
    private val _now = MutableStateFlow(clock.millis())
    val now: StateFlow<Long> = _now.asStateFlow()

    /**
     * The confirmed mode the row was ranked in (the chip, and its dock and widget). It changes with
     * the row, so only on return home. Edits in Settings show up at once.
     */
    val mode: StateFlow<Mode?> = combine(rows.row, modes.modes) { r, all -> r?.mode?.let { m -> all.firstOrNull { it.id == m.id && it.confirmed } } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The saved layout. */
    val savedLayout: StateFlow<HomeLayout> = settings.data.map(HomeLayouts::of).stateIn(viewModelScope, SharingStarted.Eagerly, HomeLayout.DEFAULT)

    private val _edit = MutableStateFlow<EditState?>(null)
    /** Non-null while home is in edit mode. */
    val edit: StateFlow<EditState?> = _edit.asStateFlow()

    /** What home draws: the draft while editing (live preview), else the saved layout. */
    val layout: StateFlow<HomeLayout> = combine(savedLayout, _edit) { l, e -> e?.layout ?: l }
        .stateIn(viewModelScope, SharingStarted.Eagerly, HomeLayout.DEFAULT)

    /**
     * The dock at the layout's size: the draft while editing; else a mode's own dock while it
     * applies (its dock apps, in order); else the main dock.
     */
    val dock: StateFlow<List<AppEntry?>> = combine(catalog.apps, homeDao.appMeta(), mode, layout, _edit) { apps, meta, m, l, e ->
        val byPkg = apps.associateBy { it.pkg }
        val n = l.dockSlots
        val own = m?.dockPkgs.orEmpty()
        val pkgs = when {
            e != null -> e.dock.take(n)
            own.isNotEmpty() -> List(n) { own.getOrNull(it) }
            else -> dockStore.slots(meta, n)
        }
        pkgs.map { p -> p?.let { byPkg[it] } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _grid = MutableStateFlow<GridSpec?>(null)
    /** The grid's measure on this screen; null until home is laid out once. */
    val grid: StateFlow<GridSpec?> = _grid.asStateFlow()

    /** Home measured the widget zone ([widthDp] wide, on a screen [screenWidthDp] × [screenHeightDp]). */
    fun gridMeasured(widthDp: Float, screenWidthDp: Float, screenHeightDp: Float) {
        val cols = WidgetGrid.columns(screenWidthDp)
        val cellW = widthDp / cols
        val cellH = WidgetGrid.cellHeight(cellW)
        // Leave room under the grid for the row, dock and search: about half the screen.
        val spec = GridSpec(cols, cellW, cellH, maxRows = ((screenHeightDp * 0.5f) / cellH).toInt().coerceIn(2, 8))
        if (spec != _grid.value) _grid.value = spec
    }

    /** The edit-mode draft of the grid (all slots); null outside edit mode. Done saves it. */
    private val widgetDraft = MutableStateFlow<List<WidgetSlot>?>(null)
    /** The saved slots, made valid for this grid (what edits start from outside edit mode). */
    @Volatile private var savedSlots: List<WidgetSlot> = emptyList()

    private val normalizedSaved: Flow<List<WidgetSlot>> = combine(homeDao.widgets(), _grid.filterNotNull()) { slots, spec ->
        val out = WidgetSlots.normalize(slots, spec.cols) { s -> widgetHost.info(s.appWidgetId)?.let { limitsOf(it, spec) }?.let { it.defX to it.defY } ?: (2 to 2) }
        // Rows from before the grid (or a grid with fewer columns) are saved once in their new place.
        if (out != slots) viewModelScope.launch { homeDao.upsertWidgets(out) }
        savedSlots = out
        out
    }

    /** What the grid shows: the draft while editing, else the saved layout. */
    val widgetGroups: StateFlow<List<WidgetGroup>> = combine(normalizedSaved, widgetDraft, catalog.apps, _grid.filterNotNull()) { saved, draft, apps, spec ->
        WidgetSlots.groups(draft ?: saved).map { g ->
            WidgetGroup(g.first().stack, with(WidgetSlots) { g.first().cell }, g.map { it.toWidget(apps, spec) })
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val transient = MutableStateFlow<HomeCard.Message?>(null)
    /** The scorecard, computed while home is hidden on Sunday evenings (so it's ready on return). */
    private val score = MutableStateFlow<HomeCard.Score?>(null)
    private val dismissedPermission = MutableStateFlow<MissingPermission?>(null)

    /** Never more than one card; the most urgent wins. Read on return home (`now` ticks then). */
    val card: StateFlow<HomeCard?> = combine(
        combine(_permissions, log.gaps(), settings.data, transient, dismissedPermission) { p, gaps, s, message, dismissed ->
            message ?: permissionCard(p, dismissed) ?: gapCard(gaps.map { it.ts }, s) ?: firstRunCard(s)
        },
        placeDao.places(), settings.data, _now, combine(learn.modes(), score) { m, sc -> m to sc },
    ) { card, places, s, now, (all, sc) ->
        // Place naming, a mode proposal, then the scorecard outrank the first-run card, but not warnings.
        if (card != null && card != HomeCard.FirstRun) card
        else placeCard(places, s) ?: modeCard(all, places, s, now) ?: scoreCard(sc, s, now) ?: card
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Focus hours right now: the end time ("13:00"), or null outside focus hours. */
    val focusUntil: StateFlow<String?> = combine(settings.data, _now) { s, now -> focusUntil(s, now) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _overlay = MutableStateFlow<Overlay>(Overlay.None)
    val overlay: StateFlow<Overlay> = _overlay.asStateFlow()

    /** Provider whose bind Android refused; the picker shows the reason under it. */
    private val _bindRefused = MutableStateFlow<String?>(null)
    val bindRefused: StateFlow<String?> = _bindRefused.asStateFlow()

    fun show(o: Overlay) {
        _bindRefused.value = null
        _overlay.value = o
    }

    fun closeOverlays() {
        // Search closing keeps window focus, so a clip copied inside it is looked at here.
        if (_overlay.value == Overlay.Search) windowFocused()
        _overlay.value = Overlay.None
    }

    fun bindRefused(info: AppWidgetProviderInfo) {
        _bindRefused.value = info.provider.flattenToString()
    }

    private val _visit = MutableStateFlow(0)
    /** Counts returns home: the row's page and the widget stack reset on each. */
    val visit: StateFlow<Int> = _visit.asStateFlow()

    fun onResume() {
        _visit.value++
        _permissions.value = permissionsReader.read()
        _now.value = clock.millis()
        transient.value = null
        viewModelScope.launch { runCatching { tiles.refresh() } }
        resumedAt = clock.millis()
        rows.onShown()
        visitStart = clock.millis()
        launchedThisVisit = false
    }

    private var resumedAt = 0L

    /**
     * The first frame after `onResume` is on screen: now run ingestion (spec trigger:
     * `HomeActivity.onResume`). Started a frame later so it doesn't compete with that frame for CPU.
     */
    fun firstFrameDrawn() {
        session.onHomeShown(canIngest = _permissions.value.usageAccess, shownAt = resumedAt)
    }

    /** Home left the screen (an app opened, or the screen turned off). */
    fun onStop() {
        // An app opened from a peek (its widget, or Open) leaves home: that peek opened the app.
        if (_peek.value != null) { peekOpened = true; endPeek() }
        recordDwell()
        rows.onHidden()
        refreshScore()
    }

    private fun refreshScore() {
        val now = clock.millis()
        // From an hour before the evening starts, so the first return home after 18:00 has it.
        if (!scorecard.isSundayEvening(now + 60 * 60 * 1000L)) { score.value = null; return }
        viewModelScope.launch {
            val w = runCatching { scorecard.weeks(now) }.getOrNull() ?: return@launch
            val rate = w.thisWeek.top4
            score.value = if (rate == null || w.thisWeek.homeLaunches < com.muthukumar.augur.core.context.Scorecard.MIN_LAUNCHES) null
            else HomeCard.Score(
                weekStart = w.thisWeekStart,
                inTen = com.muthukumar.augur.core.context.Scorecard.inTen(rate),
                lastInTen = w.lastWeek.top4?.takeIf { w.lastWeek.homeLaunches >= com.muthukumar.augur.core.context.Scorecard.MIN_LAUNCHES }
                    ?.let(com.muthukumar.augur.core.context.Scorecard::inTen),
                corrections = w.thisWeek.corrections,
            )
        }
    }

    private fun scoreCard(sc: HomeCard.Score?, s: AugurSettings, now: Long): HomeCard? =
        sc?.takeIf { scorecard.isSundayEvening(now) && s.scorecardDismissedWeek != it.weekStart }

    fun onTouch() = rows.onTouch()

    // ---------------------------------------------------------------- widget dwell

    private var visitStart = 0L
    private var launchedThisVisit = false
    /** Per group (its key): the widget showing and since when. */
    private val showing = HashMap<Int, Pair<StackWidget, Long>>()
    private var widgetTappedThisVisit = false

    /** Group [group] shows [w] from now (first shown, or swiped to); null when the group is gone. */
    fun widgetShown(group: Int, w: StackWidget?) {
        if (w == null) { showing.remove(group); return }
        if (showing[group]?.first?.id == w.id) return
        showing[group] = w to clock.millis()
    }

    /** Spec: dwell ≥ 2 s with no launch counts 0.3 for each widget that was showing. */
    private fun recordDwell() {
        if (!launchedThisVisit && !widgetTappedThisVisit) {
            val now = clock.millis()
            val dwelt = showing.values.filter { (w, since) -> w.info != null && now - maxOf(since, visitStart) >= DWELL_MS }.map { it.first }
            if (dwelt.isNotEmpty()) viewModelScope.launch { dwelt.forEach { feedback(FeedbackKind.WIDGET_DWELL, it) } }
        }
        widgetTappedThisVisit = false
    }

    fun tick() {
        _now.value = clock.millis()
    }

    // ---------------------------------------------------------------- launching

    /** Returns false if the app couldn't start; home then shows why. */
    suspend fun launch(app: AppEntry, source: LaunchSource, slot: Int?, bounds: Rect?, opts: Bundle? = null): Boolean {
        launchedThisVisit = true
        val ok = launcher.launch(app, source, slot, bounds, opts)
        if (!ok) transient.value = HomeCard.Message("${app.label} isn't installed anymore.")
        return ok
    }

    suspend fun launch(s: ShortcutEntry, bounds: Rect?, opts: Bundle? = null, source: LaunchSource = LaunchSource.SEARCH, slot: Int? = null): Boolean {
        launchedThisVisit = true
        val ok = launcher.launch(s, source, slot, bounds, opts)
        if (!ok) transient.value = HomeCard.Message("${s.label} isn't available anymore.")
        return ok
    }

    /** A predicted app or shortcut: from the row (slots 1–8) or the zero-query grid (source SEARCH). */
    suspend fun launch(e: RowEntry, source: LaunchSource, slot: Int?, bounds: Rect?, opts: Bundle?): Boolean {
        if (source == LaunchSource.PREDICTION_ROW && slot != null) rows.launched(e.key, slot) // bounce detection
        val s = e.shortcut
        return if (s != null) launch(s, bounds, opts, source, slot) else launch(e.app, source, slot, bounds, opts)
    }

    /** Typed-search ties break by blended p (spec). */
    fun p(key: String): Double = rows.latest()?.p?.get(key) ?: 0.0

    /** Ranks 1–8 for this moment, for the zero-query grid (read when search opens). */
    fun suggested(): List<RowEntry> = rows.latest()?.top8.orEmpty()

    /**
     * The widget a stack shows on return home: a pinned member until its pin runs out, else the
     * mode's default widget while it applies, else the member ranked first.
     */
    fun bestIn(g: WidgetGroup): Int? {
        val now = clock.millis()
        g.members.firstOrNull { (it.pinnedUntil ?: 0) > now }?.let { return it.id }
        val ids = g.members.map { it.id }.toSet()
        mode.value?.widgetId?.takeIf { it in ids }?.let { return it }
        return rows.latest()?.widgets?.firstOrNull { it.widgetId in ids }?.widgetId
    }

    /** The widget to show on return home: the mode's default widget while it applies, else the one ranked first. */
    fun bestWidget(): Int? {
        val r = rows.latest()
        val own = mode.value?.widgetId?.takeIf { id -> widgetGroups.value.any { g -> g.members.any { it.id == id } } }
        return own ?: r?.widgets?.firstOrNull()?.widgetId
    }

    /** Place of the latest ranking, for "Never here". */
    fun placeNow(): Pair<Boolean, String?> = rows.latest().let { (it?.ctx?.placeId != null) to it?.placeName }

    fun zeroQueryShown() = rows.zeroQueryShown()

    // ---------------------------------------------------------------- corrections (action sheet)

    /** Spec: each action writes a `Feedback` row and applies immediately: the slot clears, the rest waits. */
    fun notNow(e: RowEntry) = correct(e) { corrections.notNow(e.key, it.snapshot) }

    fun neverHere(e: RowEntry) = correct(e) { corrections.neverHere(e.key, it.snapshot) }

    /** Pins the app (a shortcut's app) to the first free dock slot, or asks which dock app to replace. */
    fun pinToDock(e: RowEntry) {
        if (dock.value.isEmpty()) {
            _overlay.value = Overlay.None
            transient.value = HomeCard.Message("The dock is off. Turn it on in Edit home.")
            return
        }
        val free = dock.value.indexOfFirst { it == null }
        if (free < 0) {
            _overlay.value = Overlay.DockReplace(e.app)
            return
        }
        pinPredicted(e.app, free)
    }

    /** Pin from the row: the PIN feedback row, then the dock slot. The app leaves the row (docked apps aren't candidates). */
    fun pinPredicted(app: AppEntry, slot: Int) = viewModelScope.launch {
        rows.latest()?.let { corrections.pin(app.pkg, it.snapshot) }
        pinToDock(app, slot).join()
        rows.clear(app.pkg)
    }

    fun appInfo(e: RowEntry, bounds: Rect?) = appInfo(e.app, bounds)

    fun appInfo(app: AppEntry, bounds: Rect? = null) {
        _overlay.value = Overlay.None
        runCatching { catalog.openAppInfo(app, bounds) }
    }

    // ---------------------------------------------------------------- step 5: clip chip, ongoing pill, people, peek

    /** The clipboard chip for a clip copied in the last 10 minutes, offered once (idea 1). */
    val clip: StateFlow<com.muthukumar.augur.core.context.ClipChip?> = clips.chip

    /** Home has window focus: it may look at the clipboard's description now. */
    fun windowFocused() { viewModelScope.launch { runCatching { clips.check() } } }

    fun openClip(chip: com.muthukumar.augur.core.context.ClipChip, t: com.muthukumar.augur.core.context.ClipTarget, start: (android.content.Intent) -> Boolean, done: (Boolean) -> Unit) =
        viewModelScope.launch {
            launchedThisVisit = true
            _overlay.value = Overlay.None
            val ok = clips.open(chip, t, start)
            if (!ok) transient.value = HomeCard.Message("${t.label} couldn't open that.")
            done(ok)
        }

    fun dismissClip() { _overlay.value = Overlay.None; clips.dismiss() }

    /** The newest task in progress (idea 4), unless the pill is off in Settings. */
    val ongoing: StateFlow<com.muthukumar.augur.core.context.Ongoing?> =
        combine(ongoingStore.current, settings.data) { o, s -> o.takeIf { !s.ongoingPillOff } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun openOngoing(o: com.muthukumar.augur.core.context.Ongoing, done: (Boolean) -> Unit) = viewModelScope.launch {
        launchedThisVisit = true
        done(ongoingStore.open(o))
    }

    fun ongoingApp(o: com.muthukumar.augur.core.context.Ongoing): AppEntry? = catalog.find(o.pkg)

    /**
     * The People line in zero-query search (idea 3): up to 4 people, by the engine's p, then who
     * messaged last, then the conversation that changed last.
     */
    suspend fun people(): List<ShortcutEntry> {
        val all = runCatching { people.all() }.getOrDefault(emptyList())
        if (all.isEmpty()) return emptyList()
        val heard = runCatching { people.lastHeard() }.getOrDefault(emptyMap())
        val p = rows.latest()?.p.orEmpty()
        return all.sortedWith(
            compareByDescending<com.muthukumar.augur.core.context.Person> { p[it.key] ?: 0.0 }
                .thenByDescending { heard[it.sender] ?: 0L }
                .thenByDescending { it.shortcut.changedTs },
        ).take(PEOPLE_LINE).map { it.shortcut }
    }

    /** The People line was shown: logged like the zero-query grid (surface PEOPLE). */
    fun peopleShown(list: List<ShortcutEntry>) {
        if (list.isEmpty()) return
        val p = rows.latest()?.p.orEmpty()
        val mask = rows.latest()?.rungMask ?: 0
        viewModelScope.launch {
            val id = session.screenOnId()
            log.insertShown(list.mapIndexed { i, s ->
                com.muthukumar.augur.core.data.Shown(0, id, com.muthukumar.augur.core.data.ShownSurface.PEOPLE, i + 1, s.pkg, s.id, null, (p[s.candKey] ?: 0.0).toFloat(), mask, RowControllerVersion)
            })
        }
    }

    /** A peek (idea 6): the app held, from the row ([entry]) or the dock ([dockSlot]) or search, and where its icon is (window px). */
    data class Peek(val app: AppEntry, val entry: RowEntry?, val dockSlot: Int?, val anchor: androidx.compose.ui.geometry.Rect?, val fromSearch: Boolean = false)

    private val _peek = MutableStateFlow<Peek?>(null)
    val peek: StateFlow<Peek?> = _peek.asStateFlow()
    private var peekOpened = false
    /** The widget the open peek shows, if one is bound (a peek without one isn't counted). */
    private var peekWidgetShown: Int? = null

    /** The widget each app peeks with. */
    val peekWidgets: StateFlow<Map<String, com.muthukumar.augur.core.data.PeekWidget>> =
        homeDao.peekWidgets().map { l -> l.associateBy { it.pkg } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    @Volatile private var providerCache: List<AppWidgetProviderInfo>? = null

    /** The widgets [pkg] offers, for its first peek. */
    fun peekProviders(pkg: String): List<AppWidgetProviderInfo> =
        (providerCache ?: runCatching { widgetHost.providers() }.getOrDefault(emptyList()).also { providerCache = it })
            .filter { it.provider.packageName == pkg }

    fun startPeek(p: Peek) {
        _overlay.value = Overlay.None
        providerCache = null
        peekOpened = false
        peekWidgetShown = peekWidgets.value[p.app.pkg]?.appWidgetId?.takeIf { widgetHost.info(it) != null }
        _peek.value = p
    }

    /** The hold turned into a drag: it was never a peek. */
    fun cancelPeek() { _peek.value = null }

    /** The peek closed: a peek that showed a widget and didn't open the app is a saved launch. */
    fun endPeek() {
        val p = _peek.value ?: return
        _peek.value = null
        val widget = peekWidgetShown ?: return
        val kind = if (peekOpened) FeedbackKind.PEEK_OPENED else FeedbackKind.PEEK_SAVED
        viewModelScope.launch { log.insertFeedback(Feedback(0, clock.millis(), kind, p.app.pkg, widget, session.contextId())) }
    }

    /** "Open" in a peek. */
    fun openFromPeek(p: Peek, bounds: Rect?, opts: Bundle?, done: (Boolean) -> Unit) = viewModelScope.launch {
        peekOpened = true
        val s = p.entry?.shortcut
        val ok = if (s != null) launch(s, bounds, opts, LaunchSource.PEEK) else launch(p.app, LaunchSource.PEEK, null, bounds, opts)
        done(ok)
    }

    /** The peek widget for [pkg] is bound ([id]); one replaced is freed. */
    fun setPeek(pkg: String, id: Int, info: AppWidgetProviderInfo) = viewModelScope.launch {
        peekWidgets.value[pkg]?.appWidgetId?.takeIf { it != id }?.let { runCatching { widgetHost.delete(it) } }
        homeDao.upsertPeek(com.muthukumar.augur.core.data.PeekWidget(pkg, id, info.provider.flattenToString()))
        if (_peek.value?.app?.pkg == pkg) peekWidgetShown = id
    }

    /** "Change widget" in a peek: forget it, so the peek asks again. */
    fun resetPeek(pkg: String) = viewModelScope.launch {
        peekWidgets.value[pkg]?.let { runCatching { widgetHost.delete(it.appWidgetId) }; homeDao.deletePeek(pkg) }
        peekWidgetShown = null
    }

    fun peekWidgetInfo(id: Int): AppWidgetProviderInfo? = widgetHost.info(id)

    // ---------------------------------------------------------------- tiles (launcher step 4)

    val tileStates: StateFlow<Map<com.muthukumar.augur.core.context.Tile, com.muthukumar.augur.core.context.TileState>> = tiles.states
    val tileSettings: StateFlow<com.muthukumar.augur.core.data.settings.TileSettings> =
        settings.data.map { it.tiles }.stateIn(viewModelScope, SharingStarted.Eagerly, com.muthukumar.augur.core.data.settings.TileSettings.getDefaultInstance())

    /**
     * Runs [tile] (its `TileUse` row is written first). [start] starts an activity and says whether
     * it could. Returns false when nothing happened, so home can give the reject haptic.
     */
    suspend fun useTile(tile: com.muthukumar.augur.core.context.Tile, source: com.muthukumar.augur.core.data.TileSource, start: (android.content.Intent) -> Boolean): Boolean {
        val out = tiles.use(tile, source)
        return when (out) {
            com.muthukumar.augur.core.context.TileOutcome.Done -> true
            is com.muthukumar.augur.core.context.TileOutcome.Start -> {
                _overlay.value = Overlay.None
                start(out.intent).also { if (!it) transient.value = HomeCard.Message("No app on this phone handles ${tile.label}.") }
            }
            is com.muthukumar.augur.core.context.TileOutcome.Sheet -> { _overlay.value = Overlay.TileSheet(out.tile); true }
            is com.muthukumar.augur.core.context.TileOutcome.Grant -> {
                _overlay.value = Overlay.None
                start(out.intent)
                false
            }
            is com.muthukumar.augur.core.context.TileOutcome.Failed -> { transient.value = HomeCard.Message(out.message); false }
        }
    }

    fun useTileAsync(tile: com.muthukumar.augur.core.context.Tile, source: com.muthukumar.augur.core.data.TileSource, start: (android.content.Intent) -> Boolean, done: (Boolean) -> Unit) =
        viewModelScope.launch { done(useTile(tile, source, start)) }

    /** Strip chip → Not now: hidden in this context bucket for 2 hours, like an app. */
    fun notNowTile(t: com.muthukumar.augur.core.context.TileSuggestion) {
        val r = rows.latest() ?: return
        _overlay.value = Overlay.None
        rows.clear(t.key)
        viewModelScope.launch { corrections.notNow(t.key, r.snapshot) }
    }

    /** Strip chip → Hide this action: never offered again (Settings → Home brings it back). */
    fun hideTile(t: com.muthukumar.augur.core.context.Tile) {
        _overlay.value = Overlay.None
        rows.clear(t.key)
        viewModelScope.launch {
            settings.updateData { s -> if (t.id in s.tiles.hiddenList) s else s.toBuilder().setTiles(s.tiles.toBuilder().addHidden(t.id)).build() }
        }
    }

    /** Double-tap on empty space: lock, when the option is on and the lock service is running. */
    fun doubleTapLock() = viewModelScope.launch {
        if (tileSettings.value.doubleTapOff) return@launch
        if (!com.muthukumar.augur.core.context.AugurLockService.running) {
            transient.value = HomeCard.Message("To lock with a double-tap, turn on Augur screen lock in Accessibility settings.")
            return@launch
        }
        tiles.use(com.muthukumar.augur.core.context.Tile.LOCK, com.muthukumar.augur.core.data.TileSource.DOUBLE_TAP)
    }

    fun setCapture(pkg: String) = viewModelScope.launch { tiles.setCapture(pkg) }

    private fun correct(e: RowEntry, write: suspend (LiveRow) -> Unit) {
        val r = rows.latest() ?: return
        _overlay.value = Overlay.None
        rows.clear(e.key)
        viewModelScope.launch { write(r) }
    }

    suspend fun shortcuts(): List<ShortcutEntry> = catalog.shortcuts()
    suspend fun icon(app: AppEntry, px: Int): Bitmap? = catalog.icon(app, px)
    suspend fun icon(s: ShortcutEntry, px: Int): Bitmap? = catalog.shortcutIcon(s, px)

    // ---------------------------------------------------------------- dock

    /** Puts [app] in dock [slot], replacing whatever was there (in the mode's own dock while it shows). */
    fun pinToDock(app: AppEntry, slot: Int) = viewModelScope.launch {
        _overlay.value = Overlay.None
        modeWithDock()?.let { m ->
            val list = dock.value.map { it?.pkg }.toMutableList()
            list.replaceAll { if (it == app.pkg) null else it }
            list[slot] = app.pkg
            learn.updateMode(m.copy(dockPkgs = list.filterNotNull()))
            return@launch
        }
        homeDao.unpin(app.pkg)
        homeDao.clearSlot(slot)
        val meta = homeDao.appMeta(app.pkg) ?: AppMeta(app.pkg, app.label, app.installedTs, null, false, emptyList())
        homeDao.upsertAppMeta(meta.copy(label = app.label, pinnedSlot = slot))
    }

    fun unpin(app: AppEntry) = viewModelScope.launch {
        val m = modeWithDock()
        if (m != null) learn.updateMode(m.copy(dockPkgs = m.dockPkgs - app.pkg)) else homeDao.unpin(app.pkg)
    }

    private fun modeWithDock(): Mode? = mode.value?.takeIf { it.dockPkgs.isNotEmpty() }

    // ---------------------------------------------------------------- edit mode

    fun startEdit(widget: Int? = null) = viewModelScope.launch {
        _overlay.value = Overlay.None
        widgetDraft.value = savedSlots
        val s = settings.data.first()
        val meta = homeDao.appMetaList()
        _edit.value = EditState(
            layout = HomeLayouts.of(s),
            dock = dockStore.slots(meta, HomeLayout.MAX_DOCK),
            rowLocked = com.muthukumar.augur.core.context.rowSizeLockedAt(s, clock.millis()),
            modeDock = modeWithDock()?.name,
            selected = if (widget != null) HomeZone.WIDGETS else null,
            widget = widget,
        )
    }

    override fun editLayout(f: (HomeLayout) -> HomeLayout) {
        _edit.value = _edit.value?.let { e ->
            val next = f(e.layout).normalized()
            e.copy(layout = if (e.rowLocked && next.rowSlots != e.layout.rowSlots) next.copy(rowSlots = e.layout.rowSlots) else next)
        }
    }

    override fun select(z: HomeZone?) { _edit.value = _edit.value?.copy(selected = z, widget = _edit.value?.widget?.takeIf { z == HomeZone.WIDGETS }) }

    /** Selects widget group [key] on the grid (null clears it); the widgets zone is selected with it. */
    fun selectWidget(key: Int?) { _edit.value = _edit.value?.copy(selected = HomeZone.WIDGETS, widget = key) }

    /** Dock slot [from] moved to [to] in the draft (the others shift). */
    fun editDockMove(from: Int, to: Int) {
        _edit.value = _edit.value?.let { e ->
            val list = e.dock.toMutableList()
            if (from !in list.indices || to !in list.indices) return
            list.add(to, list.removeAt(from))
            e.copy(dock = list)
        }
    }

    /** Puts [app] in draft dock [slot] (null empties it); the same app elsewhere in the dock moves. */
    fun editDockSlot(slot: Int, app: AppEntry?) {
        _overlay.value = Overlay.None
        _edit.value = _edit.value?.let { e ->
            val list = e.dock.toMutableList()
            if (app != null) list.replaceAll { if (it == app.pkg) null else it }
            list[slot] = app?.pkg
            e.copy(dock = list)
        }
    }

    override fun cancelEdit() {
        _edit.value = null
        widgetDraft.value = null
    }

    override fun saveEdit() { viewModelScope.launch {
        val e = _edit.value ?: return@launch
        settings.updateData { s ->
            // The lock is checked again here: an experiment could have been started meanwhile.
            val keep = com.muthukumar.augur.core.context.rowSizeLockedAt(s, clock.millis())
            HomeLayouts.write(s, if (keep) e.layout.copy(rowSlots = HomeLayouts.of(s).rowSlots) else e.layout)
        }
        dockStore.write(e.dock)
        widgetDraft.value?.let { homeDao.upsertWidgets(it) }
        _edit.value = null
        widgetDraft.value = null
    } }

    /** The Home button: leaves edit mode keeping what you changed, and closes everything else. */
    fun homePressed() {
        if (_edit.value != null) saveEdit()
        closeOverlays()
    }

    /** An app dropped on dock [slot]: from the row it is a pin (a PIN feedback row), from search a plain dock change. */
    fun drop(item: DragItem, slot: Int) {
        if (item.entry != null) pinPredicted(item.app, slot) else pinToDock(item.app, slot)
    }

    // ---------------------------------------------------------------- widgets

    /** The slots edits start from: the draft in edit mode, else the saved layout. */
    private fun slotsNow(): List<WidgetSlot> = widgetDraft.value ?: savedSlots

    /** In edit mode an edit changes the draft (Done saves it); otherwise it is saved at once. */
    private fun applySlots(next: List<WidgetSlot>) {
        if (_edit.value != null && widgetDraft.value != null) widgetDraft.value = next
        else {
            savedSlots = next
            viewModelScope.launch { homeDao.upsertWidgets(next) }
        }
    }

    /**
     * A bound widget joins the grid: at [at] (dropped from the picker; widgets in the way move), or at
     * the first free spot at [spans] (the size chip) or its default size.
     */
    fun addWidget(id: Int, info: AppWidgetProviderInfo, at: Cell? = null, spans: Pair<Int, Int>? = null) = viewModelScope.launch {
        val spec = _grid.value ?: GridSpec(4, 90f, 90f, 6)
        val l = limitsOf(info, spec)
        val size = spans?.let { l.clampX(it.first) to l.clampY(it.second) } ?: (l.defX to l.defY)
        val order = (homeDao.widgetList().maxOfOrNull { it.order } ?: -1) + 1
        val next = WidgetSlots.add(slotsNow(), WidgetSlot(id, info.provider.flattenToString(), order, null), size, at, spec.cols)
        if (_edit.value != null && widgetDraft.value != null) {
            widgetDraft.value = next
            // Saved now, so Cancel keeps the bound widget; the others keep their saved places.
            homeDao.upsertWidget(next.first { it.appWidgetId == id })
        } else {
            savedSlots = next
            homeDao.upsertWidgets(next)
        }
        _overlay.value = Overlay.None
    }

    fun removeWidget(id: Int) = viewModelScope.launch {
        val saved = WidgetSlots.remove(savedSlots, id)
        widgetDraft.value = widgetDraft.value?.let { WidgetSlots.remove(it, id) }
        savedSlots = saved
        homeDao.deleteWidget(id)
        homeDao.upsertWidgets(saved)
        widgetHost.delete(id)
        _edit.value = _edit.value?.let { e -> if (e.widget == id) e.copy(widget = null) else e }
    }

    /** Group [key] moved or resized to [cell]; widgets in the way move to free spots. */
    fun placeGroup(key: Int, cell: Cell) {
        val cols = _grid.value?.cols ?: return
        applySlots(WidgetSlots.move(slotsNow(), key, cell, cols))
    }

    /** Group [moving] dropped on group [target]: they become one smart stack. */
    fun stackOnto(moving: Int, target: Int) {
        applySlots(WidgetSlots.join(slotsNow(), moving, target))
        _edit.value = _edit.value?.copy(widget = target)
    }

    /** Widget [id] leaves its stack for the first free spot. */
    fun unstack(id: Int) {
        val spec = _grid.value ?: return
        applySlots(WidgetSlots.split(slotsNow(), id, spec.cols) { s -> widgetHost.info(s.appWidgetId)?.let { limitsOf(it, spec) }?.let { it.defX to it.defY } ?: (2 to 2) })
    }

    fun pinWidget(w: StackWidget) = viewModelScope.launch {
        homeDao.pinWidget(w.id, clock.millis() + PIN_MS)
        feedback(FeedbackKind.WIDGET_PIN, w)
        _now.value = clock.millis()
    }

    fun unpinWidget(w: StackWidget) = viewModelScope.launch { homeDao.pinWidget(w.id, null) }

    fun widgetTapped(w: StackWidget) = viewModelScope.launch {
        widgetTappedThisVisit = true
        feedback(FeedbackKind.WIDGET_TAP, w)
    }

    /** "Why this?" for a widget: its pin, or the reason it ranks where it does now. */
    fun widgetWhy(w: StackWidget): String {
        val until = w.pinnedUntil?.takeIf { it > clock.millis() }
        if (until != null) return "Pinned until ${DateTimeFormatter.ofPattern("HH:mm").withZone(zone).format(Instant.ofEpochMilli(until))}"
        val ranked = rows.latest()?.widgets.orEmpty()
        val i = ranked.indexOfFirst { it.widgetId == w.id }
        val why = ranked.getOrNull(i)?.why
        return when {
            why != null -> why
            i == 0 && ranked.size > 1 -> "First in your stack. Augur learns from taps, pins and swipes."
            else -> "Augur learns which widget you need from taps, pins and swipes."
        }
    }
    fun widgetSwiped(w: StackWidget) = viewModelScope.launch { feedback(FeedbackKind.WIDGET_SWIPE, w) }

    private suspend fun feedback(kind: FeedbackKind, w: StackWidget) {
        log.insertFeedback(Feedback(0, clock.millis(), kind, w.pkg, w.id, session.contextId()))
    }

    /** The provider's sizes in cells of this grid. */
    fun limitsOf(info: AppWidgetProviderInfo, spec: GridSpec): SpanLimits {
        val d = context.resources.displayMetrics.density
        val mode = info.resizeMode
        return WidgetGrid.limits(
            ProviderSize(
                minWidth = info.minWidth / d, minHeight = info.minHeight / d,
                minResizeWidth = info.minResizeWidth / d, minResizeHeight = info.minResizeHeight / d,
                maxResizeWidth = info.maxResizeWidth / d, maxResizeHeight = info.maxResizeHeight / d,
                resizeHorizontal = mode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0,
                resizeVertical = mode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0,
                targetCellWidth = info.targetCellWidth, targetCellHeight = info.targetCellHeight,
            ),
            spec.cols, spec.maxRows, spec.cellW, spec.cellH,
        )
    }

    private fun WidgetSlot.toWidget(apps: List<AppEntry>, spec: GridSpec): StackWidget {
        val info = widgetHost.info(appWidgetId)
        val pkg = info?.provider?.packageName ?: android.content.ComponentName.unflattenFromString(provider)?.packageName ?: provider
        val appLabel = apps.firstOrNull { it.pkg == pkg }?.label ?: pkg
        // A widget whose app is gone keeps its cell; it can't be resized.
        val fixed = SpanLimits(spanX, spanY, spanX, spanY, spanX, spanY)
        return StackWidget(
            id = appWidgetId,
            info = info,
            pkg = pkg,
            label = info?.loadLabel(context.packageManager) ?: appLabel,
            appLabel = appLabel,
            pinnedUntil = pinnedUntil,
            limits = info?.let { limitsOf(it, spec) } ?: fixed,
        )
    }

    // ---------------------------------------------------------------- cards

    fun dismiss(card: HomeCard) = viewModelScope.launch {
        when (card) {
            is HomeCard.Message -> transient.value = null
            is HomeCard.Permission -> dismissedPermission.value = card.missing
            is HomeCard.Gap -> settings.updateData { it.toBuilder().setDismissedGapTs(card.gapTs).build() }
            is HomeCard.PlaceName -> promptedPlace(card.placeId)
            HomeCard.FirstRun -> settings.updateData { it.toBuilder().setFirstRunDismissed(true).build() }
            is HomeCard.ModeProposal -> snoozeMode(card.modeId) // a swipe is "Not now"
            is HomeCard.Score -> settings.updateData { it.toBuilder().setScorecardDismissedWeek(card.weekStart).build() }
        }
    }

    /** "Save" on the mode card: the routine becomes a confirmed mode (rename it in Settings). */
    fun saveMode(card: HomeCard.ModeProposal) = viewModelScope.launch {
        learn.mode(card.modeId)?.let { learn.updateMode(it.copy(confirmed = true, confirmedTs = clock.millis())) }
    }

    /** "Not now" on the mode card: asked again next week. */
    fun snoozeMode(modeId: Long) = viewModelScope.launch {
        val sig = learn.mode(modeId)?.signature ?: return@launch
        val until = clock.millis() + MODE_SNOOZE_MS
        settings.updateData { s ->
            val keep = s.modeSnoozedList.filter { it.signature != sig }
            s.toBuilder().clearModeSnoozed().addAllModeSnoozed(keep)
                .addModeSnoozed(com.muthukumar.augur.core.data.settings.ModeSnooze.newBuilder().setSignature(sig).setUntilTs(until)).build()
        }
    }

    private fun modeCard(all: List<Mode>, places: List<com.muthukumar.augur.core.data.Place>, s: AugurSettings, now: Long): HomeCard? {
        val snoozed = s.modeSnoozedList.filter { it.untilTs > now }.map { it.signature }.toSet()
        val m = all.firstOrNull { !it.confirmed && it.signature !in snoozed } ?: return null
        val names = places.associate { it.id to it.name }
        return HomeCard.ModeProposal(m.id, ModeDetectionJob.label(m) { names[it] })
    }

    /** "Home" or "Office" from the place-naming card. */
    fun namePlace(card: HomeCard.PlaceName, name: String) = viewModelScope.launch {
        placeDao.allPlaces().firstOrNull { it.id == card.placeId }?.let { placeDao.updatePlace(it.copy(name = name)) }
        promptedPlace(card.placeId)
    }

    private suspend fun promptedPlace(id: Long) {
        settings.updateData { if (id in it.placePromptedList) it else it.toBuilder().addPlacePrompted(id).build() }
    }

    private fun placeCard(places: List<com.muthukumar.augur.core.data.Place>, s: AugurSettings): HomeCard? =
        places.firstOrNull { it.name == null && it.visitCount >= PLACE_PROMPT_VISITS && it.id !in s.placePromptedList }
            ?.let { HomeCard.PlaceName(it.id, it.visitCount) }

    private fun firstRunCard(s: AugurSettings): HomeCard? =
        if (s.onboardedTs > 0 && !s.firstRunDismissed && clock.millis() - s.onboardedTs < FIRST_RUN_MS) HomeCard.FirstRun else null

    private fun permissionCard(p: PermissionState, dismissed: MissingPermission?): HomeCard? {
        val missing = when {
            !p.usageAccess -> MissingPermission.USAGE
            !p.activityRecognition -> MissingPermission.ACTIVITY
            !p.preciseLocation -> MissingPermission.LOCATION
            else -> return null
        }
        return if (missing == dismissed) null else HomeCard.Permission(missing)
    }

    /**
     * The newest gap that is still a real hole, newest first. Rows written by the older, looser
     * rule (a screen-on logged a moment after the first resume, or a reboot) are skipped here, and
     * so are holes whose screen-on arrived in a later ingest.
     */
    private suspend fun gapCard(gapTs: List<Long>, s: AugurSettings): HomeCard? {
        val now = clock.millis()
        for (ts in gapTs) {
            if (ts <= s.dismissedGapTs || now - ts > GAP_CARD_MAX_AGE_MS) return null
            val end = log.firstEventAfter(ts) ?: continue
            if (log.screenOnBetween(end, end + EventIngestor.GAP_SCREEN_WINDOW_MS)) continue
            return gapCardAt(ts, end)
        }
        return null
    }

    private fun gapCardAt(gapTs: Long, end: Long): HomeCard {
        val day = DateTimeFormatter.ofPattern("EEE HH:mm").withZone(zone)
        val time = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
        return HomeCard.Gap(gapTs, "${day.format(Instant.ofEpochMilli(gapTs))}–${time.format(Instant.ofEpochMilli(end))}")
    }

    // ---------------------------------------------------------------- context sheet

    suspend fun contextInfo(): ContextInfo {
        val screenOn = log.latestScreenOn()
        val ctx = screenOn?.let { log.context(it.contextId) }
        val time = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
        val readAt = time.format(Instant.ofEpochMilli(ctx?.ts ?: clock.millis()))
        val place = ctx?.placeId?.let { id -> placeDao.allPlaces().firstOrNull { it.id == id } }
        val how = ctx?.hourOfWeek ?: HourOfWeek.of(clock.millis(), zone)
        val day = DAYS[how / 24]
        val h = how % 24
        val s = settings.data.first()
        val motionSince = if (s.motionSinceTs > 0) "Since ${time.format(Instant.ofEpochMilli(s.motionSinceTs))}" else "No transition yet"
        val m = mode.value
        val names = placeDao.allPlaces().associate { it.id to it.name }
        return ContextInfo(
            mode = m?.name ?: "None",
            modeDetail = when {
                m != null -> "Confirmed ${DateTimeFormatter.ofPattern("d MMM").withZone(zone).format(Instant.ofEpochMilli(m.confirmedTs ?: m.proposedTs))} · ${ModeDetectionJob.label(m) { names[it] }}"
                learn.modeList().any { it.confirmed } -> "None of your modes matches right now"
                else -> "No routines detected yet"
            },
            readAt = readAt,
            place = place?.let { it.name ?: "Place ${it.id}" } ?: "Unknown",
            placeDetail = place?.let { (if (it.bssids.isNotEmpty()) "Wi-Fi" else "Location") + " · ${it.visitCount} visits" }
                ?: "Not learned yet",
            hourBlock = "$day %02d:00–%02d:00".format(h, (h + 1) % 24),
            hourDetail = "Hour ${how + 1} of 168",
            motion = (ctx?.motion?.name ?: "UNKNOWN").lowercase().replaceFirstChar { it.uppercase() },
            motionDetail = motionSince,
            rungsOn = com.muthukumar.augur.core.context.EngineFlags.live(s, clock.millis()).enabled.map { it.name }.toSet(),
        )
    }

    // ---------------------------------------------------------------- focus hours

    private fun focusUntil(s: AugurSettings, now: Long): String? {
        val t = Instant.ofEpochMilli(now).atZone(zone)
        val day = t.dayOfWeek.value - 1
        val minute = t.hour * 60 + t.minute
        val f = s.focusDaysList.firstOrNull { it.day == day && it.enabled } ?: return null
        if (minute !in f.startMin until f.endMin) return null
        return "%02d:%02d".format(f.endMin / 60, f.endMin % 60)
    }

    companion object {
        const val PIN_MS = 60 * 60 * 1000L
        const val GAP_CARD_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        const val FIRST_RUN_MS = 7L * 24 * 60 * 60 * 1000
        const val PLACE_PROMPT_VISITS = 5
        const val DWELL_MS = 2_000L
        const val MODE_SNOOZE_MS = 7L * 24 * 60 * 60 * 1000
        private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    }
}
