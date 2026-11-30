package com.dante.dispensalud.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PatientDao {
    @Query("SELECT * FROM patients WHERE id NOT IN (SELECT id FROM sync_records WHERE collection = 'patients' AND deleted = 1) ORDER BY nombre COLLATE NOCASE, id")
    fun observeAll(): Flow<List<PatientEntity>>
    @Query("SELECT * FROM patients WHERE id = :id")
    suspend fun find(id: String): PatientEntity?
    @Query("SELECT * FROM patients") suspend fun snapshot(): List<PatientEntity>
    @Insert suspend fun insert(patient: PatientEntity)
    @Update suspend fun update(patient: PatientEntity): Int
    @Transaction
    @Query("SELECT * FROM patients WHERE id = :id")
    fun observeWithTreatments(id: String): Flow<PatientWithTreatments?>
}

@Dao
interface TreatmentDao {
    @Query("SELECT * FROM treatments WHERE (:patientId IS NULL OR patientId = :patientId) AND id NOT IN (SELECT id FROM sync_records WHERE collection = 'treatments' AND deleted = 1) AND patientId NOT IN (SELECT id FROM sync_records WHERE collection = 'patients' AND deleted = 1) ORDER BY fechaInicio, id")
    fun observeAll(patientId: String?): Flow<List<TreatmentEntity>>
    @Query("SELECT * FROM treatments WHERE id = :id")
    suspend fun find(id: String): TreatmentEntity?
    @Query("SELECT * FROM treatments") suspend fun snapshot(): List<TreatmentEntity>
    @Insert suspend fun insert(treatment: TreatmentEntity)
    @Update suspend fun update(treatment: TreatmentEntity): Int
    @Transaction
    @Query("SELECT * FROM treatments WHERE id = :id")
    fun observeWithDoses(id: String): Flow<TreatmentWithDoses?>
}

@Dao
interface DoseDao {
    @Query("""
        SELECT * FROM dose_events
        WHERE (:patientId IS NULL OR patientId = :patientId)
          AND id NOT IN (SELECT id FROM sync_records WHERE collection = 'doseEvents' AND deleted = 1)
          AND patientId NOT IN (SELECT id FROM sync_records WHERE collection = 'patients' AND deleted = 1)
          AND treatmentId NOT IN (SELECT id FROM sync_records WHERE collection = 'treatments' AND deleted = 1)
          AND (estado != 'PENDING' OR origin != 'GENERATED' OR NOT EXISTS (
            SELECT 1 FROM dose_events other
            WHERE other.treatmentId = dose_events.treatmentId AND other.fechaHoraProgramada = dose_events.fechaHoraProgramada
              AND other.id != dose_events.id
              AND other.id NOT IN (SELECT id FROM sync_records WHERE collection = 'doseEvents' AND deleted = 1)
              AND (other.estado != 'PENDING' OR other.origin != 'GENERATED' OR other.id < dose_events.id)
          ))
          AND (:fromMillis IS NULL OR fechaHoraProgramada >= :fromMillis)
          AND (:untilMillis IS NULL OR fechaHoraProgramada < :untilMillis)
          AND (:status IS NULL OR estado = :status)
        ORDER BY fechaHoraProgramada, id
    """)
    fun observeAll(patientId: String?, fromMillis: Long?, untilMillis: Long?, status: String?): Flow<List<DoseEventEntity>>
    @Query("SELECT * FROM dose_events WHERE id = :id")
    suspend fun find(id: String): DoseEventEntity?
    @Query("SELECT * FROM dose_events") suspend fun snapshot(): List<DoseEventEntity>
    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM dose_events
            WHERE treatmentId = :treatmentId
              AND fechaHoraProgramada = :scheduledMillis
              AND planKey = :planKey
              AND id NOT IN (SELECT id FROM sync_records WHERE collection = 'doseEvents' AND deleted = 1)
        )
    """)
    suspend fun existsActiveWithPlanKey(treatmentId: String, scheduledMillis: Long, planKey: String): Boolean
    @Insert suspend fun insertRemote(dose: DoseEventEntity)
    @Transaction
    suspend fun insert(dose: DoseEventEntity) {
        if (existsActiveWithPlanKey(dose.treatmentId, dose.fechaHoraProgramada.toEpochMilli(), dose.planKey)) {
            throw android.database.sqlite.SQLiteConstraintException("UNIQUE constraint failed: dose_events.treatmentId, dose_events.fechaHoraProgramada, dose_events.planKey")
        }
        insertRemote(dose)
    }
    @Update suspend fun update(dose: DoseEventEntity): Int
}

@Dao
interface DeviceDao {
    @Query("SELECT * FROM device_status WHERE patientId = :patientId")
    fun observe(patientId: String): Flow<DeviceStatusEntity?>
    @Query("SELECT * FROM device_status WHERE patientId = :patientId")
    suspend fun findForPatient(patientId: String): DeviceStatusEntity?
    @Query("SELECT * FROM device_status WHERE id = :id")
    suspend fun find(id: String): DeviceStatusEntity?
    @Upsert suspend fun save(device: DeviceStatusEntity)
}

@Dao
interface AlertDao {
    @Query("SELECT * FROM app_alerts WHERE (:patientId IS NULL OR patientId = :patientId) AND id NOT IN (SELECT id FROM sync_records WHERE collection = 'alerts' AND deleted = 1) AND patientId NOT IN (SELECT id FROM sync_records WHERE collection = 'patients' AND deleted = 1) ORDER BY fecha DESC, id")
    fun observeAll(patientId: String?): Flow<List<AppAlertEntity>>
    @Insert suspend fun insert(alert: AppAlertEntity)
    @Query("SELECT * FROM app_alerts WHERE id = :id") suspend fun find(id: String): AppAlertEntity?
    @Query("SELECT * FROM app_alerts") suspend fun snapshot(): List<AppAlertEntity>
    @Update suspend fun update(alert: AppAlertEntity): Int
    @Query("UPDATE app_alerts SET leida = 1 WHERE id = :id")
    suspend fun markRead(id: String): Int
}

@Dao
interface SeedMarkerDao {
    @Query("SELECT EXISTS(SELECT 1 FROM seed_markers WHERE id = :id)")
    suspend fun exists(id: String): Boolean
    @Insert suspend fun insert(marker: SeedMarkerEntity)
}
