package com.muthukumar.augur.core.data

import java.time.ZoneId
import com.muthukumar.augur.engine.HourOfWeek as EngineHourOfWeek

/** `dayOfWeek * 24 + hour` in the local zone, Monday 00:00 = 0. One definition, in `:engine`. */
object HourOfWeek {
    fun of(ts: Long, zone: ZoneId): Int = EngineHourOfWeek.of(ts, zone)
    fun isWeekend(ts: Long, zone: ZoneId): Boolean = EngineHourOfWeek.isWeekend(ts, zone)
}
