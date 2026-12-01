package com.muthukumar.augur.feature.onboarding

import android.app.usage.UsageStatsManager
import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.augur.core.context.AppCatalog
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.HomeSession
import com.muthukumar.augur.core.context.MotionTracker
import com.muthukumar.augur.core.context.PermissionState
import com.muthukumar.augur.core.context.Permissions
import com.muthukumar.augur.core.data.AppMeta
import com.muthukumar.augur.core.data.HomeDao
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.settings.FocusDay
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject

/** Focus hours as edited in step 5: the same window on each selected weekday. */
data class FocusHours(val days: Set<Int>, val startMin: Int, val endMin: Int) {
    val summary: String
        get() {
            val d = when (days) {
                (0..4).toSet() -> "Weekdays"
                (0..6).toSet() -> "Every day"
                emptySet<Int>() -> "Off"
                else -> days.sorted().joinToString(", ") { DAYS[it] }
            }
            return d
        }
    val window: String get() = "%02d:%02d–%02d:%02d".format(startMin / 60, startMin % 60, endMin / 60, endMin % 60)

    companion object {
        val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        /** Spec default: weekdays 09:00–13:00. */
        val DEFAULT = FocusHours((0..4).toSet(), 9 * 60, 13 * 60)
    }
}

/**
 * Onboarding (spec: 6 screens, one ask each). Required permissions block progress; optional ones
 * can be skipped. Step 5 sets the dock, focus tags and focus hours; after step 6 cold-start
 * seeding and the first ingestion run, and home opens.
 */
