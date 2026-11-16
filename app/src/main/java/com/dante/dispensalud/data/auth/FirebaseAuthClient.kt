package com.dante.dispensalud.data.auth

import com.dante.dispensalud.domain.auth.AuthUser
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await

/** Adaptador del SDK, reemplazable únicamente en pruebas locales. */
interface AuthClient {
    val currentUser: AuthUser?
    fun observeAuthChanges(onChange: () -> Unit)
    suspend fun createAccount(email: String, password: String)
    suspend fun updateName(name: String)
    suspend fun signIn(email: String, password: String)
    suspend fun reloadAndRefreshToken()
    suspend fun sendVerification()
    suspend fun resetPassword(email: String)
    fun signOut()
}

@Singleton
class FirebaseAuthClient @Inject constructor(private val auth: FirebaseAuth) : AuthClient {
    override val currentUser: AuthUser?
        get() = auth.currentUser?.let { AuthUser(it.uid, it.displayName.orEmpty(), it.email.orEmpty(), it.isEmailVerified) }

    override fun observeAuthChanges(onChange: () -> Unit) {
        // El repositorio es singleton y conserva este listener durante la vida de la aplicación.
        auth.addAuthStateListener { onChange() }
    }

    override suspend fun createAccount(email: String, password: String) {
        auth.createUserWithEmailAndPassword(email, password).await()
    }

    override suspend fun updateName(name: String) {
        requireNotNull(auth.currentUser).updateProfile(
            UserProfileChangeRequest.Builder().setDisplayName(name).build(),
        ).await()
    }

    override suspend fun signIn(email: String, password: String) {
        auth.signInWithEmailAndPassword(email, password).await()
    }

    override suspend fun reloadAndRefreshToken() {
        val user = requireNotNull(auth.currentUser)
        user.reload().await()
        // Actualiza también email_verified del token después de abrir el enlace de correo.
        requireNotNull(auth.currentUser).getIdToken(true).await()
    }

    override suspend fun sendVerification() {
        requireNotNull(auth.currentUser).sendEmailVerification().await()
    }

    override suspend fun resetPassword(email: String) {
        auth.sendPasswordResetEmail(email).await()
    }

    override fun signOut() = auth.signOut()
}
