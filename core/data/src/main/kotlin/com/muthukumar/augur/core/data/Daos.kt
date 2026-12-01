package com.muthukumar.augur.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LogDao {
    @Insert suspend fun insertEvents(events: List<UsageEvent>)
    @Insert suspend fun insertEvent(event: UsageEvent): Long
    @Insert suspend fun insertLaunch(launch: Launch): Long
    @Insert suspend fun insertScreenOn(screenOn: ScreenOn): Long
    @Insert suspend fun insertContext(snapshot: ContextSnapshot): Long
    @Insert suspend fun insertShown(rows: List<Shown>)
    @Insert suspend fun insertFeedback(feedback: Feedback): Long
    @Insert suspend fun insertTileUse(use: TileUse): Long

    /** Tile uses after [afterId], in time order (TileRanker loads them incrementally). */
    @Query("SELECT * FROM TileUse WHERE id > :afterId ORDER BY ts, id")
    suspend fun tileUsesAfter(afterId: Long): List<TileUse>

    @Query("SELECT COUNT(*) FROM TileUse") suspend fun tileUseCount(): Int

    /** Launches after [afterId] (TileRanker's incremental update), minus non-launch packages. */
    @Query("SELECT * FROM Launch WHERE id > :afterId AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id")
    suspend fun launchesAfter(afterId: Long): List<Launch>
    @Insert suspend fun insertNotification(event: NotificationEvent): Long

    /** The only in-place write to a raw table: fills `unlockTs` once, when it is still null. */
    @Query("UPDATE ScreenOn SET unlockTs = :ts WHERE id = :id AND unlockTs IS NULL")
    suspend fun setUnlockTs(id: Long, ts: Long)

    /** Newest system event already stored (Augur's own markers excluded); null on an empty log. */
    @Query("SELECT MAX(ts) FROM UsageEvent WHERE type < ${UsageEventType.FIRST_MARKER}")
    suspend fun maxEventTs(): Long?

    @Query("SELECT * FROM ScreenOn ORDER BY id DESC LIMIT 1")
    suspend fun latestScreenOn(): ScreenOn?

    /** Last screen on/off event of a session, to tell whether it is still open. */
    @Query(
        "SELECT type FROM UsageEvent WHERE sessionId = :sessionId AND type IN " +
            "(${UsageEventType.SCREEN_INTERACTIVE}, ${UsageEventType.SCREEN_NON_INTERACTIVE}) " +
            "ORDER BY ts DESC, id DESC LIMIT 1",
    )
    suspend fun lastScreenEventType(sessionId: Long): Int?

    /** Last package resumed in a session (any package, including home). */
    @Query(
        "SELECT pkg FROM UsageEvent WHERE sessionId = :sessionId AND type = ${UsageEventType.ACTIVITY_RESUMED} " +
            "AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) " +
            "ORDER BY ts DESC, id DESC LIMIT 1",
    )
    suspend fun lastResumedPkg(sessionId: Long): String?

    /** Fills `homeShownTs` once, the first time home is shown in a screen session. */
    @Query("UPDATE ScreenOn SET homeShownTs = :ts WHERE id = :id AND homeShownTs IS NULL")
    suspend fun setHomeShownTs(id: Long, ts: Long)

    /**
     * The launch before `(ts, id)` in the same screen session: L1's `prev`. The same ordering as
     * `RebuildCountsUseCase`, so live and rebuilt counts agree.
     */
    @Query(
        "SELECT pkg FROM Launch WHERE screenOnId = :screenOnId AND (ts < :ts OR (ts = :ts AND id < :id)) " +
            "AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) " +
            "ORDER BY ts DESC, id DESC LIMIT 1",
    )
    suspend fun prevLaunchPkg(screenOnId: Long, ts: Long, id: Long): String?

    /** Launches Augur performed that ingestion hasn't counted yet. */
    @Query("SELECT * FROM Launch WHERE homeOriginated = 1 AND id > :afterId ORDER BY ts, id")
    suspend fun homeLaunchesAfter(afterId: Long): List<Launch>

    /** Home launches of [pkg] in `[fromTs, toTs]` that an earlier run already counted (id <= [maxId]). */
    @Query(
        "SELECT COUNT(*) FROM Launch WHERE homeOriginated = 1 AND pkg = :pkg AND id <= :maxId " +
            "AND ts BETWEEN :fromTs AND :toTs",
    )
    suspend fun countedHomeLaunches(pkg: String, fromTs: Long, toTs: Long, maxId: Long): Int

    @Query("SELECT * FROM UsageEvent WHERE type = ${UsageEventType.NOTIFICATION_CLICK} AND ts BETWEEN :fromTs AND :toTs ORDER BY ts")
    suspend fun notificationClicks(fromTs: Long, toTs: Long): List<UsageEvent>

    @Query("SELECT * FROM ScreenOn WHERE id = :id")
    suspend fun screenOn(id: Long): ScreenOn?

    @Query("SELECT * FROM ContextSnapshot WHERE id = :id")
    suspend fun context(id: Long): ContextSnapshot?

    /**
     * The live sample nearest to [ts]: a snapshot the sampler took, not one built for a screen
     * session (those are referenced by a `ScreenOn`).
     */
    @Query(
        "SELECT * FROM ContextSnapshot WHERE ABS(ts - :ts) <= :withinMs " +
            "AND id NOT IN (SELECT contextId FROM ScreenOn) ORDER BY ABS(ts - :ts), id LIMIT 1",
    )
    suspend fun nearestContext(ts: Long, withinMs: Long): ContextSnapshot?

    /** The confirmed mode of the latest context sample, or null (the rhythm wallpaper's tint). */
    @Query("SELECT modeId FROM ContextSnapshot ORDER BY ts DESC, id DESC LIMIT 1")
    suspend fun latestModeId(): Long?

    /** Every launch, minus those of [NonLaunchPackage]s: what counts and replay read. */
    @Query("SELECT * FROM Launch WHERE pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id")
    suspend fun allLaunches(): List<Launch>

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertNonLaunch(p: NonLaunchPackage)

    @Query("SELECT COUNT(*) FROM NonLaunchPackage") suspend fun nonLaunchCount(): Int

    @Query("SELECT DISTINCT pkg FROM Launch WHERE homeOriginated = 0") suspend fun otherLaunchPackages(): List<String>

    @Query("SELECT * FROM ScreenOn")
    suspend fun allScreenOns(): List<ScreenOn>

    @Query("SELECT * FROM ContextSnapshot")
    suspend fun allContexts(): List<ContextSnapshot>

    /** Replay input: every screen session's context. */
    @Query(
        "SELECT s.id AS screenOnId, c.placeId AS placeId, c.motion AS motion, c.headphones AS headphones, " +
            "c.charging AS charging FROM ScreenOn s JOIN ContextSnapshot c ON c.id = s.contextId",
    )
    suspend fun sessionContexts(): List<SessionContext>

    @Query("SELECT * FROM Feedback WHERE ts >= :fromTs ORDER BY ts")
    suspend fun feedbackSince(fromTs: Long): List<Feedback>

    /** The previous launch in a screen session (L1's prev for a ranking made now). */
    @Query("SELECT pkg FROM Launch WHERE screenOnId = :screenOnId AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts DESC, id DESC LIMIT 1")
    suspend fun lastLaunchPkg(screenOnId: Long): String?

    /** Spec: shortcuts you've launched through Augur [min] or more times are candidates. */
    @Query(
        "SELECT pkg, shortcutId FROM Launch WHERE homeOriginated = 1 AND shortcutId IS NOT NULL " +
            "GROUP BY pkg, shortcutId HAVING COUNT(*) >= :min",
    )
    suspend fun frequentShortcuts(min: Int): List<ShortcutKey>

    /** Widget feedback in time order, with the context of the screen session it happened in. */
    @Query(
        "SELECT f.ts AS ts, f.kind AS kind, f.widgetId AS widgetId, c.placeId AS placeId, c.motion AS motion, " +
            "c.headphones AS headphones, c.charging AS charging FROM Feedback f " +
            "LEFT JOIN ContextSnapshot c ON c.id = f.contextId WHERE f.widgetId IS NOT NULL ORDER BY f.ts, f.id",
    )
    suspend fun widgetFeedback(): List<WidgetFeedback>

    @Query("SELECT COUNT(*) FROM Feedback") suspend fun feedbackCount(): Int

    // ---- M5

    /** The newest launch Augur performed (L3's reward: was it slot 4's pick, within 30 s?). */
    @Query("SELECT * FROM Launch WHERE homeOriginated = 1 ORDER BY ts DESC, id DESC LIMIT 1")
    suspend fun latestHomeLaunch(): Launch?

    @Query("SELECT * FROM NotificationEvent WHERE ts >= :fromTs ORDER BY ts, id")
    suspend fun notificationsSince(fromTs: Long): List<NotificationEvent>

    @Query("SELECT * FROM NotificationEvent ORDER BY ts, id")
    suspend fun allNotifications(): List<NotificationEvent>

    @Query("SELECT COUNT(*) FROM NotificationEvent") suspend fun notificationCount(): Int

    /** Launches since [fromTs] (any source): the boost learns which senders' messages lead to opens. */
    @Query("SELECT pkg, ts FROM Launch WHERE ts >= :fromTs AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id")
    suspend fun launchTimesSince(fromTs: Long): List<PkgTs>

    /** `Shown` ROW keys per screen session, for L4's shown-but-not-launched negatives. */
    @Query("SELECT screenOnId, pkg, shortcutId FROM Shown WHERE surface = 'ROW' ORDER BY id")
    suspend fun shownRowKeys(): List<ShownKey>

    // ---- launcher step 5

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertClip(c: ClipSeen): Long

    @Query("SELECT * FROM ClipSeen ORDER BY ts, id") suspend fun allClips(): List<ClipSeen>

    /** The newest clip seen at or before [ts]: the clip feature of a launch at [ts] (`engine.ClipFeature`). */
    @Query("SELECT * FROM ClipSeen WHERE ts <= :ts ORDER BY ts DESC, id DESC LIMIT 1") suspend fun clipAt(ts: Long): ClipSeen?

    /** Row slots of home launches from the row since [fromTs], for the bounce rate per slot. */
    @Query("SELECT slot FROM Launch WHERE homeOriginated = 1 AND source = 'PREDICTION_ROW' AND slot IS NOT NULL AND ts >= :fromTs AND ts < :toTs")
    suspend fun rowLaunchSlots(fromTs: Long, toTs: Long): List<Int>

    @Query("SELECT slot FROM Feedback WHERE kind = 'BOUNCE' AND slot IS NOT NULL AND ts >= :fromTs AND ts < :toTs")
    suspend fun bounceSlots(fromTs: Long, toTs: Long): List<Int>

    @Query("SELECT COUNT(*) FROM Feedback WHERE kind = :kind AND ts >= :fromTs AND ts < :toTs") suspend fun feedbackCount(kind: FeedbackKind, fromTs: Long, toTs: Long): Int

    /** How often each key sat in each visible row slot, for sessions since [fromTs] (slots that keep their place). */
    @Query(
        "SELECT sh.pkg AS pkg, sh.shortcutId AS shortcutId, sh.slot AS slot, COUNT(*) AS n FROM Shown sh " +
            "JOIN ScreenOn s ON s.id = sh.screenOnId WHERE sh.surface = 'ROW' AND sh.slot BETWEEN 1 AND :maxSlot " +
            "AND s.ts >= :fromTs GROUP BY sh.pkg, sh.shortcutId, sh.slot",
    )
    suspend fun slotCounts(fromTs: Long, maxSlot: Int): List<SlotCount>

    /** Launch counts per shortcut key launched through Augur at least [min] times (people candidates). */
    @Query("SELECT pkg, shortcutId FROM Launch WHERE homeOriginated = 1 AND shortcutId IS NOT NULL AND pkg = :pkg GROUP BY shortcutId HAVING COUNT(*) >= :min")
    suspend fun launchedShortcuts(pkg: String, min: Int): List<ShortcutKey>

    /** The newest notification per sender hash since [fromTs] (the People line's order after p). */
    @Query("SELECT senderKey AS sender, MAX(ts) AS ts FROM NotificationEvent WHERE senderKey IS NOT NULL AND ts >= :fromTs GROUP BY senderKey")
    suspend fun latestBySender(fromTs: Long): List<SenderTs>

    /** Screen sessions since [fromTs] with their context, for ModeDetector. */
    @Query(
        "SELECT s.id AS screenOnId, s.ts AS ts, c.hourOfWeek AS hourOfWeek, c.placeId AS placeId, c.motion AS motion " +
            "FROM ScreenOn s JOIN ContextSnapshot c ON c.id = s.contextId WHERE s.ts >= :fromTs ORDER BY s.ts",
    )
    suspend fun sessionsSince(fromTs: Long): List<SessionRow>

    @Query("SELECT screenOnId, pkg, shortcutId FROM Launch WHERE ts >= :fromTs AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id")
    suspend fun launchKeysSince(fromTs: Long): List<ShownKey>

    @Query("SELECT COUNT(*) FROM UsageEvent")
    suspend fun eventCount(): Int

    @Query("SELECT COUNT(*) FROM Launch")
    suspend fun launchCount(): Int

    // ---- debug screen

    @Query(
        "SELECT l.id AS launchId, l.ts AS ts, l.pkg AS pkg, l.source AS source, l.screenOnId AS screenOnId, " +
            "c.placeId AS placeId, c.motion AS motion, c.headphones AS headphones, c.charging AS charging, " +
            "c.hourOfWeek AS screenOnHourOfWeek, c.ts AS contextTs, " +
            "(SELECT p.pkg FROM Launch p WHERE p.screenOnId = l.screenOnId AND (p.ts < l.ts OR (p.ts = l.ts AND p.id < l.id)) " +
            "  AND p.pkg NOT IN (SELECT pkg FROM NonLaunchPackage) " +
            "  ORDER BY p.ts DESC, p.id DESC LIMIT 1) AS prevPkg " +
            "FROM Launch l JOIN ScreenOn s ON s.id = l.screenOnId JOIN ContextSnapshot c ON c.id = s.contextId " +
            "WHERE l.ts >= :fromTs AND l.pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY l.ts DESC, l.id DESC",
    )
    fun launchesSince(fromTs: Long): Flow<List<LaunchWithContext>>

    @Query("SELECT * FROM UsageEvent WHERE ts >= :fromTs ORDER BY ts DESC, id DESC")
    fun eventsSince(fromTs: Long): Flow<List<UsageEvent>>

    @Query("SELECT * FROM UsageEvent WHERE type = ${UsageEventType.GAP} ORDER BY ts DESC")
    fun gaps(): Flow<List<UsageEvent>>

    /** First system event after [ts]: where a gap that started at [ts] ended. */
    @Query("SELECT MIN(ts) FROM UsageEvent WHERE ts > :ts AND type < ${UsageEventType.FIRST_MARKER}")
    suspend fun firstEventAfter(ts: Long): Long?

    /** True when the screen came on in `[fromTs, toTs]`. */
    @Query("SELECT EXISTS(SELECT 1 FROM UsageEvent WHERE type = ${UsageEventType.SCREEN_INTERACTIVE} AND ts BETWEEN :fromTs AND :toTs)")
    suspend fun screenOnBetween(fromTs: Long, toTs: Long): Boolean

    @Query("SELECT * FROM UsageEvent WHERE type = ${UsageEventType.GAP} ORDER BY ts")
    suspend fun gapList(): List<UsageEvent>

    // ------------------------------------------------------------ M6 live metrics

    /** Launches in `[fromTs, toTs)`, minus non-launch packages. */
    @Query("SELECT * FROM Launch WHERE ts >= :fromTs AND ts < :toTs AND pkg NOT IN (SELECT pkg FROM NonLaunchPackage) ORDER BY ts, id")
    suspend fun launchesBetween(fromTs: Long, toTs: Long): List<Launch>

    @Query("SELECT * FROM ScreenOn WHERE ts >= :fromTs AND ts < :toTs ORDER BY ts, id")
    suspend fun screenOnsBetween(fromTs: Long, toTs: Long): List<ScreenOn>

    @Query("SELECT sessionId, ts, pkg FROM UsageEvent WHERE type = ${UsageEventType.ACTIVITY_RESUMED} AND ts >= :fromTs AND ts < :toTs ORDER BY ts, id")
    suspend fun resumesBetween(fromTs: Long, toTs: Long): List<ResumeRow>

    /** Visible-slot `Shown` ROW entries from screen session [fromScreenOnId] on, in insertion order. */
    @Query("SELECT id, screenOnId, slot, pkg, shortcutId FROM Shown WHERE surface = 'ROW' AND slot IS NOT NULL AND screenOnId >= :fromScreenOnId ORDER BY id")
    suspend fun shownSlotsFrom(fromScreenOnId: Long): List<ShownSlot>

    @Query("SELECT * FROM Feedback WHERE kind IN ('NOT_NOW', 'NEVER_HERE') AND ts >= :fromTs AND ts < :toTs ORDER BY ts")
    suspend fun correctionsBetween(fromTs: Long, toTs: Long): List<Feedback>

    @Query("SELECT MIN(id) FROM ScreenOn WHERE ts >= :fromTs")
    suspend fun firstScreenOnFrom(fromTs: Long): Long?
}

