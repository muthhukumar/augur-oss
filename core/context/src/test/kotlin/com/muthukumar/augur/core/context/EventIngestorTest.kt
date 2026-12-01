package com.muthukumar.augur.core.context

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.AugurSettingsSerializer
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.CountUpdater
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.Launch
import com.muthukumar.augur.core.data.UsageEvent
import com.muthukumar.augur.core.data.UsageEventType.NOTIFICATION_CLICK
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.RebuildCountsUseCase
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageEventType.ACTIVITY_PAUSED
import com.muthukumar.augur.core.data.UsageEventType.ACTIVITY_RESUMED
import com.muthukumar.augur.core.data.UsageEventType.GAP
import com.muthukumar.augur.core.data.UsageEventType.KEYGUARD_HIDDEN
import com.muthukumar.augur.core.data.UsageEventType.SCREEN_INTERACTIVE
import com.muthukumar.augur.core.data.UsageEventType.SCREEN_NON_INTERACTIVE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Spec: Testing → Data layer (Robolectric). The database here is plain Room on Robolectric's
 * SQLite: SQLCipher ships only Android-ABI native libraries, so the encryption test runs as an
 * instrumented test instead (`EncryptedDatabaseTest`, approved deviation).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class EventIngestorTest {
    private val zone: ZoneId = ZoneOffset.UTC
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AugurDatabase
    private lateinit var settings: SettingsStore
    private lateinit var scope: CoroutineScope
    private lateinit var dir: File

    /** Monday 2026-11-23 08:00 UTC. */
    private val t0 = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli()
    private val min = 60_000L
    private val hour = 60 * min

    private val log = mutableListOf<RawUsageEvent>()
    private var now = t0
    private val source = UsageEventSource { from, to -> log.filter { it.ts in from until to } }

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AugurDatabase::class.java).build()
        dir = createTempDirectory()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        settings = DataStoreFactory.create(AugurSettingsSerializer, scope = scope) { File(dir, "settings.pb") }
    }

    @After fun tearDown() {
        db.close()
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun ingestor(clockAt: Long = now) = EventIngestor(
        db = db,
        settings = settings,
        source = source,
        excludedPackages = { setOf("com.muthukumar.augur", "home.launcher") },
        sampler = LiveSampler {
            val s = ContextSnapshot(0, now, HourOfWeek.of(now, zone), false, 7L, Motion.STILL, true, false, 2, null, null)
            s.copy(id = db.logDao().insertContext(s))
        },
        counts = CountUpdater(zone),
        clock = Clock.fixed(Instant.ofEpochMilli(clockAt), zone),
        zone = zone,
        nonLaunch = { it == SYSTEM_UI },
        modes = { _, _, _ -> null },
    )

    private fun ev(ts: Long, type: Int, pkg: String = "android") = RawUsageEvent(ts, pkg, null, type).also { log += it }

    /** Screen on, unlock, home, then each app in turn (2 min apart), then screen off. */
    private fun session(start: Long, vararg apps: String): Long {
        ev(start, SCREEN_INTERACTIVE)
        ev(start + 1_000, KEYGUARD_HIDDEN)
        ev(start + 2_000, ACTIVITY_RESUMED, "home.launcher")
        var t = start + 3_000
        for (app in apps) {
            ev(t - 500, ACTIVITY_PAUSED, "home.launcher")
            ev(t, ACTIVITY_RESUMED, app)
            ev(t + 60_000, ACTIVITY_PAUSED, app)
            ev(t + 60_500, ACTIVITY_RESUMED, "home.launcher")
            t += 2 * min
        }
        ev(t, SCREEN_NON_INTERACTIVE)
        return t
    }

    private fun counts() = runBlocking {
        val c = db.countDao()
        Triple(c.allAppCounts(), c.allTransitions(), c.allFeatures())
    }

    @Test fun ingestionIsIdempotent() = runBlocking {
        session(t0, "maps", "mail", "maps")
        now = t0 + hour
        val first = ingestor().ingest()
        assertEquals(3, first.launches)

        val events = db.logDao().eventCount()
        val launches = db.logDao().launchCount()
        val countsBefore = counts()

        // Same window again: nothing new.
        val second = ingestor().ingest()
        assertEquals(0, second.inserted)

        // DataStore cursor lost after a committed insert (crash between commit and cursor write).
        settings.updateData { it.toBuilder().setLastIngestedTs(t0 - 1).build() }
        val third = ingestor().ingest()
        assertEquals(0, third.inserted)

        assertEquals(events, db.logDao().eventCount())
        assertEquals(launches, db.logDao().launchCount())
        assertEquals(countsBefore, counts())
    }

    @Test fun nonLaunchPackagesAreTransparent() = runBlocking {
        // maps → pull the shade (System UI resumes) → back to maps → mail.
        ev(t0, SCREEN_INTERACTIVE)
        ev(t0 + 1_000, ACTIVITY_RESUMED, "maps")
        ev(t0 + 2_000, ACTIVITY_PAUSED, "maps")
        ev(t0 + 3_000, ACTIVITY_RESUMED, SYSTEM_UI)
        ev(t0 + 4_000, ACTIVITY_PAUSED, SYSTEM_UI)
        ev(t0 + 5_000, ACTIVITY_RESUMED, "maps")
        ev(t0 + 6_000, ACTIVITY_PAUSED, "maps")
        ev(t0 + 7_000, ACTIVITY_RESUMED, "mail")
        ev(t0 + 8_000, SCREEN_NON_INTERACTIVE)
        now = t0 + 5 * min
        ingestor().ingest()

        val rows = db.logDao().launchesSince(0).first().sortedBy { it.ts }
        assertEquals(listOf("maps", "mail"), rows.map { it.pkg }) // System UI isn't a launch; maps is one launch
        assertEquals(listOf(null, "maps"), rows.map { it.prevPkg })
        assertTrue(db.countDao().allAppCounts().none { it.pkg == SYSTEM_UI })
        assertEquals(1, db.logDao().nonLaunchCount())
    }

    @Test fun repairSkipsOldNonLaunchRowsAndRebuildsCounts() = runBlocking {
        // An M1/M2 log written before the rule: System UI was logged as a launch, between maps and mail.
        val log = db.logDao()
        val ctx = log.insertContext(ContextSnapshot(0, t0, HourOfWeek.of(t0, zone), false, null, Motion.STILL, false, false, 2, null, null))
        val so = log.insertScreenOn(com.muthukumar.augur.core.data.ScreenOn(0, t0, null, null, ctx, null))
        for ((i, pkg) in listOf("maps", SYSTEM_UI, "mail").withIndex()) {
            val l = Launch(0, t0 + i * 1_000L, pkg, null, LaunchSource.OTHER, null, so, false)
            CountUpdater(zone).apply(db.countDao(), l.copy(id = log.insertLaunch(l)), log.context(ctx)!!, log.prevLaunchPkg(so, l.ts, Long.MAX_VALUE))
        }
        assertTrue(db.countDao().allAppCounts().any { it.pkg == SYSTEM_UI })

        now = t0 + hour
        ingestor().ingest() // runs the one-time repair first

        assertEquals(3, log.launchCount()) // raw rows stay
        assertEquals(listOf("maps", "mail"), log.allLaunches().map { it.pkg })
        assertTrue(db.countDao().allAppCounts().none { it.pkg == SYSTEM_UI })
        assertTrue(db.countDao().allTransitions().any { it.prevPkg == "maps" && it.nextPkg == "mail" })
        assertTrue(db.countDao().allTransitions().none { it.prevPkg == SYSTEM_UI || it.nextPkg == SYSTEM_UI })
        assertEquals(EventIngestor.REPAIR_VERSION, settings.data.first().launchRepairVersion)
    }

    @Test fun launchesCarryTheirContextAndPrevApp() = runBlocking {
        session(t0, "maps", "mail")
        now = t0 + 5 * min // live sample within 15 min of the screen-on
        ingestor().ingest()

        val rows = db.logDao().launchesSince(0).first().sortedBy { it.ts }
        assertEquals(listOf("maps", "mail"), rows.map { it.pkg })
        assertTrue(rows.all { it.source == LaunchSource.OTHER })
        assertEquals(listOf(null, "maps"), rows.map { it.prevPkg })
        assertEquals(HourOfWeek.of(t0, zone), rows[0].screenOnHourOfWeek)
        assertEquals(7L, rows[0].placeId)
        assertTrue(rows[0].headphones)
        val screenOn = db.logDao().latestScreenOn()!!
        assertEquals(t0 + 1_000, screenOn.unlockTs)
    }

    @Test fun countsRebuiltFromRawTablesEqualLiveCounts() = runBlocking {
        // Several days, split across many ingestion runs, so live counts build up incrementally.
        var day = t0
        repeat(5) { d ->
            session(day, "maps", "mail", "chat")
            session(day + 3 * hour, "chat", "maps")
            now = day + hour
            ingestor().ingest()
            session(day + 10 * hour + d * min, "music", "maps", "music")
            now = day + 12 * hour
            ingestor().ingest()
            now = day + 20 * hour
            ingestor().ingest()
            day += 24 * hour
        }
        val live = counts()
        assertTrue(live.first.isNotEmpty() && live.second.isNotEmpty() && live.third.isNotEmpty())

        RebuildCountsUseCase(db, CountUpdater(zone))()
        assertEquals(live, counts())
    }

    @Test fun gapDetectionFiresOnSyntheticGap() = runBlocking {
        session(t0, "maps")
        now = t0 + 10 * min
        ingestor().ingest()

        // 3 h later the log resumes mid-session: no SCREEN_INTERACTIVE was seen, so screen-on
        // time went unrecorded.
        val later = t0 + 3 * hour
        ev(later, ACTIVITY_RESUMED, "mail")
        ev(later + min, SCREEN_NON_INTERACTIVE)
        now = later + 5 * min
        val r = ingestor().ingest()

        assertTrue(r.gap)
        val gaps = db.logDao().gapList()
        assertEquals(1, gaps.size)
        assertEquals(GAP, gaps.single().type)
    }

    @Test fun noGapWhenAnAppResumesJustBeforeScreenOn() = runBlocking {
        session(t0, "maps")
        now = t0 + 10 * min
        ingestor().ingest()

        // Morning alarm: the clock resumes, the screen-on is logged a second later.
        val later = t0 + 8 * hour
        ev(later, ACTIVITY_RESUMED, "clock")
        ev(later + 1_000, SCREEN_INTERACTIVE)
        ev(later + 2 * min, SCREEN_NON_INTERACTIVE)
        now = later + 5 * min
        val r = ingestor().ingest()

        assertFalse(r.gap)
        assertTrue(db.logDao().gapList().isEmpty())
    }

    @Test fun noGapAfterAShutdown() = runBlocking {
        // The phone died mid-session: no screen-off was logged, then it booted hours later.
        ev(t0, SCREEN_INTERACTIVE)
        ev(t0 + 1_000, ACTIVITY_RESUMED, "maps")
        now = t0 + 10 * min
        ingestor().ingest()

        session(t0 + 5 * hour, "mail")
        now = t0 + 6 * hour
        val r = ingestor().ingest()

        assertFalse(r.gap)
        assertTrue(db.logDao().gapList().isEmpty())
    }

    @Test fun noGapForAQuietScreenOffPeriod() = runBlocking {
        session(t0, "maps")
        now = t0 + 10 * min
        ingestor().ingest()

        // Phone sat locked for 8 h, then a normal screen-on.
        session(t0 + 8 * hour, "mail")
        now = t0 + 9 * hour
        val r = ingestor().ingest()

        assertFalse(r.gap)
        assertTrue(db.logDao().gapList().isEmpty())
    }

    @Test fun excludedPackagesAndSameAppResumesAreNotLaunches() = runBlocking {
        ev(t0, SCREEN_INTERACTIVE)
        ev(t0 + 1_000, ACTIVITY_RESUMED, "com.muthukumar.augur")
        ev(t0 + 2_000, ACTIVITY_RESUMED, "maps")
        ev(t0 + 3_000, ACTIVITY_PAUSED, "maps")
        ev(t0 + 4_000, ACTIVITY_RESUMED, "maps") // another activity of the same app
        ev(t0 + 5_000, ACTIVITY_RESUMED, "home.launcher")
        ev(t0 + 6_000, ACTIVITY_RESUMED, "maps") // back to maps from home: a launch
        now = t0 + min
        val r = ingestor().ingest()
        assertEquals(2, r.launches)
    }

    /** What `AppLauncher` does on a tap: the Launch row first, before the app resumes. */
    private suspend fun homeLaunch(ts: Long, pkg: String, slot: Int = 0): Long {
        val sid = db.logDao().latestScreenOn()?.id ?: 0
        return db.logDao().insertLaunch(Launch(0, ts, pkg, null, LaunchSource.DOCK, slot, sid, homeOriginated = true))
    }

    @Test fun homeLaunchIsCountedOnceAndItsResumeIsNotASecondLaunch() = runBlocking {
        // Augur is home here: its own resumes are excluded.
        ev(t0, SCREEN_INTERACTIVE)
        ev(t0 + 1_000, ACTIVITY_RESUMED, "com.muthukumar.augur")
        now = t0 + 2_000
        ingestor().ingest() // HomeActivity.onResume

        homeLaunch(t0 + 5_000, "maps")
        ev(t0 + 5_400, ACTIVITY_RESUMED, "maps")
        ev(t0 + 60_000, ACTIVITY_RESUMED, "com.muthukumar.augur")
        ev(t0 + 61_000, ACTIVITY_RESUMED, "mail") // not from Augur (e.g. recents): OTHER
        now = t0 + 2 * min
        val r = ingestor().ingest()

        assertEquals(2, r.launches)
        val rows = db.logDao().allLaunches()
        assertEquals(listOf("maps" to true, "mail" to false), rows.map { it.pkg to it.homeOriginated })
        assertEquals(LaunchSource.DOCK, rows[0].source)
        // L1: mail followed maps in the same session.
        assertEquals(1.0, db.countDao().allTransitions().single { it.nextPkg == "mail" && it.prevPkg == "maps" }.count, 0.0)

        // Counted once: a re-run doesn't count the home launch again.
        val before = counts()
        now = t0 + 3 * min
        ingestor().ingest()
        assertEquals(before, counts())

        RebuildCountsUseCase(db, CountUpdater(zone))()
        assertEquals(before, counts())
    }

    @Test fun shortcutLaunchCountsUnderItsOwnKeyAndRebuildMatches() = runBlocking {
        ev(t0, SCREEN_INTERACTIVE)
        ev(t0 + 1_000, ACTIVITY_RESUMED, "com.muthukumar.augur")
        now = t0 + 2_000
        ingestor().ingest()

        val sid = db.logDao().latestScreenOn()!!.id
        db.logDao().insertLaunch(Launch(0, t0 + 5_000, "chat", "amma", LaunchSource.PREDICTION_ROW, 1, sid, homeOriginated = true))
        ev(t0 + 5_400, ACTIVITY_RESUMED, "chat")
        ev(t0 + 60_000, ACTIVITY_RESUMED, "com.muthukumar.augur")
        ev(t0 + 61_000, ACTIVITY_RESUMED, "mail")
        now = t0 + 2 * min
        assertEquals(2, ingestor().ingest().launches)

        val (apps, transitions, _) = counts()
        assertEquals(listOf("chat/amma", "mail"), apps.map { it.pkg })
        // prev stays the app: mail followed chat.
        assertEquals(1.0, transitions.single { it.prevPkg == "chat" && it.nextPkg == "mail" }.count, 0.0)
        assertEquals(1, db.logDao().frequentShortcuts(1).size)
        assertEquals(0, db.logDao().frequentShortcuts(3).size)

        val before = counts()
        RebuildCountsUseCase(db, CountUpdater(zone))()
        assertEquals(before, counts())
    }

    @Test fun rebuildKeepsColdStartSeeds() = runBlocking {
        val seed = com.muthukumar.augur.core.data.AppCount("maps", 10.0, t0, seeded = true)
        db.countDao().insertAppCounts(listOf(seed))
        session(t0, "maps")
        now = t0 + hour
        ingestor().ingest()
        val real = db.countDao().allAppCounts().filter { !it.seeded }
        assertEquals(listOf("maps" to 1.0), real.map { it.pkg to it.decayedCount })
        RebuildCountsUseCase(db, CountUpdater(zone))()
        assertEquals(listOf(seed), db.countDao().allAppCounts().filter { it.seeded })
        assertEquals(real, db.countDao().allAppCounts().filter { !it.seeded })
    }

    @Test fun notificationClickWithin3sIsANotificationLaunch() = runBlocking {
        ev(t0, SCREEN_INTERACTIVE)
        ev(t0 + 1_000, ACTIVITY_RESUMED, "com.muthukumar.augur")
        db.logDao().insertEvent(UsageEvent(0, t0 + 10_000, "chat", null, NOTIFICATION_CLICK, 0))
        ev(t0 + 11_000, ACTIVITY_RESUMED, "chat")
        ev(t0 + 20_000, ACTIVITY_RESUMED, "com.muthukumar.augur")
        db.logDao().insertEvent(UsageEvent(0, t0 + 30_000, "mail", null, NOTIFICATION_CLICK, 0))
        ev(t0 + 34_000, ACTIVITY_RESUMED, "mail") // 4 s later: too late, OTHER
        now = t0 + min
        ingestor().ingest()

        val rows = db.logDao().allLaunches()
        assertEquals(listOf(LaunchSource.NOTIFICATION, LaunchSource.OTHER), rows.map { it.source })
        assertTrue(rows.none { it.homeOriginated })
    }

    /** Spec: ABAB, "Each `ScreenOn` is stamped with its arm" (by its start time; none outside the 4 weeks or after Stop). */
    @Test fun screenOnsAreStampedWithTheExperimentArm() = runBlocking {
        val monday = Instant.parse("2026-11-23T00:00:00Z").toEpochMilli()
        settings.updateData {
            it.toBuilder().setExperiment(
                com.muthukumar.augur.core.data.settings.Experiment.newBuilder().setStartTs(monday).setZone("UTC"),
            ).build()
        }
        val day = 24 * hour
        session(t0 - day, "maps")  // Sunday: before the start
        session(t0, "maps")        // week 1: A
        now = t0 + hour
        ingestor().ingest()
        session(t0 + 7 * day, "mail") // week 2: B
        now = t0 + 7 * day + hour
        ingestor().ingest()
        settings.updateData { it.toBuilder().setExperiment(it.experiment.toBuilder().setStoppedTs(t0 + 8 * day)).build() }
        session(t0 + 9 * day, "mail") // after Stop: unstamped
        now = t0 + 9 * day + hour
        ingestor().ingest()

        val arms = db.logDao().allScreenOns().sortedBy { it.ts }.map { it.experimentArm }
        val A = com.muthukumar.augur.core.data.ExperimentArm.A
        val B = com.muthukumar.augur.core.data.ExperimentArm.B
        assertEquals(listOf(null, A, B, null), arms)
        // Arm A ranks with L0 alone; arm B with what FlagController enabled.
        val s = settings.data.first().toBuilder().clearExperiment()
            .setExperiment(com.muthukumar.augur.core.data.settings.Experiment.newBuilder().setStartTs(monday).setZone("UTC"))
            .addRungs(com.muthukumar.augur.core.data.settings.RungState.newBuilder().setRung("L1").setOn(true).setWeight(1.0)).build()
        assertEquals(setOf(com.muthukumar.augur.engine.Rung.L0), EngineFlags.live(s, t0).enabled)
        assertEquals(setOf(com.muthukumar.augur.engine.Rung.L0, com.muthukumar.augur.engine.Rung.L1), EngineFlags.live(s, t0 + 7 * day).enabled)
    }

    private fun createTempDirectory(): File = kotlin.io.path.createTempDirectory("augur-test").toFile()

    private companion object { const val SYSTEM_UI = "com.android.systemui" }
}
