package com.dante.dispensalud.viewmodel

import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.domain.model.DataConventions
import com.dante.dispensalud.domain.model.Treatment
import com.dante.dispensalud.domain.repository.TreatmentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TreatmentViewModel @Inject constructor(private val treatments: TreatmentRepository) : EditingViewModel() {
    private val patient = MutableStateFlow<String?>(null)
    val uiState: StateFlow<UiState<List<Treatment>>> = combine(patient, revision) { id, _ -> id }.flatMapLatest { id ->
        flow {
            id?.let(DataConventions::validateId)
            emitAll(treatments.observeAll(id))
        }.uiStates { it.isEmpty() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    fun selectPatient(patientId: String?) { patient.value = patientId }

    fun createTreatment(patientId: String, medicamento: String, dosis: String, horarios: List<LocalTime>,
        compartimento: Int, fechaInicio: LocalDate, fechaFin: LocalDate? = null, activo: Boolean = true) = perform {
        treatments.create(Treatment(patientId = patientId, medicamento = medicamento.trim(), dosis = dosis.trim(),
            horarios = horarios.toList(), compartimento = compartimento, fechaInicio = fechaInicio, fechaFin = fechaFin, activo = activo))
    }

    fun updateTreatment(treatment: Treatment) = perform { treatments.update(treatment.copy(horarios = treatment.horarios.toList())) }
}