@HiltViewModel
class OnboardingViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissionsReader: Permissions,
    private val catalog: AppCatalog,
    private val homeDao: HomeDao,
    private val settings: SettingsStore,
    private val session: HomeSession,
    private val motion: MotionTracker,
    private val seeder: com.muthukumar.augur.core.context.ColdStartSeeder,
    private val clock: Clock,
) : ViewModel() {

    val step: StateFlow<Int> = settings.data.map { it.onboardingStep.coerceIn(1, 6) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 1)

    /** Direction of the last step change, for the slide transition. */
    var forward: Boolean = true
        private set

    private val _permissions = MutableStateFlow(permissionsReader.read())
    val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

    /** Step 3: the runtime prompt came back with something still denied. */
    private val _runtimeDenied = MutableStateFlow(false)
    val runtimeDenied: StateFlow<Boolean> = _runtimeDenied.asStateFlow()

    val apps: StateFlow<List<AppEntry>> = catalog.apps

    /** Apps by 30-day foreground time, most used first (dock pre-fill and the tag list). */
    private val _byUsage = MutableStateFlow<List<AppEntry>>(emptyList())
    val byUsage: StateFlow<List<AppEntry>> = _byUsage.asStateFlow()

    private val _dock = MutableStateFlow<List<AppEntry?>>(List(DOCK_SLOTS) { null })
    val dock: StateFlow<List<AppEntry?>> = _dock.asStateFlow()

    private val _tagged = MutableStateFlow<Set<String>>(emptySet())
    val tagged: StateFlow<Set<String>> = _tagged.asStateFlow()

    private val _focus = MutableStateFlow(FocusHours.DEFAULT)
    val focus: StateFlow<FocusHours> = _focus.asStateFlow()

    init {
        viewModelScope.launch { if (settings.data.first().onboardingStep == 5) loadSetup() }
    }

    fun refresh() {
        _permissions.value = permissionsReader.read()
        if (_permissions.value.activityRecognition && _permissions.value.preciseLocation) _runtimeDenied.value = false
    }

    fun go(to: Int) {
        forward = to > step.value
        viewModelScope.launch {
            settings.updateData { it.toBuilder().setOnboardingStep(to.coerceIn(1, 6)).build() }
            if (to == 5) loadSetup()
        }
    }

    fun onRuntimeResult() {
        refresh()
        motion.register()
        val p = _permissions.value
        _runtimeDenied.value = !(p.activityRecognition && p.preciseLocation)
    }

    fun skipNotifications() = viewModelScope.launch {
        settings.updateData { it.toBuilder().setNotificationStepDone(true).build() }
        go(5)
    }

    fun notificationsAnswered() = viewModelScope.launch {
        settings.updateData { it.toBuilder().setNotificationStepDone(true).build() }
    }

    // ---------------------------------------------------------------- step 5

    private suspend fun loadSetup() {
        val apps = catalog.apps.first { it.isNotEmpty() }
        val usage = withContext(Dispatchers.IO) { foregroundTime() }
        val sorted = apps.sortedWith(compareByDescending<AppEntry> { usage[it.pkg] ?: 0L }.thenBy { it.label.lowercase() })
            .distinctBy { it.pkg }
        _byUsage.value = sorted

        val meta = homeDao.appMetaList()
        val existingDock = List(DOCK_SLOTS) { slot -> meta.firstOrNull { it.pinnedSlot == slot }?.let { m -> apps.firstOrNull { it.pkg == m.pkg } } }
        _dock.value = if (existingDock.any { it != null }) existingDock
        else List(DOCK_SLOTS) { sorted.getOrNull(it) }
        _tagged.value = meta.filter { it.focusTagged }.map { it.pkg }.toSet()

        val days = settings.data.first().focusDaysList
        if (days.isNotEmpty()) {
            val on = days.filter { it.enabled }
            val first = on.firstOrNull() ?: days.first()
            _focus.value = FocusHours(on.map { it.day }.toSet(), first.startMin, first.endMin)
        }
    }

    /** Spec: `queryUsageStats(INTERVAL_BEST, now − 30 d, now)`, summed per package. */
    private fun foregroundTime(): Map<String, Long> {
        val usm = context.getSystemService(UsageStatsManager::class.java)
        val now = clock.millis()
        return runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - THIRTY_DAYS_MS, now)
                .groupBy { it.packageName }
                .mapValues { (_, s) -> s.sumOf { it.totalTimeInForeground } }
        }.getOrDefault(emptyMap())
    }

    fun setDock(slot: Int, app: AppEntry?) {
        _dock.value = _dock.value.mapIndexed { i, a -> if (i == slot) app else if (app != null && a?.pkg == app.pkg) null else a }
    }

    fun toggleTag(pkg: String) {
        _tagged.value = if (pkg in _tagged.value) _tagged.value - pkg else _tagged.value + pkg
    }

    fun setFocus(f: FocusHours) {
        _focus.value = f
    }

    fun saveSetup() = viewModelScope.launch {
        val apps = catalog.apps.value
        val meta = homeDao.appMetaList().associateBy { it.pkg }
        val dock = _dock.value
        val touched = (meta.keys + dock.filterNotNull().map { it.pkg } + _tagged.value).toSet()
        for (pkg in touched) {
            val app = apps.firstOrNull { it.pkg == pkg }
            val old = meta[pkg] ?: AppMeta(pkg, app?.label ?: pkg, app?.installedTs ?: 0L, null, false, emptyList())
            homeDao.upsertAppMeta(
                old.copy(
                    label = app?.label ?: old.label,
                    pinnedSlot = dock.indexOfFirst { it?.pkg == pkg }.takeIf { it >= 0 },
                    focusTagged = pkg in _tagged.value,
                ),
            )
        }
        val f = _focus.value
        settings.updateData { s ->
            s.toBuilder().clearFocusDays().addAllFocusDays(
                (0..6).map { d -> FocusDay.newBuilder().setDay(d).setEnabled(d in f.days).setStartMin(f.startMin).setEndMin(f.endMin).build() },
            ).build()
        }
        go(6)
    }

    suspend fun icon(app: AppEntry, px: Int): Bitmap? = catalog.icon(app, px)

    // ---------------------------------------------------------------- step 6

    /** After the home role is granted (spec): cold-start seeding, the first ingestion, then home opens. */
    private var finishing = false

    fun finish(onDone: () -> Unit) = viewModelScope.launch {
        if (finishing) return@launch
        finishing = true
        if (_permissions.value.usageAccess) runCatching { seeder.seed() }
        settings.updateData { it.toBuilder().setOnboarded(true).setOnboardedTs(clock.millis()).build() }
        session.onHomeShown(canIngest = _permissions.value.usageAccess)
        onDone()
    }

    private companion object {
        const val DOCK_SLOTS = 5
        const val THIRTY_DAYS_MS = 30L * 24 * 60 * 60 * 1000
    }
}
