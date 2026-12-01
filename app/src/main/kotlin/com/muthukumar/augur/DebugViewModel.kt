package com.muthukumar.augur

import android.app.AppOpsManager
import android.app.Application
import android.content.pm.PackageManager
import android.os.Process
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.muthukumar.augur.core.context.EventIngestor
import com.muthukumar.augur.core.context.LivePrediction
import com.muthukumar.augur.core.context.LiveRanking
import com.muthukumar.augur.core.context.WeeklyLearning
import com.muthukumar.augur.core.data.EvalDao
import com.muthukumar.augur.core.data.ReplayResult
import com.muthukumar.augur.core.data.settings.RungState
import kotlinx.coroutines.flow.combine
import com.muthukumar.augur.core.context.MotionTracker
import com.muthukumar.augur.core.context.PlaceRepository
import com.muthukumar.augur.core.data.LaunchWithContext
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.PlaceDao
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** The M3 engine panel: flags, the latest replay, and what the row would show right now. */
data class EngineUi(
    val status: String? = null,
    val lastReplayTs: Long = 0,
    val rungs: List<RungState> = emptyList(),
    val results: List<ReplayResult> = emptyList(),
    val live: LiveRanking? = null,
    /** M5: notifications the listener has logged (all, conversations with a sender), and L3 trials. */
    val notifications: String = "",
)

data class Permissions(val usageAccess: Boolean, val activityRecognition: Boolean, val preciseLocation: Boolean)

