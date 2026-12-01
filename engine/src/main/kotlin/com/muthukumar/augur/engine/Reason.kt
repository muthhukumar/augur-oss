package com.muthukumar.augur.engine

import kotlin.math.roundToInt

/** Why a candidate was suggested: one rung's evidence, rendered to one line by [render]. */
sealed interface Reason {
    /** L0: opened [agoMs] ago. */
    data class Recent(val agoMs: Long) : Reason

    /** L0: [recentOpens] = the decayed count (recent opens, older ones weighted down). */
    data class Frequent(val recentOpens: Double) : Reason

    /** L1: opened after [prev] (a package, or `__UNLOCK__`) [times] of the [total] times something followed it. */
    data class After(val prev: String, val times: Double, val total: Double) : Reason

    /** L2: the context feature with the largest likelihood ratio; [hits] of the app's [opens] opens had it. */
    data class Feature(val family: Family, val value: String, val hits: Double, val opens: Double) : Reason

    /** NB: a new message from someone you often open this app for. */
    data object Notified : Reason

    /** L3 put this candidate in slot 4 to test it; [base] is its own reason, if it has one. */
    data class Explore(val base: Reason?) : Reason
}

private val DAYS = listOf("Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays", "Saturdays", "Sundays")

/**
 * The one-line "Why this?" text. [label] turns a package into its app name; [placeName] names a
 * place id ("Office"), or null for an unnamed place. A [widget]'s evidence is uses (taps, pins,
 * looks), not opens.
 */
fun Reason.render(label: (String) -> String, placeName: (Long) -> String?, widget: Boolean = false, tile: Boolean = false): String {
    val used = widget || tile
    return when (this) {
        is Reason.Recent -> "${if (used) "Used" else "Opened"} ${ago(agoMs)}"
        is Reason.Frequent -> when {
            widget -> "Your most-used widget lately"
            tile -> "One of your most-used actions lately"
            else -> "One of your most-opened apps lately"
        }
        is Reason.After -> when {
            prev == Features.UNLOCK -> if (tile) "Often used right after unlocking" else "Often opened right after unlocking"
            else -> "Often ${if (tile) "used" else "opened"} after ${label(prev)}"
        }
        is Reason.Feature -> "${phrase(label, placeName)} · ${hits.roundToInt()} of your ${opens.roundToInt()} ${if (used) "uses" else "opens"}"
        Reason.Notified -> "New message from someone you often reply to"
        is Reason.Explore -> base?.let { "${it.render(label, placeName, widget, tile)} · trying it in slot 4" } ?: "Augur is trying this app in slot 4"
    }
}

private fun Reason.Feature.phrase(label: (String) -> String, placeName: (Long) -> String?): String = when (family) {
    Family.HOUR -> value.toInt().let { how -> "${DAYS[how / 24]} ${how % 24}–${(how % 24) + 1}" }
    Family.WEEKEND -> if (value == "1") "Weekends" else "Weekdays"
    Family.PLACE -> value.toLongOrNull()?.let { placeName(it) }?.let { "At $it" } ?: "At this place"
    Family.MOTION -> when (value) {
        "VEHICLE" -> "In a vehicle"
        "WALKING" -> "While walking"
        "RUNNING" -> "While running"
        "BICYCLE" -> "On a bike"
        else -> "While still"
    }
    Family.HEADPHONES -> "With headphones in"
    Family.CHARGING -> "While charging"
    Family.PREV -> if (value == Features.UNLOCK) "Right after unlocking" else "After ${label(value)}"
    Family.CLIP -> "After copying ${ClipKind.of(value)?.noun ?: "something"}"
}

private fun ago(ms: Long): String {
    val min = ms / 60_000
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        else -> "${min / 60} h ago"
    }
}
