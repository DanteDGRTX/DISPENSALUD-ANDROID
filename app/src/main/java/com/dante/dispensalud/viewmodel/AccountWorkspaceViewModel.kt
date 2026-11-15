package com.dante.dispensalud.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.data.account.AccountDataSession
import com.dante.dispensalud.data.account.AccountDataSessionFactory
import com.dante.dispensalud.domain.auth.AuthRepository
import com.dante.dispensalud.domain.auth.AuthSession
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

sealed interface AccountWorkspaceState {
    data object Loading : AccountWorkspaceState
    data class Ready(val session: AccountDataSession, val factory: ViewModelProvider.Factory) : AccountWorkspaceState
    data object Error : AccountWorkspaceState
}

@HiltViewModel
class AccountWorkspaceViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val sessions: AccountDataSessionFactory,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModel() {
    private val mutableState = MutableStateFlow<AccountWorkspaceState>(AccountWorkspaceState.Loading)
    val state = mutableState.asStateFlow()
    private val revision = MutableStateFlow(0)
    private var current: AccountDataSession? = null

    init {
        viewModelScope.launch {
            combine(auth.session.map { (it as? AuthSession.Verified)?.user?.uid }.distinctUntilChanged(), revision) { uid, _ -> uid }
                .collectLatest { uid ->
                    mutableState.value = AccountWorkspaceState.Loading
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
    fun revoke() { current?.revoke() }

    override fun onCleared() {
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
        PatientsViewModel::class.java -> PatientsViewModel(data.patients)
        TreatmentViewModel::class.java -> TreatmentViewModel(data.treatments)
        HistoryViewModel::class.java -> HistoryViewModel(data.doses, clock)
        AlertsViewModel::class.java -> AlertsViewModel(data.alerts)
        else -> error("ViewModel de cuenta no admitido")
    } as T
}
