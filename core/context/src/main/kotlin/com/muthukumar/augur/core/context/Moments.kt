package com.muthukumar.augur.core.context

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.service.notification.StatusBarNotification
import android.view.textclassifier.TextClassifier
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.ClipSeen
import com.muthukumar.augur.core.data.LaunchSource
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.engine.BoostTracker
import com.muthukumar.augur.engine.ClipKind
import com.muthukumar.augur.engine.Features
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

// ---------------------------------------------------------------- idea 1: the clipboard chip

/** What the chip does with a clip in a given app. */
enum class ClipAction(val verb: String) { MAP("Open in"), DIAL("Call with"), MESSAGE("Message in"), WEB("Open in"), MAIL("Email with") }

/** An app that can take the clip, and how. */
data class ClipTarget(val pkg: String, val label: String, val action: ClipAction) {
    val title: String get() = "${action.verb} $label"
}

/** The chip for one clip: its type and the apps that take it, best first. */
data class ClipChip(val kind: ClipKind, val clipTs: Long, val targets: List<ClipTarget>) {
    val best: ClipTarget get() = targets.first()
}

/**
 * The clipboard chip (step 5 idea 1). Home has window focus while it is visible, so it may look at
 * the clipboard. Only the clip's *description* is read: the system's own classification gives its
 * type through `getConfidenceScore`, so the text isn't touched and no "pasted" toast shows. The
 * text is read only when the chip is tapped.
 *
 * - Each clip is offered once: on the first return home that sees it. Leaving home ends it.
 * - Each clip seen is logged as a `ClipSeen` row (type and age, never text). Launches made while
 *   it is fresh count `clip:<type>` in L2, so the engine learns where *you* take each type.
 */
