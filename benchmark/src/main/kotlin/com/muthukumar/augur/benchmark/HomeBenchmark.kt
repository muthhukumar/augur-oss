package com.muthukumar.augur.benchmark

import android.content.ComponentName
import android.content.Intent
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Spec budgets: cold start to first frame < 300 ms; returning home to an updated row < 16 ms after
 * `onResume`; scoring + ranking < 8 ms. Augur must already be onboarded and the default home on
 * the device (the benchmark build installs over the release build's data).
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
class HomeBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    private val home = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_HOME)
        .setComponent(ComponentName(TARGET, "$TARGET.HomeActivity"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private val shell = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation

    private fun sh(cmd: String) = shell.executeShellCommand(cmd).close()

    /** Android restarts the default home as soon as it dies, so a cold start needs another home meanwhile. */
    private fun homeRole(pkg: String) {
        sh("cmd role add-role-holder android.app.role.HOME $pkg 0")
        Thread.sleep(1_000)
        if (pkg != TARGET) {
            sh("am force-stop $TARGET") // no longer home, so Android won't bring it back
            Thread.sleep(1_000)
        }
    }

    @After fun restoreHome() = homeRole(TARGET)

    /** The ceiling: everything compiled ahead of time (what a full Baseline Profile approaches). */
    @Test
    fun coldStartFullyCompiled() {
        homeRole(STOCK_HOME)
        rule.measureRepeated(
            packageName = TARGET,
            metrics = listOf(StartupTimingMetric()),
            iterations = 10,
            startupMode = StartupMode.COLD,
            compilationMode = androidx.benchmark.macro.CompilationMode.Full(),
        ) {
            pressHome()
            startActivityAndWait(home)
        }
    }

    @Test
    fun coldStart() {
        homeRole(STOCK_HOME)
        rule.measureRepeated(
            packageName = TARGET,
            metrics = listOf(StartupTimingMetric()),
            iterations = 10,
            startupMode = StartupMode.COLD,
        ) {
            pressHome()
            startActivityAndWait(home)
        }
    }

    @Test
    fun returnHome() = homeRole(TARGET).let { rule.measureRepeated(
        packageName = TARGET,
        metrics = listOf(
            FrameTimingMetric(),
            // onResume → the first frame committed after it, with the row swapped in.
            TraceSectionMetric("Augur.returnHome", TraceSectionMetric.Mode.First),
            // The row swap itself (main thread, inside onResume).
            TraceSectionMetric("Augur.rowSwap", TraceSectionMetric.Mode.First),
            // Scoring + RowRanker over every candidate (background, after return home).
            TraceSectionMetric("Augur.rank", TraceSectionMetric.Mode.Average),
        ),
        iterations = 15,
        setupBlock = {
            // Warm the engine (the process may have just restarted), then leave home for another
            // app, so the next home press is a real return home.
            pressHome()
            Thread.sleep(1_500)
            // Leave home for another app, so the next home press is a real return home.
            // (startActivityAndWait waits for a frame from Augur itself, so another app is started by shell.)
            device.executeShellCommand("am start -W -a android.settings.SETTINGS")
            Thread.sleep(500)
        },
    ) {
        pressHome()
        device.waitForIdle()
        Thread.sleep(1_500) // let the background ranking pass finish inside the trace
    } }

    private companion object {
        const val TARGET = "com.muthukumar.augur"
        const val STOCK_HOME = "com.google.android.apps.nexuslauncher"
    }
}
