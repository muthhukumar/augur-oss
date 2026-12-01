package com.muthukumar.augur

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.feature.onboarding.OnboardingFlow
import com.muthukumar.augur.feature.onboarding.OnboardingViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.design.AugurTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * The launcher-icon entry. Before onboarding it runs onboarding (then hands over to home); after,
 * and when home's context sheet opens "Logger", it shows the M1 logger's debug screen.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm: DebugViewModel by viewModels()
    private val onboarding: OnboardingViewModel by viewModels()
    @Inject lateinit var settings: SettingsStore

    private val runtime = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onPermissionsResult()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val onboarded = settings.data.map { it.onboarded }.stateIn(lifecycleScope, SharingStarted.Eagerly, null)
        setContent {
            AugurTheme {
                val done by onboarded.collectAsStateWithLifecycle()
                when (done) {
                    null -> {}
                    false -> OnboardingFlow(onboarding, onDone = {
                        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    })
                    true -> Logger()
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Logger() {
                val permissions by vm.permissions.collectAsStateWithLifecycle()
                val cursor by vm.cursor.collectAsStateWithLifecycle()
                val lastResult by vm.lastResult.collectAsStateWithLifecycle()
                val motion by vm.motionNow.collectAsStateWithLifecycle()
                val gaps by vm.gaps.collectAsStateWithLifecycle()
                val places by vm.places.collectAsStateWithLifecycle()
                val launches by vm.launches.collectAsStateWithLifecycle()
                val events by vm.events.collectAsStateWithLifecycle()
                val engine by vm.engine.collectAsStateWithLifecycle()
                DebugScreen(
                    permissions = permissions,
                    cursor = cursor,
                    lastResult = lastResult,
                    motionNow = motion,
                    gaps = gaps,
                    places = places,
                    launches = launches,
                    events = events,
                    engine = engine,
                    label = vm::label,
                    placeName = vm::placeName,
                    onRunReplay = vm::runReplay,
                    onSeed = vm::seedFirstRun,
                    onProposeMode = vm::proposeModeNow,
                    onGrantUsage = {
                        startActivity(
                            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(Uri.parse("package:$packageName")),
                        )
                    },
                    onGrantRuntime = {
                        runtime.launch(
                            arrayOf(
                                Manifest.permission.ACTIVITY_RECOGNITION,
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            ),
                        )
                    },
                )
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    companion object { const val EXTRA_LOGGER = "logger" }
}
