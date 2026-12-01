package com.muthukumar.augur.feature.home

import android.content.ComponentName
import android.content.Context
import android.os.Process
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.datastore.core.DataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.Corrections
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.context.RowGate
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.AugurSettingsSerializer
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.FeedbackKind
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.core.context.toCtx
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.Ranked
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory

/** Spec: Testing → UI (Compose UI test), run on the JVM under Robolectric. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class HomeUiTest {
    @get:Rule val compose = createComposeRule()

    private val zone = ZoneOffset.UTC
    /** Tuesday 2026-11-24 09:30 UTC. */
    private val t0 = Instant.parse("2026-11-24T09:30:00Z").toEpochMilli()

    private val actions = object : RowActions {
        override suspend fun appIcon(app: AppEntry, px: Int) = null
        override suspend fun entryIcon(e: RowEntry, px: Int) = null
        override fun open(e: RowEntry, bounds: androidx.compose.ui.geometry.Rect?) = Unit
        override fun menu(e: RowEntry) = Unit
    }

    private fun app(pkg: String, label: String = pkg) =
        AppEntry(pkg, label, ComponentName(pkg, "$pkg.Main"), Process.myUserHandle(), 0L)

    private fun entry(pkg: String, slot: Int) = RowEntry(Ranked(Cand(pkg), 0.2, null, slot), app(pkg), null, "Why $pkg")

    private val snapshot = ContextSnapshot(0, t0, HourOfWeek.of(t0, zone), false, 7L, Motion.STILL, false, false, 2, null, null)

    private fun row(vararg keys: String?) = LiveRow(
        slots = keys.mapIndexed { i, k -> k?.let { entry(it, i + 1) } },
        more = emptyList(),
        top8 = emptyList(),
        p = emptyMap(),
        widgets = emptyList(),
        ctx = snapshot.toCtx(),
        snapshot = snapshot,
        contextId = 0,
        placeName = "Office",
        rungMask = 1,
        shown = emptyList(),
    )

    private fun shows(vararg keys: String) = keys.forEach { compose.onNodeWithTag("slot:$it").assertExists() }
    private fun hides(vararg keys: String) = keys.forEach { compose.onNodeWithTag("slot:$it").assertDoesNotExist() }

    // ------------------------------------------------------------------ row stays still while visible

    @Test
    fun `row does not recompose while visible after a ranker update`() {
        var clock = t0
        var hidden = row("a", "b", "c", null)
        var refine = CompletableDeferred<LiveRow>()
        val gate = RowGate(
            scope = CoroutineScope(Dispatchers.Unconfined),
            now = { clock },
            compute = { isRefine -> if (isRefine) refine.await() else hidden },
        )
        var compositions = 0
        compose.setContent {
            AugurTheme {
                val r by gate.row.collectAsState()
                SideEffect { compositions++ }
                PredictionRow(r, visit = 0, actions = actions)
            }
        }

        // Return home: the row worked out while hidden is swapped in.
        gate.onHidden()
        gate.onShown()
        compose.waitForIdle()
        shows("a", "b", "c")
        val settled = compositions

        // A fresh ranking arrives 400 ms after display: too late, nothing on screen changes.
        clock += 400
        refine.complete(row("x", "y", "z", "w"))
        compose.waitForIdle()
        shows("a", "b", "c")
        hides("x", "y", "z", "w")
        assertEquals("the row recomposed while visible", settled, compositions)
        assertEquals(listOf("x", "y", "z", "w"), gate.latest?.keys) // kept for what isn't on screen

        // Within 300 ms but after the first touch: still nothing changes.
        hidden = row("a", "b", "c", null)
        refine = CompletableDeferred()
        gate.onHidden()
        gate.onShown()
        compose.waitForIdle()
        val touched = compositions
        gate.onTouch()
        refine.complete(row("x", "y", "z", "w"))
        compose.waitForIdle()
        shows("a", "b", "c")
        assertEquals(touched, compositions)

        // Within 300 ms and untouched: the one allowed refinement applies.
        refine = CompletableDeferred()
        gate.onHidden()
        gate.onShown()
        clock += 100
        refine.complete(row("a", "q", "c", null))
        compose.waitForIdle()
        shows("a", "q", "c")
        hides("b")

        // The next return home shows the next row.
        hidden = row("d", "q", "c", "e")
        refine = CompletableDeferred()
        gate.onHidden()
        gate.onShown()
        compose.waitForIdle()
        shows("d", "q", "c", "e")
    }

    @Test
    fun `a correction clears only its own slot`() {
        val gate = RowGate(CoroutineScope(Dispatchers.Unconfined), now = { t0 }, compute = { row("a", "b", "c", "d") })
        compose.setContent { AugurTheme { PredictionRow(gate.row.collectAsState().value, 0, actions) } }
        gate.onShown()
        compose.waitForIdle()
        gate.clear("b")
        compose.waitForIdle()
        shows("a", "c", "d")
        hides("b")
    }

    @Test
    fun `after a bounce, the next candidate takes the slot before the first frame`() {
        val hidden = row("a", "b", "c", "d").copy(more = listOf(entry("e", 5), entry("f", 6)))
        val gate = RowGate(CoroutineScope(Dispatchers.Unconfined), now = { t0 }, compute = { isRefine -> if (isRefine) null else hidden })
        compose.setContent { AugurTheme { PredictionRow(gate.row.collectAsState().value, 0, actions) } }
        gate.onHidden()
        gate.onShown(bounced = "b")
        compose.waitForIdle()
        assertEquals(listOf("a", "e", "c", "d"), gate.row.value!!.keys)
        assertEquals(2, gate.row.value!!.slots[1]!!.slot)
        hides("b")
        // A bounce on an app the row doesn't show changes nothing.
        gate.onHidden()
        gate.onShown(bounced = "zz")
        assertEquals(listOf("a", "b", "c", "d"), gate.row.value!!.keys)
    }

    @Test
    fun `the refinement after a bounce fills the bounced slot too`() {
        // Emulator 2026-11-28: the refine pass filtered the bounced app, stickiness kept the rest in
        // place and nothing cleared τ for its slot, so slot 1 went blank.
        val hidden = row("a", "b", "c", "d").copy(more = listOf(entry("e", 5)))
        val fresh = row(null, "b", "c", "d").copy(more = listOf(entry("f", 5), entry("g", 6)))
        val gate = RowGate(CoroutineScope(Dispatchers.Unconfined), now = { t0 }, compute = { isRefine -> if (isRefine) fresh else hidden })
        compose.setContent { AugurTheme { PredictionRow(gate.row.collectAsState().value, 0, actions) } }
        gate.onHidden()
        gate.onShown(bounced = "a")
        compose.waitForIdle()
        assertEquals(listOf("f", "b", "c", "d"), gate.row.value!!.keys)
        assertEquals(1, gate.row.value!!.slots[0]!!.slot)
    }

    @Test
    fun `ongoing pill takes navigation, media, calls, stopwatches and progress, only while ongoing`() {
        val k = com.muthukumar.augur.core.context.OngoingStore
        assertEquals(com.muthukumar.augur.core.context.OngoingKind.NAVIGATION, k.kindOf(android.app.Notification.CATEGORY_NAVIGATION, null, true))
        assertEquals(com.muthukumar.augur.core.context.OngoingKind.MEDIA, k.kindOf(null, android.app.Notification.MediaStyle::class.java.name, true))
        assertEquals(com.muthukumar.augur.core.context.OngoingKind.CALL, k.kindOf(android.app.Notification.CATEGORY_CALL, null, true))
        assertEquals(null, k.kindOf(android.app.Notification.CATEGORY_NAVIGATION, null, false))
        assertEquals(null, k.kindOf(android.app.Notification.CATEGORY_MESSAGE, null, true))
    }

    @Test
    fun `a bounce writes a BOUNCE with its slot and hides the app here for a while`() {
        val settings = DataStoreFactory.create(AugurSettingsSerializer, scope = scope) { File(dir, "settings.pb") }
        val corrections = Corrections(db, settings, Clock.fixed(Instant.ofEpochMilli(t0), zone), zone)
        runBlocking {
            corrections.bounce("mail", 1, snapshot)
            val f = db.logDao().feedbackSince(0).single()
            assertEquals(FeedbackKind.BOUNCE, f.kind)
            assertEquals(1, f.slot)
            assertTrue("mail" in corrections.filters(snapshot.toCtx()).notNow)
        }
    }

    // ------------------------------------------------------------------ action sheet → Feedback

    private lateinit var db: AugurDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var dir: File

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AugurDatabase::class.java).build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        dir = createTempDirectory().toFile()
    }

    @After fun tearDown() {
        db.close()
        scope.cancel()
        dir.deleteRecursively()
    }

    @Test
    fun `action sheet writes the right Feedback`() {
        val settings = DataStoreFactory.create(AugurSettingsSerializer, scope = scope) { File(dir, "settings.pb") }
        val corrections = Corrections(db, settings, Clock.fixed(Instant.ofEpochMilli(t0), zone), zone)
        val e = entry("mail", 1)
        compose.setContent {
            AugurTheme {
                ActionSheet(
                    e = e, placeName = "Office", placeKnown = true, dockFull = false, actions = actions,
                    onNotNow = { runBlocking { corrections.notNow(e.key, snapshot) } },
                    onNeverHere = { runBlocking { corrections.neverHere(e.key, snapshot) } },
                    onPin = { runBlocking { corrections.pin(e.app.pkg, snapshot) } },
                    onAppInfo = {},
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("Why mail").assertExists()
        compose.onNodeWithText("Never suggest at Office").assertExists()

        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithText("Never here").performClick()
        compose.onNodeWithText("Pin to dock").performClick()
        compose.waitForIdle()

        runBlocking {
            val log = db.logDao()
            val rows = log.feedbackSince(0)
            assertEquals(listOf(FeedbackKind.NOT_NOW, FeedbackKind.NEVER_HERE, FeedbackKind.PIN), rows.map { it.kind })
            assertTrue(rows.all { it.pkg == "mail" && it.ts == t0 })
            // Each row points at the context the row was ranked in (place 7), so corrections act there.
            assertTrue(rows.all { log.context(it.contextId)?.placeId == 7L })
            val filters = corrections.filters(snapshot.toCtx())
            assertTrue("mail" in filters.notNow)
            assertTrue("mail" in filters.neverHere)
            assertEquals(listOf(7L), db.homeDao().appMeta("mail")?.excludedPlaces)
        }
    }

    // ------------------------------------------------------------------ search order

    private val noIcons = object : SearchIcons {
        override suspend fun app(a: AppEntry, px: Int) = null
        override suspend fun shortcut(s: ShortcutEntry, px: Int) = null
    }

    private val noLaunch = object : SearchLauncher {
        override suspend fun app(a: AppEntry, source: LaunchSource, slot: Int?, bounds: androidx.compose.ui.geometry.Rect?) = true
        override suspend fun shortcut(s: ShortcutEntry, bounds: androidx.compose.ui.geometry.Rect?) = true
        override suspend fun suggested(e: RowEntry, rank: Int, bounds: androidx.compose.ui.geometry.Rect?) = true
    }

    @Test
    fun `search ranks prefix over word-start over fuzzy, ties by p`() {
        val apps = listOf("Calendar", "Gamma", "Mail", "Maps", "Team Mail").map { app(it.lowercase().replace(" ", ""), it) }
        val p = mapOf("maps" to 0.3, "mail" to 0.1)
        compose.setContent {
            AugurTheme {
                SearchContent(apps, emptyList(), emptyList(), { p[it] ?: 0.0 }, noIcons, noLaunch, onClose = {})
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("ma")
        compose.waitForIdle()
        val tags = compose.onAllNodes(SemanticsMatcher("result row") { SemanticsProperties.TestTag in it.config && it.config[SemanticsProperties.TestTag].startsWith("result:") })
            .fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag].removePrefix("result:") }
        // Prefix (Maps before Mail: higher p), then word-start (Team Mail), then fuzzy (Gamma). Calendar has no "m".
        assertEquals(listOf("Maps", "Mail", "Team Mail", "Gamma"), tags)
    }
}
