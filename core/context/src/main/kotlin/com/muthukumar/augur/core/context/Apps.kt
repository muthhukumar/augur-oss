package com.muthukumar.augur.core.context

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import javax.inject.Inject
import javax.inject.Singleton

/** One launchable activity, from `LauncherApps.getActivityList()`. */
data class AppEntry(
    val pkg: String,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val installedTs: Long,
) {
    /** Stable key for lists and icon caching. */
    val key: String get() = "${component.flattenToShortString()}#${user.hashCode()}"
}

/** One app shortcut (`pkg/shortcutId`), from `LauncherApps.getShortcuts()`. */
data class ShortcutEntry(
    val pkg: String,
    val id: String,
    val label: String,
    val appLabel: String,
    val user: UserHandle,
    internal val info: ShortcutInfo,
    /** Step 5 idea 3: a cached conversation shortcut, i.e. a person in a messaging app. */
    val person: Boolean = false,
) {
    val key: String get() = "$pkg/$id#${user.hashCode()}"
    /** The engine's candidate key. */
    val candKey: String get() = "$pkg/$id"
    /** When the app last changed it (a person's conversation: their last message, roughly). */
    val changedTs: Long get() = info.lastChangedTimestamp
}

/**
 * Every launchable activity across the user's profiles, kept current through
 * `LauncherApps.Callback`. Augur itself is left out (spec: candidates exclude Augur).
 */
@Singleton
class AppCatalog @Inject constructor(
    @ApplicationContext private val context: Context,
    @AppScope private val scope: CoroutineScope,
) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val collator = Collator.getInstance()
    private val icons = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    /** Sorted A–Z by label. */
    val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()

    private val _shortcutsVersion = MutableStateFlow(0)
    /** Bumps whenever shortcuts may have changed. */
    val shortcutsVersion: StateFlow<Int> = _shortcutsVersion.asStateFlow()

    init {
        launcherApps.registerCallback(
            object : LauncherApps.Callback() {
                override fun onPackageRemoved(packageName: String, user: UserHandle) = refresh()
                override fun onPackageAdded(packageName: String, user: UserHandle) = refresh()
                override fun onPackageChanged(packageName: String, user: UserHandle) = refresh()
                override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
                override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
                override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) {
                    shortcutCache = null
                    peopleCache = null
                    _shortcutsVersion.value++
                }
            },
            Handler(Looper.getMainLooper()),
        )
        refresh()
    }

    @Volatile private var shortcutCache: List<ShortcutEntry>? = null
    @Volatile private var peopleCache: List<ShortcutEntry>? = null

    fun refresh() {
        shortcutCache = null
        peopleCache = null
        scope.launch {
            icons.evictAll()
            _apps.value = load()
        }
    }

    private fun load(): List<AppEntry> = userManager.userProfiles.flatMap { user ->
        launcherApps.getActivityList(null, user).mapNotNull { it.toEntry() }
    }.filter { it.pkg != context.packageName }
        .sortedWith { a, b -> collator.compare(a.label, b.label) }

    private fun LauncherActivityInfo.toEntry(): AppEntry? = runCatching {
        AppEntry(componentName.packageName, label.toString(), componentName, user, firstInstallTime)
    }.getOrNull()

    fun find(pkg: String): AppEntry? = _apps.value.firstOrNull { it.pkg == pkg }

    /** Badged icon (work-profile badge included), cached. Call off the main thread. */
    suspend fun icon(app: AppEntry, sizePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "${app.key}@$sizePx"
        icons.get(key) ?: runCatching {
            val info = launcherApps.resolveActivity(android.content.Intent().setComponent(app.component), app.user)
            info.getBadgedIcon(0).toBitmap(sizePx, sizePx)
        }.getOrNull()?.also { icons.put(key, it) }
    }

    /** Whether Augur may read shortcuts: only the default home app can. */
    fun canReadShortcuts(): Boolean = runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)

    /**
     * Dynamic, manifest and pinned shortcuts of every app, cached until an app or its shortcuts
     * change. Empty unless Augur is the default home.
     */
    suspend fun shortcuts(): List<ShortcutEntry> = shortcutCache ?: loadShortcuts().also { if (it.isNotEmpty()) shortcutCache = it }

    private suspend fun loadShortcuts(): List<ShortcutEntry> = withContext(Dispatchers.IO) {
        if (!canReadShortcuts()) return@withContext emptyList()
        val labels = _apps.value.associate { it.pkg to it.label }
        val query = LauncherApps.ShortcutQuery().setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
        )
        userManager.userProfiles.flatMap { user ->
            runCatching { launcherApps.getShortcuts(query, user).orEmpty() }.getOrDefault(emptyList())
        }.filter { it.isEnabled && it.`package` != context.packageName }.map { s ->
            ShortcutEntry(
                pkg = s.`package`,
                id = s.id,
                label = (s.shortLabel ?: s.longLabel ?: s.id).toString(),
                appLabel = labels[s.`package`] ?: s.`package`,
                user = s.userHandle,
                info = s,
            )
        }
    }

    /**
     * People (step 5 idea 3): the conversation shortcuts apps cache for the people who message you
     * (`FLAG_MATCH_CACHED`), with a stable id per person per app. Only the default home can read them.
     */
    suspend fun people(): List<ShortcutEntry> = peopleCache ?: withContext(Dispatchers.IO) {
        if (!canReadShortcuts()) return@withContext emptyList()
        val labels = _apps.value.associate { it.pkg to it.label }
        val query = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED)
        userManager.userProfiles.flatMap { user ->
            runCatching { launcherApps.getShortcuts(query, user).orEmpty() }.getOrDefault(emptyList())
        }.filter { it.isEnabled && it.`package` != context.packageName && it.`package` in labels }.map { s ->
            ShortcutEntry(s.`package`, s.id, (s.shortLabel ?: s.longLabel ?: s.id).toString(), labels.getValue(s.`package`), s.userHandle, s, person = true)
        }
    }.also { if (it.isNotEmpty()) peopleCache = it }

    suspend fun shortcutIcon(s: ShortcutEntry, sizePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "${s.key}@$sizePx"
        icons.get(key) ?: runCatching {
            launcherApps.getShortcutBadgedIconDrawable(s.info, context.resources.displayMetrics.densityDpi)?.toBitmap(sizePx, sizePx)
        }.getOrNull()?.also { icons.put(key, it) }
    }

    internal fun startApp(app: AppEntry, bounds: Rect?, opts: Bundle?) =
        launcherApps.startMainActivity(app.component, app.user, bounds, opts)

    internal fun startShortcut(s: ShortcutEntry, bounds: Rect?, opts: Bundle?) =
        launcherApps.startShortcut(s.pkg, s.id, bounds, opts, s.user)

    fun openAppInfo(app: AppEntry, bounds: Rect?) =
        launcherApps.startAppDetailsActivity(app.component, app.user, bounds, null)
}
