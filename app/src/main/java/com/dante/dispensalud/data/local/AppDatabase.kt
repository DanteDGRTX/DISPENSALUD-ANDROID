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
    version = 4,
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
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS index_dose_events_treatmentId_fechaHoraProgramada_planKey")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_dose_events_treatmentId_fechaHoraProgramada_planKey ON dose_events(treatmentId, fechaHoraProgramada, planKey)")
            }
        }
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE treatments ADD COLUMN scheduleRevision INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE dose_events ADD COLUMN origin TEXT NOT NULL DEFAULT 'LEGACY'")
                db.execSQL("ALTER TABLE dose_events ADD COLUMN planKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE dose_events ADD COLUMN recordSource TEXT")
                db.execSQL("ALTER TABLE dose_events ADD COLUMN recordedAt INTEGER")
                db.execSQL("ALTER TABLE dose_events ADD COLUMN retiredByPlanKey TEXT")
                db.execSQL("DROP INDEX index_dose_events_treatmentId_fechaHoraProgramada")
                db.execSQL("CREATE UNIQUE INDEX index_dose_events_treatmentId_fechaHoraProgramada_planKey ON dose_events(treatmentId, fechaHoraProgramada, planKey)")
            }
        }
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
