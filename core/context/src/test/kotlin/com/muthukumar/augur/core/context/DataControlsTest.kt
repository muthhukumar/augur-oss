package com.muthukumar.augur.core.context

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.augur.core.data.AppCount
import com.muthukumar.augur.core.data.AppMeta
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.AugurSettingsSerializer
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.Launch
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.data.Place
import com.muthukumar.augur.core.data.ScreenOn
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageEvent
import com.muthukumar.augur.core.data.UsageEventType.ACTIVITY_RESUMED
import com.muthukumar.augur.core.data.WidgetSlot
import com.muthukumar.augur.core.data.settings.FocusDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Settings → Data: event-log retention prunes by age; erase empties what was learned and keeps your choices. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class DataControlsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AugurDatabase
    private lateinit var settings: SettingsStore
    private lateinit var scope: CoroutineScope
    private lateinit var dir: File

    private val day = LogRetention.DAY_MS
    private val now = Instant.parse("2026-11-28T12:00:00Z").toEpochMilli()
    private val clock = Clock.fixed(Instant.ofEpochMilli(now), ZoneOffset.UTC)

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

    private fun createTempDirectory(): File = kotlin.io.path.createTempDirectory("augur-data").toFile()

    /** One screen session at [ts] with a context, an event and a home launch. */
    private suspend fun sessionAt(ts: Long) {
        val log = db.logDao()
        val ctx = log.insertContext(ContextSnapshot(0, ts, 0, false, null, Motion.STILL, false, false, 2, null, null))
        val so = log.insertScreenOn(ScreenOn(0, ts, ts, ts, ctx, null))
        log.insertEvent(UsageEvent(0, ts, "maps", null, ACTIVITY_RESUMED, so))
        log.insertLaunch(Launch(0, ts, "maps", null, LaunchSource.PREDICTION_ROW, 1, so, true))
    }

    @Test fun `retention keeps everything by default and prunes rows older than the window`() = runBlocking {
        sessionAt(now - 200 * day)
        sessionAt(now - 100 * day)
        sessionAt(now - 10 * day)
        val retention = LogRetention(db, settings, clock)

        assertEquals(0, retention.prune(force = true)) // keep forever
        assertEquals(3, db.logDao().launchCount())

        retention.set(180)
        assertEquals(2, db.logDao().launchCount())
        assertEquals(2, db.logDao().eventCount())
        assertEquals(now, settings.data.first().lastPruneTs)

        retention.set(90)
        assertEquals(1, db.logDao().launchCount())
        assertEquals(1, db.logDao().allScreenOns().size)
        assertEquals(1, db.logDao().allContexts().size)

        // Within a day of the last prune, the backstop doesn't prune again.
        sessionAt(now - 120 * day)
        assertEquals(0, retention.prune())
        assertEquals(2, db.logDao().launchCount())
    }

    @Test fun `erase empties the log and learning but keeps the dock, tags, widgets and focus hours`() = runBlocking {
        sessionAt(now - day)
        db.countDao().upsertAppCount(AppCount("maps", 3.0, now - day))
        val placeId = db.placeDao().insertPlace(Place(0, "Office", listOf("aa:bb"), null, null, 50f, 4))
        db.homeDao().upsertAppMeta(AppMeta("maps", "Maps", 0, 0, true, listOf(placeId)))
        db.homeDao().upsertWidget(WidgetSlot(7, "pkg/.W", 0, null))
        settings.updateData {
            it.toBuilder().setLastIngestedTs(now - day).setLastReplayTs(now - day)
                .addFocusDays(FocusDay.newBuilder().setDay(0).setEnabled(true).setStartMin(540).setEndMin(780)).build()
        }

        val bandit = BanditStore(db, clock)
        LearningEraser(db, settings, Predictor(db, settings, ModelStore(db), bandit, clock), bandit, clock).erase()

        assertEquals(0, db.logDao().launchCount())
        assertEquals(0, db.logDao().eventCount())
        assertTrue(db.countDao().allAppCounts().isEmpty())
        assertTrue(db.placeDao().allPlaces().isEmpty())
        val meta = db.homeDao().appMeta("maps")!!
        assertEquals(0, meta.pinnedSlot)
        assertTrue(meta.focusTagged)
        assertTrue(meta.excludedPlaces.isEmpty())
        assertEquals(1, db.homeDao().widgetList().size)
        val s = settings.data.first()
        assertEquals(now, s.lastIngestedTs) // the system's history isn't pulled back in
        assertEquals(0L, s.lastReplayTs)
        assertEquals(1, s.focusDaysCount)
    }
}