/** State for the M1 debug screen: today's launches with their context, raw events, gaps. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DebugViewModel @Inject constructor(
    private val app: Application,
    private val ingestor: EventIngestor,
    private val placeRepository: PlaceRepository,
    private val motion: MotionTracker,
    private val weekly: WeeklyLearning,
    private val livePrediction: LivePrediction,
    private val seeder: com.muthukumar.augur.core.context.ColdStartSeeder,
    private val sampler: com.muthukumar.augur.core.context.ContextSampler,
    private val learn: com.muthukumar.augur.core.data.LearnDao,
    evalDao: EvalDao,
    private val log: LogDao,
    private val placeDao: PlaceDao,
    private val settings: SettingsStore,
    zone: ZoneId,
) : AndroidViewModel(app) {

    private val dayStart = MutableStateFlow(startOfToday(zone))
    private val _permissions = MutableStateFlow(permissions())
    val permissions: StateFlow<Permissions> = _permissions.asStateFlow()
    private val _lastResult = MutableStateFlow<String?>(null)
    val lastResult: StateFlow<String?> = _lastResult.asStateFlow()

    val launches: StateFlow<List<LaunchWithContext>> =
        dayStart.flatMapLatest { log.launchesSince(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val events: StateFlow<List<UsageEvent>> =
        dayStart.flatMapLatest { log.eventsSince(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val gaps: StateFlow<List<UsageEvent>> = log.gaps().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val places: StateFlow<List<Place>> = placeDao.places().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cursor: StateFlow<Long> = settings.data.map { it.lastIngestedTs }.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
    val motionNow: StateFlow<String> = settings.data.map { it.motion.ifEmpty { "UNKNOWN" } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "UNKNOWN")

    private val zoneId = zone

    private val engineStatus = MutableStateFlow<String?>(null)
    private val noteStats = MutableStateFlow("")
    private val live = MutableStateFlow<LiveRanking?>(null)
    val engine: StateFlow<EngineUi> = combine(engineStatus, settings.data, evalDao.latestRun(), live, noteStats) { status, s, rows, l, n ->
        EngineUi(status, s.lastReplayTs, s.rungsList, rows, l, n)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, EngineUi())

    fun runReplay() {
        viewModelScope.launch {
            engineStatus.value = "Running the weekly job (L4 training, replay, routines)…"
            val start = System.nanoTime()
            engineStatus.value = runCatching { weekly.run() }.fold(
                { "Weekly job done in ${(System.nanoTime() - start) / 1_000_000} ms" },
                { "Weekly job failed: ${it.message}" },
            )
            refreshLive()
        }
    }

    /**
     * Re-runs cold-start seeding and shows the first-run card again, so the designed first-run state
     * can be checked on a phone that finished onboarding before M4. Seeds add to L0 for a week or two.
     */
    fun seedFirstRun() {
        viewModelScope.launch {
            engineStatus.value = runCatching { seeder.seed() }.fold(
                { n ->
                    settings.updateData { it.toBuilder().setOnboardedTs(System.currentTimeMillis()).setFirstRunDismissed(false).build() }
                    "Seeded $n apps from 30 days of usage; first-run card on for a week"
                },
                { "Seeding failed: ${it.message}" },
            )
            refreshLive()
        }
    }

    private suspend fun refreshLive() {
        live.value = runCatching { livePrediction.now() }.getOrNull()
        val notes = log.allNotifications()
        noteStats.value = "${notes.size} notifications logged, ${notes.count { it.isConversation && it.senderKey != null }} conversations with a sender; " +
            "${learn.trialCount()} slot-4 trials"
    }

    /**
     * Proposes a mode for the context right now (2-hour block × place × motion), so the mode card,
     * the chip, its dock and widget, and Settings → Places and modes can be checked before 3 weeks
     * of routine exist. The weekly detection drops it again unless it is saved.
     */
    fun proposeModeNow() {
        viewModelScope.launch {
            val snap = sampler.snapshot(prevPkg = null)
            val sig = com.muthukumar.augur.engine.Signature(com.muthukumar.augur.engine.Signature.blockOf(snap.hourOfWeek), snap.placeId, snap.motion.name)
            val existing = learn.modeBySignature(sig.encode())
            engineStatus.value = if (existing != null) "A mode for ${sig.encode()} already exists" else {
                val names = placeDao.allPlaces().associate { it.id to it.name }
                val days = if (snap.isWeekend) com.muthukumar.augur.engine.DaysKind.WEEKENDS else com.muthukumar.augur.engine.DaysKind.WEEKDAYS
                learn.insertMode(
                    com.muthukumar.augur.core.data.Mode(
                        0, com.muthukumar.augur.core.context.ModeDetectionJob.defaultName(sig, names), sig.encode(), days.name,
                        emptyList(), null, false, System.currentTimeMillis(), null,
                    ),
                )
                "Proposed a mode for ${sig.encode()}: the card shows on the next return home"
            }
        }
    }

    fun placeName(id: Long): String? = places.value.firstOrNull { it.id == id }?.name

    /** Spec trigger: the launcher's onResume. In M1 that is this screen's onResume. */
    fun onResume() {
        _permissions.value = permissions()
        dayStart.value = startOfToday(zoneId)
        if (!_permissions.value.usageAccess) return
        viewModelScope.launch {
            val r = runCatching { ingestor.ingest() }
            placeRepository.recluster()
            refreshLive()
            _lastResult.update {
                r.fold(
                    { "+${it.inserted} events, +${it.launches} launches" + if (it.gap) " · GAP" else "" },
                    { "ingest failed: ${it.message}" },
                )
            }
        }
    }

    fun onPermissionsResult() {
        _permissions.value = permissions()
        motion.register()
    }

    fun label(pkg: String): String = runCatching {
        val pm = app.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))).toString()
    }.getOrDefault(pkg)

    private fun permissions(): Permissions {
        val ops = app.getSystemService(AppOpsManager::class.java)
        val usage = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName) ==
            AppOpsManager.MODE_ALLOWED
        fun has(p: String) = app.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        return Permissions(
            usageAccess = usage,
            activityRecognition = has(android.Manifest.permission.ACTIVITY_RECOGNITION),
            preciseLocation = has(android.Manifest.permission.ACCESS_FINE_LOCATION),
        )
    }

    private fun startOfToday(zone: ZoneId) = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
}
