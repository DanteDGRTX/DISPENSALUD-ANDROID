package com.dante.dispensalud.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data object Empty : UiState<Nothing>
    data class Error(val error: AppError) : UiState<Nothing>
}

internal fun <T> Flow<AppResult<T>>.uiStates(isEmpty: (T) -> Boolean): Flow<UiState<T>> =
    map<AppResult<T>, UiState<T>> { result ->
        when (result) {
            is AppResult.Success -> if (isEmpty(result.data)) UiState.Empty else UiState.Success(result.data)
            is AppResult.Failure -> UiState.Error(result.error)
        }
    }.onStart { emit(UiState.Loading) }.handleUiErrors()

internal fun <T> Flow<UiState<T>>.handleUiErrors(): Flow<UiState<T>> = catch { error ->
        if (error is CancellationException) throw error
        if (error !is Exception) throw error
        emit(UiState.Error(error.uiError()))
}

private fun Exception.uiError() = if (this is IllegalArgumentException) {
    AppError(ErrorCode.VALIDATION, message ?: "Datos inválidos")
} else AppError(ErrorCode.UNKNOWN, "No se pudo completar la operación")

internal fun Clock.ticks() = flow {
    while (true) {
        emit(instant())
        delay(30_000)
    }
}

abstract class ReadViewModel : ViewModel() {
    protected val revision = MutableStateFlow(0L)
    fun retry() { revision.value += 1 }
}

abstract class EditingViewModel : ReadViewModel() {
    private val _operationState = MutableStateFlow<UiState<Unit>>(UiState.Empty)
    val operationState: StateFlow<UiState<Unit>> = _operationState.asStateFlow()
    private var operationJob: Job? = null

    protected fun perform(operation: suspend () -> AppResult<Unit>) {
        if (operationJob?.isActive == true) return
        _operationState.value = UiState.Loading
        operationJob = viewModelScope.launch {
            _operationState.value = try {
                when (val result = operation()) {
                    is AppResult.Success -> UiState.Success(Unit)
                    is AppResult.Failure -> UiState.Error(result.error)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                UiState.Error(error.uiError())
            }
        }
    }
}
