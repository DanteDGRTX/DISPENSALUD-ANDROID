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
    @Query("SELECT * FROM patients ORDER BY nombre COLLATE NOCASE, id")
    fun observeAll(): Flow<List<PatientEntity>>
    @Query("SELECT * FROM patients WHERE id = :id")
    suspend fun find(id: String): PatientEntity?
    @Insert suspend fun insert(patient: PatientEntity)
    @Update suspend fun update(patient: PatientEntity): Int
    @Transaction
    @Query("SELECT * FROM patients WHERE id = :id")
    fun observeWithTreatments(id: String): Flow<PatientWithTreatments?>
}

@Dao
interface TreatmentDao {
    @Query("SELECT * FROM treatments WHERE (:patientId IS NULL OR patientId = :patientId) ORDER BY fechaInicio, id")
    fun observeAll(patientId: String?): Flow<List<TreatmentEntity>>
    @Query("SELECT * FROM treatments WHERE id = :id")
    suspend fun find(id: String): TreatmentEntity?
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
          AND (:fromMillis IS NULL OR fechaHoraProgramada >= :fromMillis)
          AND (:untilMillis IS NULL OR fechaHoraProgramada < :untilMillis)
          AND (:status IS NULL OR estado = :status)
        ORDER BY fechaHoraProgramada, id
    """)
    fun observeAll(patientId: String?, fromMillis: Long?, untilMillis: Long?, status: String?): Flow<List<DoseEventEntity>>
    @Query("SELECT * FROM dose_events WHERE id = :id")
    suspend fun find(id: String): DoseEventEntity?
    @Insert suspend fun insert(dose: DoseEventEntity)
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
    @Query("SELECT * FROM app_alerts WHERE (:patientId IS NULL OR patientId = :patientId) ORDER BY fecha DESC, id")
    fun observeAll(patientId: String?): Flow<List<AppAlertEntity>>
    @Insert suspend fun insert(alert: AppAlertEntity)
    @Query("UPDATE app_alerts SET leida = 1 WHERE id = :id")
    suspend fun markRead(id: String): Int
}

@Dao
interface SeedMarkerDao {
    @Query("SELECT EXISTS(SELECT 1 FROM seed_markers WHERE id = :id)")
    suspend fun exists(id: String): Boolean
    @Insert suspend fun insert(marker: SeedMarkerEntity)
}
