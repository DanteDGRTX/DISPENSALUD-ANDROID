package com.dante.dispensalud.domain

enum class ErrorCode { VALIDATION, NOT_FOUND, CONFLICT, STORAGE, REMOTE, ACCESS_DENIED, UNKNOWN }

data class AppError(val code: ErrorCode, val message: String)

sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Failure(val error: AppError) : AppResult<Nothing>
}
