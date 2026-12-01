package com.muthukumar.augur.core.data

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** A rectangle of grid cells: top-left [col], [row], [spanX] wide and [spanY] tall. */
data class Cell(val col: Int, val row: Int, val spanX: Int, val spanY: Int) {
    val right get() = col + spanX
    val bottom get() = row + spanY
    fun overlaps(o: Cell) = col < o.right && o.col < right && row < o.bottom && o.row < bottom
    fun contains(c: Int, r: Int) = c in col until right && r in row until bottom
}

/**
 * Sizes a widget may take, in cells. [defX]/[defY] is the size it starts at; resize stays in
 * [minX]..[maxX] × [minY]..[maxY]. An axis the provider doesn't let resize has min = max = def.
 */
data class SpanLimits(val defX: Int, val defY: Int, val minX: Int, val minY: Int, val maxX: Int, val maxY: Int) {
    fun clampX(x: Int) = x.coerceIn(minX, maxX)
    fun clampY(y: Int) = y.coerceIn(minY, maxY)

    /** The tightest limits that fit every member of a stack (the first member's size wins a conflict). */
    fun intersect(o: SpanLimits): SpanLimits {
        val mnX = max(minX, o.minX); val mxX = min(maxX, o.maxX)
        val mnY = max(minY, o.minY); val mxY = min(maxY, o.maxY)
        if (mnX > mxX || mnY > mxY) return this
        return copy(minX = mnX, maxX = mxX, minY = mnY, maxY = mxY, defX = defX.coerceIn(mnX, mxX), defY = defY.coerceIn(mnY, mxY))
    }
}

/** What a provider declares, in dp (`AppWidgetProviderInfo` without Android). 0 means "not set". */
data class ProviderSize(
    val minWidth: Float,
    val minHeight: Float,
    val minResizeWidth: Float = 0f,
    val minResizeHeight: Float = 0f,
    val maxResizeWidth: Float = 0f,
    val maxResizeHeight: Float = 0f,
    val resizeHorizontal: Boolean = false,
    val resizeVertical: Boolean = false,
    val targetCellWidth: Int = 0,
    val targetCellHeight: Int = 0,
)

/** One widget group on the grid: a single widget, or a stack whose members share [cell]. */
data class GridItem(val key: Int, val cell: Cell)

/**
 * Home's widget grid: columns from the screen width, cell sizes, the spans a provider asks for,
 * and placement. Pure math, so it is tested on the JVM.
 */
object WidgetGrid {
    /** Space inside each cell around a widget, in dp (both sides together: 2 × 4 dp). */
    const val CELL_PAD = 8f

    /** 4 columns on phones narrower than 400 dp, else 5. */
    fun columns(widthDp: Float) = if (widthDp < 400f) 4 else 5

    /** A cell's height for a cell [cellWidthDp] wide: about square, kept between 72 and 96 dp. */
    fun cellHeight(cellWidthDp: Float) = (cellWidthDp * 1.05f).coerceIn(72f, 96f)

    /** Cells needed to show [dp] (a provider's size) in cells of [cellDp], counting the cell padding. */
    fun spansFor(dp: Float, cellDp: Float): Int = max(1, ceil(((dp + CELL_PAD) / cellDp) - 0.01f).toInt())

    /** The widget's size in dp when it takes [spans] cells of [cellDp]. */
    fun sizeFor(spans: Int, cellDp: Float): Float = spans * cellDp - CELL_PAD

    fun limits(p: ProviderSize, cols: Int, maxRows: Int, cellW: Float, cellH: Float): SpanLimits {
        val defX = (if (p.targetCellWidth > 0) p.targetCellWidth else spansFor(p.minWidth, cellW)).coerceIn(1, cols)
        val defY = (if (p.targetCellHeight > 0) p.targetCellHeight else spansFor(p.minHeight, cellH)).coerceIn(1, maxRows)
        fun axis(resizable: Boolean, def: Int, minDp: Float, maxDp: Float, cell: Float, cap: Int): Pair<Int, Int> {
            if (!resizable) return def to def
            val lo = (if (minDp > 0f) spansFor(minDp, cell) else def).coerceIn(1, def)
            val hi = (if (maxDp > 0f) spansFor(maxDp, cell) else cap).coerceIn(def, cap)
            return lo to hi
        }
        val (mnX, mxX) = axis(p.resizeHorizontal, defX, p.minResizeWidth.takeIf { it > 0f } ?: p.minWidth, p.maxResizeWidth, cellW, cols)
        val (mnY, mxY) = axis(p.resizeVertical, defY, p.minResizeHeight.takeIf { it > 0f } ?: p.minHeight, p.maxResizeHeight, cellH, maxRows)
        return SpanLimits(defX, defY, mnX, mnY, mxX, mxY)
    }

