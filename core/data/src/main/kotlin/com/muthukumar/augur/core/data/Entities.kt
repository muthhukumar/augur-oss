package com.muthukumar.augur.core.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * `UsageEvents.Event` types kept by `EventIngestor` (spec: resumed, paused, screen interactive /
 * non-interactive, keyguard hidden), plus Augur's own [GAP] marker.
 */
object UsageEventType {
    const val ACTIVITY_RESUMED = 1
    const val ACTIVITY_PAUSED = 2
    const val SCREEN_INTERACTIVE = 15
    const val SCREEN_NON_INTERACTIVE = 16
    const val KEYGUARD_HIDDEN = 18

    /** Not a system type: ingestion found a hole in the log. `ts` = the hole's start. */
    const val GAP = 1000
    const val GAP_PKG = "__GAP__"

    /**
     * Not a system type: the notification listener saw this package's notification removed with
     * `REASON_CLICK`. Written as it happens (sessionId 0); ingestion uses it to attribute the next
     * resume of that package within 3 s as a `NOTIFICATION` launch. Augur's own markers are >= 1000.
     */
    const val NOTIFICATION_CLICK = 1001
    const val FIRST_MARKER = 1000

    val KEPT = setOf(ACTIVITY_RESUMED, ACTIVITY_PAUSED, SCREEN_INTERACTIVE, SCREEN_NON_INTERACTIVE, KEYGUARD_HIDDEN)
}

/**
 * Step 5: CLIP = the clipboard chip; ONGOING = the ongoing pill (a return to a task in progress,
 * outside the row's "guess" pool, so the row's hit rate leaves it out); PEEK = "Open" on a peek.
 */
enum class LaunchSource { PREDICTION_ROW, DOCK, SEARCH, APP_LIST, WIDGET, NOTIFICATION, OTHER, CLIP, ONGOING, PEEK }
enum class Motion { STILL, WALKING, RUNNING, BICYCLE, VEHICLE, UNKNOWN }
/** PEOPLE = the People line in zero-query search (step 5 idea 3). */
enum class ShownSurface { ROW, STACK, SEARCH_ZERO, TILES, PEOPLE }
/** Where a tile was used (launcher step 4). STRIP = the predicted actions strip above the row. */
enum class TileSource { STRIP, SEARCH, SHEET, MENU, DOUBLE_TAP }
/**
 * Step 5: BOUNCE = a row app tapped and left at once (a strong NOT_NOW, with its slot); PEEK_SAVED
 * = a peek that ended without opening the app (a saved launch); PEEK_OPENED = one that opened it.
 */
enum class FeedbackKind { NOT_NOW, NEVER_HERE, PIN, WIDGET_PIN, WIDGET_SWIPE, WIDGET_DWELL, WIDGET_TAP, BOUNCE, PEEK_SAVED, PEEK_OPENED }
enum class ExperimentArm { A, B }

// ------------------------------------------------------------------ raw tables (append-only)

@Entity(indices = [Index("ts"), Index("pkg", "ts")])
data class UsageEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val pkg: String,
    val cls: String?,
    val type: Int,
    /** = the [ScreenOn.id] of the screen session the event belongs to. */
    val sessionId: Long,
)

@Entity(indices = [Index("ts"), Index("screenOnId")])
data class Launch(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val pkg: String,
    val shortcutId: String?,
    val source: LaunchSource,
    val slot: Int?,
    val screenOnId: Long,
    val homeOriginated: Boolean,
) {
    /** The count key: `pkg`, or `pkg/shortcutId` for a shortcut (engine `Cand.key`). */
    val key: String get() = if (shortcutId == null) pkg else "$pkg/$shortcutId"
}

/**
 * One screen session (SCREEN_INTERACTIVE → SCREEN_NON_INTERACTIVE). Its id doubles as
 * [UsageEvent.sessionId]. `unlockTs` is filled once, when the session's KEYGUARD_HIDDEN arrives;
 * `homeShownTs` stays null until Augur is the home app (M2).
 */
@Entity(indices = [Index("ts")])
data class ScreenOn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val unlockTs: Long?,
    val homeShownTs: Long?,
    val contextId: Long,
    val experimentArm: ExperimentArm?,
    /** Row slots on screen when the session started (DB v8): the N in "top-N in the visible row". */
    val rowSize: Int? = null,
)

