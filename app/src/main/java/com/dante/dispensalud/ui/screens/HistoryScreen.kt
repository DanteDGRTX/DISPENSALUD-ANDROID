package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.domain.model.DoseStatus
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.util.parseFormDate
import com.dante.dispensalud.viewmodel.*
import java.util.Locale

@Composable
fun HistoryScreen(vm: HistoryViewModel, patientsVM: PatientsViewModel, treatmentsVM: TreatmentViewModel, doseActions: DoseActionsViewModel? = null) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val patients by patientsVM.uiState.collectAsStateWithLifecycle()
    val treatments by treatmentsVM.uiState.collectAsStateWithLifecycle()
    var patientId by rememberSaveable { mutableStateOf<String?>(null) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var from by rememberSaveable { mutableStateOf("") }
    var until by rememberSaveable { mutableStateOf("") }
    var appliedPatient by rememberSaveable { mutableStateOf<String?>(null) }
    var appliedStatus by rememberSaveable { mutableStateOf<String?>(null) }
    var appliedFrom by rememberSaveable { mutableStateOf("") }
    var appliedUntil by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val patientMap = (patients as? UiState.Success)?.data.orEmpty().associateBy { it.id }
    val treatmentMap = (treatments as? UiState.Success)?.data.orEmpty().associateBy { it.id }
    val hasActiveFilters = appliedPatient != null || appliedStatus != null || appliedFrom.isNotBlank() || appliedUntil.isNotBlank()
    val applyFilters = {
        try {
            val first = from.takeIf { it.isNotBlank() }?.let { parseFormDate(it, "Desde") }
            val last = until.takeIf { it.isNotBlank() }?.let { parseFormDate(it, "Hasta") }
            require(first == null || last == null || !last.isBefore(first)) { "La fecha final debe ser igual o posterior a la inicial" }
            keyboard?.hide()
            focus.clearFocus()
            appliedPatient = patientId; appliedStatus = status; appliedFrom = from; appliedUntil = until
            error = null; expanded = false
        } catch (invalid: IllegalArgumentException) { error = invalid.message }
    }
    val clearFilters = {
        keyboard?.hide()
        focus.clearFocus()
        patientId = null; status = null; from = ""; until = ""
        appliedPatient = null; appliedStatus = null; appliedFrom = ""; appliedUntil = ""
        error = null; expanded = false; vm.clearFilters()
    }
    LaunchedEffect(appliedPatient, appliedStatus, appliedFrom, appliedUntil) {
        vm.setFilters(appliedPatient, appliedFrom.takeIf { it.isNotBlank() }?.let { parseFormDate(it, "Desde") },
            appliedUntil.takeIf { it.isNotBlank() }?.let { parseFormDate(it, "Hasta") }, appliedStatus?.let(DoseStatus::valueOf))
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { ScreenHeading("Historial", "Eventos registrados · horario de Lima") }
        item {
            DsCard {
                SectionTitle("Filtros", trailing = { TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Ocultar" else "Mostrar") } })
                Text(if (!hasActiveFilters) "Todos los eventos" else "Filtros aplicados", color = DispensaludColors.TextSecondary)
                if (expanded) {
                    PatientDirectory(patients, patientsVM::retry) { PatientSelector(it, patientId, { id -> patientId = id }) }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(status == null, { status = null }, label = { Text("Todos") })
                        DoseStatus.entries.forEach { value ->
                            FilterChip(status == value.name, { status = value.name }, label = { Text(if (value == DoseStatus.PENDING) "Pendientes" else stringResource(value.filterVisual().label)) })
                        }
                    }
                    OutlinedTextField(
                        value = from,
                        onValueChange = { from = it; error = null },
                        label = { Text("Desde (AAAA-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = until,
                        onValueChange = { until = it; error = null },
                        label = { Text("Hasta (AAAA-MM-DD)") },
                        supportingText = { Text("Fechas inclusivas. Vacío: sin límite.") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { applyFilters() }),
                    )
                    if (error != null) Text(error.orEmpty(), color = DispensaludColors.Error)
                    PrimaryButton("Aplicar filtros", applyFilters, Modifier.fillMaxWidth())
                }
                TextButton(onClick = clearFilters) { Text("Limpiar filtros") }
            }
        }
        if (!expanded && patients is UiState.Error) item { ErrorState((patients as UiState.Error).error, patientsVM::retry) }
        when (val current = state) {
            UiState.Loading -> item { LoadingState() }
            UiState.Empty -> item {
                EmptyState(
                    title = "Sin eventos para mostrar",
                    message = "No hay dosis registradas que coincidan con estos filtros. En la cuenta se generan eventos futuros para los tratamientos activos.",
                    actionLabel = if (hasActiveFilters) "Limpiar filtros" else null,
                    onAction = if (hasActiveFilters) clearFilters else null,
                )
            }
            is UiState.Error -> item { ErrorState(current.error, vm::retry) }
            is UiState.Success -> {
                item {
                    DsCard {
                        Text("Adherencia registrada", style = MaterialTheme.typography.titleMedium)
                        val adherence = current.data.adherencia
                        Text(adherence.porcentaje?.let { String.format(Locale.forLanguageTag("es-PE"), "%.0f%%", it) } ?: "Sin oportunidades vencidas", style = MaterialTheme.typography.headlineLarge, color = DispensaludColors.Primary)
                        Text("${adherence.dosisTomadas} tomadas de ${adherence.dosisVencidas} dosis cuyo horario ya llegó.")
                        Text("${adherence.omitidas} omitidas · ${adherence.pendientesVencidas} pendientes vencidas")
                        adherence.porcentaje?.let { value -> LinearProgressIndicator(progress={ (value/100).toFloat().coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth().padding(vertical=10.dp)) }
                        Text("Calculada por paciente y fechas; incluye tomas tardías. El filtro de estado solo cambia la lista. No es una evaluación clínica.", style = MaterialTheme.typography.bodySmall, color = DispensaludColors.TextSecondary)
                    }
                }
                if (treatments is UiState.Error) item { ErrorState((treatments as UiState.Error).error, treatmentsVM::retry) }
                items(current.data.dosis, key = { it.id }) { DoseCard(it, treatmentMap[it.treatmentId], patientMap[it.patientId]?.nombre, actions=doseActions) }
            }
        }
    }
}
