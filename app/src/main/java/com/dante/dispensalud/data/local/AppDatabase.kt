package com.dante.dispensalud.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [PatientEntity::class, TreatmentEntity::class, DoseEventEntity::class,
        DeviceStatusEntity::class, AppAlertEntity::class, SeedMarkerEntity::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(DatabaseConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun patientDao(): PatientDao
    abstract fun treatmentDao(): TreatmentDao
    abstract fun doseDao(): DoseDao
    abstract fun deviceDao(): DeviceDao
    abstract fun alertDao(): AlertDao
    abstract fun seedMarkerDao(): SeedMarkerDao
}
