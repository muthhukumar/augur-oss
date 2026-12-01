package com.muthukumar.augur.core.context

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.SettingsStore
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Latest Activity Recognition transition, kept in DataStore and mirrored in memory. */
@Singleton
class MotionState @Inject constructor(private val settings: SettingsStore, @AppScope scope: CoroutineScope) {
    private val state = settings.data
        .map { s -> Motion.entries.firstOrNull { it.name == s.motion } ?: Motion.UNKNOWN }
        .stateIn(scope, SharingStarted.Eagerly, Motion.UNKNOWN)

    fun current(): Motion = state.value

    suspend fun record(motion: Motion, ts: Long) {
        settings.updateData { s ->
            if (s.motion == motion.name) s
            else s.toBuilder().setPreviousMotion(s.motion).setMotion(motion.name).setMotionSinceTs(ts).build()
        }
    }
}

/**
 * Registers enter/exit transitions for every type the Transition API supports. Called at boot and
 * on app start; it needs the ACTIVITY_RECOGNITION permission and does nothing without it.
 */
@Singleton
class MotionTracker @Inject constructor(@ApplicationContext private val context: Context) {
    @SuppressLint("MissingPermission")
    fun register() {
        if (!context.granted(Manifest.permission.ACTIVITY_RECOGNITION)) return
        val transitions = TYPES.keys.flatMap { type ->
            listOf(ActivityTransition.ACTIVITY_TRANSITION_ENTER, ActivityTransition.ACTIVITY_TRANSITION_EXIT).map { t ->
                ActivityTransition.Builder().setActivityType(type).setActivityTransition(t).build()
            }
        }
        ActivityRecognition.getClient(context)
            .requestActivityTransitionUpdates(ActivityTransitionRequest(transitions), pendingIntent())
    }

    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, MotionReceiver::class.java).setAction(ACTION),
        // Mutable: Play services fills in the ActivityTransitionResult.
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    companion object {
        const val ACTION = "com.muthukumar.augur.MOTION_TRANSITION"
        val TYPES = mapOf(
            DetectedActivity.STILL to Motion.STILL,
            DetectedActivity.WALKING to Motion.WALKING,
            DetectedActivity.RUNNING to Motion.RUNNING,
            DetectedActivity.ON_BICYCLE to Motion.BICYCLE,
            DetectedActivity.IN_VEHICLE to Motion.VEHICLE,
        )
    }
}

@AndroidEntryPoint
class MotionReceiver : BroadcastReceiver() {
    @Inject lateinit var motion: MotionState
    @Inject @AppScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        val last = result.transitionEvents.maxByOrNull { it.elapsedRealTimeNanos } ?: return
        val ts = System.currentTimeMillis() -
            (android.os.SystemClock.elapsedRealtimeNanos() - last.elapsedRealTimeNanos) / 1_000_000
        val m = if (last.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER) {
            MotionTracker.TYPES[last.activityType] ?: Motion.UNKNOWN
        } else {
            Motion.UNKNOWN
        }
        val pending = goAsync()
        scope.launch {
            try { motion.record(m, ts) } finally { pending.finish() }
        }
    }
}
