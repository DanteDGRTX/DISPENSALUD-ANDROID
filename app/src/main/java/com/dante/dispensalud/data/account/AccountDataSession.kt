package com.dante.dispensalud.data.account

import androidx.room.withTransaction
import com.dante.dispensalud.data.auth.ElderPatientLocalStore
import com.dante.dispensalud.data.auth.InMemoryElderPatientLocalStore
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
    private val elderPatientStore: ElderPatientLocalStore = InMemoryElderPatientLocalStore(),
    elderPatientRemote: ElderPatientRemoteSource? = null,
    syncControllerFactory: ((SyncJournal, () -> Boolean, suspend () -> Unit, () -> Int) -> AccountSyncController)? = null,
) {
    val instanceId: String = UUID.randomUUID().toString()
    private val active = MutableStateFlow(true)
    private val operations = Mutex()
    private val elderMutex = Mutex()
    private var closed = false
    private val scope = CoroutineScope(SupervisorJob() + observerDispatcher)
    private val auth = authSession
    private val journal = SyncJournal(database, uid, syncFactory?.profiles, clock, zone, dosePolicy)
    private val resolvedElderRemote: ElderPatientRemoteSource? = elderPatientRemote ?: syncFactory?.createElderPatientRemote(uid) { isActive }
    private val mutableElderSelection = MutableStateFlow<ElderPatientSelectionState>(
        ElderPatientSelectionState.Ready(elderPatientStore.read(uid).patientId),
    )
    private val elderPendingCount: () -> Int = {
        if (isActive && resolvedElderRemote != null && elderPatientStore.read(uid).dirty) 1 else 0
    }
    private val syncController = syncControllerFactory?.invoke(journal, { isActive }, { syncElderPatientInternal() }, elderPendingCount)
        ?: syncFactory?.create(uid, journal, { isActive }, afterSync = { syncElderPatientInternal() }, extraPendingCount = elderPendingCount)
    val sync: AccountSync? get() = syncController

    init {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            auth.collect { if ((it as? AuthSession.Verified)?.user?.uid != uid) revoke() }
        }
    }

    val isActive: Boolean get() = active.value && (auth.value as? AuthSession.Verified)?.user?.uid == uid

    fun revoke() {
        active.value = false
        mutableElderSelection.value = ElderPatientSelectionState.Loading
        syncController?.stop()
    }

    suspend fun close() {
        revoke()
        scope.cancel()
        // Una escritura en curso debe terminar o revertirse antes de cerrar Room.
        withContext(NonCancellable + Dispatchers.IO) {
            syncController?.awaitStopped()
            operations.withLock {
                elderMutex.withLock {
                    if (!closed) { closed = true; database.close() }
                }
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

    private suspend fun deletePatientLogical(patientId: String): AppResult<Unit> = operations.withLock {
        repositoryResult {
            ensureActive()
            DataConventions.validateId(patientId)
            val exists = database.patientDao().find(patientId) != null
            if (!exists) throw RepositoryException(AppError(ErrorCode.NOT_FOUND, "No se encontró el registro solicitado"))
            val controller = syncController
            if (controller != null) {
                when (val result = controller.delete(SyncCollection.PATIENTS, patientId)) {
                    is AppResult.Failure -> throw RepositoryException(result.error)
                    is AppResult.Success -> Unit
                }
            } else {
                database.withTransaction {
                    ensureActive()
                    journal.delete(SyncCollection.PATIENTS, patientId)
                    ensureActive()
                }
            }
            ensureActive()
            Unit
        }.also { result ->
            if (result is AppResult.Success) {
                elderPatient.clearIfMatching(patientId)
            }
        }
    }

    private suspend fun syncElderPatientInternal() {
        val remote = resolvedElderRemote ?: return
        elderMutex.withLock {
            ensureActive()
            val local = elderPatientStore.read(uid)
            if (local.dirty) {
                val targetId = local.patientId?.takeIf { id ->
                    database.patientDao().find(id) != null &&
                        database.syncDao().find(SyncCollection.PATIENTS.path, id)?.deleted != true
                }
                remote.set(targetId)
                ensureActive()
                val latestLocal = elderPatientStore.read(uid)
                if (latestLocal.patientId == local.patientId) {
                    elderPatientStore.write(uid, targetId, dirty = false)
                    mutableElderSelection.value = ElderPatientSelectionState.Ready(targetId)
                }
            } else {
                val remoteDoc = remote.get()
                ensureActive()
                if (elderPatientStore.read(uid).dirty) return@withLock
                val remoteId = remoteDoc?.patientId
                val isValidInRoom = remoteId == null || (
                    database.patientDao().find(remoteId) != null &&
                        database.syncDao().find(SyncCollection.PATIENTS.path, remoteId)?.deleted != true
                )
                if (!isValidInRoom) {
                    elderPatientStore.write(uid, null, dirty = true)
                    mutableElderSelection.value = ElderPatientSelectionState.Ready(null)
                    remote.set(null)
                    ensureActive()
                    if (elderPatientStore.read(uid).patientId == null) {
                        elderPatientStore.write(uid, null, dirty = false)
                    }
                } else {
                    elderPatientStore.write(uid, remoteId, dirty = false)
                    mutableElderSelection.value = ElderPatientSelectionState.Ready(remoteId)
                }
            }
        }
    }

    val elderPatient: ElderPatientRepository = object : ElderPatientRepository {
        override fun observeSelection(): StateFlow<ElderPatientSelectionState> = mutableElderSelection.asStateFlow()

        override suspend fun selectPatient(patientId: String?): AppResult<Unit> = elderMutex.withLock {
            repositoryResult {
                ensureActive()
                if (patientId != null) {
                    SyncCodec.validId(patientId)
                    val activePatient = database.withTransaction {
                        ensureActive()
                        database.patientDao().find(patientId) != null &&
                            database.syncDao().find(SyncCollection.PATIENTS.path, patientId)?.deleted != true
                    }
                    require(activePatient) { "Solo puedes mostrar en Usuario una ficha activa de esta cuenta" }
                }
                elderPatientStore.write(uid, patientId, dirty = true)
                mutableElderSelection.value = ElderPatientSelectionState.Ready(patientId)
                if (syncController != null) {
                    syncController.requestSync()
                } else if (resolvedElderRemote != null) {
                    // En pruebas/sesiones sin SyncController, intentar envío directo manteniendo caché durable si falla red.
                    try {
                        resolvedElderRemote.set(patientId)
                        ensureActive()
                        if (elderPatientStore.read(uid).patientId == patientId) {
                            elderPatientStore.write(uid, patientId, dirty = false)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Conserva selección durable con dirty=true para sincronizar al reconectar.
                    }
                }
                Unit
            }
        }

        override suspend fun clearIfMatching(patientId: String): AppResult<Unit> = elderMutex.withLock {
            repositoryResult {
                ensureActive()
                val current = elderPatientStore.read(uid)
                if (current.patientId != patientId) return@repositoryResult
                elderPatientStore.write(uid, null, dirty = true)
                mutableElderSelection.value = ElderPatientSelectionState.Ready(null)
                if (syncController != null) {
                    syncController.requestSync()
                } else if (resolvedElderRemote != null) {
                    try {
                        resolvedElderRemote.set(null)
                        ensureActive()
                        if (elderPatientStore.read(uid).patientId == null) {
                            elderPatientStore.write(uid, null, dirty = false)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Reintentará al reconectar.
                    }
                }
                Unit
            }
        }

        override suspend fun sync(): AppResult<Unit> = repositoryResult {
            syncElderPatientInternal()
        }
    }

    val patients: PatientRepository = object : PatientRepository {
        override fun observeAll() = observe { patients.observeAll() }
        override suspend fun create(patient: Patient) = write(SyncCollection.PATIENTS, patient.id) { patients.create(patient) }
        override suspend fun update(patient: Patient) = write(SyncCollection.PATIENTS, patient.id) { patients.update(patient) }
        override suspend fun delete(patientId: String) = deletePatientLogical(patientId)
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
