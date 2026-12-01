@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.muthukumar.augur.feature.settings

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.EngineFlags
import com.muthukumar.augur.core.context.ModeDetectionJob
import com.muthukumar.augur.core.context.RungOverrides
import com.muthukumar.augur.core.context.ThresholdsUpdater
import com.muthukumar.augur.core.data.EvalDao
import com.muthukumar.augur.core.data.HomeDao
import com.muthukumar.augur.core.data.LearnDao
import com.muthukumar.augur.core.data.Mode
import com.muthukumar.augur.core.data.ModelInfo
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.PlaceDao
import com.muthukumar.augur.core.data.ReplayResult
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.Tuning
import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.engine.Rung
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import com.muthukumar.augur.core.context.ababSchedule
import com.muthukumar.augur.core.context.armAt
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/** One rung's row in Settings → Intelligence. */
data class RungRow(
    val rung: Rung,
    val on: Boolean,
    /** Why, from the latest replay against the +2-point rule (or "Not replayed yet"). */
    val reason: String,
    /** "Top-4 55.8%  +3.4", or "Not run" when replay didn't compare. */
    val numbers: String,
    /** 0 Auto, 1 On, 2 Off. */
    val override: Int,
    /** L0 is always on: no override. */
    val fixed: Boolean,
    /** L4's model line ("Model v3 · trained 23 Nov · 4,203 examples"), if this is L4. */
    val detail: String? = null,
)

data class IntelligenceState(
    val header: String,
    val rungs: List<RungRow>,
    val modes: String,
    val modesDetail: String,
    /** A confirmed mode exists: the chip, dock and widget can follow it. */
    val modesOn: Boolean,
    val tuning: Tuning,
)

/** A mode as Settings lists it. */
data class ModeRow(val mode: Mode, val label: String)

data class WidgetChoice(val id: Int, val label: String)

/** One weekday's focus window in Settings → Focus (day 0 = Monday). */
data class FocusDayRow(val day: Int, val enabled: Boolean, val startMin: Int, val endMin: Int) {
    val window: String get() = if (!enabled) "Off" else "%02d:%02d–%02d:%02d".format(startMin / 60, startMin % 60, endMin / 60, endMin % 60)

    companion object {
        val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        /** Spec default: weekdays 09:00–13:00. */
        fun defaults() = (0..6).map { FocusDayRow(it, it <= 4, 9 * 60, 13 * 60) }
    }
}

/** Settings → Data's header line and the retention choice. */
data class DataState(val summary: String, val retentionDays: Int, val busy: String? = null)

/** Settings → Permissions: one row per permission. */
data class PermissionRow(val key: String, val title: String, val granted: Boolean, val disables: String, val required: Boolean)

