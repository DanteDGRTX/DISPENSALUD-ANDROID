package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.util.Formats
import com.dante.dispensalud.viewmodel.*

@Composable
fun TreatmentsScreen(patientId: String, vm: TreatmentViewModel, patientsVM: PatientsViewModel, onAdd: () -> Unit, onEdit: (String) -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val patients by patientsVM.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(patientId) { vm.selectPatient(patientId) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { ScreenHeading("Detalle del paciente", "Información y tratamientos locales.") }
        item {
            PatientDirectory(patients, patientsVM::retry) { list ->
                val patient = list.find { it.id == patientId }
                if (patient == null) EmptyState("Paciente no disponible", "Vuelve a la lista de pacientes.")
                else DsCard {
                    PatientAvatar(patient.nombre, patient.foto, size = 64.dp)
                    Text(patient.nombre, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
                    Text("${patient.edad} años", color = DispensaludColors.TextSecondary)
                    Text("Contacto de emergencia", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                    Text(patient.contactoEmergencia)
                    if (patient.notas.isNotBlank()) { Text("Notas", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp)); Text(patient.notas) }
                }
            }
        }
        item { SectionTitle("Tratamientos") }
        item { PrimaryButton("Agregar tratamiento", onAdd, Modifier.fillMaxWidth(), Icons.Outlined.Add) }
        item { InfoBanner("Escaneo de recetas e IA pendientes. Puedes registrar el tratamiento manualmente.", Icons.Outlined.DocumentScanner) }
        when (val current = state) {
            UiState.Loading -> item { LoadingState() }
            UiState.Empty -> item { EmptyState("Sin tratamientos", "Registra manualmente el primer tratamiento de este paciente.") }
            is UiState.Error -> item { ErrorState(current.error, vm::retry) }
            is UiState.Success -> items(current.data, key = { it.id }) { treatment ->
                DsCard {
                    Text(treatment.medicamento, style = MaterialTheme.typography.titleLarge)
                    Text(treatment.dosis, color = DispensaludColors.TextSecondary)
                    Spacer(Modifier.height(12.dp))
                    StatusBadge(if (treatment.activo) "Activo" else "Inactivo", if (treatment.activo) DispensaludColors.Success else DispensaludColors.TextSecondary)
                    Text("Horarios: ${treatment.horarios.sorted().joinToString { Formats.time(it) }}", modifier = Modifier.padding(top = 12.dp))
                    Text("Compartimento ${treatment.compartimento} de 28")
                    Text("Desde ${Formats.date(treatment.fechaInicio)}")
                    Text(treatment.fechaFin?.let { "Hasta ${Formats.date(it)}" } ?: "Sin fecha final", color = DispensaludColors.TextSecondary)
                    SecondaryButton("Editar tratamiento", { onEdit(treatment.id) }, Modifier.fillMaxWidth().padding(top = 12.dp), Icons.Outlined.Edit)
                }
            }
        }
    }
}
