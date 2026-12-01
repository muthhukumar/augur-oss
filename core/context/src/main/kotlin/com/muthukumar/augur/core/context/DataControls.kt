package com.muthukumar.augur.core.context

import android.util.Log
import androidx.room.withTransaction
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Settings → Data → Event-log retention (spec default: keep forever). Pruning drops raw log rows
 * older than the window: usage events, launches, screen sessions and the rows that hang off them,
 * corrections, notifications and place observations. The derived tables (counts, places, arms,
 * models, modes) keep what they learned; a later count rebuild only sees what is left.
 */
@Singleton
class LogRetention @Inject constructor(
    private val db: AugurDatabase,
    private val settings: SettingsStore,
    private val clock: Clock,
) {
    suspend fun set(days: Int) {
        require(days == 0 || days in OPTIONS) { "retention $days" }
        settings.updateData { it.toBuilder().setRetentionDays(days).build() }
        prune(force = true)
    }

    /** Prunes at most once a day (the ingest backstop calls this every 15 minutes). */
    suspend fun prune(force: Boolean = false): Int = withContext(Dispatchers.IO) {
        val s = settings.data.first()
        val now = clock.millis()
        if (s.retentionDays == 0) return@withContext 0
        if (!force && now - s.lastPruneTs < DAY_MS) return@withContext 0
        val before = now - s.retentionDays * DAY_MS
        val m = db.maintenanceDao()
        val n = db.withTransaction {
            m.pruneEvents(before) + m.pruneLaunches(before) + m.pruneShown(before) + m.pruneScreenOns(before) +
                m.pruneFeedback(before) + m.pruneContexts(before) + m.pruneNotifications(before) + m.pruneObservations(before) + m.pruneTileUses(before) + m.pruneClips(before)
        }
        settings.updateData { it.toBuilder().setLastPruneTs(now).build() }
        Log.i(TAG, "pruned $n rows older than ${s.retentionDays} d")
        n
    }

    companion object {
        /** The choices besides "Keep forever". 90 days still covers L4's 8-week training window. */
        val OPTIONS = listOf(365, 180, 90)
        const val DAY_MS = 24L * 60 * 60 * 1000
        private const val TAG = "AugurRetention"
    }
}

/**
 * Settings → Data → Erase all learning. Empties the log and everything derived from it: counts
 * (seeded ones too), places, modes, replay results, L3 trials and arms, L4 models. Your own choices
 * stay: the dock, focus tags and hours, the widget stack and the thresholds. Ingestion restarts
 * from now, so the system's usage history isn't pulled back in.
 */
class LearningEraser @Inject constructor(
    private val db: AugurDatabase,
    private val settings: SettingsStore,
    private val predictor: Predictor,
    private val bandit: BanditStore,
    private val clock: Clock,
) {
    suspend fun erase() = withContext(Dispatchers.IO) {
        val m = db.maintenanceDao()
        db.withTransaction {
            m.clearShown(); m.clearFeedback(); m.clearLaunches(); m.clearEvents(); m.clearScreenOns(); m.clearContexts()
            m.clearNotifications(); m.clearObservations(); m.clearTileUses(); m.clearClips(); m.clearPlaces(); m.clearExcludedPlaces()
            m.clearAppCounts(); m.clearTransitions(); m.clearFeatures()
            m.clearReplays(); m.clearTrials(); m.clearArms(); m.clearModels(); m.clearModes()
        }
        val now = clock.millis()
        settings.updateData {
            it.toBuilder()
                .setLastIngestedTs(now)
                .setLastCountedHomeLaunchId(0)
                .clearRungs().setLastReplayTs(0).clearOverrideLog()
                .clearPlacePrompted()
                .clearModeSnoozed().clearModeDeclined().setModeDetectionTs(0).setModeDetectionSummary("")
                .clearExperiment()
                .build()
        }
        bandit.rebuild()
        predictor.invalidate()
        Log.i("AugurErase", "erased all learning")
    }
}
