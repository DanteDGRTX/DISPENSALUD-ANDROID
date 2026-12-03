package com.dante.dispensalud.data.sync

import androidx.room.withTransaction
import com.dante.dispensalud.data.repository.repositoryResult
import com.dante.dispensalud.data.repository.RepositoryException
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.auth.ProfilePreferences
import com.dante.dispensalud.domain.sync.*
import java.io.IOException
import java.time.Clock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class AccountSyncController(
    private val uid: String,
    private val journal: SyncJournal,
    private val remote: FirestoreTransport,
    private val allowed: () -> Boolean,
    private val foreground: StateFlow<Boolean>,
    private val profiles: ProfilePreferences?,
    private val clock: Clock,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val afterSync: (suspend () -> Unit)? = null,
    private val extraPendingCount: () -> Int = { 0 },
) : AccountSync {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + dispatcher)
    private val signals = Channel<Unit>(Channel.CONFLATED)
    private val cycle = Mutex()
    private val mutableState = MutableStateFlow(SyncState())
    override val state = mutableState.asStateFlow()
    private val stateLock = Any()
    @Volatile private var stopped = false
    private fun publish(change: (SyncState) -> SyncState) = synchronized(stateLock) {
        if (!stopped) mutableState.value = change(mutableState.value)
    }

    init {
        scope.launch {
            journal.db.syncDao().observePendingCount().collect {
                cycle.withLock {
                    val rows = journal.db.syncDao().all()
                    val count = rows.count { it.dirty } + extraPendingCount()
                    publish { it.copy(pendingCount = count, conflictCount = rows.count { row -> row.conflictPayload != null },
                        status = if (count > 0 && it.status in setOf(SyncStatus.INACTIVE, SyncStatus.SYNCED)) SyncStatus.PENDING else it.status) }
                }
                signals.trySend(Unit)
            }
        }
        if (profiles != null) scope.launch { profiles.observe(uid).collect { requestSync() } }
        scope.launch {
            foreground.collectLatest { open ->
                if (!open) {
                    val count = runCatching { journal.db.syncDao().all().count { it.dirty } + extraPendingCount() }
                        .getOrElse { maxOf(state.value.pendingCount, extraPendingCount()) }
                    publish { it.copy(pendingCount = count, status = if (count > 0) SyncStatus.PENDING else SyncStatus.INACTIVE) }
                    return@collectLatest
                }
                var backoff = 5_000L
                while (isActive && !stopped) {
                    synchronizeOnce()
                    val error = state.value.status == SyncStatus.ERROR
                    val wait = if (error) backoff else 60_000L
                    backoff = if (error) (backoff * 2).coerceAtMost(60_000L) else 5_000L
                    withTimeoutOrNull(wait) { signals.receive() }
                }
            }
        }
    }

    override fun requestSync() {
        if (!stopped) {
            val extra = extraPendingCount()
            if (extra > 0) {
                publish { previous ->
                    val nextCount = maxOf(previous.pendingCount, extra)
                    previous.copy(
                        pendingCount = nextCount,
                        status = if (previous.status in setOf(SyncStatus.INACTIVE, SyncStatus.SYNCED)) SyncStatus.PENDING else previous.status,
                    )
                }
            }
            signals.trySend(Unit)
        }
    }
    private fun ensureActive() { if (stopped || !allowed()) throw SyncProblem(SyncError.AUTHENTICATION) }
    fun stop() = synchronized(stateLock) { stopped = true; job.cancel(); mutableState.value = SyncState() }
    suspend fun awaitStopped() { job.join(); cycle.withLock {} }

    internal suspend fun synchronizeOnce() = cycle.withLock {
        try {
            ensureActive()
            publish { it.copy(status = SyncStatus.SYNCING, error = null) }
            journal.db.withTransaction { ensureActive(); journal.bootstrap(); journal.reconcileDoses(); ensureActive() }
            val downloaded = mutableListOf<CloudDocument>()
            // Las dependencias se aplican juntas y en orden; una descarga incompleta no borra filas.
            for (kind in SyncCollection.entries) { ensureActive(); downloaded += remote.list(kind) }
            journal.db.withTransaction {
                ensureActive()
                downloaded.sortedWith(compareBy({ it.collection.ordinal }, { it.id })).forEach { journal.accept(it) }
                journal.reconcileProfile()
                journal.reconcileDoses()
                ensureActive()
            }
            val pending = journal.db.syncDao().pending().sortedWith(compareBy(
                { row -> SyncCollection.entries.first { it.path == row.collection }.ordinal }, { it.id }))
            for (record in pending) {
                ensureActive()
                if(record.collection == SyncCollection.DOSES.path && !record.deleted) {
                    val dose=(SyncCodec.value(SyncCollection.DOSES,record.id,record.payload) as SyncValue.DoseValue).value
                    if(journal.db.syncDao().find(SyncCollection.TREATMENTS.path,dose.treatmentId)?.conflictPayload != null) continue
                }
                val response = remote.put(record)
                journal.db.withTransaction { ensureActive(); journal.acknowledge(record, response); ensureActive() }
            }
            ensureActive()
            afterSync?.invoke()
            ensureActive()
            val rows = journal.db.syncDao().all()
            val conflicts = rows.count { it.conflictPayload != null }
            val count = rows.count { it.dirty } + extraPendingCount()
            publish { previous -> SyncState(if (conflicts > 0) SyncStatus.ERROR else if (count > 0) SyncStatus.PENDING else SyncStatus.SYNCED,
                count, conflicts, if (conflicts > 0) SyncError.CONFLICT else null,
                if (conflicts == 0 && count == 0) clock.millis() else previous.lastSuccessMillis) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val reason = when (error) {
                is SyncProblem -> error.reason
                is IOException -> SyncError.CONNECTION
                is com.google.firebase.FirebaseNetworkException -> SyncError.CONNECTION
                is com.google.firebase.FirebaseTooManyRequestsException -> SyncError.QUOTA
                is com.google.firebase.FirebaseException -> SyncError.AUTHENTICATION
                is IllegalArgumentException, is org.json.JSONException -> SyncError.INVALID_DATA
                else -> SyncError.STORAGE
            }
            val counts = runCatching {
                val rows = journal.db.syncDao().all()
                (rows.count { it.dirty } + extraPendingCount()) to rows.count { it.conflictPayload != null }
            }.getOrNull()
            publish { previous ->
                previous.copy(
                    status = SyncStatus.ERROR,
                    pendingCount = counts?.first ?: maxOf(previous.pendingCount, extraPendingCount()),
                    conflictCount = counts?.second ?: previous.conflictCount,
                    error = reason,
                )
            }
        }
    }

    private fun ensureRepositoryAccess() {
        if (stopped || !allowed()) throw RepositoryException(AppError(ErrorCode.ACCESS_DENIED, "La sesión ya no permite sincronizar estos datos"))
    }
    override suspend fun conflicts(): AppResult<List<SyncConflict>> = repositoryResult {
        cycle.withLock { ensureRepositoryAccess(); journal.conflicts().also { ensureRepositoryAccess() } }
    }
    override suspend fun resolve(collection: SyncCollection, id: String, resolution: ConflictResolution): AppResult<Unit> = repositoryResult {
        cycle.withLock { ensureRepositoryAccess(); journal.db.withTransaction { ensureRepositoryAccess(); journal.resolve(collection, id, resolution); ensureRepositoryAccess() } }
        requestSync()
    }
    override suspend fun delete(collection: SyncCollection, id: String): AppResult<Unit> = repositoryResult {
        cycle.withLock { ensureRepositoryAccess(); journal.db.withTransaction { ensureRepositoryAccess(); journal.delete(collection, id); ensureRepositoryAccess() } }
        requestSync()
    }
}
