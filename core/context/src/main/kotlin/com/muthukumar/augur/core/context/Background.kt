package com.muthukumar.augur.core.context

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier @Retention(AnnotationRetention.BINARY) annotation class AppScope

class AndroidUsageEventSource @Inject constructor(@ApplicationContext private val context: Context) : UsageEventSource {
    override fun query(fromTs: Long, toTs: Long): List<RawUsageEvent> {
        val usm = context.getSystemService(UsageStatsManager::class.java)
        val events = usm.queryEvents(fromTs, toTs) ?: return emptyList()
        val out = ArrayList<RawUsageEvent>()
        val e = UsageEvents.Event()
        while (events.getNextEvent(e)) {
            out += RawUsageEvent(e.timeStamp, e.packageName, e.className, e.eventType)
        }
        return out
    }
}

class AndroidExcludedPackages @Inject constructor(@ApplicationContext private val context: Context) : ExcludedPackages {
    /**
     * Augur and every installed home app: a launcher coming to the front (including the old one
     * while the home role changes hands) is never an app launch.
     */
    override fun get(): Set<String> {
        val homes = context.packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.ResolveInfoFlags.of(0))
            .map { it.activityInfo.packageName }
            .filter { it != "android" } // the chooser
        return homes.toSet() + context.packageName
    }
}

class AndroidNonLaunchPackages @Inject constructor(@ApplicationContext private val context: Context) : NonLaunchPackages {
    override fun isNonLaunch(pkg: String): Boolean {
        val installed = runCatching { context.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0)) }.isSuccess
        if (!installed) return false // uninstalled since: keep treating its resumes as launches
        val launcherApps = context.getSystemService(android.content.pm.LauncherApps::class.java)
        val users = context.getSystemService(android.os.UserManager::class.java).userProfiles
        return users.none { runCatching { launcherApps.getActivityList(pkg, it) }.getOrDefault(emptyList()).isNotEmpty() }
    }
}

/** The 15-minute backstop: ingest, re-cluster places, then prune to the retention window (daily). No constraints (spec). */
@HiltWorker
class IngestWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val ingestor: EventIngestor,
    private val places: PlaceRepository,
    private val retention: LogRetention,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        ingestor.ingest()
        places.recluster()
        retention.prune()
        return Result.success()
    }

    companion object {
        private const val NAME = "ingest-backstop"
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<IngestWorker>(15, TimeUnit.MINUTES).build(),
            )
        }
    }
}

/** Re-registers motion transitions after a reboot (registrations don't survive it). */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject lateinit var motion: MotionTracker
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) motion.register()
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ContextModule {
    @Binds abstract fun usageSource(impl: AndroidUsageEventSource): UsageEventSource
    @Binds abstract fun excluded(impl: AndroidExcludedPackages): ExcludedPackages
    @Binds abstract fun nonLaunch(impl: AndroidNonLaunchPackages): NonLaunchPackages
    @Binds abstract fun liveSampler(impl: ContextSampler): LiveSampler
    @Binds abstract fun modeMatcher(impl: ModeRepository): ModeMatcher

    companion object {
        @Provides @Singleton @AppScope
        fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
