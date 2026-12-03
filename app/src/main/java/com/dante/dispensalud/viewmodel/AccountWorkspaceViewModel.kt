package com.dante.dispensalud.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.data.account.AccountDataSession
import com.dante.dispensalud.data.account.AccountDataSessionFactory
import com.dante.dispensalud.domain.auth.AuthRepository
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.sync.*
import com.dante.dispensalud.domain.AppResult
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

sealed interface AccountWorkspaceState {
    data object Loading : AccountWorkspaceState
    data class Ready(val session: AccountDataSession, val factory: ViewModelProvider.Factory,
        override val viewModelStore: androidx.lifecycle.ViewModelStore = androidx.lifecycle.ViewModelStore()
    ) : AccountWorkspaceState, androidx.lifecycle.ViewModelStoreOwner
    data object Error : AccountWorkspaceState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AccountWorkspaceViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val sessions: AccountDataSessionFactory,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModel() {
    private val mutableState = MutableStateFlow<AccountWorkspaceState>(AccountWorkspaceState.Loading)
    val state = mutableState.asStateFlow()
    /** Contrato aditivo: la UI existente puede seguir usando únicamente state. */
    val syncState: StateFlow<SyncState> = state.flatMapLatest { workspace ->
        (workspace as? AccountWorkspaceState.Ready)?.session?.sync?.state ?: flowOf(SyncState())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SyncState())
    private val mutableSyncOperation = MutableStateFlow<UiState<Unit>>(UiState.Empty)
    val syncOperationState = mutableSyncOperation.asStateFlow()
    private val revision = MutableStateFlow(0)
    private var current: AccountDataSession? = null

    init {
        viewModelScope.launch {
            combine(auth.session.map { (it as? AuthSession.Verified)?.user?.uid }.distinctUntilChanged(), revision) { uid, _ -> uid }
                .collectLatest { uid ->
                    (mutableState.value as? AccountWorkspaceState.Ready)?.viewModelStore?.clear()
                    mutableState.value = AccountWorkspaceState.Loading
                    mutableSyncOperation.value = UiState.Empty
                    val previous = current
                    current = null
                    previous?.close()
                    if (uid == null) return@collectLatest
                    var opening: AccountDataSession? = null
                    try {
                        withContext(Dispatchers.IO) { opening = sessions.open(uid) }
                        val session = requireNotNull(opening)
                        if ((auth.session.value as? AuthSession.Verified)?.user?.uid != uid || !session.isActive) return@collectLatest
                        current = session
                        mutableState.value = AccountWorkspaceState.Ready(session, AccountViewModelFactory(session, clock, zone))
                        opening = null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        mutableState.value = AccountWorkspaceState.Error
                    } finally {
                        opening?.close()
                    }
                }
        }
    }

    fun retry() { revision.value++ }
    fun syncNow() { current?.takeIf { it.isActive }?.sync?.requestSync() }
    suspend fun syncConflicts(): AppResult<List<SyncConflict>> = current?.takeIf { it.isActive }?.sync?.conflicts()
        ?: AppResult.Failure(com.dante.dispensalud.domain.AppError(com.dante.dispensalud.domain.ErrorCode.ACCESS_DENIED, "No hay una sesión de sincronización activa"))
    fun resolveSyncConflict(collection: SyncCollection, id: String, resolution: ConflictResolution) = syncOperation {
        it.resolve(collection, id, resolution)
    }
    fun deleteSyncedRecord(collection: SyncCollection, id: String) = syncOperation { it.delete(collection, id) }
    private fun syncOperation(action: suspend (AccountSync) -> AppResult<Unit>) {
        if (mutableSyncOperation.value == UiState.Loading) return
        val session = current?.takeIf { it.isActive } ?: return
        val controller = session.sync ?: return
        mutableSyncOperation.value = UiState.Loading
        viewModelScope.launch {
            val result = action(controller)
            if (current === session && session.isActive) mutableSyncOperation.value = when (result) {
                is AppResult.Success -> UiState.Success(Unit)
                is AppResult.Failure -> UiState.Error(result.error)
            }
        }
    }
    fun revoke() { current?.revoke(); (mutableState.value as? AccountWorkspaceState.Ready)?.viewModelStore?.clear() }

    override fun onCleared() {
        (mutableState.value as? AccountWorkspaceState.Ready)?.viewModelStore?.clear()
        val old = current
        current = null
        old?.revoke()
        if (old != null) CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { old.close() }
        super.onCleared()
    }
}

/** Cada destino usa su ViewModelStore y dependencias fijadas a esta sesión; nunca las de demo. */
internal class AccountViewModelFactory(
    private val data: AccountDataSession,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
        DashboardViewModel::class.java -> DashboardViewModel(data.patients, data.doses, data.devices, data.alerts, data.treatments, clock, zone)
        PatientsViewModel::class.java -> PatientsViewModel(data.patients, data.elderPatient)
        TreatmentViewModel::class.java -> TreatmentViewModel(data.treatments, data.prescriptionAssistant)
        HistoryViewModel::class.java -> HistoryViewModel(data.doses, clock)
        AlertsViewModel::class.java -> AlertsViewModel(data.alerts)
        DoseActionsViewModel::class.java -> DoseActionsViewModel(data.doses, clock)
        CareSummaryViewModel::class.java -> CareSummaryViewModel(data.treatments,data.doses,data.alerts,data.careSummary,clock,zone)
        else -> error("ViewModel de cuenta no admitido")
    } as T
}
