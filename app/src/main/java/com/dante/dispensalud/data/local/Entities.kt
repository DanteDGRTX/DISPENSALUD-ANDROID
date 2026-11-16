package com.dante.dispensalud.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.ColumnInfo
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

enum class StoredDoseStatus { PENDING, TAKEN, LATE, MISSED }
enum class StoredAlertType { DOSIS_OMITIDA, STOCK_BAJO, BATERIA_BAJA, DESCONECTADO }

@Entity(tableName = "patients")
data class PatientEntity(
    @PrimaryKey val id: String,
    val nombre: String,
    val edad: Int,
    val foto: String?,
    val notas: String,
    val contactoEmergencia: String,
)

@Entity(
    tableName = "treatments",
    foreignKeys = [ForeignKey(
        entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patientId"],
        onDelete = ForeignKey.RESTRICT,
    )],
    indices = [Index("patientId"), Index(value = ["id", "patientId"], unique = true)],
)
data class TreatmentEntity(
    @PrimaryKey val id: String,
    val patientId: String,
    val medicamento: String,
    val dosis: String,
    val horarios: List<LocalTime>,
    val compartimento: Int,
    val fechaInicio: LocalDate,
    val fechaFin: LocalDate?,
    val activo: Boolean,
    @ColumnInfo(defaultValue = "0") val scheduleRevision: Long = 0,
)

@Entity(
    tableName = "dose_events",
    foreignKeys = [ForeignKey(
        entity = TreatmentEntity::class,
        parentColumns = ["id", "patientId"], childColumns = ["treatmentId", "patientId"],
        onDelete = ForeignKey.RESTRICT,
    )],
    indices = [
        Index(value = ["treatmentId", "patientId"]),
        Index(value = ["patientId", "fechaHoraProgramada"]),
        Index(value = ["treatmentId", "fechaHoraProgramada", "planKey"], unique = true),
        Index(value = ["estado", "fechaHoraProgramada"]),
    ],
)
data class DoseEventEntity(
    @PrimaryKey val id: String,
    val treatmentId: String,
    val patientId: String,
    val fechaHoraProgramada: Instant,
    val fechaHoraReal: Instant?,
    val estado: StoredDoseStatus,
    @ColumnInfo(defaultValue = "'LEGACY'") val origin: String = "LEGACY",
    @ColumnInfo(defaultValue = "''") val planKey: String = "",
    val recordSource: String? = null,
    val recordedAt: Instant? = null,
    val retiredByPlanKey: String? = null,
)

@Entity(
    tableName = "device_status",
    foreignKeys = [ForeignKey(
        entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patientId"],
        onDelete = ForeignKey.RESTRICT,
    )],
    indices = [Index(value = ["patientId"], unique = true)],
)
data class DeviceStatusEntity(
    @PrimaryKey val id: String,
    val patientId: String,
    val bateria: Int,
    val conectado: Boolean,
    val pastillasRestantes: Map<Int, Int>,
    val ultimaSincronizacion: Instant,
)

@Entity(
    tableName = "app_alerts",
    foreignKeys = [ForeignKey(
        entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patientId"],
        onDelete = ForeignKey.RESTRICT,
    )],
    indices = [Index(value = ["patientId", "fecha"]), Index("leida")],
)
data class AppAlertEntity(
    @PrimaryKey val id: String,
    val patientId: String,
    val tipo: StoredAlertType,
    val mensaje: String,
    val fecha: Instant,
    val leida: Boolean,
)

// La marca se escribe en la misma transacción que todos los datos de demostración.
@Entity(tableName = "seed_markers")
data class SeedMarkerEntity(@PrimaryKey val id: String, val createdAt: Instant)
