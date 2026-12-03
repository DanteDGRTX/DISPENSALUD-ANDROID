package com.dante.dispensalud.viewmodel

import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.model.DataConventions
import com.dante.dispensalud.domain.model.Patient
import com.dante.dispensalud.domain.repository.ElderPatientRepository
import com.dante.dispensalud.domain.repository.ElderPatientSelectionState
import com.dante.dispensalud.domain.repository.NoOpElderPatientRepository
import com.dante.dispensalud.domain.repository.PatientRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PatientsViewModel @Inject constructor(
    private val patients: PatientRepository,
    private val elderPatient: ElderPatientRepository,
) : EditingViewModel() {
    constructor(patients: PatientRepository) : this(patients, NoOpElderPatientRepository)

    val uiState: StateFlow<UiState<List<Patient>>> = revision.flatMapLatest {
        patients.observeAll().uiStates { it.isEmpty() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    val elderSelection: StateFlow<ElderPatientSelectionState> = elderPatient.observeSelection()

    val elderScope: StateFlow<ElderPatientScope> = combine(uiState, elderSelection, ::resolveElderPatientScope)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ElderPatientScope.Loading)

    private val mutableElderAction = MutableStateFlow<UiState<Unit>>(UiState.Empty)
    val elderActionState: StateFlow<UiState<Unit>> = mutableElderAction.asStateFlow()

    private val mutableDeleteState = MutableStateFlow<UiState<Unit>>(UiState.Empty)
    val deleteState: StateFlow<UiState<Unit>> = mutableDeleteState.asStateFlow()

    fun addPatient(nombre: String, edad: Int, contactoEmergencia: String, foto: String? = null, notas: String = "") = perform {
        patients.create(Patient(nombre = nombre.trim(), edad = edad, contactoEmergencia = contactoEmergencia.trim(),
            foto = foto?.trim(), notas = notas.trim()))
    }
    fun createPatient(patient: Patient) = perform {
        patients.create(patient.copy(nombre = patient.nombre.trim(), contactoEmergencia = patient.contactoEmergencia.trim(),
            foto = patient.foto?.trim(), notas = patient.notas.trim()))
    }
    fun updatePatient(patient: Patient) = perform {
        patients.update(patient.copy(nombre = patient.nombre.trim(), contactoEmergencia = patient.contactoEmergencia.trim(), notas = patient.notas.trim()))
    }

    fun selectForElderUser(patientId: String) {
        if (mutableElderAction.value == UiState.Loading) return
        mutableElderAction.value = UiState.Loading
        viewModelScope.launch {
            mutableElderAction.value = try {
                DataConventions.validateId(patientId)
                when (val result = elderPatient.selectPatient(patientId)) {
                    is AppResult.Success -> UiState.Success(Unit)
                    is AppResult.Failure -> UiState.Error(result.error)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IllegalArgumentException) {
                UiState.Error(AppError(ErrorCode.VALIDATION, error.message ?: "Identificador inválido"))
            } catch (_: Exception) {
                UiState.Error(AppError(ErrorCode.STORAGE, "No se pudo guardar la ficha para el perfil Usuario"))
            }
        }
    }

    fun clearElderSelection() {
        if (mutableElderAction.value == UiState.Loading) return
        mutableElderAction.value = UiState.Loading
        viewModelScope.launch {
            mutableElderAction.value = try {
                when (val result = elderPatient.selectPatient(null)) {
                    is AppResult.Success -> UiState.Success(Unit)
                    is AppResult.Failure -> UiState.Error(result.error)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                UiState.Error(AppError(ErrorCode.STORAGE, "No se pudo quitar la selección del perfil Usuario"))
            }
        }
    }

    fun clearStaleElderSelectionIfNeeded() {
        val chosen = (elderSelection.value as? ElderPatientSelectionState.Ready)?.patientId ?: return
        val shouldClear = when (val current = uiState.value) {
            UiState.Empty -> true
            is UiState.Success -> current.data.none { it.id == chosen }
            else -> false
        }
        if (shouldClear) {
            viewModelScope.launch { elderPatient.clearIfMatching(chosen) }
        }
    }

    fun clearElderActionState() {
        if (mutableElderAction.value != UiState.Loading) mutableElderAction.value = UiState.Empty
    }

    fun deletePatient(patientId: String) {
        if (mutableDeleteState.value == UiState.Loading) return
        mutableDeleteState.value = UiState.Loading
        viewModelScope.launch {
            mutableDeleteState.value = try {
                DataConventions.validateId(patientId)
                when (val result = patients.delete(patientId)) {
                    is AppResult.Success -> UiState.Success(Unit)
                    is AppResult.Failure -> UiState.Error(result.error)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IllegalArgumentException) {
                UiState.Error(AppError(ErrorCode.VALIDATION, error.message ?: "Identificador inválido"))
            } catch (_: Exception) {
                UiState.Error(AppError(ErrorCode.STORAGE, "No se pudo dar de baja al paciente"))
            }
        }
    }

    fun resetDeleteState() {
        if (mutableDeleteState.value != UiState.Loading) mutableDeleteState.value = UiState.Empty
    }
}
