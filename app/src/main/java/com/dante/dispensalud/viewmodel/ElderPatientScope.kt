package com.dante.dispensalud.viewmodel

import androidx.compose.runtime.compositionLocalOf
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.model.Patient
import com.dante.dispensalud.domain.repository.ElderPatientSelectionState

/**
 * Resolución reactiva y cerrada de la ficha visible en el perfil Usuario.
 * Depende exclusivamente de la ficha elegida por el familiar desde Cuidador
 * (`users/{uid}/settings/elderPatient` + caché local por UID) y de que esa ficha siga activa.
 * Nunca elige arbitrariamente la primera ficha ni expone datos ajenos mientras carga o falta selección.
 */
sealed interface ElderPatientScope {
    data object Loading : ElderPatientScope
    data object NoPatients : ElderPatientScope
    data object Unselected : ElderPatientScope
    data class Selected(val patient: Patient) : ElderPatientScope
    data class Error(val error: AppError) : ElderPatientScope

    val activePatientId: String? get() = (this as? Selected)?.patient?.id
}

fun resolveElderPatientScope(
    patientsState: UiState<List<Patient>>,
    selectionState: ElderPatientSelectionState,
): ElderPatientScope {
    if (selectionState is ElderPatientSelectionState.Loading) return ElderPatientScope.Loading
    val chosenId = (selectionState as ElderPatientSelectionState.Ready).patientId
    return when (patientsState) {
        UiState.Loading -> ElderPatientScope.Loading
        is UiState.Error -> ElderPatientScope.Error(patientsState.error)
        UiState.Empty -> ElderPatientScope.NoPatients
        is UiState.Success -> {
            if (patientsState.data.isEmpty()) {
                ElderPatientScope.NoPatients
            } else if (chosenId.isNullOrBlank()) {
                ElderPatientScope.Unselected
            } else {
                patientsState.data.find { it.id == chosenId }
                    ?.let { ElderPatientScope.Selected(it) }
                    ?: ElderPatientScope.Unselected
            }
        }
    }
}

/**
 * Scope reactivo provisto por PatientWorkspace para el perfil Usuario.
 * Null únicamente cuando una pantalla se renderiza de forma aislada fuera del workspace.
 */
val LocalElderPatientScope = compositionLocalOf<ElderPatientScope?> { null }
