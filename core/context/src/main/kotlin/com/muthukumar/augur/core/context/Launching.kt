package com.muthukumar.augur.core.context

import android.graphics.Rect
import android.os.Bundle
import com.muthukumar.augur.core.data.Launch
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.LogDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Home's view of the current screen session. [onHomeShown] runs ingestion (spec trigger:
 * `HomeActivity.onResume`) and stamps `ScreenOn.homeShownTs`; [screenOnId] waits briefly for that
 * run so a launch is filed under the session it happened in.
 */
@Singleton
class HomeSession @Inject constructor(
    private val ingestor: EventIngestor,
    private val places: PlaceRepository,
    private val log: LogDao,
    private val clock: Clock,
    @AppScope private val scope: CoroutineScope,
) {
    @Volatile private var ingest: Job? = null

    fun onHomeShown(canIngest: Boolean, shownAt: Long = clock.millis()) {
        if (!canIngest) return
        ingest = scope.launch {
            runCatching { ingestor.ingest() }
            log.latestScreenOn()?.let { log.setHomeShownTs(it.id, shownAt) }
            runCatching { places.recluster() }
        }
    }

    /** Waits up to [timeoutMs] for the ingestion [onHomeShown] started. */
    suspend fun awaitIngest(timeoutMs: Long) {
        ingest?.let { withTimeoutOrNull(timeoutMs) { it.join() } }
    }

    suspend fun screenOnId(): Long {
        ingest?.let { withTimeoutOrNull(INGEST_WAIT_MS) { it.join() } }
        return log.latestScreenOn()?.id ?: 0L
    }

    /** The context the current session was read in (for Feedback rows). */
    suspend fun contextId(): Long = log.latestScreenOn()?.contextId ?: 0L

    private companion object { const val INGEST_WAIT_MS = 400L }
}

/**
 * Spec: every launch Augur performs writes a `Launch` row first (source, slot, screenOnId,
 * homeOriginated = true), then starts the activity through `LauncherApps`.
 */
@Singleton
class AppLauncher @Inject constructor(
    private val catalog: AppCatalog,
    private val session: HomeSession,
    private val log: LogDao,
    private val clock: Clock,
) {
    /** Returns false when the app could not be started (removed, disabled, or a work profile paused). */
    suspend fun launch(app: AppEntry, source: LaunchSource, slot: Int?, bounds: Rect?, opts: Bundle?): Boolean {
        record(app.pkg, null, source, slot)
        return runCatching { catalog.startApp(app, bounds, opts) }.isSuccess
    }

    suspend fun launch(s: ShortcutEntry, source: LaunchSource, slot: Int?, bounds: Rect?, opts: Bundle?): Boolean {
        record(s.pkg, s.id, source, slot)
        return runCatching { catalog.startShortcut(s, bounds, opts) }.isSuccess
    }

    /** A launch Augur starts some other way (an intent from the clipboard chip, the ongoing pill's PendingIntent): the row first, as always. */
    suspend fun recordOnly(pkg: String, source: LaunchSource) = record(pkg, null, source, null)

    private suspend fun record(pkg: String, shortcutId: String?, source: LaunchSource, slot: Int?) {
        val screenOnId = session.screenOnId()
        log.insertLaunch(Launch(0, clock.millis(), pkg, shortcutId, source, slot, screenOnId, homeOriginated = true))
    }
}