    /** The first free spot (row by row, left to right) for a [spanX] × [spanY] widget. */
    fun firstFree(taken: List<Cell>, spanX: Int, spanY: Int, cols: Int, fromRow: Int = 0): Cell {
        val w = spanX.coerceIn(1, cols)
        var r = fromRow
        while (true) {
            for (c in 0..cols - w) {
                val cand = Cell(c, r, w, spanY)
                if (taken.none { it.overlaps(cand) }) return cand
            }
            r++
        }
    }

    /** Keeps [cell] inside the columns (and below row 0). */
    fun clampInto(cell: Cell, cols: Int): Cell {
        val w = cell.spanX.coerceIn(1, cols)
        return Cell(cell.col.coerceIn(0, cols - w), max(0, cell.row), w, max(1, cell.spanY))
    }

    /**
     * Puts [key] at [target] and moves every group it now overlaps to the first free spot, in their
     * old reading order, so nothing ends up on top of anything else. Groups it doesn't touch stay.
     */
    fun place(items: List<GridItem>, key: Int, target: Cell, cols: Int): List<GridItem> {
        val t = clampInto(target, cols)
        val others = items.filter { it.key != key }
        val (hit, stay) = others.partition { it.cell.overlaps(t) }
        val placed = (stay.map { it } + GridItem(key, t)).toMutableList()
        for (g in hit.sortedWith(compareBy({ it.cell.row }, { it.cell.col }))) {
            placed += GridItem(g.key, firstFree(placed.map { it.cell }, g.cell.spanX, g.cell.spanY, cols))
        }
        return items.map { o -> placed.first { it.key == o.key } } + placed.filter { p -> items.none { it.key == p.key } }
    }

    /**
     * Makes a saved layout valid for [cols] columns: cells clamped to the width, overlaps resolved
     * (later groups move), groups with no cell yet ([Cell.col] < 0) placed at the first free spot
     * with [unplacedSpans] of their key.
     */
    fun normalize(items: List<GridItem>, cols: Int, unplacedSpans: (Int) -> Pair<Int, Int>): List<GridItem> {
        val out = ArrayList<GridItem>()
        val (placed, unplaced) = items.partition { it.cell.col >= 0 && it.cell.row >= 0 && it.cell.spanX > 0 && it.cell.spanY > 0 }
        for (g in placed.sortedWith(compareBy({ it.cell.row }, { it.cell.col }))) {
            val c = clampInto(g.cell, cols)
            out += GridItem(g.key, if (out.any { it.cell.overlaps(c) }) firstFree(out.map { it.cell }, c.spanX, c.spanY, cols) else c)
        }
        for (g in unplaced) {
            val (x, y) = unplacedSpans(g.key)
            out += GridItem(g.key, firstFree(out.map { it.cell }, x, y, cols))
        }
        return items.map { o -> out.first { it.key == o.key } }
    }

    enum class Edge { LEFT, TOP, RIGHT, BOTTOM }

    /**
     * Dragging [edge] of [start] by [dCols] columns / [dRows] rows. The opposite edge stays put;
     * the size stays within [limits] and the grid's columns.
     */
    fun resize(start: Cell, edge: Edge, dCols: Int, dRows: Int, limits: SpanLimits, cols: Int): Cell = when (edge) {
        Edge.RIGHT -> start.copy(spanX = limits.clampX(start.spanX + dCols).coerceAtMost(cols - start.col))
        Edge.LEFT -> {
            val w = limits.clampX(start.spanX - dCols).coerceAtMost(start.right)
            start.copy(col = start.right - w, spanX = w)
        }
        Edge.BOTTOM -> start.copy(spanY = limits.clampY(start.spanY + dRows))
        Edge.TOP -> {
            val h = limits.clampY(start.spanY - dRows).coerceAtMost(start.bottom)
            start.copy(row = start.bottom - h, spanY = h)
        }
    }

    /** Rows the grid needs to show every group. */
    fun rowsUsed(items: List<GridItem>) = items.maxOfOrNull { it.cell.bottom } ?: 0
}
