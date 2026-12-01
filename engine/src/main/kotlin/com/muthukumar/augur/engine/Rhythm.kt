package com.muthukumar.augur.engine

import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The rhythm wallpaper's data (launcher step 6, idea 7): your 168-bucket hour-of-week activity.
 *
 * [levels] holds 0..1 per hour of the week (Monday 00 = 0): the mean launches per week in that hour
 * over the last [WEEKS] weeks, square-rooted so a quiet hour still shows next to a busy one, then
 * divided by the busiest hour. [launches] is how many launches it was built from; under [MIN_LAUNCHES]
 * the ring is drawn as an empty outline ("fills in as you use your phone").
 */
class RhythmWeek(val levels: FloatArray, val launches: Int) {
    init { require(levels.size == HOURS) }

    val empty: Boolean get() = launches < MIN_LAUNCHES

    companion object {
        const val HOURS = 168
        const val WEEKS = 8
        const val MIN_LAUNCHES = 20
        val EMPTY = RhythmWeek(FloatArray(HOURS), 0)

        /** [launchTs] are launch times; those before `now − WEEKS weeks` or after now are ignored. */
        fun of(launchTs: List<Long>, now: Long, zone: ZoneId, weeks: Int = WEEKS): RhythmWeek {
            val from = now - weeks * WEEK_MS
            val counts = IntArray(HOURS)
            var n = 0
            for (ts in launchTs) {
                if (ts < from || ts > now) continue
                counts[HourOfWeek.of(ts, zone)]++
                n++
            }
            val max = counts.max()
            if (max == 0) return RhythmWeek(FloatArray(HOURS), 0)
            val top = sqrt(max.toFloat())
            return RhythmWeek(FloatArray(HOURS) { sqrt(counts[it].toFloat()) / top }, n)
        }

        const val WEEK_MS = 7L * 24 * 3_600_000
    }
}

/** How the week is laid out: a full ring (Monday 00:00 at the top, clockwise), or a 240° arc open at the bottom. */
enum class RhythmStyle(val label: String, val startDeg: Float, val sweepDeg: Float) {
    RING("Ring", -90f, 360f),
    ARC("Arc", 150f, 240f),
}

/** Pure geometry of the rhythm wallpaper, so the drawing code only strokes what this returns. */
object RhythmGeometry {
    /** Gap between days, in degrees, so the seven days read as seven. */
    const val DAY_GAP_DEG = 2.4f

    /** The centre angle (degrees, 0 = 3 o'clock, clockwise) of hour [h] of the week. */
    fun angleOf(h: Int, style: RhythmStyle): Float {
        val day = h / 24
        val hour = h % 24
        val daySweep = style.sweepDeg / 7f
        val usable = daySweep - DAY_GAP_DEG
        return style.startDeg + day * daySweep + DAY_GAP_DEG / 2 + (hour + 0.5f) * usable / 24f
    }

    /** The centre angle of day [day] (0 = Monday), for its initial. */
    fun dayAngle(day: Int, style: RhythmStyle): Float = style.startDeg + (day + 0.5f) * style.sweepDeg / 7f

    /** A point at [radius] and [deg] around ([cx], [cy]). */
    fun point(cx: Float, cy: Float, radius: Float, deg: Float): Pair<Float, Float> {
        val r = deg * PI.toFloat() / 180f
        return (cx + radius * cos(r)) to (cy + radius * sin(r))
    }

    /**
     * Where the ring sits on a [w]×[h] surface: centre and inner radius. Home is bottom-anchored and
     * tells the wallpaper the free band above its zones ([freeTop]..[freeBottom], px); the week is
     * centred in it and sized to fit (never wider than the default). Without a band, or when the band
     * is too short for a legible week, it sits high on the screen at its default size.
     */
    fun frame(w: Float, h: Float, style: RhythmStyle, freeTop: Float? = null, freeBottom: Float? = null): Frame {
        val m = minOf(w, h)
        val r = m * if (style == RhythmStyle.RING) 0.27f else 0.34f
        val default = Frame(w / 2f, h * if (style == RhythmStyle.RING) 0.33f else 0.36f, r, r * TICK_RATIO)
        if (freeTop == null || freeBottom == null) return default
        val band = freeBottom - freeTop - 2 * m * 0.025f // breathing room above and below
        val fit = band / 2f / OUTER_RATIO // inner radius whose outer edge fills half the band
        if (fit < m * MIN_RADIUS) return default
        val radius = minOf(r, fit)
        return Frame(w / 2f, (freeTop + freeBottom) / 2f, radius, radius * TICK_RATIO)
    }

    /** The longest tick against the inner radius, and the outer edge (tick + the now dot) against it. */
    const val TICK_RATIO = 0.41f
    const val OUTER_RATIO = 1.6f
    /** Below this inner radius (share of the shorter side) the week isn't legible; use the default place. */
    const val MIN_RADIUS = 0.08f

    /** Centre, inner radius, and the longest tick (the busiest hour). */
    data class Frame(val cx: Float, val cy: Float, val radius: Float, val maxTick: Float)

    /** Milliseconds from [now] until the next hour starts in [zone] (the wallpaper's only timer). */
    fun untilNextHour(now: Long, zone: ZoneId): Long {
        val t = Instant.ofEpochMilli(now).atZone(zone)
        val next = t.withMinute(0).withSecond(0).withNano(0).plusHours(1)
        return next.toInstant().toEpochMilli() - now
    }

    /**
     * Whether hour-of-week [h] lies in a mode's 2-hour [block] on the days its [days] kind covers
     * ("Weekdays 09–11"). Those hours are drawn in the mode's tint.
     */
    fun inMode(h: Int, block: Int, days: DaysKind): Boolean {
        val day = h / 24
        val onDay = when (days) {
            DaysKind.WEEKDAYS -> day < 5
            DaysKind.WEEKENDS -> day >= 5
            DaysKind.DAILY -> true
        }
        return onDay && (h % 24) / 2 == block
    }

    /**
     * A mode's tint as an RGB int, mixed into the wallpaper. Each mode id gets its own hue (golden-angle
     * steps, so two modes never look alike) at low saturation: the rest of Augur has no accent colour,
     * and the tint is there to tell modes apart, not to decorate.
     */
    fun tint(modeId: Long, dark: Boolean): Int {
        val hue = ((modeId * 137.508) % 360.0).toFloat()
        return hsl(hue, if (dark) 0.42f else 0.38f, if (dark) 0.62f else 0.42f)
    }

    /** Linear mix of two RGB ints. */
    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun hsl(h: Float, s: Float, l: Float): Int {
        val c = (1 - kotlin.math.abs(2 * l - 1)) * s
        val x = c * (1 - kotlin.math.abs((h / 60f) % 2 - 1))
        val m = l - c / 2
        val (r, g, b) = when ((h / 60f).toInt() % 6) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun to8(v: Float) = ((v + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (to8(r) shl 16) or (to8(g) shl 8) or to8(b)
    }
}
