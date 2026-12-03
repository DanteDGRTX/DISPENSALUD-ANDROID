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
    private data class AlertScope(val patientId: String? = null, val requireExplicit: Boolean = false)

    private val scope = MutableStateFlow(AlertScope())
    val uiState: StateFlow<UiState<List<AppAlert>>> = combine(scope, revision) { req, _ -> req }.flatMapLatest { req ->
        if (req.requireExplicit && req.patientId == null) {
            flowOf<UiState<List<AppAlert>>>(UiState.Empty)
        } else {
            flow {
                req.patientId?.let(DataConventions::validateId)
                emitAll(alerts.observeAll(req.patientId))
            }.uiStates { it.isEmpty() }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    fun selectPatient(patientId: String?) { scope.value = AlertScope(patientId = patientId, requireExplicit = false) }
    fun selectStrictPatient(patientId: String?) { scope.value = AlertScope(patientId = patientId, requireExplicit = true) }
    fun markRead(alertId: String) = perform {
        DataConventions.validateId(alertId)
        alerts.markRead(alertId)
    }
}
