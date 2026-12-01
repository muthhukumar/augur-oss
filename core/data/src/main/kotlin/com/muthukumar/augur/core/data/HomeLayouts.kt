package com.muthukumar.augur.core.data

import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.core.data.settings.HomeLayout as HomeLayoutProto

/** Home's bottom-anchored zones. The mode chip always sits above them. */
enum class HomeZone(val title: String) {
    WIDGETS("Widgets"), CARD("Cards"), ROW("Prediction row"), DOCK("Dock"), SEARCH("Search bar");
}

enum class SearchPosition { BOTTOM, TOP, HIDDEN }

enum class IconSize(val label: String) { SMALL("S"), MEDIUM("M"), LARGE("L") }

/**
 * How home is laid out (launcher step 2: edit mode and Settings → Home). [order] holds every
 * [HomeZone] once, top to bottom; [SEARCH] is drawn there only while [search] is BOTTOM.
 * [rowSlots] 0 turns the row off and [dockSlots] 0 the dock.
 */
data class HomeLayout(
    val order: List<HomeZone> = DEFAULT_ORDER,
    val widgetsHidden: Boolean = false,
    val search: SearchPosition = SearchPosition.BOTTOM,
    val dockSlots: Int = 5,
    val dockLabels: Boolean = false,
    val rowSlots: Int = 4,
    val rowLines: Int = 1,
    val rowLabels: Boolean = true,
    val iconSize: IconSize = IconSize.MEDIUM,
) {
    /** The zones drawn in the bottom stack, in order (hidden ones left out). */
    val visible: List<HomeZone>
        get() = order.filter {
            when (it) {
                HomeZone.WIDGETS -> !widgetsHidden
                HomeZone.CARD -> true
                HomeZone.ROW -> rowSlots > 0
                HomeZone.DOCK -> dockSlots > 0
                HomeZone.SEARCH -> search == SearchPosition.BOTTOM
            }
        }

    fun isHidden(z: HomeZone): Boolean = when (z) {
        HomeZone.WIDGETS -> widgetsHidden
        HomeZone.CARD -> false
        HomeZone.ROW -> rowSlots == 0
        HomeZone.DOCK -> dockSlots == 0
        HomeZone.SEARCH -> search == SearchPosition.HIDDEN
    }

    /** Hide or show [z]; a shown row or dock comes back at its default size. Cards can't be hidden (warnings show there). */
    fun withHidden(z: HomeZone, hidden: Boolean): HomeLayout = when (z) {
        HomeZone.WIDGETS -> copy(widgetsHidden = hidden)
        HomeZone.CARD -> this
        HomeZone.ROW -> copy(rowSlots = if (hidden) 0 else rowSlots.takeIf { it > 0 } ?: DEFAULT.rowSlots)
        HomeZone.DOCK -> copy(dockSlots = if (hidden) 0 else dockSlots.takeIf { it > 0 } ?: DEFAULT.dockSlots)
        HomeZone.SEARCH -> copy(search = if (hidden) SearchPosition.HIDDEN else if (search == SearchPosition.HIDDEN) SearchPosition.BOTTOM else search)
    }

    /** [z] moved to index [to] of [order]. */
    fun moved(z: HomeZone, to: Int): HomeLayout {
        val list = order.toMutableList()
        list.remove(z)
        list.add(to.coerceIn(0, list.size), z)
        return copy(order = list)
    }

    /** [z] moved just before (or with [after], just after) [other] in [order]: one step of a drag. */
    fun movedNextTo(z: HomeZone, other: HomeZone, after: Boolean): HomeLayout {
        if (z == other) return this
        val list = order.toMutableList()
        list.remove(z)
        val i = list.indexOf(other)
        list.add(if (after) i + 1 else i, z)
        return copy(order = list)
    }

    /** Slots per line: a 2-line row puts the larger half on top. */
    val rowPerLine: Int get() = if (rowLines == 2) (rowSlots + 1) / 2 else rowSlots

    fun normalized(): HomeLayout = copy(
        order = (order.distinct() + HomeZone.entries).distinct(),
        dockSlots = dockSlots.coerceIn(0, MAX_DOCK),
        rowSlots = rowSlots.coerceIn(0, MAX_ROW),
        rowLines = if (rowSlots < 2) 1 else rowLines.coerceIn(1, 2),
    )

    fun toProto(): HomeLayoutProto = HomeLayoutProto.newBuilder()
        .addAllOrder(order.map { it.name })
        .setWidgetsHidden(widgetsHidden)
        .setSearch(search.ordinal)
        .setDockSlots(dockSlots)
        .setDockLabels(dockLabels)
        .setRowSlots(rowSlots)
        .setRowLines(rowLines)
        .setRowLabels(rowLabels)
        .setIconSize(iconSize.ordinal)
        .build()

    companion object {
        const val MAX_DOCK = 7
        const val MAX_ROW = 6
        val DEFAULT_ORDER = listOf(HomeZone.WIDGETS, HomeZone.CARD, HomeZone.ROW, HomeZone.DOCK, HomeZone.SEARCH)
        val DEFAULT = HomeLayout()

        fun of(p: HomeLayoutProto): HomeLayout = HomeLayout(
            order = p.orderList.mapNotNull { n -> HomeZone.entries.firstOrNull { it.name == n } },
            widgetsHidden = p.widgetsHidden,
            search = SearchPosition.entries.getOrElse(p.search) { SearchPosition.BOTTOM },
            dockSlots = p.dockSlots,
            dockLabels = p.dockLabels,
            rowSlots = p.rowSlots,
            rowLines = p.rowLines,
            rowLabels = p.rowLabels,
            iconSize = IconSize.entries.getOrElse(p.iconSize) { IconSize.MEDIUM },
        ).normalized()
    }
}

object HomeLayouts {
    /** The stored layout, or the M0 layout when none was saved. */
    fun of(s: AugurSettings): HomeLayout = if (s.hasHomeLayout()) HomeLayout.of(s.homeLayout) else HomeLayout.DEFAULT

    fun write(s: AugurSettings, layout: HomeLayout): AugurSettings = s.toBuilder().setHomeLayout(layout.normalized().toProto()).build()
}
