package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.util.Formats
import com.dante.dispensalud.viewmodel.*
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.model.DoseStatus

@Composable
fun DashboardScreen(vm: DashboardViewModel, patientsVM: PatientsViewModel, treatmentsVM: TreatmentViewModel,
    onPatients: () -> Unit, onTreatments: (String) -> Unit, onAlerts: () -> Unit, demoMode: Boolean = true, doseActions: DoseActionsViewModel? = null,
    summary: CareSummaryViewModel? = null, onDevice: (() -> Unit)? = null,
    presentationProfile: PresentationProfile = LocalPresentationProfile.current) {
    val isElderUser = presentationProfile == PresentationProfile.USUARIO
    var showAdvanced by rememberSaveable(isElderUser) { mutableStateOf(!isElderUser) }
    val state by vm.uiState.collectAsStateWithLifecycle()
    // Keep inference observed for the whole screen; scrolling a lazy card must not cancel it.
    val summaryState=if(summary==null) CareSummaryState.Idle else summary.state.collectAsStateWithLifecycle().value
    val summaryPatient=(state as? UiState.Success)?.data?.patient?.id
    LaunchedEffect(summary,summaryPatient,state is UiState.Error,state == UiState.Empty) {
        if(state is UiState.Success || state is UiState.Error || state == UiState.Empty)
            summary?.selectPatient(summaryPatient)
    }
    val operation by vm.operationState.collectAsStateWithLifecycle()
    val patients by patientsVM.uiState.collectAsStateWithLifecycle()
    val treatments by treatmentsVM.uiState.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(selected) {
        // Null means "first available" in this selector, not "no patient".
        // The resolved DashboardData.patient above is the sole summary authority,
        // including when this screen returns with a retained successful state.
        vm.selectPatient(selected)
        treatmentsVM.selectPatient(selected)
    }
    val treatmentMap = (treatments as? UiState.Success)?.data.orEmpty().associateBy { it.id }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(if (isElderUser) 20.dp else 16.dp),
    ) {
        item {
            ScreenHeading(
                "Tu panel de cuidado",
                if (isElderUser) "Tus medicamentos y próximo recordatorio · ${Formats.dayHeader(Formats.today())}"
                else Formats.dayHeader(Formats.today()),
            )
        }
        if (isElderUser) {
            item {
                StatusBadge("Perfil Usuario · Lectura fácil y botones amplios", DispensaludColors.Primary, Icons.Outlined.AccessibilityNew)
            }
        }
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
                if (isElderUser) {
                    item {
                        SectionTitle("Próximo recordatorio")
                        val next = data.proximaDosis
                        DsCard(glow = true, borderColor = DispensaludColors.Primary) {
                            Text("Próxima dosis", style = MaterialTheme.typography.titleMedium, color = DispensaludColors.Primary)
                            Spacer(Modifier.height(6.dp))
                            if (next == null) {
                                Text("Hoy no tienes más recordatorios pendientes.", style = MaterialTheme.typography.headlineSmall)
                                Text(
                                    "Si necesitas revisar tus medicamentos, toca el botón de tratamientos.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = DispensaludColors.TextSecondary,
                                )
                            } else {
                                val nextTreatment = treatmentMap[next.treatmentId]
                                Text(
                                    nextTreatment?.medicamento ?: "Medicamento programado",
                                    style = MaterialTheme.typography.headlineMedium,
                                )
                                if (nextTreatment != null) {
                                    Text(nextTreatment.dosis, style = MaterialTheme.typography.titleLarge, color = DispensaludColors.TextSecondary)
                                    Text(
                                        if (nextTreatment.compartimento in 1..4) "Abrir casilla física ${nextTreatment.compartimento} de 4"
                                        else "Compartimento anterior ${nextTreatment.compartimento}: requiere cambiar a casilla 1 a 4",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (nextTreatment.compartimento in 1..4) DispensaludColors.Primary else DispensaludColors.Warning,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Horario: ${Formats.dateTime(next.fechaHoraProgramada)}",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                            }
                            if (!demoMode && onDevice != null) {
                                Spacer(Modifier.height(14.dp))
                                PrimaryButton(
                                    text = "Abrir Mi pastillero",
                                    onClick = onDevice,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
                                    icon = Icons.Outlined.Medication,
                                )
                            }
                        }
                    }
                }
                if (!demoMode && summary != null && !isElderUser) {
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
                if (!isElderUser) {
                    item {
                        SectionTitle("Próxima dosis")
                        val next = data.proximaDosis
                        if (next == null) DsCard { Text("No hay dosis futuras registradas."); Text(if(demoMode) "Los datos de ejemplo permanecen separados de tu cuenta." else "Comprueba las fechas y horarios de tus tratamientos activos.", color = DispensaludColors.TextSecondary) }
                        else DoseCard(next, treatmentMap[next.treatmentId])
                    }
                }
                item {
                    SectionTitle(if (demoMode) "Dispensador de demostración" else "Dispensador")
                    DsCard(glow = true) {
                        val device = data.dispositivo
                        if (!demoMode) {
                            PillBoxPreview()
                            Text("Abre Mi pastillero para controlar las 4 casillas físicas, luces LED, sensores y recordatorios.", style = MaterialTheme.typography.bodyMedium,
                                color = DispensaludColors.TextSecondary, modifier = Modifier.padding(top = 8.dp))
                            if (onDevice != null) {
                                Spacer(Modifier.height(10.dp))
                                SecondaryButton("Ir a Control del dispensador", onDevice, Modifier.fillMaxWidth().heightIn(min = if (isElderUser) 56.dp else 52.dp), Icons.Outlined.Medication)
                            }
                        }
                        else if (device == null) PillBoxPreview()
                        else {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                PillBoxImage(Modifier.width(64.dp).height(74.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("PillBox Pro · Demo", style = MaterialTheme.typography.titleMedium)
                                    Text("Batería de demostración · Sin medición real")
                                }
                            }
                            Text("Imagen de referencia · Sin dispositivo vinculado", style = MaterialTheme.typography.bodySmall, color = DispensaludColors.TextSecondary)
                            Spacer(Modifier.height(12.dp))
                            StatusBadge(if (device.conectado) "Conectado (demo)" else "Desconectado (demo)",
                                if (device.conectado) DispensaludColors.Success else DispensaludColors.Warning)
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
                    val now=rememberNow()
                    val taken=data.dosisDelDia.count { !it.fechaHoraProgramada.isAfter(now) && it.estado in listOf(DoseStatus.TAKEN,DoseStatus.LATE) }
                    val due=data.dosisDebidasDelDia
                    DsCard {
                        Text("Progreso registrado hoy",style=MaterialTheme.typography.titleMedium)
                        Text("$taken tomas de $due dosis cuyo horario ya llegó", style = if (isElderUser) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
                        if(due > 0) LinearProgressIndicator(progress={ (taken.toFloat()/due).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth().padding(vertical=8.dp))
                        Text("Las dosis futuras no cuentan como incumplidas. Las pendientes vencidas esperan confirmación.",style=MaterialTheme.typography.bodySmall)
                    }
                }
                if (data.dosisDelDia.isEmpty()) item { DsCard { Text("No hay eventos registrados para hoy.") } }
                items(data.dosisDelDia, key = { "dose-${it.id}" }) { DoseCard(it, treatmentMap[it.treatmentId], actions=doseActions) }
                item { SectionTitle("Alertas recientes", trailing = { TextButton(onClick = onAlerts) { Text("Ver todas") } }) }
                if (data.alertasRecientes.isEmpty()) item { DsCard { Text("Sin alertas registradas.") } }
                items(data.alertasRecientes, key = { "alert-${it.id}" }) { AlertCard(it) }
                if (isElderUser && !demoMode && summary != null) {
                    item {
                        DsCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Opciones avanzadas", style = MaterialTheme.typography.titleMedium)
                                TextButton(onClick = { showAdvanced = !showAdvanced }) {
                                    Text(if (showAdvanced) "Ocultar opciones avanzadas" else "Mostrar opciones avanzadas")
                                }
                            }
                            if (showAdvanced) {
                                Spacer(Modifier.height(8.dp))
                                CareSummaryCard(data.patient.id, summaryState, summary::generate)
                            } else {
                                Text(
                                    "Aquí puedes consultar el resumen informativo con inteligencia artificial y detalles técnicos.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = DispensaludColors.TextSecondary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
