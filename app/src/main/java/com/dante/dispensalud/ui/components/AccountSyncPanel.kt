package com.dante.dispensalud.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.sync.*
import com.dante.dispensalud.viewmodel.*
import com.dante.dispensalud.domain.model.DoseOrigin
import com.dante.dispensalud.domain.model.DoseRecordSource

/** Ningún estado depende de conectividad aparente o de un booleano de presentación. */
internal fun SyncState.visualState(): SyncVisualState = when {
    conflictCount > 0 -> SyncVisualState.Conflicts(conflictCount)
    status == SyncStatus.ERROR -> SyncVisualState.SyncError(when(error) {
        SyncError.CONNECTION -> "No se pudo conectar. Los cambios pendientes se conservan en este teléfono."
        SyncError.PERMISSION -> "Firestore rechazó la operación. Revisa las reglas publicadas del proyecto."
        SyncError.AUTHENTICATION -> "Vuelve a verificar la sesión para sincronizar."
        SyncError.QUOTA -> "Se alcanzó un límite de solicitudes. Se reintentará con la app abierta."
        SyncError.INVALID_DATA -> "Hay datos incompatibles. Los datos locales se conservan para revisión."
        else -> "No se pudo completar la sincronización. Puedes reintentar."
    })
    status == SyncStatus.SYNCING -> SyncVisualState.Syncing
    pendingCount > 0 -> SyncVisualState.PendingChanges(pendingCount)
    status == SyncStatus.SYNCED && lastSuccessMillis != null -> SyncVisualState.Synced
    else -> SyncVisualState.Paused
}

@Composable
internal fun AccountSyncPanel(vm: AccountWorkspaceViewModel) {
    val state by vm.syncState.collectAsStateWithLifecycle()
    val operation by vm.syncOperationState.collectAsStateWithLifecycle()
    val isElderUser = LocalPresentationProfile.current == PresentationProfile.USUARIO
    var details by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf(false) }
    val visual = state.visualState()
    // En el perfil Usuario ocultamos la barra técnica superior cuando todo está sincronizado o en espera sin errores ni pendientes:
    val hideNormalBarInElderMode = isElderUser && state.conflictCount == 0 && state.pendingCount == 0 &&
        (visual == SyncVisualState.Synced || visual == SyncVisualState.Paused)
    if (!hideNormalBarInElderMode) {
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp), verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick={ details = !details }, modifier=Modifier.weight(1f)) { SyncStatusBadge(visual) }
                if(state.conflictCount > 0) TextButton(onClick={ review=true }) { Text("Revisar") }
                else if(!isElderUser || visual is SyncVisualState.SyncError) {
                    TextButton(onClick=vm::syncNow,enabled=state.status != SyncStatus.SYNCING) { Text("Actualizar") }
                }
            }
            if(state.pendingCount > 0 && visual !is SyncVisualState.PendingChanges)
                Text("${state.pendingCount} cambios pendientes",style=MaterialTheme.typography.bodySmall)
            if(details) SyncStatusBanner(visual,onRetry=vm::syncNow)
        }
    }
    if(review) {
        var conflicts by remember { mutableStateOf<List<SyncConflict>?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(state.conflictCount,operation) {
            when(val result=vm.syncConflicts()) {
                is AppResult.Success -> { conflicts=result.data; failed=false }
                is AppResult.Failure -> failed=true
            }
        }
        AlertDialog(onDismissRequest={ if(operation != UiState.Loading) review=false },
            title={ Text("Revisar versiones") },
            text={ Column(Modifier.heightIn(max=430.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                if(conflicts==null) Text(if(failed) "No se pudieron cargar los conflictos. Vuelve a abrir esta revisión." else "Consultando…")
                if(conflicts?.isEmpty()==true) Text("No quedan conflictos por resolver.")
                if(operation is UiState.Error) OperationErrorText((operation as UiState.Error).error)
                conflicts.orEmpty().forEach { c ->
                    HorizontalDivider()
                    Text("${c.collection.path} · ${c.id}",style=MaterialTheme.typography.labelMedium)
                    Text("En este teléfono: ${c.local.summary()}")
                    Text(if(c.remotelyDeleted) "En Firestore: dado de baja. Aceptarlo oculta el registro local." else "En Firestore: ${c.remote.summary()}")
                    if(!c.remotelyDeleted) SecondaryButton("Conservar versión local",{ vm.resolveSyncConflict(c.collection,c.id,ConflictResolution.KEEP_LOCAL) },enabled=operation != UiState.Loading)
                    val localDose=(c.local as? SyncValue.DoseValue)?.value
                    if(c.remotelyDeleted && localDose?.origin == DoseOrigin.GENERATED && localDose.recordSource == DoseRecordSource.MANUAL)
                        SecondaryButton("Recuperar como registro manual",{ vm.resolveSyncConflict(c.collection,c.id,ConflictResolution.RECOVER_MANUAL) },enabled=operation != UiState.Loading)
                    SecondaryButton(if(c.remotelyDeleted) "Aceptar baja remota" else "Usar versión de Firestore",{ vm.resolveSyncConflict(c.collection,c.id,ConflictResolution.USE_REMOTE) },enabled=operation != UiState.Loading)
                }
            } },confirmButton={ TextButton(onClick={review=false},enabled=operation != UiState.Loading) { Text("Cerrar") } })
    }
}

private fun SyncValue.summary(): String = when(this) {
    is SyncValue.PatientValue -> with(value) { "$nombre · $edad años · $contactoEmergencia · $notas" }
    is SyncValue.TreatmentValue -> with(value) { "$medicamento · $dosis · ${horarios.joinToString()} · $fechaInicio / ${fechaFin ?: "sin fin"} · activo: $activo" }
    is SyncValue.DoseValue -> with(value) { "$estado · programada: $fechaHoraProgramada · real: ${fechaHoraReal ?: "sin registro"} · ${recordSource ?: "origen anterior"}" }
    is SyncValue.AlertValue -> with(value) { "$mensaje · leída: $leida" }
    is SyncValue.ProfileValue -> value.label
}