data class ShortcutKey(val pkg: String, val shortcutId: String)
data class SlotCount(val pkg: String, val shortcutId: String?, val slot: Int, val n: Int) {
    val key: String get() = if (shortcutId == null) pkg else "$pkg/$shortcutId"
}
data class SenderTs(val sender: String, val ts: Long)

data class PkgTs(val pkg: String, val ts: Long)

/** A candidate key in a screen session (`Shown` or `Launch`). */
data class ResumeRow(val sessionId: Long, val ts: Long, val pkg: String)

data class ShownSlot(val id: Long, val screenOnId: Long, val slot: Int, val pkg: String, val shortcutId: String?) {
    val key: String get() = if (shortcutId == null) pkg else "$pkg/$shortcutId"
}

data class ShownKey(val screenOnId: Long, val pkg: String, val shortcutId: String?) {
    val key: String get() = if (shortcutId == null) pkg else "$pkg/$shortcutId"
}

data class SessionRow(val screenOnId: Long, val ts: Long, val hourOfWeek: Int, val placeId: Long?, val motion: Motion)

data class WidgetFeedback(
    val ts: Long,
    val kind: FeedbackKind,
    val widgetId: Int,
    val placeId: Long?,
    val motion: Motion?,
    val headphones: Boolean?,
    val charging: Boolean?,
)

