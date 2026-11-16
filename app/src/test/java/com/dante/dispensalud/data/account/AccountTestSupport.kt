package com.dante.dispensalud.data.account

import com.dante.dispensalud.domain.auth.*
import kotlinx.coroutines.flow.MutableStateFlow

/** Solo pruebas: no llama al SDK ni crea cuentas de Firebase. */
class LocalTestAuth : AuthRepository {
    override val session = MutableStateFlow<AuthSession>(AuthSession.SignedOut)
    fun verify(uid: String) { session.value = AuthSession.Verified(user(uid)) }
    fun user(uid: String) = AuthUser(uid, "Cuenta local de prueba", "local@example.test", true)
    override suspend fun register(name: String, email: String, password: String): AuthResult = error("Sin transporte de Firebase en esta prueba")
    override suspend fun signIn(email: String, password: String): AuthResult = error("Sin transporte de Firebase en esta prueba")
    override suspend fun resendVerification(): AuthResult = error("Sin transporte de Firebase en esta prueba")
    override suspend fun refreshSession() = AuthResult.Success()
    override suspend fun resetPassword(email: String): AuthResult = error("Sin transporte de Firebase en esta prueba")
    override suspend fun signOut(): AuthResult { session.value = AuthSession.SignedOut; return AuthResult.Success() }
}
