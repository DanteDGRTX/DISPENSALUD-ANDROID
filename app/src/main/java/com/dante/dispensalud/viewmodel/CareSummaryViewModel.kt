package com.dante.dispensalud.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.repository.*
import java.time.Clock
import java.time.ZoneId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

sealed interface CareSummaryState {
    data object Idle : CareSummaryState
    data object Loading : CareSummaryState
    data object Waiting : CareSummaryState
    data object Insufficient : CareSummaryState
    data class Ready(val patientId: String, val value: CareSummary) : CareSummaryState
    data class Error(val error: AppError) : CareSummaryState
}

/** Account-scoped; caches die with the session. No inference is caused by recomposition. */
@OptIn(ExperimentalCoroutinesApi::class)
class CareSummaryViewModel(
    private val treatments: TreatmentRepository, private val doses: DoseRepository,
    private val alerts: AlertRepository, private val assistant: CareSummaryRepository,
    private val clock: Clock, private val zone: ZoneId,
) : ViewModel() {
    private val selected = MutableStateFlow<String?>(null)
    private val enabled = MutableStateFlow<String?>(null)
    private val revision = MutableStateFlow(0)
    private val cache = linkedMapOf<String,CareSummary>()
    private var lastAttempt: java.time.Instant? = null

    val state: StateFlow<CareSummaryState> = combine(selected,enabled,revision) { id,active,_ -> id?.takeIf { it == active } }
        .flatMapLatest { id ->
            if (id == null) flowOf(CareSummaryState.Idle) else observe(id).distinctUntilChanged().transformLatest { input ->
                if (input is AppResult.Failure) { emit(CareSummaryState.Error(input.error)); return@transformLatest }
                val snapshot = (input as AppResult.Success).data
                if (snapshot.due == 0 || snapshot.activeTreatments == 0) {
                    emit(CareSummaryState.Insufficient); return@transformLatest
                }
                val cached = cache[snapshot.fingerprint]
                if (cached != null && java.time.Duration.between(cached.generatedAt,clock.instant()).seconds in 0..299) {
                    emit(CareSummaryState.Ready(snapshot.patientId,cached)); return@transformLatest
                }
                val wait = lastAttempt?.let { java.time.Duration.between(clock.instant(),it.plusSeconds(60)).toMillis().coerceAtLeast(0) } ?: 0
                if (wait > 0) { emit(CareSummaryState.Waiting); delay(wait) }
                emit(CareSummaryState.Loading)
                lastAttempt = clock.instant()
                val result = assistant.summarize(snapshot)
                currentCoroutineContext().ensureActive()
                when (result) {
                    is AppResult.Failure -> emit(CareSummaryState.Error(result.error))
                    is AppResult.Success -> {
                        val value = result.data
                        if (value == null) emit(CareSummaryState.Insufficient)
                        else if (value.fingerprint != snapshot.fingerprint) emit(CareSummaryState.Error(AppError(ErrorCode.REMOTE,"El resumen corresponde a datos anteriores. Reintenta.")))
                        else {
                            cache[snapshot.fingerprint] = value
                            while (cache.size > 8) cache.remove(cache.keys.first())
                            emit(CareSummaryState.Ready(snapshot.patientId,value))
                        }
                    }
                }
            }.catch { error ->
                if (error is CancellationException) throw error
                emit(CareSummaryState.Error(AppError(ErrorCode.REMOTE,"No se pudo consultar el resumen. Puedes reintentar.")))
            }
        }.stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),CareSummaryState.Idle)

    private fun observe(id: String): Flow<AppResult<CareSnapshot>> = combine(
        treatments.observeAll(id),doses.observeAll(HistoryFilter(patientId=id)),alerts.observeAll(id),clock.ticks(),
    ) { tr,ds,al,now ->
        val error = listOf(tr,ds,al).filterIsInstance<AppResult.Failure>().firstOrNull()
        if (error != null) error else {
            val day = now.atZone(zone).toLocalDate()
            val due = (ds as AppResult.Success).data.filter { it.patientId == id && it.fechaHoraProgramada.atZone(zone).toLocalDate() == day && !it.fechaHoraProgramada.isAfter(now) }
            AppResult.Success(CareSnapshot(id,day,(tr as AppResult.Success).data.count { it.patientId == id && it.activo },
                due.size,due.count { it.estado in listOf(DoseStatus.TAKEN,DoseStatus.LATE) },
                due.count { it.estado == DoseStatus.MISSED },due.count { it.estado == DoseStatus.PENDING },
                (al as AppResult.Success).data.count { it.patientId == id && !it.leida }))
        }
    }
    fun selectPatient(id: String?) {
        if (selected.value != id) { enabled.value = null; selected.value = id }
    }
    fun generate() { enabled.value = selected.value; revision.value++ }
}
