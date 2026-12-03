package com.dante.dispensalud.domain.repository

import com.dante.dispensalud.domain.AppResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Estado reactivo de la ficha elegida por el familiar para mostrarse en el perfil Usuario.
 * Es una preferencia de presentación por UID, no una autorización del servidor.
 */
sealed interface ElderPatientSelectionState {
    data object Loading : ElderPatientSelectionState
    data class Ready(val patientId: String?) : ElderPatientSelectionState
}

interface ElderPatientRepository {
    fun observeSelection(): StateFlow<ElderPatientSelectionState>
    suspend fun selectPatient(patientId: String?): AppResult<Unit>
    suspend fun clearIfMatching(patientId: String): AppResult<Unit> = AppResult.Success(Unit)
    suspend fun sync(): AppResult<Unit> = AppResult.Success(Unit)
}

/** Implementación cerrada por defecto (sin selección) para modo demostración o pruebas sin selector. */
object NoOpElderPatientRepository : ElderPatientRepository {
    private val state = MutableStateFlow<ElderPatientSelectionState>(ElderPatientSelectionState.Ready(null))
    override fun observeSelection(): StateFlow<ElderPatientSelectionState> = state
    override suspend fun selectPatient(patientId: String?): AppResult<Unit> = AppResult.Success(Unit)
}
