package com.dante.dispensalud.data.account

import androidx.room.withTransaction
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.repository.*
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.repository.*
import java.util.UUID
import java.time.Clock
import java.time.ZoneId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.dante.dispensalud.data.sync.*
import com.dante.dispensalud.domain.sync.*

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
    syncFactory: AccountSyncFactory? = null,
    clock: Clock = Clock.systemUTC(),
    zone: ZoneId = DataConventions.zone,
    dosePolicy: DoseGenerationPolicy? = null,
    prescriptionAssistant: PrescriptionAssistantRepository = UnavailablePrescriptionAssistantRepository,
    careSummary: CareSummaryRepository = UnavailableCareSummaryRepository,
) {
    val instanceId: String = UUID.randomUUID().toString()
    private val active = MutableStateFlow(true)
    private val operations = Mutex()
    private var closed = false
    private val scope = CoroutineScope(SupervisorJob() + observerDispatcher)
    private val auth = authSession
    private val journal = SyncJournal(database, uid, syncFactory?.profiles,clock,zone,dosePolicy)
    private val syncController = syncFactory?.create(uid, journal) { isActive }
    val sync: AccountSync? get() = syncController

    init {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            auth.collect { if ((it as? AuthSession.Verified)?.user?.uid != uid) revoke() }
        }
    }

    val isActive: Boolean get() = active.value && (auth.value as? AuthSession.Verified)?.user?.uid == uid

    fun revoke() { active.value = false; syncController?.stop() }

    suspend fun close() {
        revoke()
        scope.cancel()
        // Una escritura en curso debe terminar o revertirse antes de cerrar Room.
        withContext(NonCancellable + Dispatchers.IO) {
            syncController?.awaitStopped()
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

    private suspend fun write(kind: SyncCollection? = null, id: String? = null, action: suspend () -> AppResult<Unit>): AppResult<Unit> = operations.withLock {
        repositoryResult {
            ensureActive()
            database.withTransaction {
                ensureActive()
                when (val result = action()) {
                    is AppResult.Failure -> throw RepositoryException(result.error)
                    is AppResult.Success -> Unit
                }
                if (kind != null) journal.enqueue(kind, requireNotNull(id))
                if (kind == SyncCollection.TREATMENTS) journal.reconcileDoses()
                // Si cambia la sesión durante la escritura, la transacción se revierte.
                ensureActive()
            }
            syncController?.requestSync()
            Unit
        }
    }

    val patients: PatientRepository = object : PatientRepository {
        override fun observeAll() = observe { patients.observeAll() }
        override suspend fun create(patient: Patient) = write(SyncCollection.PATIENTS, patient.id) { patients.create(patient) }
        override suspend fun update(patient: Patient) = write(SyncCollection.PATIENTS, patient.id) { patients.update(patient) }
    }
    val treatments: TreatmentRepository = object : TreatmentRepository {
        override fun observeAll(patientId: String?) = observe { treatments.observeAll(patientId) }
        override suspend fun create(treatment: Treatment) = write(SyncCollection.TREATMENTS, treatment.id) { treatments.create(treatment) }
        override suspend fun update(treatment: Treatment) = write(SyncCollection.TREATMENTS, treatment.id) { treatments.update(treatment) }
    }
    val doses: DoseRepository = object : DoseRepository {
        override fun observeAll(filter: HistoryFilter) = observe { doses.observeAll(filter) }
        override suspend fun create(dose: DoseEvent) = write(SyncCollection.DOSES, dose.id) { doses.create(dose) }
        override suspend fun update(dose: DoseEvent) = write(SyncCollection.DOSES, dose.id) { doses.update(dose) }
        override suspend fun recordManual(id: String, takenAt: java.time.Instant?, omitted: Boolean) =
            write(SyncCollection.DOSES,id) { doses.recordManual(id,takenAt,omitted) }
    }
    val devices: DeviceRepository = object : DeviceRepository {
        override fun observe(patientId: String) = observe { devices.observe(patientId) }
        override suspend fun save(device: DeviceStatus) = write { devices.save(device) }
        override suspend fun refresh(patientId: String) = write { devices.refresh(patientId) }
    }
    val alerts: AlertRepository = object : AlertRepository {
        override fun observeAll(patientId: String?) = observe { alerts.observeAll(patientId) }
        override suspend fun create(alert: AppAlert) = write(SyncCollection.ALERTS, alert.id) { alerts.create(alert) }
        override suspend fun markRead(id: String) = write(SyncCollection.ALERTS, id) { alerts.markRead(id) }
    }
    val prescriptionAssistant: PrescriptionAssistantRepository = object : PrescriptionAssistantRepository {
        override suspend fun extractFromImage(patientId: String, imageUri: String): AppResult<PrescriptionExtractionDraft> =
            repositoryResult {
                ensureActive()
                val result = prescriptionAssistant.extractFromImage(patientId, imageUri)
                ensureActive()
                when (result) {
                    is AppResult.Success -> result.data
                    is AppResult.Failure -> throw RepositoryException(result.error)
                }
            }
    }

    val careSummary: CareSummaryRepository = CareSummaryRepository { snapshot ->
        repositoryResult {
            ensureActive()
            val result = careSummary.summarize(snapshot)
            ensureActive()
            when (result) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> throw RepositoryException(result.error)
            }
        }
    }

    private companion object {
        val accessError = AppError(ErrorCode.ACCESS_DENIED, "La sesión ya no permite acceder a estos datos locales")
    }
}