data class SessionContext(
    val screenOnId: Long,
    val placeId: Long?,
    val motion: Motion,
    val headphones: Boolean,
    val charging: Boolean,
)

data class LaunchWithContext(
    val launchId: Long,
    val ts: Long,
    val pkg: String,
    val source: LaunchSource,
    val screenOnId: Long,
    val placeId: Long?,
    val motion: Motion,
    val headphones: Boolean,
    val charging: Boolean,
    val screenOnHourOfWeek: Int,
    val contextTs: Long,
    val prevPkg: String?,
)

@Dao
interface CountDao {
    @Query("SELECT * FROM AppCount WHERE pkg = :pkg AND seeded = 0")
    suspend fun appCount(pkg: String): AppCount?

    @Upsert suspend fun upsertAppCount(count: AppCount)

    @Query(
        "INSERT INTO TransitionCount (prevPkg, nextPkg, count) VALUES (:prev, :next, :delta) " +
            "ON CONFLICT(prevPkg, nextPkg) DO UPDATE SET count = count + :delta",
    )
    suspend fun addTransition(prev: String, next: String, delta: Double)

    @Query(
        "INSERT INTO FeatureCount (featureKey, pkg, count) VALUES (:key, :pkg, :delta) " +
            "ON CONFLICT(featureKey, pkg) DO UPDATE SET count = count + :delta",
    )
    suspend fun addFeature(key: String, pkg: String, delta: Double)

