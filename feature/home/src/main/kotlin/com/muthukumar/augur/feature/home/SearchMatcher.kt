package com.muthukumar.augur.feature.home

import java.text.Normalizer

/** Spec: match order is label prefix > word-start > subsequence (fuzzy). */
enum class MatchKind { PREFIX, WORD_START, FUZZY }

/** [indices] are the matched character positions in the label, for bold highlighting. */
data class Match(val kind: MatchKind, val indices: List<Int>)

object SearchMatcher {
    fun match(label: String, query: String): Match? {
        val q = fold(query.trim())
        if (q.isEmpty()) return null
        val l = fold(label)
        if (l.length != label.length) return null // folding changed lengths: indices would be off

        if (l.startsWith(q)) return Match(MatchKind.PREFIX, q.indices.toList())

        for (i in 1 until l.length) {
            if (isWordStart(label, i) && l.startsWith(q, i)) {
                return Match(MatchKind.WORD_START, (i until i + q.length).toList())
            }
        }

        val idx = ArrayList<Int>(q.length)
        var j = 0
        for (i in l.indices) {
            if (j < q.length && l[i] == q[j]) {
                idx += i
                j++
            }
        }
        return if (j == q.length) Match(MatchKind.FUZZY, idx) else null
    }

    /**
     * Ranks [items] for [query]: match kind first, then [score] (blended p; equal for all in M2),
     * then label A–Z. Items that don't match are dropped.
     */
    fun <T> rank(items: List<T>, query: String, label: (T) -> String, score: (T) -> Double = { 0.0 }): List<Pair<T, Match>> =
        items.mapNotNull { item -> match(label(item), query)?.let { item to it } }
            .sortedWith(
                compareBy<Pair<T, Match>> { it.second.kind.ordinal }
                    .thenByDescending { score(it.first) }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { label(it.first) },
            )

    /**
     * A built-in action: its name by prefix or word start (no fuzzy: an action shouldn't crowd app
     * results), or a [keywords] word by prefix from 2 letters ("torch" finds Flashlight; nothing
     * in the name is bold then).
     */
    fun matchAction(label: String, keywords: String, query: String): Match? {
        match(label, query)?.takeIf { it.kind != MatchKind.FUZZY }?.let { return it }
        val q = fold(query.trim())
        if (q.length < 2) return null
        return if (keywords.split(' ').any { fold(it).startsWith(q) }) Match(MatchKind.WORD_START, emptyList()) else null
    }

    /** A word starts after a space or punctuation, or at a lower→upper case change ("TeamChat"). */
    private fun isWordStart(s: String, i: Int): Boolean {
        val prev = s[i - 1]
        val c = s[i]
        return !prev.isLetterOrDigit() || (prev.isLowerCase() && c.isUpperCase())
    }

    private fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
}
