package com.dante.dispensalud.domain.auth

import androidx.compose.runtime.compositionLocalOf

/** Preferencia de presentación, sin efecto sobre permisos ni propiedad de los datos. */
enum class PresentationProfile(val label: String) {
    USUARIO("Usuario"), CUIDADOR("Cuidador");

    companion object {
        fun fromStored(value: String?): PresentationProfile? = when (value?.trim()?.lowercase()) {
            "usuario" -> USUARIO
            "cuidador", "familiar", "enfermera" -> CUIDADOR
            else -> null
        }
    }
}

val LocalPresentationProfile = compositionLocalOf { PresentationProfile.CUIDADOR }

interface ProfilePreferences {
    fun read(uid: String): PresentationProfile?
    fun save(uid: String, profile: PresentationProfile)
    fun observe(uid: String): kotlinx.coroutines.flow.Flow<PresentationProfile?> = kotlinx.coroutines.flow.flowOf(read(uid))
    fun compareAndSet(uid: String, expected: PresentationProfile?, value: PresentationProfile): Boolean = synchronized(this) {
        if (read(uid) != expected) false else { save(uid, value); true }
    }
}

data class ProfileSelectionState(val uid: String? = null, val profile: PresentationProfile? = null)
