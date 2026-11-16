package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.domain.model.AlertType
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.viewmodel.*

@Composable
fun AlertsScreen(vm: AlertsViewModel, patientsVM: PatientsViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val operation by vm.operationState.collectAsStateWithLifecycle()
    val patients by patientsVM.uiState.collectAsStateWithLifecycle()
    var patientId by rememberSaveable { mutableStateOf<String?>(null) }
    var readFilter by rememberSaveable { mutableIntStateOf(0) }
    var typeFilter by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(patientId) { vm.selectPatient(patientId) }
    val patientMap = (patients as? UiState.Success)?.data.orEmpty().associateBy { it.id }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { ScreenHeading("Centro de alertas", "Avisos guardados del prototipo.") }
        item { PatientDirectory(patients, patientsVM::retry) { PatientSelector(it, patientId, { id -> patientId = id }) } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Todas", "Sin leer", "Leídas").forEachIndexed { index, title ->
                        FilterChip(readFilter == index, { readFilter = index }, label = { Text(title) })
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(typeFilter == null, { typeFilter = null }, label = { Text("Todos los tipos") })
                    AlertType.entries.forEach { type ->
                        FilterChip(
                            selected = typeFilter == type.name,
                            onClick = { typeFilter = type.name },
                            label = { Text(stringResource(type.visual().filterLabel)) },
                        )
                    }
                }
            }
        }
        if (operation is UiState.Loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (operation is UiState.Error) item { OperationErrorText((operation as UiState.Error).error) }
        when (val current = state) {
            UiState.Loading -> item { LoadingState() }
            UiState.Empty -> item { EmptyState("Sin alertas", "No hay alertas registradas para esta selección.") }
            is UiState.Error -> item { ErrorState(current.error, vm::retry) }
            is UiState.Success -> {
                val visible = current.data.filter { alert ->
                    (readFilter == 0 || (readFilter == 2) == alert.leida) &&
                        (typeFilter == null || alert.tipo.name == typeFilter)
                }
                if (visible.isEmpty()) item {
                    EmptyState(
                        title = "Sin alertas en esta vista",
                        message = "Prueba con otro filtro de lectura.",
                        actionLabel = "Mostrar todas",
                        onAction = { readFilter = 0; typeFilter = null },
                    )
                }
                items(visible, key = { it.id }) { AlertCard(it, patientMap[it.patientId]?.nombre, onRead = { vm.markRead(it.id) }, busy = operation.isRunning) }
            }
        }
    }
}