@Entity(indices = [Index("ts")])
data class ContextSnapshot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    /** 0–167, `dayOfWeek(Mon=0) * 24 + hour`, local time zone. */
    val hourOfWeek: Int,
    val isWeekend: Boolean,
    val placeId: Long?,
    val motion: Motion,
    val headphones: Boolean,
    val charging: Boolean,
    /** `AudioManager.RINGER_MODE_*`. */
    val ringer: Int,
    val prevPkg: String?,
    val modeId: Long?,
)

@Entity(indices = [Index("screenOnId")])
data class Shown(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val screenOnId: Long,
    val surface: ShownSurface,
    val rank: Int,
    val pkg: String,
    val shortcutId: String?,
    val widgetId: Int?,
    val score: Float,
    val rungMask: Int,
    val modelVersion: Int,
    /** M6: the visible slot (1–8) a ROW entry sat in; null when it was only logged by rank. Slot churn needs it. */
    val slot: Int? = null,
)

@Entity(indices = [Index("ts")])
data class Feedback(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val kind: FeedbackKind,
    val pkg: String?,
    val widgetId: Int?,
    val contextId: Long,
    /** DB v11: the visible row slot a BOUNCE came from (bounce rate per slot). */
    val slot: Int? = null,
)

@Entity(indices = [Index("pkg", "ts")])
data class NotificationEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val pkg: String,
    val isConversation: Boolean,
    /** SHA-256 of the sender key plus a per-install salt; never the raw key. */
    val senderKey: String?,
)

/**
 * Raw input for `PlaceClusterer`: one Wi-Fi BSSID or one location fix, recorded when the context
 * sampler reads it. Not in the spec's table list; place clustering ("seen on 2+ separate days")
 * needs the history and `Place` holds only the result.
 */
@Entity(indices = [Index("ts")])
data class PlaceObservation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val bssid: String?,
    val lat: Double?,
    val lng: Double?,
    val accuracyM: Float?,
)

/**
 * An installed package with no launcher activity whose foreground time is not a launch: System
 * UI (shade, recents), permission dialogs, the package installer. Ingestion records it when it
 * first sees one resume and skips the resume. `Launch` rows of these packages logged before this
 * rule existed (M1/M2) stay in the append-only log, but counts, replay and the CLI skip them.
 */
@Entity(primaryKeys = ["pkg"])
data class NonLaunchPackage(
    val pkg: String,
    val firstSeenTs: Long,
)

/**
 * One use of a built-in action ("tile", launcher step 4): flashlight, lock, DND and the rest. Kept
 * out of [Launch] on purpose: `Launch` feeds L1's prev, replay, the hit-rate metrics, the boost and
 * L4's negatives, and a tile in any of those would move the app numbers mid-experiment. Its
 * candidate key is `tile/<tile>`; `TileRanker` learns from these rows plus home app launches.
 */
@Entity(indices = [Index("ts")])
data class TileUse(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    /** `core.context.Tile.id`, e.g. "flashlight". */
    val tile: String,
    val source: TileSource,
    val screenOnId: Long,
)

/**
 * A clip home saw on the clipboard (step 5 idea 1, DB v11): its type and when it was copied, never
 * its text. [kind] is `engine.ClipKind`; [clipTs] is `ClipDescription.getTimestamp()`; [ts] is when
 * home saw it. One row per clip.
 */
@Entity(indices = [Index("ts"), Index(value = ["clipTs"], unique = true)])
data class ClipSeen(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val clipTs: Long,
    val kind: String,
)

// ------------------------------------------------------------------ derived (rebuildable from raw)

/**
 * L0's decayed count per candidate key. A [seeded] row is the onboarding cold-start seed (30 days
 * of usage stats); it sits beside the real row, is never touched by launches or rebuilds, and
 * replay never reads it.
 */
@Entity(primaryKeys = ["pkg", "seeded"])
data class AppCount(
    val pkg: String,
    val decayedCount: Double,
    val lastTs: Long,
    @androidx.room.ColumnInfo(defaultValue = "0") val seeded: Boolean = false,
)

@Entity(primaryKeys = ["prevPkg", "nextPkg"])
data class TransitionCount(
    /** A package, or [UNLOCK] at the start of a screen session. */
    val prevPkg: String,
    val nextPkg: String,
    val count: Double,
) {
    companion object { const val UNLOCK = "__UNLOCK__" }
}

/** Fractional counts are allowed (L2 neighbour hours add 0.5; widget feedback weights later). */
@Entity(primaryKeys = ["featureKey", "pkg"], indices = [Index("pkg")])
data class FeatureCount(
    val featureKey: String,
    val pkg: String,
    val count: Double,
)

// ------------------------------------------------------------------ configuration

