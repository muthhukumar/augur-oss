package com.muthukumar.augur.feature.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchMatcherTest {
    private val apps = listOf("Team Chat", "Tasks", "Translate", "Sleep Timer", "Podcasts", "Photos", "Settings", "Calculator")

    @Test fun prefixBeatsWordStartBeatsFuzzy() {
        val ranked = SearchMatcher.rank(apps, "t", { it })
        // Prefix matches A–Z, then word-start ("Sleep Timer"), then fuzzy ("Settings", "Photos", "Podcasts", "Calculator").
        assertEquals(listOf("Tasks", "Team Chat", "Translate", "Sleep Timer"), ranked.take(4).map { it.first })
        assertEquals(MatchKind.WORD_START, ranked[3].second.kind)
        assertEquals(listOf(6), ranked[3].second.indices)
        assertEquals(MatchKind.FUZZY, ranked.last().second.kind)
    }

    @Test fun fuzzyIsAnInOrderSubsequence() {
        val m = SearchMatcher.match("Podcasts", "pdcs")!!
        assertEquals(MatchKind.FUZZY, m.kind)
        assertEquals(listOf(0, 2, 3, 5), m.indices)
        assertNull(SearchMatcher.match("Podcasts", "spd"))
    }

    @Test fun scoreBreaksTiesWithinAKind() {
        val p = mapOf("Tasks" to 0.1, "Team Chat" to 0.6, "Translate" to 0.3)
        val ranked = SearchMatcher.rank(listOf("Tasks", "Team Chat", "Translate"), "t", { it }) { p.getValue(it) }
        assertEquals(listOf("Team Chat", "Translate", "Tasks"), ranked.map { it.first })
    }

    @Test fun caseAccentsAndCamelCase() {
        assertEquals(MatchKind.PREFIX, SearchMatcher.match("Café", "cafe")!!.kind)
        assertEquals(MatchKind.WORD_START, SearchMatcher.match("TeamChat", "chat")!!.kind)
        assertNull(SearchMatcher.match("Maps", ""))
    }

    @Test fun actionsMatchByNameOrKeywordButNotFuzzy() {
        assertEquals(MatchKind.PREFIX, SearchMatcher.matchAction("Flashlight", "torch light lamp", "fla")!!.kind)
        // A keyword finds it, with nothing in the name bold.
        val torch = SearchMatcher.matchAction("Flashlight", "torch light lamp", "tor")!!
        assertEquals(MatchKind.WORD_START, torch.kind)
        assertEquals(emptyList<Int>(), torch.indices)
        // "fsh" would be a fuzzy match on the name: actions don't take fuzzy matches.
        assertNull(SearchMatcher.matchAction("Flashlight", "torch light lamp", "fsh"))
        // One letter matches the name only, never a keyword.
        assertNull(SearchMatcher.matchAction("Flashlight", "torch light lamp", "t"))
    }

    @Test fun actionsAreSearchResults() {
        val tiles = com.muthukumar.augur.core.context.Tile.entries
        assertEquals(listOf("Flashlight"), searchResults("torch", emptyList(), emptyList(), { 0.0 }, tiles).map { it.label })
        // "dnd" is a keyword of Do Not Disturb; "ti" is the start of Timer.
        assertEquals(listOf("Do Not Disturb"), searchResults("dnd", emptyList(), emptyList(), { 0.0 }, tiles).map { it.label })
        assertEquals("Timer", searchResults("ti", emptyList(), emptyList(), { 0.0 }, tiles).first().label)
        assertEquals(emptyList<SearchResult>(), searchResults("torch", emptyList(), emptyList(), { 0.0 }))
    }
}
