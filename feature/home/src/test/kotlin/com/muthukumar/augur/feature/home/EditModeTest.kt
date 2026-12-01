package com.muthukumar.augur.feature.home

import android.content.ComponentName
import android.os.Process
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.LiveRow
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.data.ContextSnapshot
import com.muthukumar.augur.core.data.HomeLayout
import com.muthukumar.augur.core.data.HomeZone
import com.muthukumar.augur.core.data.HourOfWeek
import com.muthukumar.augur.core.data.Motion
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.core.context.toCtx
import com.muthukumar.augur.engine.Cand
import com.muthukumar.augur.engine.Ranked
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Launcher step 2: edit mode (Compose UI test under Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w411dp-h891dp")
class EditModeTest {
    @get:Rule val compose = createComposeRule()

    /** Stands in for HomeViewModel's draft. */
    private class FakeEdit(rowLocked: Boolean = false) : EditControls {
        var state by mutableStateOf(EditState(HomeLayout.DEFAULT, List(7) { null }, rowLocked = rowLocked))
        var saved: HomeLayout? = null
        var cancelled = false
        override fun editLayout(f: (HomeLayout) -> HomeLayout) {
            val next = f(state.layout).normalized()
            state = state.copy(layout = if (state.rowLocked) next.copy(rowSlots = state.layout.rowSlots) else next)
        }
        override fun select(z: HomeZone?) { state = state.copy(selected = z) }
        override fun cancelEdit() { cancelled = true }
        override fun saveEdit() { saved = state.layout }
    }

    private fun setContent(edit: FakeEdit) {
        compose.setContent {
            AugurTheme {
                Box(Modifier.fillMaxSize()) {
                    val l = edit.state.layout
                    val zones = l.order.filter { !l.isHidden(it) }
                    val reorder = rememberZoneReorder(edit, zones)
                    Column(Modifier.fillMaxSize().padding(top = 320.dp)) {
                        zones.forEach { z -> androidx.compose.runtime.key(z) {
                            EditFrame(z, edit.state.selected == z, passThrough = false, reorder = reorder, modifier = Modifier.padding(top = EDIT_GAP), onSelect = { edit.select(z) }) {
                                Box(Modifier.fillMaxWidth().height(60.dp).background(Color.Gray))
                            }
                        } }
                    }
                    EditPanel(edit, edit.state, l, Modifier, onAddWidget = {})
                }
            }
        }
    }

    @Test
    fun `selecting the row shows its options and the stepper changes the draft`() {
        val edit = FakeEdit()
        setContent(edit)
        compose.onNodeWithText("Edit home").assertExists()
        compose.onNodeWithContentDescription("Prediction row. Tap to change it, drag to move it.").performClick()
        compose.waitForIdle()
        assertEquals(HomeZone.ROW, edit.state.selected)
        compose.onNodeWithText("Slots").assertExists()
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithContentDescription("More").performClick() // capped at 6
        compose.waitForIdle()
        assertEquals(6, edit.state.layout.rowSlots)
        compose.onNodeWithContentDescription("2").performClick() // two lines
        compose.waitForIdle()
        assertEquals(2, edit.state.layout.rowLines)

        // Hide it: the frame goes, and the panel offers it back.
        compose.onNodeWithText("Show").performClick()
        compose.waitForIdle()
        assertEquals(0, edit.state.layout.rowSlots)
        assertNull(edit.state.selected)
        compose.onNodeWithTag("edit:ROW").assertDoesNotExist()
        compose.onNodeWithText("+ Row").performClick()
        compose.waitForIdle()
        assertEquals(4, edit.state.layout.rowSlots)

        compose.onNodeWithText("Done").performClick()
        assertEquals(edit.state.layout, edit.saved)
    }

    @Test
    fun `the row size is locked during an experiment`() {
        val edit = FakeEdit(rowLocked = true)
        setContent(edit)
        edit.select(HomeZone.ROW)
        compose.waitForIdle()
        compose.onNodeWithText("The size is fixed while the experiment runs, so its weeks compare.").assertExists()
        compose.onNodeWithContentDescription("More").performClick()
        compose.waitForIdle()
        assertEquals(4, edit.state.layout.rowSlots)
    }

    @Test
    fun `dragging the dock's tab up past the row swaps them`() {
        val edit = FakeEdit()
        setContent(edit)
        compose.onNodeWithTag("edit:DOCK").performTouchInput {
            // The tab sits just above the frame's top-left corner.
            val start = androidx.compose.ui.geometry.Offset(48.dp.toPx(), -(EDIT_GAP - 16.dp).toPx())
            down(start)
            repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(0f, -12.dp.toPx())) }
            up()
        }
        compose.waitForIdle()
        val order = edit.state.layout.order
        assert(order.indexOf(HomeZone.DOCK) < order.indexOf(HomeZone.ROW)) { "order was $order" }
        assertEquals(HomeZone.DOCK, edit.state.selected)
        // It settles back into place once released.
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithTag("edit:DOCK").assertExists()
    }

    @Test
    fun `a six-slot two-line row without labels`() {
        val snapshot = ContextSnapshot(0, 0, HourOfWeek.of(0, java.time.ZoneOffset.UTC), false, null, Motion.STILL, false, false, 2, null, null)
        fun app(p: String) = AppEntry(p, "Label $p", ComponentName(p, "$p.Main"), Process.myUserHandle(), 0L)
        // Ranked for 4 slots; the layout now asks for 6: two come from the ranks behind.
        val row = LiveRow(
            slots = (1..4).map { RowEntry(Ranked(Cand("a$it"), 0.2, null, it), app("a$it"), null, null) },
            more = (5..8).map { RowEntry(Ranked(Cand("a$it"), 0.1, null, it), app("a$it"), null, null) },
            top8 = emptyList(), p = emptyMap(), widgets = emptyList(), ctx = snapshot.toCtx(), snapshot = snapshot,
            contextId = 0, placeName = null, rungMask = 1, shown = emptyList(),
        )
        val actions = object : RowActions {
            override suspend fun appIcon(app: AppEntry, px: Int) = null
            override suspend fun entryIcon(e: RowEntry, px: Int) = null
            override fun open(e: RowEntry, bounds: androidx.compose.ui.geometry.Rect?) = Unit
            override fun menu(e: RowEntry) = Unit
        }
        compose.setContent {
            AugurTheme { PredictionRow(row, 0, actions, HomeLayout.DEFAULT.copy(rowSlots = 6, rowLines = 2, rowLabels = false)) }
        }
        (1..6).forEach { compose.onNodeWithTag("slot:a$it").assertExists() }
        compose.onNodeWithText("Label a1").assertDoesNotExist()
    }
}