    /** Real counts only; seeds survive a rebuild. */
    @Query("DELETE FROM AppCount WHERE seeded = 0") suspend fun clearAppCounts()
    @Query("DELETE FROM AppCount WHERE seeded = 1") suspend fun clearSeeds()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAppCounts(rows: List<AppCount>)
    @Query("SELECT COUNT(*) FROM AppCount WHERE seeded = 1") suspend fun seedCount(): Int
    @Query("DELETE FROM TransitionCount") suspend fun clearTransitions()
    @Query("DELETE FROM FeatureCount") suspend fun clearFeatures()

    @Query("SELECT * FROM AppCount ORDER BY pkg, seeded") suspend fun allAppCounts(): List<AppCount>
    @Query("SELECT * FROM TransitionCount ORDER BY prevPkg, nextPkg") suspend fun allTransitions(): List<TransitionCount>
    @Query("SELECT * FROM FeatureCount ORDER BY featureKey, pkg") suspend fun allFeatures(): List<FeatureCount>
}

@Dao
interface PlaceDao {
    @Insert suspend fun insertObservation(observation: PlaceObservation): Long
    @Query("SELECT * FROM PlaceObservation ORDER BY ts, id") suspend fun allObservations(): List<PlaceObservation>
    @Query("SELECT * FROM Place ORDER BY id") suspend fun allPlaces(): List<Place>
    @Query("SELECT * FROM Place ORDER BY id") fun places(): Flow<List<Place>>
    @Insert suspend fun insertPlace(place: Place): Long
    @Update suspend fun updatePlace(place: Place)
}

