package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.theme.DispenserModulePalette
import com.dante.dispensalud.ui.util.Formats
import com.dante.dispensalud.viewmodel.UiState
import com.dante.dispensalud.viewmodel.DoseActionsViewModel
import java.time.Instant
import kotlinx.coroutines.delay

@Composable
internal fun ScreenHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(subtitle, color = DispensaludColors.TextSecondary)
    }
}

@Composable
internal fun PatientSelector(patients: List<Patient>, selectedId: String?, onSelect: (String?) -> Unit, allLabel: String = "Todos los pacientes") {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(patients.find { it.id == selectedId }?.nombre ?: allLabel, modifier = Modifier.weight(1f))
            Icon(Icons.Outlined.ExpandMore, null)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(allLabel) }, onClick = { onSelect(null); expanded = false })
            patients.forEach { patient ->
                DropdownMenuItem(text = { Text(patient.nombre) }, onClick = { onSelect(patient.id); expanded = false })
            }
        }
    }
}

@Composable
internal fun PatientDirectory(state: UiState<List<Patient>>, onRetry: () -> Unit, content: @Composable (List<Patient>) -> Unit) {
    when (state) {
        UiState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
        is UiState.Error -> ErrorState(state.error, onRetry)
        UiState.Empty -> Text("Aún no hay pacientes registrados.", color = DispensaludColors.TextSecondary)
        is UiState.Success -> content(state.data)
    }
}

@Composable
internal fun rememberNow(): Instant {
    val now by produceState(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)) {
        while (true) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { delay(30_000) }
            value = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        }
    }
    return now
}

@Composable
internal fun DoseCard(dose: DoseEvent, treatment: Treatment?, patientName: String? = null, actions: DoseActionsViewModel? = null) {
    val now = rememberNow()
    val visual = dose.visual(now)
    var recording by remember(dose.id) { mutableStateOf<Boolean?>(null) }
    if(recording != null && actions != null) ManualDoseDialog(dose,requireNotNull(recording),actions) { recording=null }
    DsCard {
        Text(treatment?.medicamento ?: "Tratamiento registrado", style = MaterialTheme.typography.titleMedium)
        if (patientName != null) Text(patientName, color = DispensaludColors.TextSecondary)
        treatment?.let {
            val moduleVisual = DispenserModulePalette.forSlot(it.compartimento)
            Text(it.dosis, color = DispensaludColors.TextSecondary)
            if (moduleVisual != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(moduleVisual.accent)
                            .border(1.dp, DispensaludColors.TextPrimary.copy(alpha = 0.35f), CircleShape),
                    )
                    Text(
                        "Casilla física ${moduleVisual.slot} de ${DataConventions.PHYSICAL_COMPARTMENT_COUNT} · ${moduleVisual.colorName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = moduleVisual.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Text(
                    "Compartimento anterior ${it.compartimento}: requiere reasignación a casilla 1 a 4",
                    style = MaterialTheme.typography.bodySmall,
                    color = DispensaludColors.Warning,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(Formats.dateTime(dose.fechaHoraProgramada), style = MaterialTheme.typography.titleSmall)
        dose.fechaHoraReal?.let { Text("Toma registrada: ${Formats.dateTime(it)}", style = MaterialTheme.typography.bodySmall) }
        Spacer(Modifier.height(8.dp))
        StatusBadge(stringResource(visual.label), visual.color, visual.icon)
        if(dose.recordSource == DoseRecordSource.MANUAL) Text("Registro manual",style=MaterialTheme.typography.bodySmall)
        if(actions != null && dose.estado == DoseStatus.PENDING && !dose.fechaHoraProgramada.isAfter(now)) {
            SecondaryButton("Registrar toma",{recording=false},Modifier.fillMaxWidth().padding(top=8.dp))
            TextButton(onClick={recording=true},modifier=Modifier.fillMaxWidth()) { Text("Registrar omisión") }
        }
    }
}

@Composable
internal fun AlertCard(alert: AppAlert, patientName: String? = null, onRead: (() -> Unit)? = null, busy: Boolean = false) {
    val visual = alert.tipo.visual()
    DsCard(borderColor = if (alert.leida) DispensaludColors.Border else visual.color.copy(alpha = 0.5f)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlowIcon(visual.icon, tint = visual.color)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(visual.title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    StatusBadge(stringResource(visual.severity), visual.color)
                }
                patientName?.let { Text(it, color = DispensaludColors.TextSecondary) }
                Text(alert.mensaje)
                Text(Formats.dateTime(alert.fecha), style = MaterialTheme.typography.bodySmall, color = DispensaludColors.TextSecondary)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (alert.leida) StatusBadge("Leída", DispensaludColors.TextSecondary)
        else if (onRead != null) SecondaryButton("Marcar como leída", { if (!busy) onRead() }, enabled = !busy, modifier = Modifier.fillMaxWidth())
        else StatusBadge("Sin leer", visual.color)
    }
}
