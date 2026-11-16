package com.dante.dispensalud.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.dante.dispensalud.data.sync.SyncDao
import com.dante.dispensalud.data.sync.SyncRecord

@Database(
    entities = [PatientEntity::class, TreatmentEntity::class, DoseEventEntity::class,
        DeviceStatusEntity::class, AppAlertEntity::class, SeedMarkerEntity::class, SyncRecord::class],
    version = 2,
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
    abstract fun syncDao(): SyncDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS sync_records (
                    collection TEXT NOT NULL, id TEXT NOT NULL, payload TEXT NOT NULL,
                    deleted INTEGER NOT NULL, mutationId TEXT NOT NULL, baseVersion INTEGER NOT NULL,
                    updateTime TEXT, dirty INTEGER NOT NULL, conflictPayload TEXT,
                    conflictDeleted INTEGER NOT NULL, PRIMARY KEY(collection, id))""")
            }
        }
    }
}
