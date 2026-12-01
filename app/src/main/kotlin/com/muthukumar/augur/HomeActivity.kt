package com.muthukumar.augur

import android.annotation.SuppressLint
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.app.WallpaperColors
import android.app.WallpaperManager
import com.muthukumar.augur.core.design.HomeLegibility
import com.muthukumar.augur.core.design.HomeTextChoice
import kotlinx.coroutines.launch
import com.muthukumar.augur.core.data.Cell
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.design.AugurTheme
import com.muthukumar.augur.feature.home.HomeActions
import com.muthukumar.augur.feature.home.HomeScreen
import com.muthukumar.augur.feature.home.HomeViewModel
import com.muthukumar.augur.feature.home.MissingPermission
import com.muthukumar.augur.feature.onboarding.OnboardingFlow
import com.muthukumar.augur.feature.onboarding.OnboardingViewModel
import com.muthukumar.augur.feature.settings.SettingsLinks
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * The default home (spec: MAIN + HOME + DEFAULT, singleTask, excluded from recents). Shows
 * onboarding until it has been completed, then home. Back never leaves home; Home while home is
 * showing closes search and sheets.
 */
@AndroidEntryPoint
class HomeActivity : ComponentActivity(), HomeActions {
    @javax.inject.Inject lateinit var homeVisibility: com.muthukumar.augur.core.context.HomeVisibility

    private val vm: HomeViewModel by viewModels()
    private val onboarding: OnboardingViewModel by viewModels()
    @Inject lateinit var settings: SettingsStore

    /** Widget waiting for the bind prompt or its configure activity, and where it goes on the grid. */
    private data class Pending(val id: Int, val info: AppWidgetProviderInfo, val at: Cell?, val spans: Pair<Int, Int>?, val peek: String? = null)
    private var pendingWidget: Pending? = null

