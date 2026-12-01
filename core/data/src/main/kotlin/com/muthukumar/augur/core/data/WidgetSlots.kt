package com.muthukumar.augur.core.data

/**
 * The home grid as saved [WidgetSlot] rows: groups (a widget alone, or a stack) and the edits on
 * them. Every function returns the full new list; the caller saves it (or keeps it as the edit draft).
 */
object WidgetSlots {
    val WidgetSlot.cell get() = Cell(col, row, spanX, spanY)

    private fun WidgetSlot.at(c: Cell) = copy(col = c.col, row = c.row, spanX = c.spanX, spanY = c.spanY)

    /** Groups in reading order, members in stack order. */
    fun groups(slots: List<WidgetSlot>): List<List<WidgetSlot>> =
        slots.groupBy { it.stack }.values
            .map { m -> m.sortedWith(compareBy({ it.order }, { it.appWidgetId })) }
            .sortedWith(compareBy({ it.first().row }, { it.first().col }, { it.first().order }))

    fun items(slots: List<WidgetSlot>): List<GridItem> = groups(slots).map { GridItem(it.first().stack, it.first().cell) }

    /** Gives every member of each group its item's cell. */
    fun withItems(slots: List<WidgetSlot>, items: List<GridItem>): List<WidgetSlot> {
        val byKey = items.associateBy { it.key }
        return slots.map { s -> byKey[s.stack]?.let { s.at(it.cell) } ?: s }
    }

    /**
     * Valid for [cols] columns. Rows from before the grid (stack = -1) become one stack, as they were
     * shown; a group with no cell yet gets the largest default size among its members ([spans]).
     */
    fun normalize(slots: List<WidgetSlot>, cols: Int, spans: (WidgetSlot) -> Pair<Int, Int>): List<WidgetSlot> {
        if (slots.isEmpty()) return slots
        val legacy = slots.filter { it.stack < 0 }.minOfOrNull { it.appWidgetId }
        val keyed = slots.map { if (it.stack < 0) it.copy(stack = legacy!!) else it }
        val groups = groups(keyed)
        val unplaced = groups.associate { g -> g.first().stack to (g.maxOf { spans(it).first } to g.maxOf { spans(it).second }) }
        val firstCells = groups.map { g -> GridItem(g.first().stack, g.firstOrNull { it.col >= 0 }?.cell ?: Cell(-1, -1, 0, 0)) }
        return withItems(keyed, WidgetGrid.normalize(firstCells, cols) { unplaced.getValue(it) })
    }

    /** Group [key] to [cell]; groups in the way move to the first free spots. */
    fun move(slots: List<WidgetSlot>, key: Int, cell: Cell, cols: Int): List<WidgetSlot> =
        withItems(slots, WidgetGrid.place(items(slots), key, cell, cols))

    /** Every widget of group [moving] joins stack [target], taking its cell, after its members. */
    fun join(slots: List<WidgetSlot>, moving: Int, target: Int): List<WidgetSlot> {
        if (moving == target) return slots
        val t = slots.filter { it.stack == target }
        val into = t.firstOrNull() ?: return slots
        var next = t.maxOf { it.order } + 1
        return slots.map { s -> if (s.stack == moving) s.copy(stack = target, order = next++).at(into.cell) else s }
    }

    /** Widget [id] leaves its stack and goes to the first free spot at its default size ([spans]). */
    fun split(slots: List<WidgetSlot>, id: Int, cols: Int, spans: (WidgetSlot) -> Pair<Int, Int>): List<WidgetSlot> {
        val s = slots.firstOrNull { it.appWidgetId == id } ?: return slots
        if (slots.count { it.stack == s.stack } < 2) return slots
        val rest = slots.filter { it.appWidgetId != id }
        val (x, y) = spans(s)
        val cell = WidgetGrid.firstFree(items(rest).map { it.cell }, x, y, cols)
        // A stack keyed by the leaving widget's id is re-keyed to a member that stays.
        val rekey = if (s.stack == id) rest.filter { it.stack == id }.minOf { it.appWidgetId } else null
        val out = rest.map { if (rekey != null && it.stack == id) it.copy(stack = rekey) else it }
        return out + s.copy(stack = id).at(cell)
    }

    /** A new widget [slot] at [at] (pushing others aside), or at the first free spot at [spans]. */
    fun add(slots: List<WidgetSlot>, slot: WidgetSlot, spans: Pair<Int, Int>, at: Cell?, cols: Int): List<WidgetSlot> {
        val s = slot.copy(stack = slot.appWidgetId)
        val cell = at ?: WidgetGrid.firstFree(items(slots).map { it.cell }, spans.first, spans.second, cols)
        return move(slots.filter { it.appWidgetId != s.appWidgetId } + s.at(WidgetGrid.clampInto(cell, cols)), s.stack, cell, cols)
    }

    /** Removes widget [id]; a stack it keyed is re-keyed to a member that stays. */
    fun remove(slots: List<WidgetSlot>, id: Int): List<WidgetSlot> {
        val rest = slots.filter { it.appWidgetId != id }
        val heir = rest.filter { it.stack == id }.minOfOrNull { it.appWidgetId } ?: return rest
        return rest.map { if (it.stack == id) it.copy(stack = heir) else it }
    }
}
