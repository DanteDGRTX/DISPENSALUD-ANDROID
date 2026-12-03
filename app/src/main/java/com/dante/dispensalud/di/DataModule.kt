package com.dante.dispensalud.di

import android.content.Context
import androidx.room.Room
import com.dante.dispensalud.data.local.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.time.ZoneId
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "dispensalud.db")
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4).build()
    @Provides @Singleton fun dosePolicy() = com.dante.dispensalud.domain.model.DoseGenerationPolicy()

    @Provides fun patientDao(db: AppDatabase): PatientDao = db.patientDao()
    @Provides fun treatmentDao(db: AppDatabase): TreatmentDao = db.treatmentDao()
    @Provides fun doseDao(db: AppDatabase): DoseDao = db.doseDao()
    @Provides fun deviceDao(db: AppDatabase): DeviceDao = db.deviceDao()
    @Provides fun alertDao(db: AppDatabase): AlertDao = db.alertDao()
    @Provides fun seedMarkerDao(db: AppDatabase): SeedMarkerDao = db.seedMarkerDao()
    @Provides @Singleton fun clock(): Clock = Clock.systemUTC()
    @Provides @Singleton fun zone(): ZoneId = com.dante.dispensalud.domain.model.DataConventions.zone
}