@Dao
interface HomeDao {
    @Query("SELECT * FROM AppMeta") fun appMeta(): Flow<List<AppMeta>>
    @Query("SELECT * FROM AppMeta") suspend fun appMetaList(): List<AppMeta>
    @Query("SELECT * FROM AppMeta WHERE pkg = :pkg") suspend fun appMeta(pkg: String): AppMeta?
    @Upsert suspend fun upsertAppMeta(meta: AppMeta)
    @Query("UPDATE AppMeta SET pinnedSlot = NULL WHERE pinnedSlot = :slot") suspend fun clearSlot(slot: Int)
    @Query("UPDATE AppMeta SET pinnedSlot = NULL WHERE pkg = :pkg") suspend fun unpin(pkg: String)

    @Query("SELECT * FROM WidgetSlot ORDER BY `order`") fun widgets(): Flow<List<WidgetSlot>>
    @Query("SELECT * FROM WidgetSlot ORDER BY `order`") suspend fun widgetList(): List<WidgetSlot>
    @Upsert suspend fun upsertWidget(slot: WidgetSlot)
    @Upsert suspend fun upsertWidgets(slots: List<WidgetSlot>)
    @Query("DELETE FROM WidgetSlot WHERE appWidgetId = :id") suspend fun deleteWidget(id: Int)
    @Query("UPDATE WidgetSlot SET pinnedUntil = :until WHERE appWidgetId = :id") suspend fun pinWidget(id: Int, until: Long?)

