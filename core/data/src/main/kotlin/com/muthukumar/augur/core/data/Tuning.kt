package com.muthukumar.augur.core.data

import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.engine.Counts
import com.muthukumar.augur.engine.RowConfig

/**
 * The thresholds under Settings → Intelligence → Advanced: τ, the stickiness margin and L0's
 * half-life. A stored 0 means the spec default.
 */
data class Tuning(val tau: Double, val stickiness: Double, val halfLifeDays: Int) {
    val halfLifeMs: Long get() = halfLifeDays * DAY_MS
    val rowConfig: RowConfig get() = RowConfig(tau = tau, stickiness = stickiness)

    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        val DEFAULT = Tuning(RowConfig().tau, RowConfig().stickiness, (Counts.DEFAULT_HALF_LIFE_MS / DAY_MS).toInt())

        fun of(s: AugurSettings): Tuning {
            val t = s.thresholds
            return Tuning(
                tau = t.tau.takeIf { it > 0 } ?: DEFAULT.tau,
                stickiness = t.stickiness.takeIf { it > 0 } ?: DEFAULT.stickiness,
                halfLifeDays = t.halfLifeDays.takeIf { it > 0 } ?: DEFAULT.halfLifeDays,
            )
        }
    }
}