private const val RHYTHM_SERVICE = "com.muthukumar.augur.RhythmWallpaperService"

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsStore,
    evalDao: EvalDao,
    private val learn: LearnDao,
    private val placeDao: PlaceDao,
    private val homeDao: HomeDao,
    private val catalog: AppCatalog,
    private val overrides: RungOverrides,
    private val thresholds: ThresholdsUpdater,
    private val experiment: com.muthukumar.augur.core.context.ExperimentControl,
    private val metrics: com.muthukumar.augur.core.context.MetricsSource,
    private val scorecard: com.muthukumar.augur.core.context.Scorecard,
    private val log: com.muthukumar.augur.core.data.LogDao,
    private val maintenance: com.muthukumar.augur.core.data.MaintenanceDao,
    private val exporter: com.muthukumar.augur.core.data.DatabaseExporter,
    private val retention: com.muthukumar.augur.core.context.LogRetention,
    private val eraser: com.muthukumar.augur.core.context.LearningEraser,
    private val permissionsReader: com.muthukumar.augur.core.context.Permissions,
    private val dockStore: com.muthukumar.augur.core.context.DockStore,
    private val tileController: com.muthukumar.augur.core.context.TileController,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModel() {

    private val day = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm").withZone(zone)

    // ---- Home → Actions (launcher step 4)

    val tiles: StateFlow<com.muthukumar.augur.core.data.settings.TileSettings> =
        settings.data.map { it.tiles }.stateIn(viewModelScope, SharingStarted.Eagerly, com.muthukumar.augur.core.data.settings.TileSettings.getDefaultInstance())

    /** The strip's status line: the user's switch, then replay's verdict. */
    fun stripStatus(t: com.muthukumar.augur.core.data.settings.TileSettings): String = when {
        t.stripOff -> "Off. Actions stay in the home menu and search."
        t.replayTs == 0L -> "Up to 2 actions above the row, once you use them often enough. Replay judges the strip weekly."
        else -> "Replay ${day.format(Instant.ofEpochMilli(t.replayTs))}: ${t.reason}"
    }

    private fun updateTiles(f: (com.muthukumar.augur.core.data.settings.TileSettings.Builder) -> Unit) = viewModelScope.launch {
        settings.updateData { s -> s.toBuilder().setTiles(s.tiles.toBuilder().also(f)).build() }
    }

    fun setStrip(on: Boolean) = updateTiles { it.setStripOff(!on) }

    // ---- Home → Wallpaper (launcher step 6)

    data class WallpaperPrefs(
        val homeText: com.muthukumar.augur.core.design.HomeTextChoice,
        val style: com.muthukumar.augur.engine.RhythmStyle,
        val rise: Boolean,
    )

    val wallpaperPrefs: StateFlow<WallpaperPrefs> = settings.data.map {
        WallpaperPrefs(
            com.muthukumar.augur.core.design.HomeTextChoice.entries.getOrElse(it.wallpaper.homeText) { com.muthukumar.augur.core.design.HomeTextChoice.AUTO },
            com.muthukumar.augur.engine.RhythmStyle.entries.getOrElse(it.wallpaper.rhythmStyle) { com.muthukumar.augur.engine.RhythmStyle.RING },
            it.wallpaper.rhythmRise,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, WallpaperPrefs(com.muthukumar.augur.core.design.HomeTextChoice.AUTO, com.muthukumar.augur.engine.RhythmStyle.RING, false))

    private fun updateWallpaper(f: (com.muthukumar.augur.core.data.settings.WallpaperSettings.Builder) -> Unit) = viewModelScope.launch {
        settings.updateData { s -> s.toBuilder().setWallpaper(s.wallpaper.toBuilder().also(f).build()).build() }
    }
    fun setHomeText(c: com.muthukumar.augur.core.design.HomeTextChoice) = updateWallpaper { it.setHomeText(c.ordinal) }
    fun setRhythmStyle(st: com.muthukumar.augur.engine.RhythmStyle) = updateWallpaper { it.setRhythmStyle(st.ordinal) }
    fun setRhythmRise(on: Boolean) = updateWallpaper { it.setRhythmRise(on) }

    /** The rhythm wallpaper's component (the service lives in the app module). */
    val rhythmComponent: android.content.ComponentName get() = android.content.ComponentName(context.packageName, RHYTHM_SERVICE)

    /** What's on home now, and the tone home picks over it. Read on resume (wallpapers change outside Augur). */
    data class WallpaperNow(val kind: String, val rhythm: Boolean, val tone: com.muthukumar.augur.core.design.HomeTone?, val hint: String)

    private val _wallpaperNow = MutableStateFlow<WallpaperNow?>(null)
    val wallpaperNow: StateFlow<WallpaperNow?> = _wallpaperNow.asStateFlow()

    fun refreshWallpaper() = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        val wm = android.app.WallpaperManager.getInstance(context)
        val info = runCatching { wm.wallpaperInfo }.getOrNull()
        val rhythm = info?.component == rhythmComponent
        val kind = when {
            rhythm -> "Rhythm"
            info != null -> "Live: ${runCatching { info.loadLabel(context.packageManager).toString() }.getOrDefault(info.packageName)}"
            else -> "Image"
        }
        val colors = runCatching { wm.getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM) }.getOrNull()
        val dark = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val supportsDark = colors?.let { (it.colorHints and android.app.WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0 }
        val lum = colors?.primaryColor?.toArgb()?.let(com.muthukumar.augur.core.design.HomeLegibility::luminance)
        val choice = wallpaperPrefs.value.homeText
        val tone = com.muthukumar.augur.core.design.HomeLegibility.of(choice, supportsDark, lum, dark)
        val hint = when {
            colors == null -> "Android didn't share this wallpaper's colours, so home follows the system theme."
            choice != com.muthukumar.augur.core.design.HomeTextChoice.AUTO -> "Set by you: ${if (tone.lightText) "light" else "dark"} text."
            supportsDark == true -> "This wallpaper is light, so home uses dark text."
            else -> "This wallpaper is dark, so home uses light text."
        } + " Scrim behind the row and dock: ${(tone.scrimAlpha * 100).toInt()} %."
        _wallpaperNow.value = WallpaperNow(kind, rhythm, tone, hint)
    }

    /** Decodes a gallery image for cropping, its longer side at most [maxSide] px. */
    suspend fun decodeImage(uri: android.net.Uri, maxSide: Int): android.graphics.Bitmap? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val src = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
            android.graphics.ImageDecoder.decodeBitmap(src) { d, info, _ ->
                d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                d.setTargetSampleSize(CropMath.sampleSize(info.size.width, info.size.height, maxSide))
            }
        }.onFailure { android.util.Log.w("AugurWallpaper", "decode failed", it) }.getOrNull()
    }

    /** Home, lock or both: `WallpaperManager.FLAG_*`. */
    enum class WallpaperTarget(val label: String, val flags: Int) {
        HOME("Home", android.app.WallpaperManager.FLAG_SYSTEM),
        LOCK("Lock", android.app.WallpaperManager.FLAG_LOCK),
        BOTH("Both", android.app.WallpaperManager.FLAG_SYSTEM or android.app.WallpaperManager.FLAG_LOCK),
    }

    /** Sets [bitmap] cropped to [crop]; false if Android refused. */
    suspend fun setImage(bitmap: android.graphics.Bitmap, crop: CropRect, target: WallpaperTarget): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val rect = android.graphics.Rect(crop.left, crop.top, crop.right, crop.bottom)
            android.app.WallpaperManager.getInstance(context).setBitmap(bitmap, rect, true, target.flags) != 0
        }.onFailure { android.util.Log.w("AugurWallpaper", "setBitmap failed", it) }.getOrDefault(false)
            .also { refreshWallpaper() }
    }

    // ---- Home → Moments (launcher step 5)

    data class MomentSettings(val clipChip: Boolean, val ongoingPill: Boolean, val stickySlots: Boolean, val experimentLocked: Boolean)

    val moments: StateFlow<MomentSettings> = settings.data.map {
        MomentSettings(!it.clipChipOff, !it.ongoingPillOff, it.stickySlots, com.muthukumar.augur.core.context.rowSizeLockedAt(it, clock.millis()))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, MomentSettings(true, true, false, false))

    fun setClipChip(on: Boolean) = viewModelScope.launch { settings.updateData { it.toBuilder().setClipChipOff(!on).build() } }
    fun setOngoingPill(on: Boolean) = viewModelScope.launch { settings.updateData { it.toBuilder().setOngoingPillOff(!on).build() } }
    fun setStickySlots(on: Boolean) = viewModelScope.launch { settings.updateData { it.toBuilder().setStickySlots(on).build() } }
    fun setDoubleTap(on: Boolean) = updateTiles { it.setDoubleTapOff(!on) }
    fun showTile(id: String) = updateTiles { b -> val keep = b.hiddenList.filter { it != id }; b.clearHidden().addAllHidden(keep) }
    fun captureTargets(): List<com.muthukumar.augur.core.context.CaptureTarget> = tileController.captureTargets()
    fun setCapture(pkg: String?) = viewModelScope.launch { tileController.setCapture(pkg) }
    private val date = DateTimeFormatter.ofPattern("d MMM").withZone(zone)

    val intelligence: StateFlow<IntelligenceState?> =
        combine(settings.data, evalDao.latestRun(), learn.latestModelInfo(), learn.modes()) { s, run, model, modes ->
            intelligenceState(s, run, model, modes, zone)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val places: StateFlow<List<Place>> = placeDao.places().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val modes: StateFlow<List<ModeRow>> = combine(learn.modes(), placeDao.places()) { all, places ->
        val names = places.associate { it.id to it.name }
        all.map { ModeRow(it, ModeDetectionJob.label(it) { id -> names[id] }) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val detection: StateFlow<String> = settings.data.map { s ->
        if (s.modeDetectionTs == 0L) "Routines are looked for weekly, while the phone charges."
        else "Last checked ${day.format(Instant.ofEpochMilli(s.modeDetectionTs))}: ${s.modeDetectionSummary}."
    }.stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val apps: StateFlow<List<AppEntry>> = catalog.apps

    val widgets: StateFlow<List<WidgetChoice>> = homeDao.widgets().map { slots ->
        val awm = AppWidgetManager.getInstance(context)
        slots.mapNotNull { w -> awm.getAppWidgetInfo(w.appWidgetId)?.let { WidgetChoice(w.appWidgetId, it.loadLabel(context.packageManager)) } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Re-read on every open of Experiment or Scorecard (the metrics come from the raw tables). */
    private val refresh = MutableStateFlow(0)
    fun refresh() { refresh.value++ }

    val experimentState: StateFlow<ExperimentState?> = combine(settings.data, refresh) { s, _ -> s }.mapLatest { s ->
        val now = clock.millis()
        val schedule = s.ababSchedule()
        val verdict = schedule?.let { com.muthukumar.augur.eval.Abab.evaluate(it, metrics.load(it.startTs, minOf(now, it.endTs)), now) }
        experimentState(schedule, verdict, now, EngineFlags.of(s).enabled.sortedBy { it.ordinal }.joinToString(", ") { it.name }, zone)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val scorecardState: StateFlow<ScorecardState?> = refresh.mapLatest {
        val now = clock.millis()
        val w = scorecard.weeks(now)
        val labels = catalog.apps.value.associate { it.pkg to it.label }
        val time = DateTimeFormatter.ofPattern("EEE HH:mm").withZone(zone)
        val corrections = log.correctionsBetween(w.thisWeekStart, now + 1).sortedByDescending { it.ts }.map {
            val pkg = it.pkg?.substringBefore('/')
            CorrectionRow(labels[pkg] ?: pkg ?: "Unknown app", if (it.kind == com.muthukumar.augur.core.data.FeedbackKind.NOT_NOW) "Not now" else "Never here", time.format(Instant.ofEpochMilli(it.ts)))
        }
        val lastStart = w.thisWeekStart - 7L * 24 * 60 * 60 * 1000
        suspend fun moments(from: Long, to: Long) = MomentStats(
            com.muthukumar.augur.engine.Bounce.ratePerSlot(log.rowLaunchSlots(from, to), log.bounceSlots(from, to)),
            log.feedbackCount(com.muthukumar.augur.core.data.FeedbackKind.PEEK_SAVED, from, to),
        )
        scorecardState(w.thisWeek, w.lastWeek, w.thisWeekStart, corrections, zone, moments(w.thisWeekStart, now + 1) to moments(lastStart, w.thisWeekStart))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun startExperiment() = viewModelScope.launch { experiment.start() }
    fun stopExperiment() = viewModelScope.launch { experiment.stop() }

    private val _rebuilding = MutableStateFlow(false)
    /** True while a half-life change rebuilds the counts. */
    val rebuilding: StateFlow<Boolean> = _rebuilding.asStateFlow()

    // ---------------------------------------------------------------- Intelligence

    fun setOverride(rung: Rung, value: Int) = viewModelScope.launch { overrides.set(rung, value) }

    fun setTuning(t: Tuning) = viewModelScope.launch {
        _rebuilding.value = true
        try {
            thresholds.set(t)
        } finally {
            _rebuilding.value = false
        }
    }

    // ---------------------------------------------------------------- Places and modes

    fun renamePlace(place: Place, name: String) = viewModelScope.launch {
        placeDao.updatePlace(place.copy(name = name.trim().ifEmpty { null }))
    }

    fun mode(id: Long): ModeRow? = modes.value.firstOrNull { it.mode.id == id }

    fun confirm(m: Mode) = viewModelScope.launch { learn.updateMode(m.copy(confirmed = true, confirmedTs = clock.millis())) }

    fun rename(m: Mode, name: String) = viewModelScope.launch {
        name.trim().takeIf { it.isNotEmpty() }?.let { learn.updateMode(m.copy(name = it)) }
    }

    /** Up to 7 apps (the largest dock), in order; empty = the main dock. */
    fun setDock(m: Mode, pkgs: List<String>) = viewModelScope.launch { learn.updateMode(m.copy(dockPkgs = pkgs.take(com.muthukumar.augur.core.data.HomeLayout.MAX_DOCK))) }

    fun setWidget(m: Mode, widgetId: Int?) = viewModelScope.launch { learn.updateMode(m.copy(widgetId = widgetId)) }

    /** Deleted modes are never proposed again. */
    fun delete(m: Mode) = viewModelScope.launch {
        learn.deleteMode(m.id)
        settings.updateData { if (m.signature in it.modeDeclinedList) it else it.toBuilder().addModeDeclined(m.signature).build() }
    }

    // ---------------------------------------------------------------- Home

    /** How home is laid out (also changed in edit mode on home). */
    val layout: StateFlow<com.muthukumar.augur.core.data.HomeLayout> = settings.data.map { com.muthukumar.augur.core.data.HomeLayouts.of(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.muthukumar.augur.core.data.HomeLayout.DEFAULT)

    /** An ABAB experiment is scheduled or running: the row size can't change until it ends. */
    val rowSizeLocked: StateFlow<Boolean> = settings.data.map { com.muthukumar.augur.core.context.rowSizeLockedAt(it, clock.millis()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setLayout(f: (com.muthukumar.augur.core.data.HomeLayout) -> com.muthukumar.augur.core.data.HomeLayout) = viewModelScope.launch {
        settings.updateData { s ->
            val old = com.muthukumar.augur.core.data.HomeLayouts.of(s)
            var next = f(old)
            if (next.rowSlots != old.rowSlots && com.muthukumar.augur.core.context.rowSizeLockedAt(s, clock.millis())) next = next.copy(rowSlots = old.rowSlots)
            com.muthukumar.augur.core.data.HomeLayouts.write(s, next)
        }
    }

    /** The main dock at the layout's size (a mode's own dock is set under Places and modes). */
    val dock: StateFlow<List<AppEntry?>> = combine(catalog.apps, homeDao.appMeta(), layout) { apps, meta, l ->
        val byPkg = apps.associateBy { it.pkg }
        dockStore.slots(meta, l.dockSlots).map { p -> p?.let { byPkg[it] } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Puts [app] in [slot] (null empties it). An app already elsewhere in the dock moves. */
    fun setDockSlot(slot: Int, app: AppEntry?) = viewModelScope.launch {
        val list = dock.value.map { it?.pkg }.toMutableList()
        if (app != null) list.replaceAll { if (it == app.pkg) null else it }
        list[slot] = app?.pkg
        writeDock(list)
    }

    /** Swaps slot [from] with its neighbour [to]. */
    fun moveDock(from: Int, to: Int) = viewModelScope.launch {
        if (to !in dock.value.indices) return@launch
        val list = dock.value.map { it?.pkg }.toMutableList()
        list[from] = list[to].also { list[to] = list[from] }
        writeDock(list)
    }

    private suspend fun writeDock(pkgs: List<String?>) = dockStore.write(pkgs)

    /** Moves a widget one place up (-1) or down (+1) in the stack's order. */
    fun moveWidget(id: Int, by: Int) = viewModelScope.launch {
        val list = homeDao.widgetList().toMutableList()
        val i = list.indexOfFirst { it.appWidgetId == id }
        val j = i + by
        if (i < 0 || j !in list.indices) return@launch
        list[i] = list[j].also { list[j] = list[i] }
        list.forEachIndexed { order, w -> if (w.order != order) homeDao.upsertWidget(w.copy(order = order)) }
    }

    fun removeWidget(id: Int) = viewModelScope.launch {
        homeDao.deleteWidget(id)
        runCatching { android.appwidget.AppWidgetHost(context, WIDGET_HOST_ID).deleteAppWidgetId(id) }
    }

    // ---------------------------------------------------------------- Focus

    val focusDays: StateFlow<List<FocusDayRow>> = settings.data.map { s ->
        val stored = s.focusDaysList.associateBy { it.day }
        FocusDayRow.defaults().map { d -> stored[d.day]?.let { FocusDayRow(d.day, it.enabled, it.startMin, it.endMin) } ?: d }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, FocusDayRow.defaults())

    val tagged: StateFlow<Set<String>> = homeDao.appMeta().map { m -> m.filter { it.focusTagged }.mapTo(HashSet()) { it.pkg } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun setFocusDay(row: FocusDayRow) = viewModelScope.launch {
        val days = focusDays.value.map { if (it.day == row.day) row else it }
        settings.updateData { s ->
            s.toBuilder().clearFocusDays().addAllFocusDays(
                days.map { com.muthukumar.augur.core.data.settings.FocusDay.newBuilder().setDay(it.day).setEnabled(it.enabled).setStartMin(it.startMin).setEndMin(it.endMin).build() },
            ).build()
        }
    }

    fun setTagged(app: AppEntry, on: Boolean) = viewModelScope.launch {
        val old = homeDao.appMeta(app.pkg) ?: com.muthukumar.augur.core.data.AppMeta(app.pkg, app.label, app.installedTs, null, false, emptyList())
        homeDao.upsertAppMeta(old.copy(focusTagged = on))
    }

    // ---------------------------------------------------------------- Data

    private val _data = MutableStateFlow(DataState("", 0))
    val data: StateFlow<DataState> = _data.asStateFlow()

    fun refreshData() = viewModelScope.launch {
        val s = settings.data.first()
        val file = context.getDatabasePath(com.muthukumar.augur.core.data.AugurDatabase.NAME)
        val bytes = listOf(file, java.io.File(file.path + "-wal")).sumOf { if (it.exists()) it.length() else 0L }
        val events = log.eventCount()
        val since = maintenance.firstEventTs()?.let { " since ${date.format(Instant.ofEpochMilli(it))}" }.orEmpty()
        val size = if (bytes >= 1_000_000) "%.0f MB".format(bytes / 1_000_000.0) else "${bytes / 1000} KB"
        _data.value = DataState("augur.db · $size · %,d events$since · encrypted on this phone".format(events), s.retentionDays)
    }

    fun setRetention(days: Int) = viewModelScope.launch {
        _data.value = _data.value.copy(retentionDays = days, busy = if (days == 0) null else "Pruning…")
        retention.set(days)
        refreshData().join()
    }

    /** A decrypted copy in the cache, handed to [onReady] for the share sheet. */
    fun export(onReady: (java.io.File) -> Unit) = viewModelScope.launch {
        _data.value = _data.value.copy(busy = "Exporting…")
        runCatching { exporter.export() }.fold(
            { _data.value = _data.value.copy(busy = null); onReady(it) },
            { _data.value = _data.value.copy(busy = "Export failed: ${it.message}") },
        )
    }

    fun eraseAll() = viewModelScope.launch {
        _data.value = _data.value.copy(busy = "Erasing…")
        eraser.erase()
        _data.value = _data.value.copy(busy = null)
        refreshData()
    }

    // ---------------------------------------------------------------- Permissions

    private val _permissions = MutableStateFlow(permissionRows(permissionsReader.read()))
    val permissions: StateFlow<List<PermissionRow>> = _permissions.asStateFlow()
    fun refreshPermissions() { _permissions.value = permissionRows(permissionsReader.read()) }

    suspend fun icon(app: AppEntry, px: Int): Bitmap? = catalog.icon(app, px)

    companion object {
        /** The home stack's `AppWidgetHost` id (`:feature:home` WidgetHost.HOST_ID). */
        const val WIDGET_HOST_ID = 1024
    }
}

/** What each permission turns off when it's missing (spec: Onboarding and Edge cases). */
internal fun permissionRows(p: com.muthukumar.augur.core.context.PermissionState) = listOf(
    PermissionRow(PERM_USAGE, "Usage access", p.usageAccess, "Without it there are no predictions.", required = true),
    PermissionRow(PERM_ACTIVITY, "Physical activity", p.activityRecognition, "Motion (still, walking, in a vehicle) for context.", required = true),
    PermissionRow(PERM_LOCATION, "Precise location", p.preciseLocation, "Places: Wi-Fi networks and location fixes.", required = true),
    PermissionRow(PERM_NOTIFICATIONS, "Notification access", p.notificationAccess, "The notification boost and notification launch attribution.", required = false),
    PermissionRow(PERM_HOME, "Default home app", p.defaultHome, "Augur sees home launches only while it's the home app.", required = true),
    PermissionRow(PERM_LOCK, "Screen lock service", p.lockService, "Lock screen action and double-tap to lock. Reads nothing on screen.", required = false),
    PermissionRow(PERM_DND, "Do Not Disturb access", p.dndAccess, "The Do Not Disturb action.", required = false),
    PermissionRow(PERM_WRITE_SETTINGS, "Change system settings", p.writeSettings, "The Auto-rotate and Brightness actions.", required = false),
    PermissionRow(PERM_CALENDAR, "Calendar", p.calendar, "The Next event action. Event titles are shown, never stored.", required = false),
)

const val PERM_LOCK = "lock"
const val PERM_DND = "dnd"
const val PERM_WRITE_SETTINGS = "write_settings"
const val PERM_CALENDAR = "calendar"

const val PERM_USAGE = "usage"
const val PERM_ACTIVITY = "activity"
const val PERM_LOCATION = "location"
const val PERM_NOTIFICATIONS = "notifications"
const val PERM_HOME = "home"

/**
 * Settings → Intelligence from the stored flag decision, the latest replay run, L4's model and the
 * modes: each rung's on/off, its reason against the +2-point rule, and the numbers it compared.
 */
internal fun intelligenceState(s: AugurSettings, run: List<ReplayResult>, model: ModelInfo?, modes: List<Mode>, zone: ZoneId): IntelligenceState {
    val day = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm").withZone(zone)
    val date = DateTimeFormatter.ofPattern("d MMM").withZone(zone)
    val header = run.firstOrNull()?.let {
        "Last replay ${day.format(Instant.ofEpochMilli(it.runTs))} · held-out week ${date.format(Instant.ofEpochMilli(it.windowStart))}–${date.format(Instant.ofEpochMilli(it.windowEnd))}"
    } ?: "No replay yet. It runs weekly while the phone charges and is idle."
    val states = s.rungsList.associateBy { it.rung }
    val armA = s.armAt(System.currentTimeMillis()) == com.muthukumar.augur.core.data.ExperimentArm.A
    val enabled = EngineFlags.of(s).enabled
    val l0Top4 = run.firstOrNull { it.scope == "HOME" && it.rung == "L0" && it.nEvents > 0 }?.top4
    val rows = Rung.entries.map { r ->
        val st = states[r.name]
        val numbers = when {
            r == Rung.L0 -> l0Top4?.let { "Top-4 %.1f%%".format(it) } ?: "Not run"
            st != null && st.top4Without >= 0 -> "Top-4 %.1f%%  %+.1f".format(st.top4With, st.top4With - st.top4Without)
            else -> "Not run"
        }
        RungRow(
            rung = r,
            on = r in enabled,
            reason = st?.reason ?: if (r == Rung.L0) "Baseline. Always on." else "Not replayed yet. Off until replay shows it helps.",
            numbers = numbers,
            override = st?.override ?: 0,
            fixed = r == Rung.L0,
            detail = if (r == Rung.L4) l4Detail(model, date) else null,
        )
    }
    val confirmed = modes.count { it.confirmed }
    val proposed = modes.size - confirmed
    return IntelligenceState(
        header = if (armA) "$header. Experiment week A: only L0 ranks the row this week." else header,
        rungs = rows,
        modes = when {
            confirmed > 0 -> "$confirmed confirmed" + if (proposed > 0) " · $proposed proposed" else ""
            proposed > 0 -> "$proposed proposed"
            else -> "None yet"
        },
        modesDetail = if (s.modeDetectionTs == 0L) "Not run yet: routines are looked for weekly." else s.modeDetectionSummary,
        modesOn = confirmed > 0,
        tuning = Tuning.of(s),
    )
}

private fun l4Detail(m: ModelInfo?, date: DateTimeFormatter): String = if (m == null) "No model yet: trained weekly on the last 8 weeks." else
    "Model v${m.version} · trained ${date.format(Instant.ofEpochMilli(m.trainedTs))} on %,d examples".format(m.examples) +
        (m.replayTop4?.let { " · replay top-4 %.1f%%".format(it) } ?: "")
