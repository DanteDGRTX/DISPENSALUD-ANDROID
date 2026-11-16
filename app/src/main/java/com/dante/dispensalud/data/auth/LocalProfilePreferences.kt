package com.dante.dispensalud.data.auth

import android.content.Context
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.auth.ProfilePreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Archivo propio de UI, separado de Firebase y Room. No contiene correo ni contraseña. */
@Singleton
class LocalProfilePreferences @Inject constructor(@param:ApplicationContext context: Context) : ProfilePreferences {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    override fun read(uid: String): PresentationProfile? {
        val key = key(uid)
        val raw = preferences.all[key] as? String
        val profile = PresentationProfile.fromStored(raw)
        if (profile != null && raw != profile.label) preferences.edit().putString(key, profile.label).apply()
        // Un desconocido permanece sin selección hasta que la persona elija.
        return profile
    }

    override fun save(uid: String, profile: PresentationProfile) {
        preferences.edit().putString(key(uid), profile.label).apply()
    }

    companion object {
        internal const val FILE_NAME = "com.dante.dispensalud.presentation_profiles"
        internal fun key(uid: String): String {
            require(uid.isNotBlank() && uid.length <= 128)
            return "profile_" + MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
    }
}
