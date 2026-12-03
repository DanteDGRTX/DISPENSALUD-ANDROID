package com.dante.dispensalud.data.account

import android.content.Context
import androidx.room.Room
import com.dante.dispensalud.data.auth.ElderPatientLocalStore
import com.dante.dispensalud.data.auth.LocalElderPatientStore
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.remote.RemoteDataSource
import com.dante.dispensalud.data.repository.*
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.auth.AuthRepository
import com.dante.dispensalud.domain.auth.AuthSession
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import java.time.ZoneId
import java.time.Clock
import com.dante.dispensalud.domain.model.DoseGenerationPolicy
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccountDataSessionFactory @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    private val zone: ZoneId,
    private val syncFactory: com.dante.dispensalud.data.sync.AccountSyncFactory?,
    private val clock: Clock,
    private val dosePolicy: DoseGenerationPolicy?,
    private val prescriptionAssistant: com.dante.dispensalud.domain.repository.PrescriptionAssistantRepository,
    private val careSummary: com.dante.dispensalud.domain.model.CareSummaryRepository = com.dante.dispensalud.domain.model.UnavailableCareSummaryRepository,
    private val elderPatientStore: ElderPatientLocalStore = LocalElderPatientStore(context),
) {
    /** Constructor compatible para pruebas de persistencia sin transporte. Hilt usa el primario. */
    constructor(
        context: Context,
        auth: AuthRepository,
        zone: ZoneId,
        syncFactory: com.dante.dispensalud.data.sync.AccountSyncFactory?,
        clock: Clock,
        dosePolicy: DoseGenerationPolicy?,
    ) : this(
        context,
        auth,
        zone,
        syncFactory,
        clock,
        dosePolicy,
        com.dante.dispensalud.domain.repository.UnavailablePrescriptionAssistantRepository,
        com.dante.dispensalud.domain.model.UnavailableCareSummaryRepository,
        LocalElderPatientStore(context),
    )
    constructor(context: Context, auth: AuthRepository, zone: ZoneId) : this(context, auth, zone, null, Clock.systemUTC(), null)
    /** Llamar desde IO. Se abre y valida el esquema antes de exponer la cuenta en la UI. */
    fun open(uid: String): AccountDataSession {
        check((auth.session.value as? AuthSession.Verified)?.user?.uid == uid) { "La cuenta no está verificada" }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, accountDatabaseName(uid))
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4).build()
        try {
            db.openHelper.writableDatabase
            check((auth.session.value as? AuthSession.Verified)?.user?.uid == uid) { "La sesión cambió" }
            // Nunca se ejecuta DemoDataSeeder sobre una base de cuenta.
            val unavailableRemote = RemoteDataSource {
                AppResult.Failure(AppError(ErrorCode.REMOTE, "La integración del dispensador aún no está disponible"))
            }
            return AccountDataSession(uid, db, auth.session,
                RoomPatientRepository(db), RoomTreatmentRepository(db), RoomDoseRepository(db, zone, clock),
                RoomDeviceRepository(db, unavailableRemote), RoomAlertRepository(db), syncFactory = syncFactory,
                clock = clock, zone = zone, dosePolicy = dosePolicy, prescriptionAssistant = prescriptionAssistant,
                careSummary = careSummary, elderPatientStore = elderPatientStore)
        } catch (error: Exception) {
            db.close()
            throw error
        }
    }
}

/** El UID no es una ruta. El nombre es determinista, acotado y no contiene el correo. */
internal fun accountDatabaseName(uid: String): String {
    require(uid.isNotBlank() && uid.length <= 128) { "UID inválido" }
    val digest = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8))
    val hash = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    return "account-$hash.db"
}
