package com.dante.dispensalud.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.viewmodel.UiState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

/** Renderiza las cuatro variantes de UiState con componentes comunes. */
@Composable
fun <T> UiStateContent(
    state: UiState<T>,
    onRetry: () -> Unit,
    empty: @Composable () -> Unit,
    loading: @Composable () -> Unit = { LoadingState() },
    content: @Composable (T) -> Unit,
) {
    when (state) {
        UiState.Loading -> loading()
        UiState.Empty -> empty()
        is UiState.Error -> ErrorState(state.error, onRetry)
        is UiState.Success -> content(state.data)
    }
}

/**
 * Se activa desde el envío del formulario. Recoge el resultado directamente del Flow:
 * una escritura rápida puede terminar antes de que Compose llegue a dibujar Loading.
 * El destino de formulario tiene su propio ViewModel y submitted se guarda con rememberSaveable.
 */
@Composable
fun OperationEffect(
    state: StateFlow<UiState<Unit>>,
    submitted: Boolean,
    onSuccess: () -> Unit,
    onError: (AppError) -> Unit = {},
) {
    val currentSuccess by rememberUpdatedState(onSuccess)
    val currentError by rememberUpdatedState(onError)
    LaunchedEffect(submitted, state) {
        if (submitted) when (val result = state.first { it !is UiState.Loading }) {
            is UiState.Success -> currentSuccess()
            is UiState.Error -> currentError(result.error)
            UiState.Empty -> currentError(AppError(ErrorCode.UNKNOWN, "La operación se interrumpió. Revisa la lista antes de volver a guardar."))
            UiState.Loading -> Unit
        }
    }
}

val UiState<Unit>.isRunning: Boolean get() = this is UiState.Loading
