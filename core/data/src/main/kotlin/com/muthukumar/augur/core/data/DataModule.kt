package com.muthukumar.augur.core.data

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.ZoneId
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): AugurDatabase =
        EncryptedDatabase.open(context, DatabaseKey(context).passphrase())

    @Provides fun logDao(db: AugurDatabase): LogDao = db.logDao()
    @Provides fun countDao(db: AugurDatabase): CountDao = db.countDao()
    @Provides fun placeDao(db: AugurDatabase): PlaceDao = db.placeDao()
    @Provides fun homeDao(db: AugurDatabase): HomeDao = db.homeDao()
    @Provides fun evalDao(db: AugurDatabase): EvalDao = db.evalDao()

    @Provides @Singleton
    fun settings(@ApplicationContext context: Context): SettingsStore =
        DataStoreFactory.create(AugurSettingsSerializer) { context.dataStoreFile("augur_settings.pb") }

    @Provides fun clock(): Clock = Clock.systemUTC()
    @Provides fun zone(): ZoneId = ZoneId.systemDefault()
    @Provides fun learnDao(db: AugurDatabase): LearnDao = db.learnDao()
    @Provides fun maintenanceDao(db: AugurDatabase): MaintenanceDao = db.maintenanceDao()
    @Provides fun countUpdater(zone: ZoneId, settings: SettingsStore): CountUpdater =
        CountUpdater(zone) { Tuning.of(settings.data.first()).halfLifeMs }
}