@Entity
data class Place(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String?,
    val bssids: List<String>,
    val centroidLat: Double?,
    val centroidLng: Double?,
    val radiusM: Float,
    val visitCount: Int,
)

// ------------------------------------------------------------------ user choices (M2)

/** Per-app user choices: dock slot (0–4), focus tag, places where the app is never suggested. */
@Entity(primaryKeys = ["pkg"])
data class AppMeta(
    val pkg: String,
    val label: String,
    val installedTs: Long,
    val pinnedSlot: Int?,
    val focusTagged: Boolean,
    val excludedPlaces: List<Long>,
)

/**
 * One widget on the home grid. Widgets with the same [stack] are one smart stack and share its cell
 * ([col], [row], [spanX] × [spanY]); a widget on its own has `stack = appWidgetId`. [order] orders a
 * stack's members. [pinnedUntil] overrides ranking until then. DB v9 added the grid columns: widgets
 * from before have col = -1 and stack = -1 and are placed as one stack on first load.
 */
@Entity(primaryKeys = ["appWidgetId"])
data class WidgetSlot(
    val appWidgetId: Int,
    /** Flattened `ComponentName` of the provider. */
    val provider: String,
    val order: Int,
    val pinnedUntil: Long?,
    @ColumnInfo(defaultValue = "-1") val col: Int = -1,
    @ColumnInfo(defaultValue = "-1") val row: Int = -1,
    @ColumnInfo(defaultValue = "0") val spanX: Int = 0,
    @ColumnInfo(defaultValue = "0") val spanY: Int = 0,
    @ColumnInfo(defaultValue = "-1") val stack: Int = -1,
)

/** The widget a peek shows for an app (step 5 idea 6, DB v11): bound on its first peek, off the grid. */
@Entity(primaryKeys = ["pkg"])
data class PeekWidget(
    val pkg: String,
    val appWidgetId: Int,
    val provider: String,
)

// ------------------------------------------------------------------ evaluation (M3)

/**
 * One configuration's result from one replay run. [rung] is the configuration's label ("L0+L1",
 * "RECENT", "TUNED L0+L1 (1.00/0.75)"). [scope] is `HOME` (the spec's home-originated launches,
 * which decide the flags) or `ALL` (every launch, informational).
 */
@Entity(indices = [Index("runTs")])
data class ReplayResult(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val runTs: Long,
    val rung: String,
    val scope: String,
    val top1: Double,
    val top4: Double,
    val mrr: Double,
    val nEvents: Int,
    val windowStart: Long,
    val windowEnd: Long,
)

// ------------------------------------------------------------------ M5: L3, L4, modes

/**
 * One L3 trial: the candidate L3 put in slot 4 of a displayed row, its context bucket, and
 * whether it was launched from slot 4 within 30 s ([reward]). Raw and append-only (not in the
 * spec's table list, like [PlaceObservation]): `BanditArm` is rebuilt from it.
 */
@Entity(indices = [Index("ts")])
data class BanditTrial(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    /** Candidate key (`pkg`, or `pkg/shortcutId`). */
    val pkg: String,
    val contextBucket: String,
    val reward: Boolean,
)

/** L3's Beta parameters, derived from [BanditTrial]: prior Beta(1, 1) plus hits and misses. */
@Entity(primaryKeys = ["pkg", "contextBucket"])
data class BanditArm(
    val pkg: String,
    val contextBucket: String,
    val alpha: Double,
    val beta: Double,
)

/**
 * One trained L4 model (spec: `LinearModel`). [weights] is `engine.LinearModel.encode()`.
 * [replayTop4] is the latest replay's home top-4 with L4 on (null until a replay has scored it).
 */
@Entity(tableName = "LinearModel")
data class LinearModelRow(
    @PrimaryKey(autoGenerate = true) val version: Long = 0,
    val weights: ByteArray,
    val trainedTs: Long,
    val replayTop4: Double?,
    /** Training examples it learned from (positives + negatives, the 8 weeks before [trainedTs]). */
    val examples: Int,
)

/**
 * A detected routine (spec: `Mode`). [signature] is `engine.Signature.encode()` (2-hour block ×
 * place × motion); [daysKind] is `engine.DaysKind` for its label. A proposal is unconfirmed until
 * the user saves it. A confirmed mode can set its own dock ([dockPkgs], empty = the main dock) and
 * default widget.
 */
@Entity(indices = [Index("signature", unique = true)])
data class Mode(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val signature: String,
    val daysKind: String,
    val dockPkgs: List<String>,
    val widgetId: Int?,
    val confirmed: Boolean,
    val proposedTs: Long,
    val confirmedTs: Long?,
)
