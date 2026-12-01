package com.muthukumar.augur.core.data

import com.muthukumar.augur.core.data.WidgetSlots.cell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetGridTest {
    private val cellW = 75f
    private val cellH = WidgetGrid.cellHeight(cellW)

    private fun noOverlaps(cells: List<Cell>) {
        for (i in cells.indices) for (j in i + 1 until cells.size) assertFalse("${cells[i]} overlaps ${cells[j]}", cells[i].overlaps(cells[j]))
    }

    @Test fun `columns follow the screen width`() {
        assertEquals(4, WidgetGrid.columns(360f))
        assertEquals(4, WidgetGrid.columns(399.9f))
        assertEquals(5, WidgetGrid.columns(411f))
    }

    @Test fun `a 1x1 takes one cell and sizes count the padding`() {
        val l = WidgetGrid.limits(ProviderSize(minWidth = 40f, minHeight = 40f), 5, 6, cellW, cellH)
        assertEquals(1, l.defX); assertEquals(1, l.defY)
        // Legacy formula sizes (70n − 30): 250 dp wide is 4 cells, 110 dp tall is 2.
        val agenda = WidgetGrid.limits(ProviderSize(minWidth = 250f, minHeight = 110f), 5, 6, cellW, cellH)
        assertEquals(4, agenda.defX); assertEquals(2, agenda.defY)
        assertEquals(2 * cellH - WidgetGrid.CELL_PAD, WidgetGrid.sizeFor(2, cellH), 0.001f)
    }

    @Test fun `target cells win and are clamped to the grid`() {
        val l = WidgetGrid.limits(ProviderSize(minWidth = 40f, minHeight = 40f, targetCellWidth = 6, targetCellHeight = 2), 4, 6, cellW, cellH)
        assertEquals(4, l.defX); assertEquals(2, l.defY)
    }

    @Test fun `resize limits follow resizeMode and minResize and maxResize`() {
        val fixed = WidgetGrid.limits(ProviderSize(minWidth = 140f, minHeight = 140f), 5, 6, cellW, cellH)
        assertEquals(fixed.defX, fixed.minX); assertEquals(fixed.defX, fixed.maxX)
        assertEquals(fixed.defY, fixed.minY); assertEquals(fixed.defY, fixed.maxY)

        val p = ProviderSize(
            minWidth = 250f, minHeight = 110f, minResizeWidth = 60f, minResizeHeight = 40f,
            maxResizeWidth = 0f, maxResizeHeight = 250f, resizeHorizontal = true, resizeVertical = true,
        )
        val l = WidgetGrid.limits(p, 5, 6, cellW, cellH)
        assertEquals(1, l.minX); assertEquals(5, l.maxX) // no max width: the grid's width
        assertEquals(1, l.minY); assertEquals(WidgetGrid.spansFor(250f, cellH), l.maxY)

        val horizontalOnly = WidgetGrid.limits(p.copy(resizeVertical = false), 5, 6, cellW, cellH)
        assertEquals(1, horizontalOnly.minX)
        assertEquals(horizontalOnly.defY, horizontalOnly.minY); assertEquals(horizontalOnly.defY, horizontalOnly.maxY)
    }

    @Test fun `first free fills rows left to right`() {
        val taken = listOf(Cell(0, 0, 2, 2), Cell(2, 0, 2, 1))
        assertEquals(Cell(4, 0, 1, 1), WidgetGrid.firstFree(taken, 1, 1, 5))
        assertEquals(Cell(2, 1, 2, 1), WidgetGrid.firstFree(taken, 2, 1, 5))
        assertEquals(Cell(0, 2, 5, 2), WidgetGrid.firstFree(taken, 5, 2, 5))
    }

    @Test fun `placing on top of others pushes them to free spots`() {
        val items = listOf(GridItem(1, Cell(0, 0, 2, 2)), GridItem(2, Cell(2, 0, 2, 2)), GridItem(3, Cell(0, 2, 4, 1)))
        val out = WidgetGrid.place(items, 3, Cell(1, 0, 2, 1), cols = 4)
        assertEquals(Cell(1, 0, 2, 1), out.first { it.key == 3 }.cell)
        noOverlaps(out.map { it.cell })
        assertEquals(3, out.size)
    }

    @Test fun `place keeps a target inside the columns`() {
        val out = WidgetGrid.place(emptyList(), 9, Cell(4, -1, 3, 1), cols = 5)
        assertEquals(Cell(2, 0, 3, 1), out.single().cell)
    }

    @Test fun `resize keeps the opposite edge and the limits`() {
        val l = SpanLimits(defX = 2, defY = 2, minX = 1, minY = 1, maxX = 4, maxY = 3)
        val start = Cell(1, 1, 2, 2)
        assertEquals(Cell(1, 1, 4, 2), WidgetGrid.resize(start, WidgetGrid.Edge.RIGHT, 5, 0, l, cols = 5))
        assertEquals(Cell(0, 1, 3, 2), WidgetGrid.resize(start, WidgetGrid.Edge.LEFT, -3, 0, l, cols = 5))
        assertEquals(Cell(1, 0, 2, 3), WidgetGrid.resize(start, WidgetGrid.Edge.TOP, 0, -4, l, cols = 5))
        assertEquals(Cell(1, 1, 2, 1), WidgetGrid.resize(start, WidgetGrid.Edge.BOTTOM, 0, -5, l, cols = 5))
        // The right edge can't pass the last column.
        assertEquals(Cell(3, 0, 2, 1), WidgetGrid.resize(Cell(3, 0, 1, 1), WidgetGrid.Edge.RIGHT, 3, 0, l, cols = 5))
    }

    // ------------------------------------------------------------ saved slots

    private fun slot(id: Int, c: Cell? = null, stack: Int = id, order: Int = 0) =
        WidgetSlot(id, "p/.W$id", order, null, c?.col ?: -1, c?.row ?: -1, c?.spanX ?: 0, c?.spanY ?: 0, stack)

    private val twoByTwo: (WidgetSlot) -> Pair<Int, Int> = { 2 to 2 }

    @Test fun `widgets from before the grid become one stack`() {
        val legacy = listOf(WidgetSlot(7, "a/.A", 0, null), WidgetSlot(3, "b/.B", 1, null))
        val out = WidgetSlots.normalize(legacy, 5, twoByTwo)
        assertEquals(setOf(3), out.map { it.stack }.toSet())
        assertTrue(out.all { it.cell == Cell(0, 0, 2, 2) })
        assertEquals(1, WidgetSlots.groups(out).size)
    }

    @Test fun `normalize clamps to fewer columns and resolves overlaps`() {
        val saved = listOf(slot(1, Cell(0, 0, 5, 2)), slot(2, Cell(3, 2, 2, 1)), slot(3, Cell(3, 2, 1, 1)))
        val out = WidgetSlots.normalize(saved, 4, twoByTwo)
        assertEquals(Cell(0, 0, 4, 2), out.first { it.appWidgetId == 1 }.cell)
        assertTrue(out.all { it.cell.right <= 4 })
        noOverlaps(WidgetSlots.items(out).map { it.cell })
    }

    @Test fun `layout survives a save and reload`() {
        val a = WidgetSlots.add(emptyList(), WidgetSlot(10, "p/.A", 0, null), 4 to 2, null, 5)
        val b = WidgetSlots.add(a, WidgetSlot(11, "p/.B", 1, null), 1 to 1, null, 5)
        val c = WidgetSlots.move(b, 11, Cell(4, 0, 1, 1), 5)
        // Reloading normalizes what was saved; a valid layout comes back unchanged.
        assertEquals(c, WidgetSlots.normalize(c, 5, twoByTwo))
        assertEquals(Cell(0, 0, 4, 2), c.first { it.appWidgetId == 10 }.cell)
        assertEquals(Cell(4, 0, 1, 1), c.first { it.appWidgetId == 11 }.cell)
    }

    @Test fun `join stacks share the target cell, split gives the widget its own spot`() {
        val s = listOf(slot(1, Cell(0, 0, 2, 2)), slot(2, Cell(2, 0, 1, 1)))
        val joined = WidgetSlots.join(s, moving = 2, target = 1)
        assertEquals(1, WidgetSlots.groups(joined).size)
        assertTrue(joined.all { it.cell == Cell(0, 0, 2, 2) && it.stack == 1 })
        assertEquals(listOf(1, 2), WidgetSlots.groups(joined).single().map { it.appWidgetId })

        // The widget that keyed the stack leaves: the stack is re-keyed to the one that stays.
        val split = WidgetSlots.split(joined, 1, 5) { 1 to 1 }
        assertEquals(2, WidgetSlots.groups(split).size)
        assertEquals(2, split.first { it.appWidgetId == 2 }.stack)
        assertEquals(1, split.first { it.appWidgetId == 1 }.stack)
        noOverlaps(WidgetSlots.items(split).map { it.cell })
    }

    @Test fun `remove re-keys a stack and add at a cell pushes others`() {
        val s = WidgetSlots.join(listOf(slot(1, Cell(0, 0, 2, 2)), slot(2, Cell(2, 0, 2, 2))), 2, 1)
        val r = WidgetSlots.remove(s, 1)
        assertEquals(listOf(2), r.map { it.stack })

        val base = listOf(slot(5, Cell(0, 0, 2, 1)))
        val out = WidgetSlots.add(base, WidgetSlot(6, "p/.N", 0, null), 2 to 1, Cell(0, 0, 2, 1), 4)
        assertEquals(Cell(0, 0, 2, 1), out.first { it.appWidgetId == 6 }.cell)
        noOverlaps(WidgetSlots.items(out).map { it.cell })
    }
}
