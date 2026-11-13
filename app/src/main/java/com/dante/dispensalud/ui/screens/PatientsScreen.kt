package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.util.matchesSearch
import com.dante.dispensalud.viewmodel.*

@Composable
fun PatientsScreen(vm: PatientsViewModel, onAdd: () -> Unit, onPatient: (String) -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var search by rememberSaveable { mutableStateOf("") }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { ScreenHeading("Pacientes", "Acompaña su cuidado diario.") }
        item { PrimaryButton("Agregar paciente", onAdd, Modifier.fillMaxWidth(), Icons.Outlined.Add) }
        item { OutlinedTextField(search, { search = it }, label = { Text("Buscar por nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        when (val current = state) {
            UiState.Loading -> item { LoadingState() }
            UiState.Empty -> item { EmptyState("Aún no hay pacientes", "Agrega el primer paciente para registrar sus tratamientos.", actionLabel = "Agregar paciente", onAction = onAdd) }
            is UiState.Error -> item { ErrorState(current.error, vm::retry) }
            is UiState.Success -> {
                val visible = current.data.filter { matchesSearch(it.nombre, search) }
                if (visible.isEmpty()) item { EmptyState("Sin coincidencias", "Prueba con otro nombre.") }
                items(visible, key = { it.id }) { patient ->
                    DsCard(onClick = { onPatient(patient.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            PatientAvatar(patient.nombre, patient.foto)
                            Column(Modifier.weight(1f)) {
                                Text(patient.nombre, style = MaterialTheme.typography.titleMedium)
                                Text("${patient.edad} años", color = DispensaludColors.TextSecondary)
                                Text("Ver tratamientos", color = DispensaludColors.Primary, style = MaterialTheme.typography.labelMedium)
                            }
                            Icon(Icons.Outlined.ChevronRight, null)
                        }
                    }
                }
            }
        }
    }
}
