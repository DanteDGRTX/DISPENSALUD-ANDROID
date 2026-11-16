package com.dante.dispensalud.data.auth

import android.content.Context
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.auth.ProfilePreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

/** Archivo propio de UI, separado de Firebase y Room. No contiene correo ni contraseña. */
@Singleton
class LocalProfilePreferences @Inject constructor(@param:ApplicationContext context: Context) : ProfilePreferences {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    @Synchronized override fun read(uid: String): PresentationProfile? {
        val key = key(uid)
        val raw = preferences.all[key] as? String
        val profile = PresentationProfile.fromStored(raw)
        if (profile != null && raw != profile.label) preferences.edit().putString(key, profile.label).apply()
        // Un desconocido permanece sin selección hasta que la persona elija.
        return profile
    }

    @Synchronized override fun save(uid: String, profile: PresentationProfile) {
        preferences.edit().putString(key(uid), profile.label).apply()
    }

    override fun observe(uid: String) = callbackFlow {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == key(uid)) trySend(read(uid))
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(read(uid))
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    @Synchronized override fun compareAndSet(uid: String, expected: PresentationProfile?, value: PresentationProfile): Boolean {
        if (read(uid) != expected) return false
        save(uid, value)
        return true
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