    @Query("SELECT * FROM PeekWidget") fun peekWidgets(): Flow<List<PeekWidget>>
    @Upsert suspend fun upsertPeek(p: PeekWidget)
    @Query("DELETE FROM PeekWidget WHERE pkg = :pkg") suspend fun deletePeek(pkg: String)
}

@Dao
interface EvalDao {
    @Insert suspend fun insertResults(rows: List<ReplayResult>)

    @Query("SELECT * FROM ReplayResult WHERE runTs = (SELECT MAX(runTs) FROM ReplayResult) ORDER BY id")
    fun latestRun(): Flow<List<ReplayResult>>
}

/** M5: L3's trials and arms, L4's models, and modes. */
@Dao
interface LearnDao {
    @Insert suspend fun insertTrial(t: BanditTrial)
    @Query("SELECT * FROM BanditTrial ORDER BY ts, id") suspend fun allTrials(): List<BanditTrial>
    @Query("SELECT COUNT(*) FROM BanditTrial") suspend fun trialCount(): Int

    @Query("SELECT * FROM BanditArm") suspend fun arms(): List<BanditArm>
    @Query("SELECT * FROM BanditArm WHERE pkg = :pkg AND contextBucket = :bucket") suspend fun arm(pkg: String, bucket: String): BanditArm?
    @Upsert suspend fun upsertArm(a: BanditArm)
    @Query("DELETE FROM BanditArm") suspend fun clearArms()

    @Insert suspend fun insertModel(m: LinearModelRow): Long
    @Query("SELECT * FROM LinearModel ORDER BY version DESC LIMIT 1") suspend fun latestModel(): LinearModelRow?
    @Query("SELECT version, trainedTs, replayTop4, examples FROM LinearModel ORDER BY version DESC LIMIT 1") fun latestModelInfo(): Flow<ModelInfo?>
    @Query("SELECT MAX(version) FROM LinearModel") suspend fun latestModelVersion(): Long?
    @Query("UPDATE LinearModel SET replayTop4 = :top4 WHERE version = :version") suspend fun setReplayTop4(version: Long, top4: Double?)

