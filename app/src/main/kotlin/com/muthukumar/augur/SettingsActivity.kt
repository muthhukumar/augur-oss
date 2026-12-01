package com.muthukumar.augur

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.feature.settings.SettingsPage
import com.muthukumar.augur.feature.settings.SettingsScreen
import com.muthukumar.augur.feature.settings.SettingsViewModel
import dagger.hilt.android.AndroidEntryPoint

/** Settings, opened from home's context sheet (or straight to the scorecard from it and its card). */
@AndroidEntryPoint
class SettingsActivity : ComponentActivity() {
    private val vm: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AugurTheme {
                val start = when (intent.getStringExtra(EXTRA_PAGE)) {
                    PAGE_SCORECARD -> SettingsPage.Scorecard
                    PAGE_WALLPAPER -> SettingsPage.Wallpaper
                    else -> SettingsPage.Hub
                }
                SettingsScreen(vm, start = start, onClose = ::finish)
            }
        }
    }

    companion object {
        const val EXTRA_PAGE = "page"
        const val PAGE_SCORECARD = "scorecard"
        const val PAGE_WALLPAPER = "wallpaper"
    }
}
