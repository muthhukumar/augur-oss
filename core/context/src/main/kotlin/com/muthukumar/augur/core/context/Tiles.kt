package com.muthukumar.augur.core.context

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.muthukumar.augur.core.data.AugurDatabase
import com.muthukumar.augur.core.data.SettingsStore
import com.muthukumar.augur.core.data.TileSource
import com.muthukumar.augur.core.data.TileUse
import com.muthukumar.augur.core.data.Tuning
import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.engine.Ctx
import com.muthukumar.augur.engine.Filters
import com.muthukumar.augur.engine.Ranked
import com.muthukumar.augur.engine.TileModel
import com.muthukumar.augur.eval.RContext
import com.muthukumar.augur.eval.RLaunch
import com.muthukumar.augur.eval.RTile
import com.muthukumar.augur.eval.TileStream
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The built-in actions (launcher step 4, `docs/next-launcher-features.md` part 1 §3). [id] is the
 * stored key (`TileUse.tile`, candidate key `tile/<id>`): never rename one.
 */
enum class Tile(val id: String, val label: String, val keywords: String) {
    FLASHLIGHT("flashlight", "Flashlight", "torch light lamp"),
    LOCK("lock", "Lock screen", "sleep screen off"),
    DND("dnd", "Do Not Disturb", "dnd silence quiet mute"),
    TIMER("timer", "Timer", "countdown stopwatch"),
    ALARM("alarm", "Alarm", "wake clock"),
    NOW_PLAYING("now_playing", "Now playing", "music media play pause song"),
    CALENDAR("calendar", "Next event", "calendar meeting agenda event"),
    WIFI("wifi", "Wi-Fi", "wireless network wlan"),
    BLUETOOTH("bluetooth", "Bluetooth", "pair headphones"),
    INTERNET("internet", "Internet", "mobile data connectivity network"),
    ROTATION("rotation", "Auto-rotate", "rotation orientation portrait landscape"),
    BRIGHTNESS("brightness", "Brightness", "display dim screen"),
    CAPTURE("capture", "Capture", "note task idea write jot"),
    ;

    val key: String get() = TileModel.key(id)

    companion object {
        fun of(id: String): Tile? = entries.firstOrNull { it.id == id }
    }
}

/** What a tile needs before it can act. Tapping a tile that needs one opens its grant screen. */
enum class TileNeed(val title: String) {
    ACCESSIBILITY("Turn on Augur's lock service"),
    DND_ACCESS("Allow Do Not Disturb access"),
    WRITE_SETTINGS("Allow changing system settings"),
    CALENDAR("Allow calendar access"),
    NOTIFICATION_ACCESS("Allow notification access"),
    NO_FLASH("This phone has no flashlight"),
}

/**
 * A tile right now. [on] is its toggle state (null for a tile that isn't a toggle). [detail] is
 * what it shows under its name (next alarm, the event, what's playing): read for display only and
 * never stored. [candidate]: the strip may offer it (Now playing only while something plays, Next
 * event only when one is coming up).
 */
data class TileState(val tile: Tile, val on: Boolean? = null, val detail: String? = null, val need: TileNeed? = null, val candidate: Boolean = true)

/** What tapping a tile did. */
sealed interface TileOutcome {
    /** Done in place (a toggle). */
    data object Done : TileOutcome
    /** Start this activity (settings panels, clock, calendar). */
    data class Start(val intent: Intent) : TileOutcome
    /** Home opens a small sheet: the timer lengths, the brightness slider, the Capture app picker. */
    data class Sheet(val tile: Tile) : TileOutcome
    /** The tile needs a grant; [intent] opens its screen. */
    data class Grant(val need: TileNeed, val intent: Intent) : TileOutcome
    data class Failed(val message: String) : TileOutcome
}

/**
 * Reads and runs the tiles. Each use writes a `TileUse` row first (like a launch), except a tap that
 * only leads to a grant screen. Toggle state is read on [refresh] (each return home) and after each
 * action; the torch also reports changes itself.
 */
