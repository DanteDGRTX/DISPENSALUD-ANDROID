package com.dante.dispensalud.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.domain.auth.AuthRepository
import com.dante.dispensalud.domain.auth.AuthResult
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.auth.ProfilePreferences
import com.dante.dispensalud.domain.auth.ProfileSelectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class AuthOperationState(val loading: Boolean = false, val error: String? = null, val message: String? = null)

@HiltViewModel
class AuthViewModel @Inject constructor(private val repository: AuthRepository, private val profiles: ProfilePreferences) : ViewModel() {
    val session = repository.session
    private val mutableOperation = MutableStateFlow(AuthOperationState())
    val operation = mutableOperation.asStateFlow()
    private var draftProfile: PresentationProfile? = null
    private val mutableProfile = MutableStateFlow(ProfileSelectionState())
    val profile = mutableProfile.asStateFlow()

    init {
        viewModelScope.launch {
            session.map(::profileUid).distinctUntilChanged().collectLatest { uid ->
                if (uid == null) {
                    mutableProfile.value = ProfileSelectionState()
                    if (session.value == AuthSession.SignedOut) draftProfile = null
                } else {
                    draftProfile?.let { profiles.save(uid, it) }
                    draftProfile = null
                    profiles.observe(uid).collect { mutableProfile.value = ProfileSelectionState(uid, it) }
                }
            }
        }
    }

    fun selectProfile(profile: PresentationProfile) {
        val uid = profileUid(session.value)
        if (uid == null) draftProfile = profile
        else {
            profiles.save(uid, profile)
            mutableProfile.value = ProfileSelectionState(uid, profile)
        }
    }

    private fun profileUid(value: AuthSession): String? = when (value) {
        is AuthSession.PendingVerification -> value.user.uid
        is AuthSession.Verified -> value.user.uid
        else -> null
    }

    fun register(name: String, email: String, password: String, confirmation: String) {
        val error = when {
            name.trim().isEmpty() || name.trim().length > 100 -> "Ingresa un nombre de entre 1 y 100 caracteres."
            !validEmail(email) -> "Ingresa un correo electrónico válido."
            password.length < 6 -> "La contraseña debe tener al menos 6 caracteres."
            password != confirmation -> "Las contraseñas no coinciden."
            else -> null
        }
        perform(error) { repository.register(name.trim(), email.trim(), password) }
    }

    fun signIn(email: String, password: String) {
        val error = when {
            !validEmail(email) -> "Ingresa un correo electrónico válido."
            password.isEmpty() -> "Ingresa tu contraseña."
            else -> null
        }
        perform(error) { repository.signIn(email.trim(), password) }
    }

    fun resetPassword(email: String) = perform(if (validEmail(email)) null else "Ingresa un correo electrónico válido.") {
        repository.resetPassword(email.trim())
    }
    fun resendVerification() = perform { repository.resendVerification() }
    fun refreshSession() = perform { repository.refreshSession() }
    fun signOut() = perform { repository.signOut() }

    fun clearMessage() {
        if (!mutableOperation.value.loading) mutableOperation.value = AuthOperationState()
    }

    private fun perform(validationError: String? = null, action: suspend () -> AuthResult) {
        if (mutableOperation.value.loading) return
        if (validationError != null) {
            mutableOperation.value = AuthOperationState(error = validationError)
            return
        }
        // Se establece antes de lanzar la coroutine para impedir dobles toques.
        mutableOperation.value = AuthOperationState(loading = true)
        viewModelScope.launch {
            try {
                mutableOperation.value = when (val result = action()) {
                    is AuthResult.Success -> AuthOperationState(message = result.message)
                    is AuthResult.Failure -> AuthOperationState(error = result.message)
                }
            } finally {
                if (mutableOperation.value.loading) mutableOperation.value = AuthOperationState()
            }
        }
    }
}

internal fun validEmail(email: String): Boolean {
    val value = email.trim()
    return value.length <= 254 && Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(value)
}
