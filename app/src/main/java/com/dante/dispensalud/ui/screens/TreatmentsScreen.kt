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
fun TreatmentsScreen(patientId: String, vm: TreatmentViewModel, patientsVM: PatientsViewModel, onAdd: () -> Unit, onEdit: (String) -> Unit, onEditPatient: (() -> Unit)? = null) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val patients by patientsVM.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(patientId) { vm.selectPatient(patientId) }
    val currentPatient = (patients as? UiState.Success)?.data?.find { it.id == patientId }
    val canAddTreatment = currentPatient != null || patients is UiState.Loading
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
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            DsCard {
                                PatientAvatar(patient.nombre, patient.foto, size = 64.dp, subject = "patient:${patient.id}")
                                Text(patient.nombre, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
                                Text("${patient.edad} años", color = DispensaludColors.TextSecondary)
                                Text("Contacto de emergencia", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                                Text(patient.contactoEmergencia)
                                if (patient.notas.isNotBlank()) {
                                    Text("Notas", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                                    Text(patient.notas)
                                }
                                if (onEditPatient != null) SecondaryButton("Editar paciente", onEditPatient,
                                    Modifier.fillMaxWidth().padding(top=12.dp), Icons.Outlined.Edit)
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
                DsCard {
                    Text(treatment.medicamento, style = MaterialTheme.typography.titleLarge)
                    Text(treatment.dosis, color = DispensaludColors.TextSecondary)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusBadge(if (treatment.activo) "Activo" else "Inactivo", if (treatment.activo) DispensaludColors.Success else DispensaludColors.TextSecondary)
                        if (treatment.compartimento !in 1..4) {
                            StatusBadge("Reasignar a casilla 1 a 4", DispensaludColors.Warning, Icons.Outlined.WarningAmber)
                        }
                    }
                    Text("Horarios: ${treatment.horarios.sorted().joinToString { Formats.time(it) }}", modifier = Modifier.padding(top = 12.dp))
                    Text(
                        if (treatment.compartimento in 1..4) {
                            "Casilla ${treatment.compartimento} de 4"
                        } else {
                            "Compartimento anterior ${treatment.compartimento}: requiere reasignación a casilla 1 a 4"
                        },
                        color = if (treatment.compartimento in 1..4) DispensaludColors.TextPrimary else DispensaludColors.Warning,
                    )
                    Text("Desde ${Formats.date(treatment.fechaInicio)}")
                    Text(treatment.fechaFin?.let { "Hasta ${Formats.date(it)}" } ?: "Sin fecha final", color = DispensaludColors.TextSecondary)
                    SecondaryButton("Editar tratamiento", { onEdit(treatment.id) }, Modifier.fillMaxWidth().padding(top = 12.dp), Icons.Outlined.Edit)
                }
            }
        }
    }
}
