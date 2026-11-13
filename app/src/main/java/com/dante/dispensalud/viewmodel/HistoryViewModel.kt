package com.dante.dispensalud.viewmodel

import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.repository.DoseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val doses: DoseRepository,
    private val clock: Clock,
) : ReadViewModel() {
    // Los valores sin validar se procesan dentro del Flow para devolver UiState.Error.
    private data class Selection(val patientId: String?, val desde: LocalDate?, val hasta: LocalDate?, val estado: DoseStatus?)
    private val selection = MutableStateFlow(Selection(null, null, null, null))

    val uiState: StateFlow<UiState<HistoryData>> = combine(selection, revision) { value, _ -> value }
        .flatMapLatest { selected ->
            flow {
                val filter = HistoryFilter(selected.patientId, selected.desde, selected.hasta)
                emitAll(combine(doses.observeAll(filter), clock.ticks()) { result, now ->
                    when (result) {
                        is AppResult.Failure -> result
                        is AppResult.Success -> {
                            val due = result.data.filter { !it.fechaHoraProgramada.isAfter(now) }
                            val visible = result.data.filter { selected.estado == null || it.estado == selected.estado }
                                .sortedWith(compareByDescending<DoseEvent> { it.fechaHoraProgramada }.thenBy { it.id })
                            AppResult.Success(HistoryData(visible, Adherence(
                                dosisVencidas = due.size,
                                dosisTomadas = due.count { it.estado == DoseStatus.TAKEN || it.estado == DoseStatus.LATE },
                                omitidas = due.count { it.estado == DoseStatus.MISSED },
                                pendientesVencidas = due.count { it.estado == DoseStatus.PENDING },
                            )))
                        }
                    }
                })
            }.uiStates { it.dosis.isEmpty() }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    fun setFilters(patientId: String? = null, desde: LocalDate? = null, hasta: LocalDate? = null, estado: DoseStatus? = null) {
        selection.value = Selection(patientId, desde, hasta, estado)
    }

    fun clearFilters() = setFilters()
}