@Singleton
class ClipWatcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AugurDatabase,
    private val catalog: AppCatalog,
    private val predictor: Predictor,
    private val launcher: AppLauncher,
    private val settings: SettingsStore,
    private val clock: Clock,
) {
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private val _chip = MutableStateFlow<ClipChip?>(null)
    val chip: StateFlow<ClipChip?> = _chip.asStateFlow()

    /** The newest classified clip home has seen (kind, copied at), for the row's context. */
    @Volatile private var last: Pair<ClipKind, Long>? = null
    /** The clip already offered (its timestamp): once per clip. */
    @Volatile private var offered = 0L

    /** The fresh clip's type at [now] for ranking, or null. */
    fun freshKind(now: Long): String? = last?.takeIf { now - it.second in 0..ClipKind.FRESH_MS }?.first?.name

    /** Home got window focus: look at the clip's description. */
    suspend fun check() {
        if (settings.data.first().clipChipOff) return
        val d = runCatching { clipboard.primaryClipDescription }.getOrNull() ?: return
        val now = clock.millis()
        val ts = d.timestamp
        if (ts == offered || now - ts !in 0..ClipKind.FRESH_MS) return
        if (d.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) { offered = ts; return }
        // Classification runs after the copy; until it completes there is nothing to read (next focus tries again).
        if (d.classificationStatus != ClipDescription.CLASSIFICATION_COMPLETE) return
        offered = ts
        val kind = kindOf(d) ?: return
        last = kind to ts
        runCatching { db.logDao().insertClip(ClipSeen(0, now, ts, kind.name)) }
        val targets = targets(kind)
        if (targets.isNotEmpty()) _chip.value = ClipChip(kind, ts, targets)
    }

    /** Home left the screen: the chip has had its one showing. */
    fun onHidden() { _chip.value = null }

    fun dismiss() { _chip.value = null }

    /**
     * Opens the clip in [t]: reads the text now (the user asked), logs a CLIP launch, starts it.
     * [start] starts the intent from the activity.
     */
    suspend fun open(chip: ClipChip, t: ClipTarget, start: (Intent) -> Boolean): Boolean {
        val text = runCatching { clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()?.trim()
        _chip.value = null
        if (text.isNullOrEmpty()) return false
        launcher.recordOnly(t.pkg, LaunchSource.CLIP)
        return start(intent(t.action, text).setPackage(t.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun kindOf(d: ClipDescription): ClipKind? = listOf(
        ClipKind.ADDRESS to TextClassifier.TYPE_ADDRESS,
        ClipKind.PHONE to TextClassifier.TYPE_PHONE,
        ClipKind.URL to TextClassifier.TYPE_URL,
        ClipKind.EMAIL to TextClassifier.TYPE_EMAIL,
    ).map { (k, type) -> k to runCatching { d.getConfidenceScore(type) }.getOrDefault(0f) }
        .filter { it.second >= MIN_CONFIDENCE }.maxByOrNull { it.second }?.first

    /**
     * The apps that take [kind], best first: the one you've taken this type to most (L2's
     * `clip:<type>` count), then the system default, then the app you open most (L0).
     */
    private suspend fun targets(kind: ClipKind): List<ClipTarget> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val labels = catalog.apps.value.associate { it.pkg to it.label }
        val raw = actionsFor(kind).flatMap { a ->
            val probe = intent(a, PROBE.getValue(a))
            val default = pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)
                .map { it.activityInfo.packageName }.distinct()
                .filter { it in labels && it != context.packageName }
                .map { Triple(ClipTarget(it, labels.getValue(it), a), it == default, a.ordinal) }
        }.distinctBy { it.first.pkg to it.first.action }
        val counts = runCatching { predictor.engine().counts }.getOrNull()
        val now = clock.millis()
        raw.sortedWith(
            compareByDescending<Triple<ClipTarget, Boolean, Int>> { counts?.feature(Features.clip(kind.name), it.first.pkg) ?: 0.0 }
                .thenByDescending { it.second }
                .thenBy { it.third }
                .thenByDescending { counts?.decayedAt(it.first.pkg, now) ?: 0.0 },
        ).map { it.first }
    }

    companion object {
        const val MIN_CONFIDENCE = 0.5f

        fun actionsFor(kind: ClipKind): List<ClipAction> = when (kind) {
            ClipKind.ADDRESS -> listOf(ClipAction.MAP)
            ClipKind.PHONE -> listOf(ClipAction.DIAL, ClipAction.MESSAGE)
            ClipKind.URL -> listOf(ClipAction.WEB)
            ClipKind.EMAIL -> listOf(ClipAction.MAIL)
        }

        private val PROBE = mapOf(
            ClipAction.MAP to "1 Main St", ClipAction.DIAL to "0", ClipAction.MESSAGE to "0",
            ClipAction.WEB to "https://example.com", ClipAction.MAIL to "a@example.com",
        )

        /** The intent that hands [text] to an app for [a]. */
        fun intent(a: ClipAction, text: String): Intent = when (a) {
            ClipAction.MAP -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(text)))
            ClipAction.DIAL -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(text.filter { it.isDigit() || it == '+' })))
            ClipAction.MESSAGE -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(text.filter { it.isDigit() || it == '+' })))
            ClipAction.WEB -> Intent(Intent.ACTION_VIEW, Uri.parse(if ("://" in text) text else "https://$text")).addCategory(Intent.CATEGORY_BROWSABLE)
            ClipAction.MAIL -> Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(text)))
        }
    }
}

// ---------------------------------------------------------------- idea 4: the ongoing pill

enum class OngoingKind(val label: String) {
    NAVIGATION("Navigating"), MEDIA("Playing"), CALL("On a call"), STOPWATCH("Running"), PROGRESS("In progress"),
}

/** A task in progress, held in memory only (never stored): which app, what kind, and how to go back. */
data class Ongoing(val key: String, val pkg: String, val kind: OngoingKind, val postTs: Long, internal val intent: PendingIntent?)

/**
 * The ongoing pill (step 5 idea 4). The notification listener reports ongoing notifications of
 * these categories: navigation, media (transport or MediaStyle), calls, stopwatches and progress.
 * They stay in memory; the pill shows the newest. Nothing about them is written down.
 */
