package com.dante.dispensalud.data.auth

import com.dante.dispensalud.di.AuthScope
import com.dante.dispensalud.domain.auth.AuthRepository
import com.dante.dispensalud.domain.auth.AuthResult
import com.dante.dispensalud.domain.auth.AuthSession
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

@Singleton
class FirebaseAuthRepository @Inject constructor(
    private val client: AuthClient,
    @param:AuthScope private val scope: CoroutineScope,
) : AuthRepository {
    private val mutableSession = MutableStateFlow<AuthSession>(AuthSession.Restoring)
    override val session = mutableSession.asStateFlow()
    private val mutex = Mutex()
    private var observedUid: String? = null

    init {
        client.observeAuthChanges {
            val uid = client.currentUser?.uid
            if (uid == null) {
                observedUid = null
                mutableSession.value = AuthSession.SignedOut
            } else if (uid != observedUid) {
                observedUid = uid
                mutableSession.value = AuthSession.Restoring
                scope.launch { refreshSession() }
            }
        }
    }

    override suspend fun register(name: String, email: String, password: String): AuthResult = mutex.withLock {
        var created = false
        val result = execute {
            client.createAccount(email, password)
            created = true
            publishCurrentUser()
            client.updateName(name)
            publishCurrentUser()
            client.sendVerification()
            AuthResult.Success("Te enviamos un correo de verificación. Revisa también la carpeta de spam.")
        }
        if (created && result is AuthResult.Failure) {
            AuthResult.Failure("La cuenta se creó. ${result.message} Puedes reenviar la verificación desde esta pantalla.")
        } else result
    }

    override suspend fun signIn(email: String, password: String): AuthResult = mutex.withLock {
        val result = execute {
            client.signIn(email, password)
            refreshCurrentUser()
            AuthResult.Success()
        }
        if (result is AuthResult.Failure && client.currentUser != null && mutableSession.value == AuthSession.Restoring) {
            mutableSession.value = AuthSession.Unavailable(result.message)
        }
        result
    }

    override suspend fun resendVerification(): AuthResult = mutex.withLock {
        execute {
            if (client.currentUser == null) return@execute AuthResult.Failure("Inicia sesión para verificar tu correo.")
            refreshCurrentUser()
            if (client.currentUser?.emailVerified == true) {
                AuthResult.Success("Tu correo ya está verificado.")
            } else {
                client.sendVerification()
                AuthResult.Success("Correo de verificación enviado. Revisa también la carpeta de spam.")
            }
        }
    }

    override suspend fun refreshSession(): AuthResult = mutex.withLock {
        val result = execute {
            if (client.currentUser == null) {
                mutableSession.value = AuthSession.SignedOut
                return@execute AuthResult.Success()
            }
            refreshCurrentUser()
            AuthResult.Success(if (client.currentUser?.emailVerified == false) "El correo aún está pendiente de verificación." else null)
        }
        if (result is AuthResult.Failure && client.currentUser != null && mutableSession.value !is AuthSession.PendingVerification) {
            // No habilitar una sesión verificada solo por el valor almacenado en el dispositivo.
            mutableSession.value = AuthSession.Unavailable(result.message)
        }
        result
    }

    override suspend fun resetPassword(email: String): AuthResult = mutex.withLock {
        val result = execute {
            client.resetPassword(email)
            AuthResult.Success(RESET_MESSAGE)
        }
        // Respuesta neutra incluso en proyectos sin protección de enumeración de correos.
        if (result is AuthResult.Failure && lastErrorCode == "ERROR_USER_NOT_FOUND") AuthResult.Success(RESET_MESSAGE) else result
    }

    override suspend fun signOut(): AuthResult = mutex.withLock {
        client.signOut()
        mutableSession.value = AuthSession.SignedOut
        AuthResult.Success()
    }

    private suspend fun refreshCurrentUser() {
        try {
            client.reloadAndRefreshToken()
            publishCurrentUser()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (client.currentUser == null) {
                mutableSession.value = AuthSession.SignedOut
            } else if (mutableSession.value !is AuthSession.PendingVerification) {
                mutableSession.value = AuthSession.Unavailable(authErrorMessage(error))
            }
            throw error
        }
    }

    private fun publishCurrentUser() {
        val user = client.currentUser
        mutableSession.value = when {
            user == null -> AuthSession.SignedOut
            user.emailVerified -> AuthSession.Verified(user)
            else -> AuthSession.PendingVerification(user)
        }
    }

    private var lastErrorCode: String? = null

    private suspend fun execute(block: suspend () -> AuthResult): AuthResult {
        lastErrorCode = null
        return try {
            withTimeout(25_000) { block() }
        } catch (_: TimeoutCancellationException) {
            AuthResult.Failure("La conexión tardó demasiado. Comprueba tu conexión a Internet y vuelve a intentarlo.")
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            lastErrorCode = (error as? FirebaseAuthException)?.errorCode
            if (lastErrorCode in setOf("ERROR_USER_DISABLED", "ERROR_USER_NOT_FOUND", "ERROR_USER_TOKEN_EXPIRED", "ERROR_INVALID_USER_TOKEN") && client.currentUser != null) {
                client.signOut()
                mutableSession.value = AuthSession.SignedOut
            }
            AuthResult.Failure(authErrorMessage(error))
        }
    }

    private companion object {
        const val RESET_MESSAGE = "Si existe una cuenta con ese correo, recibirás un enlace para restablecer tu contraseña. Revisa también spam."
    }
}

/** Mensajes controlados: nunca mostrar ni registrar el mensaje bruto de una excepción. */
internal fun authErrorMessage(error: Exception): String = when {
    error is FirebaseNetworkException -> "No se pudo conectar. Comprueba tu conexión a Internet y vuelve a intentarlo."
    error is FirebaseTooManyRequestsException -> "Demasiados intentos. Espera unos minutos antes de volver a intentarlo."
    error is FirebaseAuthException -> when (error.errorCode) {
        "ERROR_INVALID_EMAIL" -> "Ingresa un correo electrónico válido."
        "ERROR_EMAIL_ALREADY_IN_USE" -> "No se pudo crear la cuenta con ese correo. Intenta iniciar sesión o recuperar tu contraseña."
        "ERROR_WEAK_PASSWORD", "ERROR_PASSWORD_DOES_NOT_MEET_REQUIREMENTS" -> "La contraseña no cumple la política de Firebase. Usa al menos 6 caracteres y los requisitos configurados en el proyecto."
        "ERROR_WRONG_PASSWORD", "ERROR_USER_NOT_FOUND", "ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS" -> "No se pudo iniciar sesión. Revisa el correo y la contraseña."
        "ERROR_USER_DISABLED", "ERROR_USER_TOKEN_EXPIRED", "ERROR_INVALID_USER_TOKEN" -> "La sesión ya no está disponible. Vuelve a iniciar sesión."
        "ERROR_OPERATION_NOT_ALLOWED", "ERROR_APP_NOT_AUTHORIZED", "ERROR_INVALID_API_KEY", "ERROR_API_NOT_AVAILABLE" -> "El acceso no está disponible. Revisa la configuración de Firebase del proyecto."
        else -> "No se pudo completar la solicitud. Inténtalo de nuevo."
    }
    else -> "No se pudo completar la solicitud. Inténtalo de nuevo."
}
