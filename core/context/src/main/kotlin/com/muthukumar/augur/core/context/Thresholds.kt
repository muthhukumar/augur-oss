package com.muthukumar.augur.core.context

import com.muthukumar.augur.core.data.RebuildCountsUseCase
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.Tuning
import com.muthukumar.augur.core.data.settings.Thresholds
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Settings → Intelligence → Advanced. τ and the stickiness margin apply from the next ranking. A
 * new half-life changes what every stored L0 count means, so the counts are rebuilt from the raw
 * log with it (replay and the CLI need the same value: `--half-life`).
 */
class ThresholdsUpdater @Inject constructor(
    private val settings: SettingsStore,
    private val rebuild: RebuildCountsUseCase,
    private val predictor: Predictor,
) {
    suspend fun set(t: Tuning) {
        val before = Tuning.of(settings.data.first())
        settings.updateData {
            it.toBuilder().setThresholds(
                Thresholds.newBuilder().setTau(t.tau).setStickiness(t.stickiness).setHalfLifeDays(t.halfLifeDays),
            ).build()
        }
        if (t.halfLifeDays != before.halfLifeDays) {
            rebuild()
            predictor.invalidate()
        }
    }
}
