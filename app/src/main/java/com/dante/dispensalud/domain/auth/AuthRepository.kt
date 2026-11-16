package com.dante.dispensalud.domain.auth

import kotlinx.coroutines.flow.StateFlow

data class AuthUser(val uid: String, val name: String, val email: String, val emailVerified: Boolean)

sealed interface AuthSession {
    data object Restoring : AuthSession
    data object SignedOut : AuthSession
    data class PendingVerification(val user: AuthUser) : AuthSession
    data class Verified(val user: AuthUser) : AuthSession
    data class Unavailable(val message: String) : AuthSession
}

sealed interface AuthResult {
    data class Success(val message: String? = null) : AuthResult
    data class Failure(val message: String) : AuthResult
}

/** Solo identidad. No concede roles, consulta pacientes ni depende de Firestore. */
interface AuthRepository {
    val session: StateFlow<AuthSession>
    suspend fun register(name: String, email: String, password: String): AuthResult
    suspend fun signIn(email: String, password: String): AuthResult
    suspend fun resendVerification(): AuthResult
    suspend fun refreshSession(): AuthResult
    suspend fun resetPassword(email: String): AuthResult
    suspend fun signOut(): AuthResult
}
