package com.muthukumar.augur.core.data

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

@Database(
    version = 11,
    exportSchema = true,
    // v2 (M2): AppMeta and WidgetSlot. Adding tables is automatic; the M1 log is kept.
    // v3 (M3): ReplayResult. v4: NonLaunchPackage. v5 (M4): AppCount.seeded (part of the key).
    // v6 (M5): BanditTrial, BanditArm, LinearModel, Mode. v7 (M6): Shown.slot. v8: ScreenOn.rowSize.
    // v9 (launcher step 3): WidgetSlot grid columns. v10 (step 4): TileUse.
    // v11 (step 5): ClipSeen, PeekWidget, Feedback.slot.
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9), AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11),
    ],
    entities = [
        UsageEvent::class, Launch::class, ScreenOn::class, ContextSnapshot::class, Shown::class,
        Feedback::class, NotificationEvent::class, PlaceObservation::class,
        AppCount::class, TransitionCount::class, FeatureCount::class,
        Place::class, AppMeta::class, WidgetSlot::class, ReplayResult::class, NonLaunchPackage::class,
        BanditTrial::class, BanditArm::class, LinearModelRow::class, Mode::class, TileUse::class,
        ClipSeen::class, PeekWidget::class,
    ],
)
@TypeConverters(Converters::class)
abstract class AugurDatabase : RoomDatabase() {
    abstract fun logDao(): LogDao
    abstract fun countDao(): CountDao
    abstract fun placeDao(): PlaceDao
    abstract fun homeDao(): HomeDao
    abstract fun evalDao(): EvalDao
    abstract fun learnDao(): LearnDao
    abstract fun maintenanceDao(): MaintenanceDao

    companion object { const val NAME = "augur.db" }
}

internal class Converters {
    // Enums are stored by name so reordering an enum never rewrites history.
    @TypeConverter fun launchSource(v: LaunchSource): String = v.name
    @TypeConverter fun launchSource(v: String): LaunchSource = LaunchSource.valueOf(v)
    @TypeConverter fun motion(v: Motion): String = v.name
    @TypeConverter fun motion(v: String): Motion = Motion.valueOf(v)
    @TypeConverter fun surface(v: ShownSurface): String = v.name
    @TypeConverter fun surface(v: String): ShownSurface = ShownSurface.valueOf(v)
    @TypeConverter fun feedback(v: FeedbackKind): String = v.name
    @TypeConverter fun feedback(v: String): FeedbackKind = FeedbackKind.valueOf(v)
    @TypeConverter fun tileSource(v: TileSource): String = v.name
    @TypeConverter fun tileSource(v: String): TileSource = TileSource.valueOf(v)
    @TypeConverter fun arm(v: ExperimentArm?): String? = v?.name
    @TypeConverter fun arm(v: String?): ExperimentArm? = v?.let(ExperimentArm::valueOf)

    // BSSIDs are colon-separated hex, so a comma is a safe separator.
    @TypeConverter fun strings(v: List<String>): String = v.joinToString(",")
    @TypeConverter fun strings(v: String): List<String> = if (v.isEmpty()) emptyList() else v.split(",")
    @TypeConverter fun longs(v: List<Long>): String = v.joinToString(",")
    @TypeConverter fun longs(v: String): List<Long> = if (v.isEmpty()) emptyList() else v.split(",").map(String::toLong)
}
