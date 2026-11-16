package com.dante.dispensalud.domain.auth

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

interface ProfilePreferences {
    fun read(uid: String): PresentationProfile?
    fun save(uid: String, profile: PresentationProfile)
}

data class ProfileSelectionState(val uid: String? = null, val profile: PresentationProfile? = null)