@Singleton
class TileController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AugurDatabase,
    private val session: HomeSession,
    private val settings: SettingsStore,
    private val permissions: Permissions,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private val _states = MutableStateFlow(Tile.entries.associateWith { TileState(it) })
    val states: StateFlow<Map<Tile, TileState>> = _states.asStateFlow()

    private val camera = context.getSystemService(CameraManager::class.java)
    private val torchId: String? = runCatching {
        camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    }.getOrNull()
    @Volatile private var torchOn = false

    init {
        if (torchId != null) runCatching {
            camera.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    if (cameraId != torchId) return
                    torchOn = enabled
                    update(Tile.FLASHLIGHT) { it.copy(on = enabled) }
                }
            }, Handler(Looper.getMainLooper()))
        }
    }

    private fun update(t: Tile, f: (TileState) -> TileState) {
        _states.value = _states.value.toMutableMap().also { it[t] = f(it.getValue(t)) }
    }

    /** Reads every tile's state. Cheap (no I/O but the calendar query); call on return home. */
    suspend fun refresh() {
        loadCapture()
        val s = withContext(Dispatchers.IO) { Tile.entries.associateWith { read(it) } }
        _states.value = s
    }

    private fun read(t: Tile): TileState = runCatching { readOrThrow(t) }.getOrElse {
        Log.w(TAG, "read $t", it)
        TileState(t)
    }

    private fun readOrThrow(t: Tile): TileState = when (t) {
        Tile.FLASHLIGHT -> if (torchId == null) TileState(t, need = TileNeed.NO_FLASH, candidate = false) else TileState(t, on = torchOn)
        Tile.LOCK -> TileState(t, need = if (AugurLockService.running) null else TileNeed.ACCESSIBILITY)
        Tile.DND -> {
            val nm = context.getSystemService(NotificationManager::class.java)
            TileState(
                t,
                on = nm.currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN },
                need = if (nm.isNotificationPolicyAccessGranted) null else TileNeed.DND_ACCESS,
            )
        }
        Tile.ALARM -> {
            val next = context.getSystemService(AlarmManager::class.java).nextAlarmClock
            TileState(t, detail = next?.let { "Next ${time(it.triggerTime)}" })
        }
        Tile.NOW_PLAYING -> {
            if (!permissions.read().notificationAccess) TileState(t, need = TileNeed.NOTIFICATION_ACCESS, candidate = false)
            else {
                val c = media()
                val playing = c?.playbackState?.state == PlaybackState.STATE_PLAYING
                val title = c?.metadata?.let { it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: it.getString(MediaMetadata.METADATA_KEY_TITLE) }
                if (c == null) TileState(t, detail = "Nothing playing", candidate = false)
                else TileState(t, on = playing, detail = title ?: "Unknown title")
            }
        }
        Tile.CALENDAR -> {
            if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
                TileState(t, need = TileNeed.CALENDAR, candidate = false)
            } else {
                val e = nextEvent()
                TileState(t, detail = e?.let { "${time(it.begin)} ${it.title}" } ?: "Nothing in the next 12 h", candidate = e != null)
            }
        }
        Tile.ROTATION -> TileState(
            t,
            on = Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1,
            need = if (Settings.System.canWrite(context)) null else TileNeed.WRITE_SETTINGS,
        )
        Tile.BRIGHTNESS -> {
            val auto = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            TileState(t, detail = if (auto) "Adaptive" else "${Math.round(brightness() * 100)} %", need = if (Settings.System.canWrite(context)) null else TileNeed.WRITE_SETTINGS)
        }
        Tile.CAPTURE -> TileState(t, detail = captureTarget()?.let { labelOf(it) })
        else -> TileState(t)
    }

    /**
     * Runs [tile]. [source] is where it was tapped. A use is logged before acting, like a launch;
     * a grant redirect isn't a use.
     */
    suspend fun use(tile: Tile, source: TileSource): TileOutcome {
        val state = read(tile)
        state.need?.let { need -> grant(need)?.let { return TileOutcome.Grant(need, it) } }
        record(tile, source)
        val out = runCatching { act(tile, state) }.getOrElse {
            Log.w(TAG, "use $tile", it)
            TileOutcome.Failed("${tile.label} didn't work")
        }
        update(tile) { read(tile) }
        return out
    }

    private suspend fun record(tile: Tile, source: TileSource) {
        val id = session.screenOnId()
        db.logDao().insertTileUse(TileUse(0, clock.millis(), tile.id, source, id))
    }

    private suspend fun act(t: Tile, s: TileState): TileOutcome = when (t) {
        Tile.FLASHLIGHT -> { camera.setTorchMode(torchId!!, !(s.on ?: false)); TileOutcome.Done }
        Tile.LOCK -> if (AugurLockService.lock()) TileOutcome.Done else TileOutcome.Failed("The lock service isn't running")
        Tile.DND -> {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.setInterruptionFilter(if (s.on == true) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            TileOutcome.Done
        }
        Tile.TIMER -> TileOutcome.Sheet(t)
        Tile.ALARM -> TileOutcome.Start(Intent(AlarmClock.ACTION_SHOW_ALARMS))
        Tile.NOW_PLAYING -> {
            val c = media()
            when {
                c == null -> TileOutcome.Failed("Nothing is playing")
                c.playbackState?.state == PlaybackState.STATE_PLAYING -> { c.transportControls.pause(); TileOutcome.Done }
                else -> { c.transportControls.play(); TileOutcome.Done }
            }
        }
        Tile.CALENDAR -> {
            val e = nextEvent()
            if (e == null) TileOutcome.Start(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(clock.millis().toString()).build()))
            else TileOutcome.Start(
                Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.eventId))
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end),
            )
        }
        Tile.WIFI -> TileOutcome.Start(Intent(Settings.Panel.ACTION_WIFI))
        // There is no Bluetooth panel; its settings page is the closest.
        Tile.BLUETOOTH -> TileOutcome.Start(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        Tile.INTERNET -> TileOutcome.Start(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
        Tile.ROTATION -> {
            Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (s.on == true) 0 else 1)
            TileOutcome.Done
        }
        Tile.BRIGHTNESS -> TileOutcome.Sheet(t)
        Tile.CAPTURE -> captureTarget()?.let { TileOutcome.Start(captureIntent(it)) } ?: TileOutcome.Sheet(t)
    }

    /** The grant screen for [need], or null when there is nothing to grant (no flashlight). */
    fun grant(need: TileNeed): Intent? = when (need) {
        // The per-service details page is a system-only action; the list is the closest public one.
        TileNeed.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        TileNeed.DND_ACCESS -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        TileNeed.WRITE_SETTINGS -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
        TileNeed.CALENDAR -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        TileNeed.NOTIFICATION_ACCESS -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, AugurNotificationListener::class.java).flattenToString())
        TileNeed.NO_FLASH -> null
    }

    // ---- sheets

    /** Timer sheet: start a countdown of [minutes] in the clock app, without its UI. */
    fun timerIntent(minutes: Int): Intent = Intent(AlarmClock.ACTION_SET_TIMER)
        .putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60)
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)

    /** Timer sheet "Other": the clock app's own timer screen. */
    fun timerAppIntent(): Intent = Intent(AlarmClock.ACTION_SET_TIMER)

    /** Screen brightness as 0–1 on a perceptual scale (the setting is 0–255, linear in light). */
    fun brightness(): Float {
        val v = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
        return Math.pow(v.toDouble(), 1 / GAMMA).toFloat()
    }

    fun adaptiveBrightness(): Boolean =
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC

    /** Sets brightness ([level] 0–1, perceptual). Moving the slider turns adaptive brightness off. */
    fun setBrightness(level: Float) {
        if (!Settings.System.canWrite(context)) return
        val r = context.contentResolver
        Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val v = (Math.pow(level.coerceIn(0f, 1f).toDouble(), GAMMA) * 255).toInt().coerceIn(1, 255)
        Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, v)
        update(Tile.BRIGHTNESS) { it.copy(detail = "${Math.round(level * 100)} %") }
    }

    fun setAdaptive(on: Boolean) {
        if (!Settings.System.canWrite(context)) return
        Settings.System.putInt(
            context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
            if (on) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        )
        update(Tile.BRIGHTNESS) { read(Tile.BRIGHTNESS) }
    }

    /** Apps that take shared text: the Capture picker. */
    fun captureTargets(): List<CaptureTarget> {
        val pm = context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("text/plain"), 0)
            .map { it.activityInfo.packageName }.distinct()
            // Apps you can open (system services like Bluetooth share also take text).
            .filter { it != context.packageName && pm.getLaunchIntentForPackage(it) != null }
            .map { CaptureTarget(it, labelOf(it)) }.sortedBy { it.label.lowercase() }
    }

    suspend fun setCapture(pkg: String?) {
        settings.updateData { s -> s.toBuilder().setTiles(s.tiles.toBuilder().setCapturePkg(pkg.orEmpty())).build() }
        update(Tile.CAPTURE) { it.copy(detail = pkg?.let(::labelOf)) }
    }

    fun captureIntent(pkg: String): Intent = Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(pkg)
        .putExtra(Intent.EXTRA_TEXT, "")

    @Volatile private var capturePkg: String? = null
    suspend fun loadCapture() { capturePkg = settings.data.first().tiles.capturePkg.ifEmpty { null } }

    private fun captureTarget(): String? = capturePkg?.takeIf { p ->
        context.packageManager.queryIntentActivities(captureIntent(p), 0).isNotEmpty()
    }

    private fun labelOf(pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    // ---- reads

    private fun media(): MediaController? = runCatching {
        val msm = context.getSystemService(MediaSessionManager::class.java)
        val all = msm.getActiveSessions(ComponentName(context, AugurNotificationListener::class.java))
        all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: all.firstOrNull()
    }.getOrNull()

    private data class Event(val eventId: Long, val title: String, val begin: Long, val end: Long)

    private fun nextEvent(): Event? {
        val now = clock.millis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uri, now)
        ContentUris.appendId(uri, now + 12 * 60 * 60 * 1000L)
        val cols = arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END)
        context.contentResolver.query(
            uri.build(), cols,
            "${CalendarContract.Instances.ALL_DAY} = 0 AND ${CalendarContract.Instances.END} > ?", arrayOf(now.toString()),
            "${CalendarContract.Instances.BEGIN} ASC",
        )?.use { c ->
            if (c.moveToFirst()) return Event(c.getLong(0), c.getString(1) ?: "Event", c.getLong(2), c.getLong(3))
        }
        return null
    }

    private fun time(ts: Long) = Instant.ofEpochMilli(ts).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))

    companion object {
        private const val TAG = "AugurTiles"
        private const val GAMMA = 2.2
    }
}

