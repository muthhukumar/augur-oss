package com.muthukumar.augur.engine

import kotlin.math.ln

/** One posted notification as the boost sees it. [sender] is the salted hash, never the raw key. */
data class Note(val ts: Long, val pkg: String, val sender: String?, val conversation: Boolean)

/**
 * The notification boost's state (spec scope: "a notification boost (opt-in)"; design doc: "briefly
 * boost an app that just got a notification from someone you message often").
 *
 * - A conversation notification with a sender boosts its app for [windowMs], or until the app is
 *   next launched, whichever comes first.
 * - Only when the sender is someone you message often: in the [lookbackMs] before now, at least
 *   [minFollowed] launches of the app came within [windowMs] of a notification from them.
 * - The boost's strength is that sender's follow rate: launches that followed their notifications
 *   ÷ their notifications, over the same lookback.
 *
 * Fed in time order (notes and launches merged), and it reads only what came before, so live and
 * replay use the same object and replay can't see the future.
 */
class BoostTracker(
    private val windowMs: Long = WINDOW_MS,
    private val lookbackMs: Long = LOOKBACK_MS,
    private val minFollowed: Int = MIN_FOLLOWED,
) {
    private val pending = HashMap<String, ArrayDeque<Note>>()
    private val followed = HashMap<String, ArrayDeque<Long>>()
    private val posted = HashMap<String, ArrayDeque<Long>>()

    fun onNote(n: Note) {
        if (!n.conversation || n.sender == null) return
        pending.getOrPut(n.pkg) { ArrayDeque() }.addLast(n)
        posted.getOrPut(id(n.pkg, n.sender)) { ArrayDeque() }.addLast(n.ts)
    }

    /** A launch of [pkg] at [ts]: it follows each sender with a note in the window; their boost ends. */
    fun onLaunch(pkg: String, ts: Long) {
        val q = pending[pkg] ?: return
        val senders = q.filter { ts - it.ts in 0..windowMs }.mapNotNullTo(LinkedHashSet()) { it.sender }
        for (s in senders) followed.getOrPut(id(pkg, s)) { ArrayDeque() }.addLast(ts)
        q.removeAll { it.ts <= ts }
    }

    /** Apps boosted at [now], each with its strength (the best follow rate among its fresh notes' senders). */
    fun boosted(now: Long): Map<String, Double> {
        val out = HashMap<String, Double>()
        for ((key, r) in boostedSenders(now)) if (r > (out[key.first] ?: 0.0)) out[key.first] = r
        return out
    }

    /** (app, sender hash) pairs with a fresh note at [now] from a frequent sender, with their follow rate (step 5: people). */
    fun boostedSenders(now: Long): Map<Pair<String, String>, Double> {
        val out = HashMap<Pair<String, String>, Double>()
        for ((pkg, q) in pending) {
            while (q.isNotEmpty() && now - q.first().ts > windowMs) q.removeFirst()
            for (n in q) {
                if (n.ts > now) continue
                val r = rate(pkg, n.sender!!, now) ?: continue
                val k = pkg to n.sender
                if (r > (out[k] ?: 0.0)) out[k] = r
            }
        }
        return out
    }

    /** The follow rate of a frequent sender, or null if they aren't one (fewer than [minFollowed] follows). */
    fun rate(pkg: String, sender: String, now: Long): Double? {
        val key = id(pkg, sender)
        val f = followed[key] ?: return null
        prune(f, now)
        val follows = f.count { it < now }
        if (follows < minFollowed) return null
        val p = posted.getValue(key).also { prune(it, now) }
        val notes = p.count { it < now }.coerceAtLeast(follows)
        return (follows.toDouble() / notes).coerceIn(MIN_RATE, MAX_RATE)
    }

    private fun prune(q: ArrayDeque<Long>, now: Long) {
        while (q.isNotEmpty() && now - q.first() > lookbackMs) q.removeFirst()
    }

    private fun id(pkg: String, sender: String) = "$pkg\u0000$sender"

    companion object {
        const val WINDOW_MS = 10 * 60 * 1000L
        const val LOOKBACK_MS = 30L * 24 * 60 * 60 * 1000
        const val MIN_FOLLOWED = 3
        const val MIN_RATE = 0.01
        const val MAX_RATE = 0.99
    }
}

/**
 * The boost as a rung (NB): `p(app | a fresh message)` from the sender's follow rate `r`. A
 * boosted app gets `r` (shared with its shortcuts), the other candidates share what is left, so
 * the log-probabilities are normalised. A person (step 5: a conversation shortcut, `pkg/id`) whose
 * own message is fresh is boosted by key: it gets its own `r`, outside its app's share. So
 * the log-probabilities are normalised over the candidates and, with nothing boosted, uniform: NB
 * then changes nothing. It is blended, flagged and replayed like L0–L4.
 */
class NBScorer : Scorer {
    override val rung = Rung.NB

    override fun logProbs(ctx: Ctx, cands: List<Cand>): DoubleArray {
        if (ctx.boosted.isEmpty()) return logSoftmax(DoubleArray(cands.size))
        val byKey = cands.filter { it.shortcutId != null && it.key in ctx.boosted }.mapTo(HashSet()) { it.key }
        // An app's share goes to its candidates that aren't boosted on their own.
        val perPkg = cands.filter { it.key !in byKey }.groupingBy { it.pkg }.eachCount()
        val present = ctx.boosted.filterKeys { '/' !in it && it in perPkg }
        val boostedCount = present.keys.sumOf { perPkg.getValue(it) } + byKey.size
        if (boostedCount == 0) return logSoftmax(DoubleArray(cands.size))
        val rest = (1.0 - present.values.sum() - byKey.sumOf { ctx.boosted.getValue(it) }).coerceAtLeast(BoostTracker.MIN_RATE)
        val others = (cands.size - boostedCount).coerceAtLeast(1)
        return logSoftmax(DoubleArray(cands.size) { i ->
            val c = cands[i]
            val own = if (c.key in byKey) ctx.boosted.getValue(c.key) else null
            val r = present[c.pkg]
            when {
                own != null -> ln(own)
                r != null -> ln(r / perPkg.getValue(c.pkg))
                else -> ln(rest / others)
            }
        })
    }

    override fun onLaunch(ctx: Ctx, launched: Cand, shown: List<Cand>) = Unit

    override fun explain(ctx: Ctx, cand: Cand): Reason? =
        if (cand.pkg in ctx.boosted || (cand.shortcutId != null && cand.key in ctx.boosted)) Reason.Notified else null
}
