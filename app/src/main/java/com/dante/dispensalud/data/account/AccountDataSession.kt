package com.dante.dispensalud.data.account

import androidx.room.withTransaction
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.repository.*
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.repository.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Una sesión fija para un UID. Nunca cambia de base para atender una operación antigua. */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountDataSession internal constructor(
    val uid: String,
    private val database: AppDatabase,
    authSession: StateFlow<AuthSession>,
    patients: PatientRepository,
    treatments: TreatmentRepository,
    doses: DoseRepository,
    devices: DeviceRepository,
    alerts: AlertRepository,
    observerDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    val instanceId: String = UUID.randomUUID().toString()
    private val active = MutableStateFlow(true)
    private val operations = Mutex()
    private var closed = false
    private val scope = CoroutineScope(SupervisorJob() + observerDispatcher)
    private val auth = authSession

    init {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            auth.collect { if ((it as? AuthSession.Verified)?.user?.uid != uid) revoke() }
        }
    }

    val isActive: Boolean get() = active.value && (auth.value as? AuthSession.Verified)?.user?.uid == uid

    fun revoke() { active.value = false }

    suspend fun close() {
        revoke()
        scope.cancel()
        // Una escritura en curso debe terminar o revertirse antes de cerrar Room.
        withContext(NonCancellable + Dispatchers.IO) {
            operations.withLock {
                if (!closed) { closed = true; database.close() }
            }
        }
    }

    private fun ensureActive() {
        if (!isActive) {
            revoke()
            throw RepositoryException(accessError)
        }
    }

    private fun <T> observe(source: () -> Flow<AppResult<T>>): Flow<AppResult<T>> = active.flatMapLatest { allowed ->
        if (!allowed || !isActive) flowOf(AppResult.Failure(accessError))
        else source().map { if (isActive) it else AppResult.Failure(accessError) }
    }

    private suspend fun write(action: suspend () -> AppResult<Unit>): AppResult<Unit> = operations.withLock {
        repositoryResult {
            ensureActive()
            database.withTransaction {
                ensureActive()
                when (val result = action()) {
                    is AppResult.Failure -> throw RepositoryException(result.error)
                    is AppResult.Success -> Unit
                }
                // Si cambia la sesión durante la escritura, la transacción se revierte.
                ensureActive()
            }
        }
    }

    val patients: PatientRepository = object : PatientRepository {
        override fun observeAll() = observe { patients.observeAll() }
        override suspend fun create(patient: Patient) = write { patients.create(patient) }
        override suspend fun update(patient: Patient) = write { patients.update(patient) }
    }
    val treatments: TreatmentRepository = object : TreatmentRepository {
        override fun observeAll(patientId: String?) = observe { treatments.observeAll(patientId) }
        override suspend fun create(treatment: Treatment) = write { treatments.create(treatment) }
        override suspend fun update(treatment: Treatment) = write { treatments.update(treatment) }
    }
    val doses: DoseRepository = object : DoseRepository {
        override fun observeAll(filter: HistoryFilter) = observe { doses.observeAll(filter) }
        override suspend fun create(dose: DoseEvent) = write { doses.create(dose) }
        override suspend fun update(dose: DoseEvent) = write { doses.update(dose) }
    }
    val devices: DeviceRepository = object : DeviceRepository {
        override fun observe(patientId: String) = observe { devices.observe(patientId) }
        override suspend fun save(device: DeviceStatus) = write { devices.save(device) }
        override suspend fun refresh(patientId: String) = write { devices.refresh(patientId) }
    }
    val alerts: AlertRepository = object : AlertRepository {
        override fun observeAll(patientId: String?) = observe { alerts.observeAll(patientId) }
        override suspend fun create(alert: AppAlert) = write { alerts.create(alert) }
        override suspend fun markRead(id: String) = write { alerts.markRead(id) }
    }

    private companion object {
        val accessError = AppError(ErrorCode.ACCESS_DENIED, "La sesión ya no permite acceder a estos datos locales")
    }
}