    private val bind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val p = pendingWidget ?: return@registerForActivityResult
        if (r.resultCode == Activity.RESULT_OK) configureOrAdd(p) else refuse(p.id, p.info)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Wallpaper behind everything; system bar icons follow the theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit // Home is the bottom of the stack.
        })
        openRequested(intent)
        val onboarded = settings.data.map { it.onboarded }.stateIn(lifecycleScope, SharingStarted.Eagerly, null)
        val textChoice = settings.data.map { HomeTextChoice.entries.getOrElse(it.wallpaper.homeText) { HomeTextChoice.AUTO } }
            .stateIn(lifecycleScope, SharingStarted.Eagerly, HomeTextChoice.AUTO)
        watchWallpaperColors()
        setContent {
            val colors by wallColors.collectAsStateWithLifecycle()
            val choice by textChoice.collectAsStateWithLifecycle()
            val overlay by vm.overlay.collectAsStateWithLifecycle()
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val tone = androidx.compose.runtime.remember(colors, choice, systemDark) {
                HomeLegibility.of(
                    choice,
                    colors?.let { (it.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0 },
                    colors?.primaryColor?.toArgb()?.let(HomeLegibility::luminance),
                    systemDark,
                )
            }
            // Status and nav bar icons read against the wallpaper; search is opaque, so it follows the theme.
            val lightBars = if (overlay == com.muthukumar.augur.feature.home.Overlay.Search) !systemDark else !tone.lightText
            androidx.compose.runtime.LaunchedEffect(lightBars) {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = lightBars
                    isAppearanceLightNavigationBars = lightBars
                }
            }
            AugurTheme(home = tone) {
                val done by onboarded.collectAsStateWithLifecycle()
                when (done) {
                    null -> Unit
                    false -> OnboardingFlow(onboarding, onDone = { vm.onResume() })
                    true -> HomeScreen(vm, this)
                }
            }
        }
    }

    /** The system wallpaper's colours: read once off the main thread, then on every change. */
    private val wallColors = kotlinx.coroutines.flow.MutableStateFlow<WallpaperColors?>(null)
    private val colorsListener = WallpaperManager.OnColorsChangedListener { colors, which ->
        if ((which and WallpaperManager.FLAG_SYSTEM) != 0) wallColors.value = colors
    }

    private fun watchWallpaperColors() {
        val wm = WallpaperManager.getInstance(this)
        wm.addOnColorsChangedListener(colorsListener, android.os.Handler(mainLooper))
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()?.let { c -> if (wallColors.value == null) wallColors.value = c }
        }
    }

    override fun onDestroy() {
        WallpaperManager.getInstance(this).removeOnColorsChangedListener(colorsListener)
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        homeVisibility.onStart() // Wi-Fi and location are read only while home is visible
        vm.widgetHost.startListening()
    }

    override fun onStop() {
        super.onStop()
        homeVisibility.onStop()
        vm.widgetHost.stopListening()
        vm.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Macrobenchmark: onResume → the next frame committed (budget 16 ms with the updated row).
        android.os.Trace.beginAsyncSection("Augur.returnHome", 0)
        window.decorView.viewTreeObserver.registerFrameCommitCallback {
            android.os.Trace.endAsyncSection("Augur.returnHome", 0)
            vm.firstFrameDrawn()
        }
        vm.onResume()
        sendWallpaperBand()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (openRequested(intent)) return
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) vm.homePressed()
    }

    /** Settings → Home → "Add a widget" or "Edit home" comes back here with the picker or edit mode open. */
    private fun openRequested(intent: Intent): Boolean {
        when (intent.getStringExtra(SettingsLinks.EXTRA_OPEN)) {
            SettingsLinks.OPEN_WIDGET_PICKER -> vm.show(com.muthukumar.augur.feature.home.Overlay.WidgetPicker)
            SettingsLinks.OPEN_EDIT_HOME -> vm.startEdit()
            else -> return false
        }
        intent.removeExtra(SettingsLinks.EXTRA_OPEN)
        return true
    }

    // ---------------------------------------------------------------- HomeActions

    override fun addWidget(info: AppWidgetProviderInfo, at: Cell?, spans: Pair<Int, Int>?) {
        val id = vm.widgetHost.allocate()
        val p = Pending(id, info, at, spans)
        pendingWidget = p
        if (vm.widgetHost.bindIfAllowed(id, info)) configureOrAdd(p)
        else bind.launch(vm.widgetHost.bindIntent(id, info))
    }

    private fun configureOrAdd(p: Pending) {
        val (id, info) = p
        val needsConfig = info.configure != null &&
            (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) == 0
        if (needsConfig) {
            runCatching { vm.widgetHost.startConfigure(this, id, REQUEST_CONFIGURE) }
                .onFailure { refuse(id, info) }
        } else {
            pendingWidget = null
            done(p)
        }
    }

    /** A bound (and configured) widget goes to the grid, or becomes an app's peek widget. */
    private fun done(p: Pending) {
        if (p.peek != null) vm.setPeek(p.peek, p.id, p.info) else vm.addWidget(p.id, p.info, p.at, p.spans)
    }

    override fun bindPeek(pkg: String, info: AppWidgetProviderInfo) {
        val id = vm.widgetHost.allocate()
        val p = Pending(id, info, null, null, peek = pkg)
        pendingWidget = p
        if (vm.widgetHost.bindIfAllowed(id, info)) configureOrAdd(p)
        else bind.launch(vm.widgetHost.bindIntent(id, info))
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Step 5, the clipboard chip: home may look at the clipboard only while it has focus.
        if (hasFocus) vm.windowFocused()
    }

    @Deprecated("AppWidgetHost.startAppWidgetConfigureActivityForResult reports here.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CONFIGURE) return
        val p = pendingWidget ?: return
        pendingWidget = null
        val id = p.id
        val returned = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id) ?: id
        if (resultCode == Activity.RESULT_OK && returned == id) done(p) else vm.widgetHost.delete(id)
    }

    private fun refuse(id: Int, info: AppWidgetProviderInfo) {
        pendingWidget = null
        vm.widgetHost.delete(id)
        vm.bindRefused(info)
        window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.REJECT)
    }

    override fun fixPermission(missing: MissingPermission) {
        val intent = when (missing) {
            MissingPermission.USAGE -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(Uri.parse("package:$packageName"))
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:$packageName"))
        }
        startActivity(intent)
    }

    /** Spec: StatusBarManager via reflection with EXPAND_STATUS_BAR; if unavailable, do nothing. */
    @SuppressLint("WrongConstant")
    override fun expandNotifications() {
        runCatching {
            val sb = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb)
        }
    }

    override fun openLogger() {
        startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_LOGGER, true))
    }

    override fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    /** Last band sent, re-sent on resume (a new wallpaper engine starts without it). */
    private var wallpaperBand: Pair<Int, Int>? = null

    override fun wallpaperSpace(top: Int, bottom: Int) {
        wallpaperBand = top to bottom
        sendWallpaperBand()
    }

    private fun sendWallpaperBand() {
        val (top, bottom) = wallpaperBand ?: return
        val token = window.decorView.windowToken ?: return
        runCatching { WallpaperManager.getInstance(this).sendWallpaperCommand(token, RhythmWallpaperService.FREE_SPACE, top, bottom, 0, null) }
    }

    override fun openWallpaper() {
        startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsActivity.PAGE_WALLPAPER))
    }

    override fun openScorecard() {
        startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsActivity.PAGE_SCORECARD))
    }

    override fun startIntent(intent: Intent): Boolean = runCatching { startActivity(intent) }
        .onFailure { android.util.Log.w("AugurTiles", "no activity for $intent", it) }.isSuccess

    private companion object { const val REQUEST_CONFIGURE = 41 }
}
