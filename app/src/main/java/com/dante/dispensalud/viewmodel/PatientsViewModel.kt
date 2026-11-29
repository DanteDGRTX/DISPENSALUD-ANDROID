package com.dante.dispensalud.viewmodel

import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.domain.model.Patient
import com.dante.dispensalud.domain.repository.PatientRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PatientsViewModel @Inject constructor(private val patients: PatientRepository) : EditingViewModel() {
    val uiState: StateFlow<UiState<List<Patient>>> = revision.flatMapLatest {
        patients.observeAll().uiStates { it.isEmpty() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    fun addPatient(nombre: String, edad: Int, contactoEmergencia: String, foto: String? = null, notas: String = "") = perform {
        patients.create(Patient(nombre = nombre.trim(), edad = edad, contactoEmergencia = contactoEmergencia.trim(),
            foto = foto?.trim(), notas = notas.trim()))
    }
    fun createPatient(patient: Patient) = perform {
        patients.create(patient.copy(nombre = patient.nombre.trim(), contactoEmergencia = patient.contactoEmergencia.trim(),
            foto = patient.foto?.trim(), notas = patient.notas.trim()))
    }
    fun updatePatient(patient: Patient) = perform {
        patients.update(patient.copy(nombre=patient.nombre.trim(),contactoEmergencia=patient.contactoEmergencia.trim(),notas=patient.notas.trim()))
    }
}