    @Query("SELECT * FROM Mode ORDER BY confirmed DESC, id") fun modes(): Flow<List<Mode>>
    @Query("SELECT * FROM Mode ORDER BY confirmed DESC, id") suspend fun modeList(): List<Mode>
    @Query("SELECT * FROM Mode WHERE id = :id") suspend fun mode(id: Long): Mode?
    @Query("SELECT * FROM Mode WHERE signature = :signature") suspend fun modeBySignature(signature: String): Mode?
    @Insert suspend fun insertMode(m: Mode): Long
    @Update suspend fun updateMode(m: Mode)
    @Query("DELETE FROM Mode WHERE id = :id") suspend fun deleteMode(id: Long)
    /** Proposals the latest detection no longer supports. Confirmed modes stay until you delete them. */
    @Query("DELETE FROM Mode WHERE confirmed = 0 AND signature NOT IN (:keep)") suspend fun deleteStaleProposals(keep: List<String>)
}

/**
 * Settings → Data: event-log retention and "Erase all learning". Retention prunes the raw log by
 * time (the derived counts keep what they learned); erase empties everything learned from it.
 */
@Dao
interface MaintenanceDao {
    @Query("DELETE FROM UsageEvent WHERE ts < :before") suspend fun pruneEvents(before: Long): Int
    @Query("DELETE FROM Launch WHERE ts < :before") suspend fun pruneLaunches(before: Long): Int
    @Query("DELETE FROM Shown WHERE screenOnId IN (SELECT id FROM ScreenOn WHERE ts < :before)") suspend fun pruneShown(before: Long): Int
    @Query("DELETE FROM ScreenOn WHERE ts < :before") suspend fun pruneScreenOns(before: Long): Int
    @Query("DELETE FROM Feedback WHERE ts < :before") suspend fun pruneFeedback(before: Long): Int
    @Query("DELETE FROM ContextSnapshot WHERE ts < :before") suspend fun pruneContexts(before: Long): Int
    @Query("DELETE FROM NotificationEvent WHERE ts < :before") suspend fun pruneNotifications(before: Long): Int
    @Query("DELETE FROM PlaceObservation WHERE ts < :before") suspend fun pruneObservations(before: Long): Int
    @Query("DELETE FROM TileUse WHERE ts < :before") suspend fun pruneTileUses(before: Long): Int
    @Query("DELETE FROM ClipSeen WHERE ts < :before") suspend fun pruneClips(before: Long): Int

    @Query("SELECT MIN(ts) FROM UsageEvent") suspend fun firstEventTs(): Long?

    @Query("DELETE FROM UsageEvent") suspend fun clearEvents()
    @Query("DELETE FROM Launch") suspend fun clearLaunches()
    @Query("DELETE FROM ScreenOn") suspend fun clearScreenOns()
    @Query("DELETE FROM ContextSnapshot") suspend fun clearContexts()
    @Query("DELETE FROM Shown") suspend fun clearShown()
    @Query("DELETE FROM Feedback") suspend fun clearFeedback()
    @Query("DELETE FROM NotificationEvent") suspend fun clearNotifications()
    @Query("DELETE FROM PlaceObservation") suspend fun clearObservations()
    @Query("DELETE FROM TileUse") suspend fun clearTileUses()
    @Query("DELETE FROM ClipSeen") suspend fun clearClips()
    @Query("DELETE FROM Place") suspend fun clearPlaces()
    @Query("DELETE FROM AppCount") suspend fun clearAppCounts()
    @Query("DELETE FROM TransitionCount") suspend fun clearTransitions()
    @Query("DELETE FROM FeatureCount") suspend fun clearFeatures()
    @Query("DELETE FROM ReplayResult") suspend fun clearReplays()
    @Query("DELETE FROM BanditTrial") suspend fun clearTrials()
    @Query("DELETE FROM BanditArm") suspend fun clearArms()
    @Query("DELETE FROM LinearModel") suspend fun clearModels()
    @Query("DELETE FROM Mode") suspend fun clearModes()
    /** "Never here" points at places, which are erased with everything else. */
    @Query("UPDATE AppMeta SET excludedPlaces = ''") suspend fun clearExcludedPlaces()
}

data class ModelInfo(val version: Long, val trainedTs: Long, val replayTop4: Double?, val examples: Int)