@Singleton
class OngoingStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: AppCatalog,
    private val launcher: AppLauncher,
) {
    private val all = MutableStateFlow<Map<String, Ongoing>>(emptyMap())
    private val _current = MutableStateFlow<Ongoing?>(null)
    /** The newest task in progress, or null. */
    val current: StateFlow<Ongoing?> = _current.asStateFlow()

    fun post(sbn: StatusBarNotification, own: String) {
        val o = of(sbn, own)
        all.update { if (o == null) it - sbn.key else it + (sbn.key to o) }
        publish()
    }

    fun remove(key: String) {
        all.update { it - key }
        publish()
    }

    fun replaceAll(active: List<StatusBarNotification>, own: String) {
        all.value = active.mapNotNull { s -> of(s, own)?.let { s.key to it } }.toMap()
        publish()
    }

    fun clear() { all.value = emptyMap(); publish() }

    private fun publish() { _current.value = all.value.values.maxByOrNull { it.postTs } }

    /**
     * Back to the task: its own PendingIntent (the notification's tap), allowed to start an
     * activity because home is in front; else the app's main activity. Logged as an ONGOING launch.
     */
    suspend fun open(o: Ongoing): Boolean {
        launcher.recordOnly(o.pkg, LaunchSource.ONGOING)
        val sent = o.intent?.let { pi ->
            runCatching {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(context, 0, null, null, null, null, opts.toBundle())
            }.isSuccess
        } ?: false
        if (sent) return true
        val app = catalog.find(o.pkg) ?: return false
        return runCatching { catalog.startApp(app, null, null) }.isSuccess
    }

    companion object {
        fun kindOf(category: String?, template: String?, ongoing: Boolean): OngoingKind? {
            if (!ongoing) return null
            if (template == Notification.MediaStyle::class.java.name || template == Notification.DecoratedMediaCustomViewStyle::class.java.name) return OngoingKind.MEDIA
            return when (category) {
                Notification.CATEGORY_NAVIGATION -> OngoingKind.NAVIGATION
                Notification.CATEGORY_TRANSPORT -> OngoingKind.MEDIA
                Notification.CATEGORY_CALL -> OngoingKind.CALL
                Notification.CATEGORY_STOPWATCH -> OngoingKind.STOPWATCH
                Notification.CATEGORY_PROGRESS -> OngoingKind.PROGRESS
                else -> null
            }
        }

        private fun of(sbn: StatusBarNotification, own: String): Ongoing? {
            if (sbn.packageName == own) return null
            val n = sbn.notification
            val kind = kindOf(n.category, n.extras.getString(Notification.EXTRA_TEMPLATE), sbn.isOngoing) ?: return null
            return Ongoing(sbn.key, sbn.packageName, kind, sbn.postTime, n.contentIntent)
        }
    }
}

// ---------------------------------------------------------------- idea 3: people

/** A person: their conversation shortcut, and the salted hash their notifications are logged under. */
data class Person(val shortcut: ShortcutEntry, val sender: String) {
    val key: String get() = shortcut.candKey
}

/**
 * People, not just apps (step 5 idea 3). A cached conversation shortcut is a `pkg/shortcutId`
 * candidate like any shortcut. The listener logs each conversation notification's sender as a salted
 * hash of (app, shortcut id), so a person's shortcut and their messages match without a name being
 * stored. A person whose message just came gets the notification boost under their own key.
 */
@Singleton
class PeopleSource @Inject constructor(
    private val catalog: AppCatalog,
    private val hasher: SenderHasher,
    private val db: AugurDatabase,
    private val boost: BoostSource,
    private val clock: Clock,
) {
    private val mutex = Mutex()
    private var cached: Pair<List<ShortcutEntry>, List<Person>>? = null

    suspend fun all(): List<Person> {
        val shortcuts = catalog.people()
        return mutex.withLock {
            cached?.takeIf { it.first === shortcuts }?.second
                ?: shortcuts.map { Person(it, hasher.hash(it.pkg, it.id)) }.also { cached = shortcuts to it }
        }
    }

    /** People boosted at [now] (a fresh message from someone you often reply to), by candidate key. */
    suspend fun boosted(people: List<Person>, now: Long = clock.millis()): Map<String, Double> {
        if (people.isEmpty()) return emptyMap()
        val bySender = people.associateBy { it.shortcut.pkg to it.sender }
        return boost.boostedSenders(now).mapNotNull { (k, r) -> bySender[k]?.let { it.key to r } }.toMap()
    }

    /** The newest notification per sender in the last 30 days, for ordering the People line. */
    suspend fun lastHeard(now: Long = clock.millis()): Map<String, Long> =
        db.logDao().latestBySender(now - BoostTracker.LOOKBACK_MS).associate { it.sender to it.ts }
}