data class CaptureTarget(val pkg: String, val label: String)

/**
 * Ranks the tiles for the strip ([TileModel]). Built once from the whole log, then kept up to date
 * with the launches and tile uses added since; rebuilt when the log shrank (retention, erase).
 */
@Singleton
class TileRanker @Inject constructor(
    private val db: AugurDatabase,
    private val settings: SettingsStore,
    private val zone: ZoneId,
) {
    private val mutex = Mutex()
    private var stream: TileStream? = null
    private var lastLaunch = 0L
    private var lastTile = 0L
    private var launches = 0
    private var tiles = 0
    private val contexts = HashMap<Long, RContext>()

    /**
     * What the strip shows for [ctx] (its prev is the session's last app, as for the row): up to 2 candidate tiles with
     * p ≥ τ that the filters (Not now) and the hidden list don't remove. Empty while the strip is
     * off (Settings, or replay said so).
     */
    suspend fun strip(ctx: Ctx, states: Map<Tile, TileState>, filters: Filters): List<Ranked> {
        val s = settings.data.first()
        if (!stripOn(s)) return emptyList()
        val hidden = s.tiles.hiddenList.toSet()
        val cands = Tile.entries.filter { states[it]?.candidate != false && it.id !in hidden && it.key !in filters.notNow }.map { it.id }
        val tau = Tuning.of(s).rowConfig.tau
        return mutex.withLock {
            val st = current(s)
            withContext(Dispatchers.Default) { st.model.strip(ctx.copy(boosted = emptyMap()), cands, tau) }
        }
    }

    private suspend fun current(s: AugurSettings): TileStream = withContext(Dispatchers.IO) {
        val log = db.logDao()
        val nLaunch = log.launchCount()
        val nTile = log.tileUseCount()
        val st = stream
        if (st == null || nLaunch < launches || nTile < tiles) {
            full(Tuning.of(s).halfLifeMs)
        } else if (nLaunch != launches || nTile != tiles) {
            val newL = log.launchesAfter(lastLaunch).map { RLaunch(it.id, it.ts, it.pkg, it.screenOnId, it.homeOriginated, it.shortcutId) }
            val newT = log.tileUsesAfter(lastTile).map { RTile(it.id, it.ts, it.tile, it.screenOnId) }
            for (id in (newL.map { it.screenOnId } + newT.map { it.screenOnId }).distinct()) {
                if (id !in contexts) log.screenOn(id)?.let { so -> log.context(so.contextId) }?.let { contexts[id] = RContext(it.placeId, it.motion.name, it.headphones, it.charging) }
            }
            st.feed(newL, newT, contexts)
            newL.maxOfOrNull { it.id }?.let { lastLaunch = maxOf(lastLaunch, it) }
            newT.maxOfOrNull { it.id }?.let { lastTile = maxOf(lastTile, it) }
        }
        launches = nLaunch
        tiles = nTile
        stream!!
    }

    private suspend fun full(halfLifeMs: Long) {
        val log = db.logDao()
        contexts.clear()
        log.sessionContexts().forEach { contexts[it.screenOnId] = RContext(it.placeId, it.motion.name, it.headphones, it.charging) }
        val l = log.allLaunches().map { RLaunch(it.id, it.ts, it.pkg, it.screenOnId, it.homeOriginated, it.shortcutId) }
        val t = log.tileUsesAfter(0).map { RTile(it.id, it.ts, it.tile, it.screenOnId) }
        val st = TileStream(zone, halfLifeMs)
        st.feed(l, t, contexts)
        stream = st
        lastLaunch = l.maxOfOrNull { it.id } ?: 0L
        lastTile = t.maxOfOrNull { it.id } ?: 0L
    }

    companion object {
        /** The user's switch and replay's gate. */
        fun stripOn(s: AugurSettings): Boolean = !s.tiles.stripOff && (!s.tiles.judged || s.tiles.gateOn)
    }
}

/**
 * Locks the screen with `GLOBAL_ACTION_LOCK_SCREEN`, so biometric unlock keeps working (device
 * admin `lockNow` forces the PIN). It reads no events and no window content; the user turns it on
 * in Accessibility settings.
 */
class AugurLockService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    companion object {
        @Volatile private var instance: AugurLockService? = null
        val running: Boolean get() = instance != null
        fun lock(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) ?: false
    }
}
