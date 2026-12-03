package com.dante.dispensalud.data.auth

import android.content.Context
import androidx.core.content.edit
import com.dante.dispensalud.domain.model.DataConventions
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class ElderPatientLocalRecord(
    val patientId: String? = null,
    val dirty: Boolean = false,
)

interface ElderPatientLocalStore {
    fun read(uid: String): ElderPatientLocalRecord
    fun write(uid: String, patientId: String?, dirty: Boolean)
}

/** Almacenamiento durable en memoria para pruebas aisladas sin contexto Android. */
class InMemoryElderPatientLocalStore : ElderPatientLocalStore {
    private val map = ConcurrentHashMap<String, ElderPatientLocalRecord>()
    override fun read(uid: String): ElderPatientLocalRecord = map[uid] ?: ElderPatientLocalRecord()
    override fun write(uid: String, patientId: String?, dirty: Boolean) {
        map[uid] = ElderPatientLocalRecord(patientId, dirty)
    }
}

/**
 * Caché durable local por UID para la ficha elegida en el perfil Usuario.
 * Separada de Firebase, Room y presentation_profiles; no guarda correo ni credenciales.
 */
@Singleton
class LocalElderPatientStore @Inject constructor(
    @ApplicationContext context: Context,
) : ElderPatientLocalStore {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    @Synchronized
    override fun read(uid: String): ElderPatientLocalRecord {
        val rawId = preferences.all[patientKey(uid)] as? String
        val validId = rawId?.takeIf { candidate ->
            !candidate.startsWith("demo-", ignoreCase = true) &&
                runCatching { DataConventions.validateId(candidate); true }.getOrDefault(false)
        }
        val dirty = preferences.getBoolean(dirtyKey(uid), false)
        return ElderPatientLocalRecord(patientId = validId, dirty = dirty)
    }

    @Synchronized
    override fun write(uid: String, patientId: String?, dirty: Boolean) {
        if (patientId != null) {
            DataConventions.validateId(patientId)
            require(!patientId.startsWith("demo-", ignoreCase = true)) { "No se admite un identificador de demostración" }
        }
        preferences.edit {
            if (patientId == null) {
                remove(patientKey(uid))
            } else {
                putString(patientKey(uid), patientId)
            }
            putBoolean(dirtyKey(uid), dirty)
        }
    }

    companion object {
        internal const val FILE_NAME = "com.dante.dispensalud.elder_patient_settings"
        private fun hashUid(uid: String): String {
            require(uid.isNotBlank() && uid.length <= 128)
            return MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
        internal fun patientKey(uid: String): String = "elder_patient_${hashUid(uid)}"
        internal fun dirtyKey(uid: String): String = "elder_patient_dirty_${hashUid(uid)}"
    }
}
