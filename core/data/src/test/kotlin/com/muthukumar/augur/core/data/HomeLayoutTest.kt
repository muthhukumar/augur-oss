package com.muthukumar.augur.core.data

import com.muthukumar.augur.core.data.settings.AugurSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    private val d = HomeLayout.DEFAULT

    @Test fun `unset layout is the M0 layout`() {
        val l = HomeLayouts.of(AugurSettings.getDefaultInstance())
        assertEquals(HomeLayout.DEFAULT, l)
        assertEquals(listOf(HomeZone.WIDGETS, HomeZone.CARD, HomeZone.ROW, HomeZone.DOCK, HomeZone.SEARCH), l.visible)
        assertEquals(4, l.rowSlots)
        assertEquals(5, l.dockSlots)
    }

    @Test fun `stored layout round-trips, including a row of 0`() {
        val l = d.copy(
            order = listOf(HomeZone.DOCK, HomeZone.ROW, HomeZone.WIDGETS, HomeZone.CARD, HomeZone.SEARCH),
            widgetsHidden = true, search = SearchPosition.TOP, dockSlots = 7, dockLabels = true,
            rowSlots = 0, rowLines = 1, rowLabels = false, iconSize = IconSize.LARGE,
        )
        val s = HomeLayouts.write(AugurSettings.getDefaultInstance(), l)
        assertEquals(l, HomeLayouts.of(s))
        assertEquals(listOf(HomeZone.DOCK, HomeZone.CARD), HomeLayouts.of(s).visible)
    }

    @Test fun `hiding and showing a zone`() {
        val noRow = d.withHidden(HomeZone.ROW, true)
        assertEquals(0, noRow.rowSlots)
        assertTrue(noRow.isHidden(HomeZone.ROW))
        assertFalse(HomeZone.ROW in noRow.visible)
        assertEquals(4, noRow.withHidden(HomeZone.ROW, false).rowSlots) // back at its default
        assertEquals(6, d.copy(rowSlots = 6).withHidden(HomeZone.ROW, false).rowSlots) // a shown row keeps its size
        assertEquals(SearchPosition.BOTTOM, d.withHidden(HomeZone.SEARCH, true).withHidden(HomeZone.SEARCH, false).search)
        assertEquals(SearchPosition.TOP, d.copy(search = SearchPosition.TOP).withHidden(HomeZone.SEARCH, false).search)
        assertEquals(d, d.withHidden(HomeZone.CARD, true)) // cards can't be hidden
        assertFalse(HomeZone.SEARCH in d.copy(search = SearchPosition.TOP).visible) // drawn at the top instead
    }

    @Test fun `drag steps move a zone next to its neighbour`() {
        val up = d.movedNextTo(HomeZone.DOCK, HomeZone.ROW, after = false)
        assertEquals(listOf(HomeZone.WIDGETS, HomeZone.CARD, HomeZone.DOCK, HomeZone.ROW, HomeZone.SEARCH), up.order)
        val down = d.movedNextTo(HomeZone.WIDGETS, HomeZone.CARD, after = true)
        assertEquals(listOf(HomeZone.CARD, HomeZone.WIDGETS, HomeZone.ROW, HomeZone.DOCK, HomeZone.SEARCH), down.order)
        assertEquals(d, d.movedNextTo(HomeZone.ROW, HomeZone.ROW, after = true))
        // Past a hidden zone: the order keeps the hidden one where it was.
        val hidden = d.copy(widgetsHidden = true).movedNextTo(HomeZone.CARD, HomeZone.SEARCH, after = true)
        assertEquals(listOf(HomeZone.WIDGETS, HomeZone.ROW, HomeZone.DOCK, HomeZone.SEARCH, HomeZone.CARD), hidden.order)
    }

    @Test fun `normalized clamps sizes and repairs the order`() {
        val n = HomeLayout(order = listOf(HomeZone.ROW, HomeZone.ROW), dockSlots = 9, rowSlots = 1, rowLines = 2).normalized()
        assertEquals(HomeZone.entries.toSet(), n.order.toSet())
        assertEquals(5, n.order.size)
        assertEquals(HomeZone.ROW, n.order.first())
        assertEquals(7, n.dockSlots)
        assertEquals(1, n.rowLines) // one slot can't be on two lines
        assertEquals(3, d.copy(rowSlots = 5, rowLines = 2).rowPerLine)
        assertEquals(6, d.copy(rowSlots = 6).rowPerLine)
    }
}
