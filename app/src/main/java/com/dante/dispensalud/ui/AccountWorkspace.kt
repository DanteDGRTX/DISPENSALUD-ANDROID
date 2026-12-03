package com.dante.dispensalud.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.auth.AuthUser
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.viewmodel.AccountWorkspaceState
import com.dante.dispensalud.viewmodel.DeviceViewModel

@Composable
internal fun AccountWorkspace(
    user: AuthUser,
    state: AccountWorkspaceState,
    onRetry: () -> Unit,
    signingOut: Boolean,
    onSignOut: () -> Unit,
    accountContent: @Composable () -> Unit,
    syncContent: @Composable () -> Unit = {},
    deviceViewModel: DeviceViewModel? = null,
) {
    val ready = state as? AccountWorkspaceState.Ready
    if (ready != null && ready.session.uid == user.uid && ready.session.isActive) {
        // Cada nueva sesión tiene navegación, formularios y ViewModels propios, incluso para el mismo UID.
        key(ready.session.instanceId) {
            // The session ViewModel owns this store across Activity recreation and clears it on logout.
            CompositionLocalProvider(LocalViewModelStoreOwner provides ready) {
                PatientWorkspace(
                    demoMode = false,
                    onExit = onSignOut,
                    factory = ready.factory,
                    exitEnabled = !signingOut,
                    accountContent = accountContent,
                    syncContent = syncContent,
                    deviceViewModel = deviceViewModel,
                )
            }
        }
    } else {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            BrandLockup(compact = true)
            if (state is AccountWorkspaceState.Error) {
                ErrorState(AppError(ErrorCode.STORAGE, "No se pudieron abrir los datos locales"), onRetry)
            } else LoadingState(cards = 1)
            SecondaryButton("Cerrar sesión", onSignOut, enabled = !signingOut)
        }
    }
}
