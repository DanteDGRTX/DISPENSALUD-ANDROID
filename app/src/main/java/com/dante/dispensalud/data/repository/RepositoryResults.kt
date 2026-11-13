package com.dante.dispensalud.data.repository

import android.database.sqlite.SQLiteConstraintException
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

internal class RepositoryException(val error: AppError) : Exception(error.message)

internal fun missing(): Nothing = throw RepositoryException(AppError(ErrorCode.NOT_FOUND, "No se encontró el registro"))

internal fun Exception.asAppError(): AppError = when (this) {
    is RepositoryException -> error
    is IllegalArgumentException -> AppError(ErrorCode.VALIDATION, message ?: "Datos inválidos")
    is SQLiteConstraintException -> AppError(ErrorCode.CONFLICT, "Registro duplicado o relación inválida")
    else -> AppError(ErrorCode.STORAGE, "No se pudo acceder a los datos locales")
}

internal suspend fun <T> repositoryResult(block: suspend () -> T): AppResult<T> = try {
    AppResult.Success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    AppResult.Failure(error.asAppError())
}

internal fun <T> Flow<T>.asResult(): Flow<AppResult<T>> =
    map<T, AppResult<T>> { AppResult.Success(it) }.catch { error ->
        if (error is CancellationException) throw error
        if (error !is Exception) throw error
        emit(AppResult.Failure(error.asAppError()))
    }
