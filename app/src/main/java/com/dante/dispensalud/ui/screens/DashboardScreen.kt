package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.model.DoseStatus
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.theme.DispenserModulePalette
import com.dante.dispensalud.ui.util.Formats
import com.dante.dispensalud.viewmodel.*

@Composable
fun DashboardScreen(
    vm: DashboardViewModel,
    patientsVM: PatientsViewModel,
    treatmentsVM: TreatmentViewModel,
    onPatients: () -> Unit,
    onTreatments: (String) -> Unit,
    onAlerts: () -> Unit,
    demoMode: Boolean = true,
    doseActions: DoseActionsViewModel? = null,
    summary: CareSummaryViewModel? = null,
    onDevice: (() -> Unit)? = null,
    onHistory: (() -> Unit)? = null,
    onAccount: (() -> Unit)? = null,
    presentationProfile: PresentationProfile = LocalPresentationProfile.current,
) {
    val isElderUser = presentationProfile == PresentationProfile.USUARIO
    val state by vm.uiState.collectAsStateWithLifecycle()
    val operation by vm.operationState.collectAsStateWithLifecycle()
    val patients by patientsVM.uiState.collectAsStateWithLifecycle()
    val elderSelection by patientsVM.elderSelection.collectAsStateWithLifecycle()
    val treatments by treatmentsVM.uiState.collectAsStateWithLifecycle()
    val elderScope = LocalElderPatientScope.current ?: resolveElderPatientScope(patients, elderSelection)
    // Keep inference observed for the whole screen in Cuidador; scrolling a lazy card must not cancel it.
    val summaryState = if (summary == null || isElderUser) CareSummaryState.Idle else summary.state.collectAsStateWithLifecycle().value
    val summaryPatient = (state as? UiState.Success)?.data?.patient?.id
    LaunchedEffect(isElderUser, summary, summaryPatient, state is UiState.Error, state == UiState.Empty) {
        if (!isElderUser && (state is UiState.Success || state is UiState.Error || state == UiState.Empty)) {
            summary?.selectPatient(summaryPatient)
        }
    }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val activeElderPatientId = elderScope.activePatientId
    LaunchedEffect(isElderUser, activeElderPatientId, selected) {
        if (isElderUser) {
            vm.selectExplicitPatient(activeElderPatientId)
            if (activeElderPatientId != null) {
                treatmentsVM.selectPatient(activeElderPatientId)
            }
        } else {
            // Null means "first available" in Cuidador selector, not "no patient".
            vm.selectPatient(selected)
            treatmentsVM.selectPatient(selected)
        }
    }
    val treatmentMap = (treatments as? UiState.Success)?.data.orEmpty()
        .filter { !isElderUser || it.patientId == activeElderPatientId }
        .associateBy { it.id }

    if (isElderUser) {
        ElderDashboardContent(
            elderScope = elderScope,
            state = state,
            onRetryPatients = patientsVM::retry,
            onRetryDashboard = vm::retry,
            treatmentMap = treatmentMap,
            treatmentsState = treatments,
            onRetryTreatments = treatmentsVM::retry,
            demoMode = demoMode,
            doseActions = doseActions,
            onTreatments = onTreatments,
            onAlerts = onAlerts,
            onDevice = onDevice,
        )
        return
    }

    var recordingCuidadorDose by remember { mutableStateOf<Pair<com.dante.dispensalud.domain.model.DoseEvent, Boolean>?>(null) }
    val activeCuidadorDialog = recordingCuidadorDose
    if (activeCuidadorDialog != null && doseActions != null) {
        ManualDoseDialog(
            dose = activeCuidadorDialog.first,
            omitted = activeCuidadorDialog.second,
            vm = doseActions,
            medicineLabel = treatmentMap[activeCuidadorDialog.first.treatmentId]?.medicamento,
            presentationProfile = PresentationProfile.CUIDADOR,
            onClose = { recordingCuidadorDose = null },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { ScreenHeading("Tu panel de cuidado", Formats.dayHeader(Formats.today())) }
        item {
            PatientDirectory(patients, patientsVM::retry) {
                PatientSelector(it, selected, { id -> selected = id }, "Primer paciente disponible")
            }
        }
        item {
            if (demoMode) InfoBanner("Datos locales de ejemplo · dispositivo de demostración", Icons.Outlined.Science)
        }
        when (val current = state) {
            UiState.Loading -> item { LoadingState() }
            UiState.Empty -> {
                item { EmptyState("Empieza por un paciente", "Registra un paciente para ver su panel.", actionLabel = "Ir a Pacientes", onAction = onPatients) }
                item { DsCard { PillBoxPreview() } }
            }
            is UiState.Error -> item { ErrorState(current.error, vm::retry) }
            is UiState.Success -> {
                val data = current.data
                if (!demoMode && summary != null) {
                    item { CareSummaryCard(data.patient.id, summaryState, summary::generate) }
                }
                item {
                    DsCard(onClick = { onTreatments(data.patient.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            PatientAvatar(data.patient.nombre, data.patient.foto, subject = "patient:${data.patient.id}")
                            Column(Modifier.weight(1f)) {
                                Text(data.patient.nombre, style = MaterialTheme.typography.titleLarge)
                                Text("${data.patient.edad} años · Ver tratamientos", color = DispensaludColors.TextSecondary)
                            }
                            Icon(Icons.Outlined.ChevronRight, null, tint = DispensaludColors.Primary)
                        }
                    }
                }
                item {
                    val now = rememberNow()
                    val duePendingDose = data.dosisDelDia.firstOrNull {
                        it.estado == DoseStatus.PENDING && !it.fechaHoraProgramada.isAfter(now)
                    }
                    SectionTitle("Próxima dosis")
                    val next = data.proximaDosis
                    if (next == null && duePendingDose == null) {
                        DsCard {
                            Text("No hay dosis futuras registradas.")
                            Text(
                                if (demoMode) "Los datos de ejemplo permanecen separados de tu cuenta."
                                else "Comprueba las fechas y horarios de tus tratamientos activos.",
                                color = DispensaludColors.TextSecondary,
                            )
                        }
                    } else if (next != null) {
                        DoseCard(next, treatmentMap[next.treatmentId])
                    }
                    if (duePendingDose != null && doseActions != null) {
                        val dueTreatment = treatmentMap[duePendingDose.treatmentId]
                        val dueModuleVisual = dueTreatment?.compartimento?.let { DispenserModulePalette.forSlot(it) }
                        Spacer(Modifier.height(10.dp))
                        DsCard(glow = true, borderColor = dueModuleVisual?.accent ?: DispensaludColors.Primary) {
                            StatusBadge("Dosis lista para confirmar", DispensaludColors.Warning)
                            if (dueModuleVisual != null) {
                                Spacer(Modifier.height(6.dp))
                                StatusBadge("Casilla ${dueModuleVisual.slot} · ${dueModuleVisual.colorName}", dueModuleVisual.accent)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                dueTreatment?.medicamento ?: "Medicamento programado",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                listOfNotNull(
                                    dueTreatment?.dosis?.takeIf { it.isNotBlank() },
                                    "Programada: ${Formats.time(duePendingDose.fechaHoraProgramada)}",
                                    dueTreatment?.compartimento?.let {
                                        val colorSuffix = DispenserModulePalette.forSlot(it)?.colorName?.let { name -> " ($name)" }.orEmpty()
                                        "Casilla $it$colorSuffix"
                                    },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = DispensaludColors.TextSecondary,
                            )
                            Spacer(Modifier.height(10.dp))
                            PrimaryButton(
                                text = "Ya tomé mi dosis",
                                onClick = { recordingCuidadorDose = duePendingDose to false },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                                icon = Icons.Outlined.CheckCircle,
                            )
                        }
                    }
                }
                item {
                    SectionTitle(if (demoMode) "Dispensador de demostración" else "Dispensador")
                    DsCard(glow = true) {
                        val device = data.dispositivo
                        if (!demoMode) {
                            PillBoxPreview()
                            Text(
                                "Abre Mi pastillero para controlar las 4 casillas físicas, luces LED, sensores y recordatorios.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = DispensaludColors.TextSecondary,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            if (onDevice != null) {
                                Spacer(Modifier.height(10.dp))
                                SecondaryButton("Ir a Control del dispensador", onDevice, Modifier.fillMaxWidth().heightIn(min = 52.dp), Icons.Outlined.Medication)
                            }
                        } else if (device == null) {
                            PillBoxPreview()
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                PillBoxImage(Modifier.width(64.dp).height(74.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("PillBox Pro · Demo", style = MaterialTheme.typography.titleMedium)
                                    Text("Batería de demostración · Sin medición real")
                                }
                            }
                            Text("Imagen de referencia · Sin dispositivo vinculado", style = MaterialTheme.typography.bodySmall, color = DispensaludColors.TextSecondary)
                            Spacer(Modifier.height(12.dp))
                            StatusBadge(
                                if (device.conectado) "Conectado (demo)" else "Desconectado (demo)",
                                if (device.conectado) DispensaludColors.Success else DispensaludColors.Warning,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text("Última sincronización: ${Formats.dateTime(device.ultimaSincronizacion)}", style = MaterialTheme.typography.bodySmall, color = DispensaludColors.TextSecondary)
                            Text("Stock registrado por compartimento", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                            if (device.pastillasRestantes.isEmpty()) Text("Stock desconocido")
                            device.pastillasRestantes.toSortedMap().forEach { (slot, count) -> Text("Compartimento $slot: $count pastillas") }
                            Text("Los demás compartimentos no tienen stock informado.", style = MaterialTheme.typography.bodySmall, color = DispensaludColors.TextSecondary)
                            Spacer(Modifier.height(12.dp))
                            SecondaryButton("Sincronizar demostración", vm::syncDevice, Modifier.fillMaxWidth(), Icons.Outlined.Sync, enabled = !operation.isRunning)
                            Text("Actualiza la fecha local; no consulta hardware real.", style = MaterialTheme.typography.bodySmall, color = DispensaludColors.TextSecondary)
                        }
                    }
                }
                if (operation is UiState.Loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (operation is UiState.Error) item { OperationErrorText((operation as UiState.Error).error) }
                if (demoMode && operation is UiState.Success) item { Text("Sincronización de demostración guardada.", color = DispensaludColors.Success) }
                if (treatments is UiState.Error) item { ErrorState((treatments as UiState.Error).error, treatmentsVM::retry) }
                item { SectionTitle("Dosis de hoy") }
                item {
                    val now = rememberNow()
                    val taken = data.dosisDelDia.count { !it.fechaHoraProgramada.isAfter(now) && it.estado in listOf(DoseStatus.TAKEN, DoseStatus.LATE) }
                    val due = data.dosisDebidasDelDia
                    DsCard {
                        Text("Progreso registrado hoy", style = MaterialTheme.typography.titleMedium)
                        Text("$taken tomas de $due dosis cuyo horario ya llegó")
                        if (due > 0) LinearProgressIndicator(progress = { (taken.toFloat() / due).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        Text("Las dosis futuras no cuentan como incumplidas. Las pendientes vencidas esperan confirmación.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (data.dosisDelDia.isEmpty()) item { DsCard { Text("No hay eventos registrados para hoy.") } }
                items(data.dosisDelDia, key = { "dose-${it.id}" }) { DoseCard(it, treatmentMap[it.treatmentId], actions = doseActions) }
                item { SectionTitle("Alertas recientes", trailing = { TextButton(onClick = onAlerts) { Text("Ver todas") } }) }
                if (data.alertasRecientes.isEmpty()) item { DsCard { Text("Sin alertas registradas.") } }
                items(data.alertasRecientes, key = { "alert-${it.id}" }) { AlertCard(it) }
            }
        }
    }
}

@Composable
private fun ElderDashboardContent(
    elderScope: ElderPatientScope,
    state: UiState<com.dante.dispensalud.domain.model.DashboardData>,
    onRetryPatients: () -> Unit,
    onRetryDashboard: () -> Unit,
    treatmentMap: Map<String, com.dante.dispensalud.domain.model.Treatment>,
    treatmentsState: UiState<List<com.dante.dispensalud.domain.model.Treatment>>,
    onRetryTreatments: () -> Unit,
    demoMode: Boolean,
    doseActions: DoseActionsViewModel?,
    onTreatments: (String) -> Unit,
    onAlerts: () -> Unit,
    onDevice: (() -> Unit)?,
) {
    val now = rememberNow()
    var recordingDose by remember { mutableStateOf<Pair<com.dante.dispensalud.domain.model.DoseEvent, Boolean>?>(null) }
    val activeSelectedPatientId = (elderScope as? ElderPatientScope.Selected)?.patient?.id
    val currentActiveSelectedId = rememberUpdatedState(activeSelectedPatientId)
    LaunchedEffect(activeSelectedPatientId, recordingDose) {
        val dialogDose = recordingDose?.first ?: return@LaunchedEffect
        if (activeSelectedPatientId == null || dialogDose.patientId != activeSelectedPatientId) {
            recordingDose = null
        }
    }
    val activeDialog = recordingDose?.takeIf { (dose, _) ->
        activeSelectedPatientId != null && dose.patientId == activeSelectedPatientId
    }
    if (activeDialog != null && doseActions != null) {
        ManualDoseDialog(
            dose = activeDialog.first,
            omitted = activeDialog.second,
            vm = doseActions,
            medicineLabel = treatmentMap[activeDialog.first.treatmentId]?.medicamento ?: "Medicamento programado",
            presentationProfile = PresentationProfile.USUARIO,
            canConfirm = {
                val liveId = currentActiveSelectedId.value
                liveId != null && activeDialog.first.patientId == liveId
            },
            onClose = { recordingDose = null },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        val selectedPatient = (elderScope as? ElderPatientScope.Selected)?.patient
        ScreenHeading(
            title = if (selectedPatient != null && selectedPatient.nombre.isNotBlank()) "Hola, ${selectedPatient.nombre}" else "Inicio",
            subtitle = Formats.dayHeader(Formats.today()),
        )
        if (demoMode) {
            InfoBanner("Datos locales de ejemplo", Icons.Outlined.Science)
        }
        when (elderScope) {
            ElderPatientScope.Loading -> LoadingState()
            is ElderPatientScope.Error -> ErrorState(elderScope.error, onRetryPatients)
            ElderPatientScope.NoPatients -> {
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
            ElderPatientScope.Unselected -> {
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
            is ElderPatientScope.Selected -> when (val current = state) {
                UiState.Loading, UiState.Empty -> LoadingState()
                is UiState.Error -> ErrorState(current.error, onRetryDashboard)
                is UiState.Success -> {
                    val data = current.data
                    if (data.patient.id != elderScope.patient.id) {
                        LoadingState()
                    } else {
                        val next = data.proximaDosis
                        val duePendingDose = data.dosisDelDia.firstOrNull {
                            it.estado == DoseStatus.PENDING && !it.fechaHoraProgramada.isAfter(now)
                        }
                        val latestConfirmedToday = data.dosisDelDia
                            .filter { it.estado in setOf(DoseStatus.TAKEN, DoseStatus.LATE) }
                            .maxByOrNull { it.fechaHoraReal ?: it.fechaHoraProgramada }

                        // 1. Protagonist Card: Próximo recordatorio + Botón grande "Ya tomé mi dosis"
                        SectionTitle("Próximo recordatorio")
                        val featuredDose = duePendingDose ?: next
                        val featuredTreatment = featuredDose?.let { treatmentMap[it.treatmentId] }
                        val featuredModuleVisual = featuredTreatment?.compartimento?.let { DispenserModulePalette.forSlot(it) }
                        DsCard(
                            glow = true,
                            borderColor = featuredModuleVisual?.accent ?: DispensaludColors.Primary,
                            contentPadding = PaddingValues(22.dp),
                        ) {
                            if (latestConfirmedToday != null) {
                                val confirmedMed = treatmentMap[latestConfirmedToday.treatmentId]?.medicamento ?: "Medicamento"
                                val confirmedTime = Formats.time(latestConfirmedToday.fechaHoraReal ?: latestConfirmedToday.fechaHoraProgramada)
                                val confirmedLabel = if (latestConfirmedToday.estado == DoseStatus.LATE) "Toma tardía confirmada" else "Toma confirmada"
                                StatusBadge(
                                    text = "$confirmedLabel hoy · $confirmedMed ($confirmedTime)",
                                    color = DispensaludColors.Success,
                                    icon = Icons.Outlined.CheckCircle,
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                            if (featuredDose == null) {
                                Text(
                                    "No hay próximos recordatorios programados",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 23.sp, lineHeight = 30.sp),
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Consulta tus medicamentos y horarios en Mis medicamentos.",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 28.sp),
                                    color = DispensaludColors.TextSecondary,
                                )
                                Spacer(Modifier.height(14.dp))
                                SecondaryButton(
                                    text = "Ver mis medicamentos",
                                    onClick = { onTreatments(data.patient.id) },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
                                    icon = Icons.Outlined.MedicalServices,
                                )
                            } else {
                                Text(
                                    text = featuredTreatment?.medicamento ?: "Medicamento programado",
                                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp, lineHeight = 34.sp),
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "Hora: ${Formats.time(featuredDose.fechaHoraProgramada)}",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp, lineHeight = 32.sp),
                                    color = DispensaludColors.Primary,
                                    fontWeight = FontWeight.Bold,
                                )
                                if (featuredTreatment != null) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "Dosis: ${featuredTreatment.dosis}",
                                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 28.sp),
                                    )
                                    if (featuredModuleVisual != null) {
                                        Spacer(Modifier.height(6.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clip(CircleShape)
                                                    .background(featuredModuleVisual.accent)
                                                    .border(1.dp, DispensaludColors.TextPrimary.copy(alpha = 0.4f), CircleShape),
                                            )
                                            Text(
                                                text = "Casilla ${featuredModuleVisual.slot} de 4 · ${featuredModuleVisual.colorName}",
                                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 28.sp),
                                                color = featuredModuleVisual.accent,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = "Compartimento anterior ${featuredTreatment.compartimento} (reasignar a 1-4)",
                                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 28.sp),
                                            color = DispensaludColors.Warning,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                if (duePendingDose != null && doseActions != null) {
                                    Text(
                                        "Retirar la pastilla del pastillero solo estima el stock. Pulsa el botón para confirmar tu toma:",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 17.sp, lineHeight = 23.sp),
                                        color = DispensaludColors.TextSecondary,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    PrimaryButton(
                                        text = "Ya tomé mi dosis",
                                        onClick = { recordingDose = duePendingDose to false },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                                        icon = Icons.Outlined.CheckCircle,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    SecondaryButton(
                                        text = "Registrar omisión",
                                        onClick = { recordingDose = duePendingDose to true },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                                        icon = Icons.Outlined.HighlightOff,
                                    )
                                } else if (doseActions != null) {
                                    PrimaryButton(
                                        text = "Ya tomé mi dosis",
                                        onClick = {},
                                        enabled = false,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                                        icon = Icons.Outlined.Schedule,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "Se habilitará al llegar el horario programado (${Formats.time(featuredDose.fechaHoraProgramada)}).",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 17.sp),
                                        color = DispensaludColors.TextSecondary,
                                    )
                                }
                            }
                        }

                        // 2. Three Large Action Tiles: Mis medicamentos, Mi pastillero, Mis avisos
                        val unreadCount = data.alertasRecientes.count { !it.leida }
                        ElderQuickAccessSection(
                            unreadAlerts = unreadCount,
                            onMedicamentos = { onTreatments(data.patient.id) },
                            onPastillero = { onDevice?.invoke() },
                            onAvisos = onAlerts,
                        )

                        if (treatmentsState is UiState.Error) {
                            ErrorState(treatmentsState.error, onRetryTreatments)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ElderQuickAccessSection(
    unreadAlerts: Int,
    onMedicamentos: () -> Unit,
    onPastillero: () -> Unit,
    onAvisos: () -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val useTwoColumns = maxWidth >= 460.dp && fontScale < 1.25f
        val avisosSubtitle = if (unreadAlerts > 0) "$unreadAlerts pendientes por revisar" else "Ver avisos y recordatorios"
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (useTwoColumns) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ElderActionTile(
                        title = "Mis medicamentos",
                        subtitle = "Horarios y dosis",
                        icon = Icons.Outlined.MedicalServices,
                        onClick = onMedicamentos,
                        modifier = Modifier.weight(1f),
                    )
                    ElderActionTile(
                        title = "Mi pastillero",
                        subtitle = "Casillas 1 a 4",
                        icon = Icons.Outlined.Medication,
                        onClick = onPastillero,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                ElderActionTile(
                    title = "Mis medicamentos",
                    subtitle = "Consultar horarios y dosis",
                    icon = Icons.Outlined.MedicalServices,
                    onClick = onMedicamentos,
                    modifier = Modifier.fillMaxWidth(),
                )
                ElderActionTile(
                    title = "Mi pastillero",
                    subtitle = "Ver las 4 casillas y el equipo",
                    icon = Icons.Outlined.Medication,
                    onClick = onPastillero,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ElderActionTile(
                title = "Mis avisos",
                subtitle = avisosSubtitle,
                icon = Icons.Outlined.Notifications,
                onClick = onAvisos,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ElderActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fontScale = LocalDensity.current.fontScale
    DsCard(
        modifier = modifier.heightIn(min = 84.dp),
        onClick = onClick,
        borderColor = DispensaludColors.Primary.copy(alpha = 0.55f),
        contentPadding = PaddingValues(if (fontScale >= 1.5f) 14.dp else 18.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compactRow = maxWidth < 280.dp || fontScale >= 1.75f
            if (compactRow) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        GlowIcon(icon = icon, size = 48.dp)
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = DispensaludColors.Primary,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Text(
                        text = title,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp),
                        fontWeight = FontWeight.Bold,
                        softWrap = true,
                    )
                    Text(
                        text = subtitle,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 24.sp),
                        color = DispensaludColors.TextSecondary,
                        softWrap = true,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    GlowIcon(icon = icon, size = 54.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = title,
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp),
                            fontWeight = FontWeight.Bold,
                            softWrap = true,
                        )
                        Text(
                            text = subtitle,
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 24.sp),
                            color = DispensaludColors.TextSecondary,
                            softWrap = true,
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = DispensaludColors.Primary,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
    }
}
