package com.dante.dispensalud.viewmodel

import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.repository.*
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val patients: PatientRepository,
    private val doses: DoseRepository,
    private val devices: DeviceRepository,
    private val alerts: AlertRepository,
    private val treatments: TreatmentRepository,
    private val clock: Clock,
    private val zone: ZoneId,
) : EditingViewModel() {
    private sealed interface SelectionMode {
        data class Caregiver(val patientId: String? = null) : SelectionMode
        data class ElderExplicit(val patientId: String?) : SelectionMode
    }

    private val selection = MutableStateFlow<SelectionMode>(SelectionMode.Caregiver(null))

    val uiState: StateFlow<UiState<DashboardData>> = combine(selection, revision) { mode, _ -> mode }
        .flatMapLatest { mode ->
            if (mode is SelectionMode.ElderExplicit && mode.patientId == null) {
                flowOf<UiState<DashboardData>>(UiState.Empty)
            } else {
                flow {
                    when (mode) {
                        is SelectionMode.Caregiver -> mode.patientId?.let(DataConventions::validateId)
                        is SelectionMode.ElderExplicit -> mode.patientId?.let(DataConventions::validateId)
                    }
                    // Room also invalidates joined sync metadata when a dose changes.
                    // An unchanged patient list must not rebuild the entire dashboard.
                    emitAll(patients.observeAll().distinctUntilChanged())
                }.flatMapLatest { result ->
                    when (result) {
                        is AppResult.Failure -> flowOf<UiState<DashboardData>>(UiState.Error(result.error))
                        is AppResult.Success -> when (mode) {
                            is SelectionMode.ElderExplicit -> {
                                val patient = result.data.find { it.id == mode.patientId }
                                if (patient == null) flowOf(UiState.Empty)
                                else observeDashboard(patient).uiStates { false }
                            }
                            is SelectionMode.Caregiver -> {
                                val selected = mode.patientId
                                val patient = if (selected != null) {
                                    result.data.find { it.id == selected }
                                } else {
                                    result.data.firstOrNull()
                                }
                                when {
                                    selected != null && patient == null -> flowOf(UiState.Error(AppError(ErrorCode.NOT_FOUND, "Paciente no encontrado")))
                                    patient == null -> flowOf(UiState.Empty)
                                    else -> observeDashboard(patient).uiStates { false }
                                }
                            }
                        }
                    }
                }.onStart { emit(UiState.Loading) }.handleUiErrors()
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    private fun observeDashboard(patient: Patient): Flow<AppResult<DashboardData>> = combine(
        doses.observeAll(HistoryFilter(patientId = patient.id)),
        devices.observe(patient.id), alerts.observeAll(patient.id),
        treatments.observeAll(patient.id), clock.ticks(),
    ) { doseResult, deviceResult, alertResult, treatmentResult, now ->
        val failure = listOf(doseResult, deviceResult, alertResult, treatmentResult)
            .filterIsInstance<AppResult.Failure>().firstOrNull()
        if (failure != null) return@combine failure
        val allDoses = (doseResult as AppResult.Success).data
        val active = (treatmentResult as AppResult.Success).data.filter { it.activo }.associateBy { it.id }
        val today = now.atZone(zone).toLocalDate()
        val next = allDoses.filter { dose ->
            val treatment = active[dose.treatmentId]
            val day = dose.fechaHoraProgramada.atZone(zone).toLocalDate()
            dose.estado == DoseStatus.PENDING && !dose.fechaHoraProgramada.isBefore(now) &&
                treatment != null && dose.fechaHoraProgramada.atZone(zone).toLocalTime() in treatment.horarios &&
                !day.isBefore(treatment.fechaInicio) &&
                (treatment.fechaFin == null || !day.isAfter(treatment.fechaFin))
        }.minWithOrNull(compareBy<DoseEvent> { it.fechaHoraProgramada }.thenBy { it.id })
        AppResult.Success(DashboardData(
            patient = patient, proximaDosis = next,
            dosisDelDia = allDoses.filter { it.fechaHoraProgramada.atZone(zone).toLocalDate() == today }
                .sortedWith(compareBy<DoseEvent> { it.fechaHoraProgramada }.thenBy { it.id }),
            dispositivo = (deviceResult as AppResult.Success).data,
            alertasRecientes = (alertResult as AppResult.Success).data.sortedByDescending { it.fecha }.take(5),
            dosisDebidasDelDia = allDoses.count { it.fechaHoraProgramada.atZone(zone).toLocalDate() == today && !it.fechaHoraProgramada.isAfter(now) },
        ))
    }

    fun selectPatient(patientId: String?) { selection.value = SelectionMode.Caregiver(patientId) }

    fun selectExplicitPatient(patientId: String?) { selection.value = SelectionMode.ElderExplicit(patientId) }

    fun syncDevice() = perform {
        val current = uiState.value
        require(current is UiState.Success) { "Seleccione un paciente antes de sincronizar" }
        devices.refresh(current.data.patient.id)
    }
}
