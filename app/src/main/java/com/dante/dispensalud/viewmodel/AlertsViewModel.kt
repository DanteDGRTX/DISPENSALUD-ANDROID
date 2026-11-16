package com.dante.dispensalud.viewmodel

import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.domain.model.AppAlert
import com.dante.dispensalud.domain.model.DataConventions
import com.dante.dispensalud.domain.repository.AlertRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AlertsViewModel @Inject constructor(private val alerts: AlertRepository) : EditingViewModel() {
    private val patient = MutableStateFlow<String?>(null)
    val uiState: StateFlow<UiState<List<AppAlert>>> = combine(patient, revision) { id, _ -> id }.flatMapLatest { id ->
        flow {
            id?.let(DataConventions::validateId)
            emitAll(alerts.observeAll(id))
        }.uiStates { it.isEmpty() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    fun selectPatient(patientId: String?) { patient.value = patientId }
    fun markRead(alertId: String) = perform {
        DataConventions.validateId(alertId)
        alerts.markRead(alertId)
    }
}
