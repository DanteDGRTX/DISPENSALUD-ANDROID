package com.dante.dispensalud.domain.repository

import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.model.*
import kotlinx.coroutines.flow.Flow

interface PatientRepository {
    fun observeAll(): Flow<AppResult<List<Patient>>>
    suspend fun create(patient: Patient): AppResult<Unit>
    suspend fun update(patient: Patient): AppResult<Unit>
    /** Baja lógica en cascada (ficha, tratamientos, dosis y alertas). Nunca borra físicamente registros históricos. */
    suspend fun delete(patientId: String): AppResult<Unit> =
        AppResult.Failure(com.dante.dispensalud.domain.AppError(com.dante.dispensalud.domain.ErrorCode.REMOTE, "Eliminación de paciente no disponible en esta fuente"))
}

interface TreatmentRepository {
    fun observeAll(patientId: String? = null): Flow<AppResult<List<Treatment>>>
    suspend fun create(treatment: Treatment): AppResult<Unit>
    suspend fun update(treatment: Treatment): AppResult<Unit>
}

interface DoseRepository {
    fun observeAll(filter: HistoryFilter = HistoryFilter()): Flow<AppResult<List<DoseEvent>>>
    suspend fun create(dose: DoseEvent): AppResult<Unit>
    suspend fun update(dose: DoseEvent): AppResult<Unit>
    suspend fun recordManual(id: String, takenAt: java.time.Instant?, omitted: Boolean = false): AppResult<Unit> =
        AppResult.Failure(com.dante.dispensalud.domain.AppError(com.dante.dispensalud.domain.ErrorCode.REMOTE, "Registro manual no disponible en esta fuente"))
}

interface DeviceRepository {
    fun observe(patientId: String): Flow<AppResult<DeviceStatus?>>
    suspend fun save(device: DeviceStatus): AppResult<Unit>
    suspend fun refresh(patientId: String): AppResult<Unit>
}

interface AlertRepository {
    fun observeAll(patientId: String? = null): Flow<AppResult<List<AppAlert>>>
    suspend fun create(alert: AppAlert): AppResult<Unit>
    suspend fun markRead(id: String): AppResult<Unit>
}

fun interface PrescriptionAssistantRepository {
    suspend fun extractFromImage(patientId: String, imageUri: String): AppResult<PrescriptionExtractionDraft>
}

object UnavailablePrescriptionAssistantRepository : PrescriptionAssistantRepository {
    override suspend fun extractFromImage(patientId: String, imageUri: String): AppResult<PrescriptionExtractionDraft> =
        AppResult.Failure(
            com.dante.dispensalud.domain.AppError(
                com.dante.dispensalud.domain.ErrorCode.REMOTE,
                "El servicio de extracción de recetas con IA aún no está disponible. Puedes completar el tratamiento manualmente.",
            ),
        )
}
