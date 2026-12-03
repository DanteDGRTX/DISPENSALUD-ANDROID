package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.repository.ElderPatientSelectionState
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.theme.DispenserModulePalette
import com.dante.dispensalud.ui.util.Formats
import com.dante.dispensalud.viewmodel.*

@Composable
fun TreatmentsScreen(
    patientId: String,
    vm: TreatmentViewModel,
    patientsVM: PatientsViewModel,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onEditPatient: (() -> Unit)? = null,
    presentationProfile: PresentationProfile = LocalPresentationProfile.current,
    demoMode: Boolean = false,
    onPatientDeleted: (() -> Unit)? = null,
) {
    val isElderUser = presentationProfile == PresentationProfile.USUARIO
    val state by vm.uiState.collectAsStateWithLifecycle()
    val patients by patientsVM.uiState.collectAsStateWithLifecycle()
    val elderSelection by patientsVM.elderSelection.collectAsStateWithLifecycle()
    val elderScope = LocalElderPatientScope.current ?: resolveElderPatientScope(patients, elderSelection)
    val elderAction by patientsVM.elderActionState.collectAsStateWithLifecycle()
    val deleteState by patientsVM.deleteState.collectAsStateWithLifecycle()
    val selectedElderId = (elderSelection as? ElderPatientSelectionState.Ready)?.patientId
    val canObserveTreatments = !isElderUser || (elderScope is ElderPatientScope.Selected && elderScope.patient.id == patientId)
    LaunchedEffect(patientId, canObserveTreatments) {
        if (canObserveTreatments) vm.selectPatient(patientId)
    }

    if (isElderUser) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item { ScreenHeading("Mis medicamentos", "Consulta tus horarios, dosis y casillas del pastillero.") }
            when (elderScope) {
                ElderPatientScope.Loading -> item { LoadingState() }
                is ElderPatientScope.Error -> item { ErrorState(elderScope.error, patientsVM::retry) }
                ElderPatientScope.NoPatients -> item {
                    DsCard(contentPadding = PaddingValues(22.dp)) {
                        Text(
                            "Aún no hay una ficha registrada",
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 23.sp, lineHeight = 30.sp),
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Pide ayuda a un familiar para crear tu ficha y elegirla en Pacientes → Mostrar en Usuario.",
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 27.sp),
                            color = DispensaludColors.TextSecondary,
                        )
                    }
                }
                ElderPatientScope.Unselected -> item {
                    DsCard(contentPadding = PaddingValues(22.dp)) {
                        Text(
                            "Falta elegir tu ficha",
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 23.sp, lineHeight = 30.sp),
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Pide ayuda a un familiar para entrar al perfil Cuidador, abrir Pacientes y pulsar «Mostrar en Usuario» en tu ficha.",
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 27.sp),
                            color = DispensaludColors.TextSecondary,
                        )
                    }
                }
                is ElderPatientScope.Selected -> {
                    val patient = elderScope.patient
                    if (patient.id != patientId) {
                        item {
                            DsCard(borderColor = DispensaludColors.Warning, contentPadding = PaddingValues(22.dp)) {
                                Text(
                                    "Esta ficha no corresponde a la elegida para Usuario",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "En el perfil Usuario solo puedes consultar la ficha elegida por tu familiar.",
                                    color = DispensaludColors.TextSecondary,
                                )
                            }
                        }
                    } else {
                        item {
                            DsCard(contentPadding = PaddingValues(20.dp)) {
                                PatientAvatar(patient.nombre, patient.foto, size = 64.dp, subject = "patient:${patient.id}")
                                Text(patient.nombre, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
                                Text("${patient.edad} años", color = DispensaludColors.TextSecondary)
                                Text("Contacto de emergencia", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                                Text(patient.contactoEmergencia)
                                if (patient.notas.isNotBlank()) {
                                    Text("Notas", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                                    Text(patient.notas)
                                }
                            }
                        }
                        item { SectionTitle("Tratamientos") }
                        when (val current = state) {
                            UiState.Loading -> item { LoadingState() }
                            UiState.Empty -> item {
                                EmptyState(
                                    title = "Sin tratamientos",
                                    message = "Tu familiar puede registrar tus medicamentos desde el perfil Cuidador.",
                                )
                            }
                            is UiState.Error -> item { ErrorState(current.error, vm::retry) }
                            is UiState.Success -> {
                                val ownTreatments = current.data.filter { it.patientId == patient.id }
                                if (ownTreatments.isEmpty()) {
                                    item {
                                        EmptyState(
                                            title = "Sin tratamientos",
                                            message = "Tu familiar puede registrar tus medicamentos desde el perfil Cuidador.",
                                        )
                                    }
                                }
                                items(ownTreatments, key = { it.id }) { treatment ->
                                    val moduleVisual = DispenserModulePalette.forSlot(treatment.compartimento)
                                    DsCard(
                                        borderColor = moduleVisual?.accent?.copy(alpha = 0.6f) ?: DispensaludColors.Border,
                                        contentPadding = PaddingValues(20.dp),
                                    ) {
                                        Text(treatment.medicamento, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                        Text(treatment.dosis, color = DispensaludColors.TextSecondary)
                                        Spacer(Modifier.height(10.dp))
                                        StatusBadge(if (treatment.activo) "Activo" else "Inactivo", if (treatment.activo) DispensaludColors.Success else DispensaludColors.TextSecondary)
                                        if (moduleVisual != null) {
                                            Spacer(Modifier.height(8.dp))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(14.dp)
                                                        .clip(CircleShape)
                                                        .background(moduleVisual.accent)
                                                        .border(1.dp, DispensaludColors.TextPrimary.copy(alpha = 0.4f), CircleShape),
                                                )
                                                Text(
                                                    "Casilla ${moduleVisual.slot} de 4 · ${moduleVisual.colorName}",
                                                    color = moduleVisual.accent,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        } else {
                                            Spacer(Modifier.height(8.dp))
                                            StatusBadge("Reasignar a casilla 1 a 4", DispensaludColors.Warning, Icons.Outlined.WarningAmber)
                                        }
                                        Text("Horarios: ${treatment.horarios.sorted().joinToString { Formats.time(it) }}", modifier = Modifier.padding(top = 10.dp))
                                        Text("Desde ${Formats.date(treatment.fechaInicio)}")
                                        Text(treatment.fechaFin?.let { "Hasta ${Formats.date(it)}" } ?: "Sin fecha final", color = DispensaludColors.TextSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    var showDeleteConfirm by rememberSaveable(patientId) { mutableStateOf(false) }
    var deleteSubmitted by rememberSaveable(patientId) { mutableStateOf(false) }
    val deleteBusy = deleteState == UiState.Loading
    val elderBusy = elderAction == UiState.Loading
    val currentPatient = (patients as? UiState.Success)?.data?.find { it.id == patientId }
    val canAddTreatment = (currentPatient != null || patients is UiState.Loading) && !deleteBusy

    DisposableEffect(patientId) {
        onDispose { patientsVM.resetDeleteState() }
    }
    LaunchedEffect(deleteState, deleteSubmitted) {
        if (deleteSubmitted && deleteState is UiState.Success) {
            deleteSubmitted = false
            showDeleteConfirm = false
            patientsVM.resetDeleteState()
            onPatientDeleted?.invoke()
        }
    }

    if (showDeleteConfirm && currentPatient != null) {
        DeletePatientConfirmDialog(
            patientName = currentPatient.nombre,
            isSelectedForElder = !demoMode && selectedElderId == currentPatient.id,
            busy = deleteBusy,
            error = (deleteState as? UiState.Error)?.error,
            onConfirm = {
                if (!deleteBusy) {
                    deleteSubmitted = true
                    patientsVM.deletePatient(currentPatient.id)
                }
            },
            onDismiss = {
                if (!deleteBusy) {
                    showDeleteConfirm = false
                    deleteSubmitted = false
                    patientsVM.resetDeleteState()
                }
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { ScreenHeading("Detalle del paciente", "Información y tratamientos del paciente.") }
        item {
            when (val currentPatients = patients) {
                UiState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                is UiState.Error -> ErrorState(currentPatients.error, patientsVM::retry)
                UiState.Empty -> EmptyState("Paciente no disponible", "Vuelve a la lista de pacientes.")
                is UiState.Success -> {
                    val patient = currentPatients.data.find { it.id == patientId }
                    if (patient == null) EmptyState("Paciente no disponible", "Vuelve a la lista de pacientes.")
                    else {
                        val isSelectedForElder = !demoMode && selectedElderId == patient.id
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            DsCard(borderColor = if (isSelectedForElder) DispensaludColors.Success.copy(alpha = 0.7f) else DispensaludColors.Border) {
                                PatientAvatar(patient.nombre, patient.foto, size = 64.dp, subject = "patient:${patient.id}")
                                Text(patient.nombre, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
                                Text("${patient.edad} años", color = DispensaludColors.TextSecondary)
                                if (!demoMode && isSelectedForElder) {
                                    Spacer(Modifier.height(8.dp))
                                    StatusBadge("Visible en Usuario", DispensaludColors.Success, Icons.Outlined.Visibility)
                                }
                                Text("Contacto de emergencia", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                                Text(patient.contactoEmergencia)
                                if (patient.notas.isNotBlank()) {
                                    Text("Notas", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                                    Text(patient.notas)
                                }
                                if (!demoMode) {
                                    Spacer(Modifier.height(12.dp))
                                    if (elderBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    if (elderAction is UiState.Error) {
                                        OperationErrorText((elderAction as UiState.Error).error)
                                    }
                                    if (isSelectedForElder) {
                                        TextButton(
                                            onClick = patientsVM::clearElderSelection,
                                            enabled = !elderBusy && !deleteBusy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text("Quitar de Usuario")
                                        }
                                    } else {
                                        SecondaryButton(
                                            text = "Mostrar en Usuario",
                                            onClick = { patientsVM.selectForElderUser(patient.id) },
                                            modifier = Modifier.fillMaxWidth(),
                                            icon = Icons.Outlined.Visibility,
                                            enabled = !elderBusy && !deleteBusy,
                                        )
                                    }
                                }
                                if (onEditPatient != null) {
                                    SecondaryButton(
                                        text = "Editar paciente",
                                        onClick = onEditPatient,
                                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                        icon = Icons.Outlined.Edit,
                                        enabled = !deleteBusy,
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        patientsVM.resetDeleteState()
                                        deleteSubmitted = false
                                        showDeleteConfirm = true
                                    },
                                    enabled = !deleteBusy,
                                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 50.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, DispensaludColors.Error),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DispensaludColors.Error),
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Eliminar paciente")
                                }
                            }
                            LocalOnlyPatientPhotoWebBanner(patientId = patient.id, localPhoto = patient.foto)
                        }
                    }
                }
            }
        }
        item { SectionTitle("Tratamientos") }
        item { PrimaryButton("Agregar tratamiento", onAdd, Modifier.fillMaxWidth(), Icons.Outlined.Add, enabled = canAddTreatment) }
        item { InfoBanner("Puedes extraer un borrador revisable desde una foto de receta o registrar el tratamiento manualmente. La extracción no diagnostica, prescribe ni dispensa.", Icons.Outlined.DocumentScanner) }
        when (val current = state) {
            UiState.Loading -> item { LoadingState() }
            UiState.Empty -> item {
                EmptyState(
                    title = "Sin tratamientos",
                    message = "Registra manualmente el primer tratamiento de este paciente.",
                    actionLabel = if (canAddTreatment) "Agregar tratamiento" else null,
                    onAction = if (canAddTreatment) onAdd else null,
                )
            }
            is UiState.Error -> item { ErrorState(current.error, vm::retry) }
            is UiState.Success -> items(current.data, key = { it.id }) { treatment ->
                val moduleVisual = DispenserModulePalette.forSlot(treatment.compartimento)
                DsCard(borderColor = moduleVisual?.accent?.copy(alpha = 0.5f) ?: DispensaludColors.Border) {
                    Text(treatment.medicamento, style = MaterialTheme.typography.titleLarge)
                    Text(treatment.dosis, color = DispensaludColors.TextSecondary)
                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusBadge(if (treatment.activo) "Activo" else "Inactivo", if (treatment.activo) DispensaludColors.Success else DispensaludColors.TextSecondary)
                        if (moduleVisual != null) {
                            StatusBadge("Casilla ${moduleVisual.slot} · ${moduleVisual.colorName}", moduleVisual.accent)
                        } else {
                            StatusBadge("Reasignar a casilla 1 a 4", DispensaludColors.Warning, Icons.Outlined.WarningAmber)
                        }
                    }
                    Text("Horarios: ${treatment.horarios.sorted().joinToString { Formats.time(it) }}", modifier = Modifier.padding(top = 12.dp))
                    Text(
                        if (moduleVisual != null) {
                            "Casilla ${moduleVisual.slot} de 4 · ${moduleVisual.colorName}"
                        } else {
                            "Compartimento anterior ${treatment.compartimento}: requiere reasignación a casilla 1 a 4"
                        },
                        color = moduleVisual?.accent ?: DispensaludColors.Warning,
                        fontWeight = if (moduleVisual != null) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    Text("Desde ${Formats.date(treatment.fechaInicio)}")
                    Text(treatment.fechaFin?.let { "Hasta ${Formats.date(it)}" } ?: "Sin fecha final", color = DispensaludColors.TextSecondary)
                    SecondaryButton("Editar tratamiento", { onEdit(treatment.id) }, Modifier.fillMaxWidth().padding(top = 12.dp), Icons.Outlined.Edit, enabled = !deleteBusy)
                }
            }
        }
    }
}

@Composable
private fun DeletePatientConfirmDialog(
    patientName: String,
    isSelectedForElder: Boolean,
    busy: Boolean,
    error: com.dante.dispensalud.domain.AppError?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = DispensaludColors.Card,
                contentColor = DispensaludColors.TextPrimary,
                border = BorderStroke(1.dp, DispensaludColors.Error.copy(alpha = 0.6f)),
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "¿Eliminar a $patientName?",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Se dará de baja lógica a $patientName junto con sus tratamientos, alertas y dosis pendientes. Los registros históricos se conservan como dados de baja y no volverán a generar dosis ni aparecerán activos.",
                        color = DispensaludColors.TextSecondary,
                    )
                    if (isSelectedForElder) {
                        Text(
                            text = "Esta ficha dejará de mostrarse en el perfil Usuario hasta que elijas otra persona desde Pacientes.",
                            color = DispensaludColors.Warning,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = DispensaludColors.Error)
                    }
                    if (error != null) {
                        OperationErrorText(error)
                    }
                    Button(
                        onClick = onConfirm,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DispensaludColors.Error,
                            contentColor = DispensaludColors.OnPrimary,
                            disabledContainerColor = DispensaludColors.CardElevated,
                            disabledContentColor = DispensaludColors.TextSecondary,
                        ),
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                busy -> "Eliminando…"
                                error != null -> "Reintentar eliminación"
                                else -> "Confirmar eliminación"
                            },
                        )
                    }
                    TextButton(
                        onClick = onDismiss,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Cancelar")
                    }
                }
            }
        }
    }
}
