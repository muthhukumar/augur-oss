package com.muthukumar.augur.core.context

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Base64
import com.muthukumar.augur.core.data.LogDao
import com.muthukumar.augur.core.data.NotificationEvent
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.UsageEvent
import com.muthukumar.augur.core.data.UsageEventType
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Declared in the manifest; Android binds it only after the user grants notification access
 * (onboarding step 4). It never reads notification text.
 *
 * - A notification removed with `REASON_CLICK` leaves a marker, so the app it opens is logged as a
 *   `NOTIFICATION` launch (M2).
 * - Each posted notification becomes a `NotificationEvent` (M5, the notification boost): the
 *   package, whether it is a conversation, and a salted SHA-256 of who it is from.
 * - Ongoing ones of a few categories feed the ongoing pill (step 5), kept in memory only.
 */
@AndroidEntryPoint
class AugurNotificationListener : NotificationListenerService() {
    @Inject lateinit var log: LogDao
    @Inject lateinit var clock: Clock
    @Inject lateinit var hasher: SenderHasher
    @Inject @AppScope lateinit var scope: CoroutineScope
    @Inject lateinit var ongoing: OngoingStore

    override fun onListenerConnected() {
        runCatching { ongoing.replaceAll(activeNotifications.orEmpty().toList(), packageName) }
    }

    override fun onListenerDisconnected() = ongoing.clear()

    /** The last `when` recorded per notification key: an update that isn't a new message is skipped. */
    private val lastWhen = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 256
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        ongoing.remove(sbn.key)
        if (reason != REASON_CLICK) return
        val ts = clock.millis()
        val pkg = sbn.packageName
        scope.launch { log.insertEvent(UsageEvent(0, ts, pkg, null, UsageEventType.NOTIFICATION_CLICK, 0)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        val n = sbn.notification
        // Step 5: ongoing tasks (navigation, media, a call…) feed the pill, in memory only.
        ongoing.post(sbn, packageName)
        if (sbn.packageName == packageName || sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        synchronized(lastWhen) {
            if (lastWhen[sbn.key] == n.`when`) return
            lastWhen[sbn.key] = n.`when`
        }
        val ranking = Ranking()
        val conversation = (rankingMap.getRanking(sbn.key, ranking) && ranking.isConversation) ||
            n.extras.getString(Notification.EXTRA_TEMPLATE) == Notification.MessagingStyle::class.java.name
        // Who it is from: the conversation's shortcut id, else the title (a sender's name). Never the text.
        val who = n.shortcutId ?: (if (conversation) n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() else null)
        val ts = clock.millis()
        val pkg = sbn.packageName
        scope.launch {
            val sender = who?.let { hasher.hash(pkg, it) }
            log.insertNotification(NotificationEvent(0, ts, pkg, conversation, sender))
        }
    }
}

/** Spec: anything that identifies a person is hashed with SHA-256 plus a per-install salt before writing. */
@Singleton
class SenderHasher @Inject constructor(private val settings: SettingsStore) {
    private val mutex = Mutex()
    @Volatile private var salt: ByteArray? = null

    suspend fun hash(pkg: String, who: String): String {
        val s = salt ?: mutex.withLock { salt ?: load().also { salt = it } }
        val d = MessageDigest.getInstance("SHA-256")
        d.update(s)
        d.update("$pkg\u0000$who".toByteArray())
        return Base64.encodeToString(d.digest(), Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private suspend fun load(): ByteArray {
        val stored = settings.data.first().senderSalt
        if (stored.isNotEmpty()) return Base64.decode(stored, Base64.NO_WRAP)
        val fresh = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val encoded = Base64.encodeToString(fresh, Base64.NO_WRAP)
        val kept = settings.updateData { if (it.senderSalt.isEmpty()) it.toBuilder().setSenderSalt(encoded).build() else it }.senderSalt
        return Base64.decode(kept, Base64.NO_WRAP)
    }
}
