package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.model.AlertType
import com.dante.dispensalud.domain.model.AppAlert
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.util.Formats
import com.dante.dispensalud.viewmodel.*

@Composable
fun AlertsScreen(
    vm: AlertsViewModel,
    patientsVM: PatientsViewModel,
    presentationProfile: PresentationProfile = LocalPresentationProfile.current,
) {
    val isElderUser = presentationProfile == PresentationProfile.USUARIO
    val state by vm.uiState.collectAsStateWithLifecycle()
    val operation by vm.operationState.collectAsStateWithLifecycle()
    val patients by patientsVM.uiState.collectAsStateWithLifecycle()
    val elderSelection by patientsVM.elderSelection.collectAsStateWithLifecycle()
    val elderScope = LocalElderPatientScope.current ?: resolveElderPatientScope(patients, elderSelection)
    var patientId by rememberSaveable { mutableStateOf<String?>(null) }
    var readFilter by rememberSaveable(isElderUser) { mutableIntStateOf(if (isElderUser) 1 else 0) }
    var typeFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var showFilterOptions by rememberSaveable(isElderUser) { mutableStateOf(false) }
    val activeElderPatientId = elderScope.activePatientId
    LaunchedEffect(isElderUser, activeElderPatientId, patientId) {
        if (isElderUser) {
            vm.selectStrictPatient(activeElderPatientId)
        } else {
            vm.selectPatient(patientId)
        }
    }
    val patientsList = (patients as? UiState.Success)?.data.orEmpty()
    val patientMap = patientsList.associateBy { it.id }

    if (isElderUser) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item {
                ScreenHeading("Avisos", "Mensajes importantes de tu pastillero y medicamentos.")
            }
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
                    val ownPatientId = elderScope.patient.id
                    // Two primary visible filters: Pendientes (readFilter == 1) and Todos (readFilter == 0)
                    item {
                        val fontScale = LocalDensity.current.fontScale
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val useColumn = maxWidth < 360.dp || fontScale >= 1.35f
                            if (useColumn) {
                                Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ElderFilterTab(
                                        title = "Pendientes",
                                        selected = readFilter == 1,
                                        onClick = { readFilter = 1 },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    ElderFilterTab(
                                        title = "Todos",
                                        selected = readFilter == 0,
                                        onClick = { readFilter = 0 },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            } else {
                                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    ElderFilterTab(
                                        title = "Pendientes",
                                        selected = readFilter == 1,
                                        onClick = { readFilter = 1 },
                                        modifier = Modifier.weight(1f),
                                    )
                                    ElderFilterTab(
                                        title = "Todos",
                                        selected = readFilter == 0,
                                        onClick = { readFilter = 0 },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                    // Secondary Filter/Options section (closed initially; no person selector in Usuario)
                    item {
                        SecondaryButton(
                            text = if (showFilterOptions) "Ocultar opciones de filtro" else "Filtrar y opciones",
                            onClick = { showFilterOptions = !showFilterOptions },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            icon = if (showFilterOptions) Icons.Outlined.ExpandLess else Icons.Outlined.Tune,
                        )
                        if (showFilterOptions) {
                            Spacer(Modifier.height(12.dp))
                            DsCard(contentPadding = PaddingValues(18.dp)) {
                                Text("Opciones de filtrado", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(10.dp))
                                Text("Estado de lectura", style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(1 to "Pendientes (sin leer)", 0 to "Todos los avisos", 2 to "Avisos ya leídos").forEach { (idx, label) ->
                                        FilterChip(
                                            selected = readFilter == idx,
                                            onClick = { readFilter = idx },
                                            label = { Text(label, style = MaterialTheme.typography.bodyLarge) },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                Text("Tipo de aviso", style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = typeFilter == null,
                                        onClick = { typeFilter = null },
                                        label = { Text("Todos los tipos", style = MaterialTheme.typography.bodyLarge) },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    )
                                    AlertType.entries.forEach { type ->
                                        FilterChip(
                                            selected = typeFilter == type.name,
                                            onClick = { typeFilter = type.name },
                                            label = { Text(stringResource(type.visual().filterLabel), style = MaterialTheme.typography.bodyLarge) },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (operation is UiState.Loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    if (operation is UiState.Error) item { OperationErrorText((operation as UiState.Error).error) }
                    when (val current = state) {
                        UiState.Loading -> item { LoadingState() }
                        UiState.Empty -> item {
                            EmptyState(
                                title = "No tienes avisos pendientes",
                                message = "Todo está al día en este momento.",
                            )
                        }
                        is UiState.Error -> item { ErrorState(current.error, vm::retry) }
                        is UiState.Success -> {
                            val visible = current.data.filter { alert ->
                                alert.patientId == ownPatientId &&
                                    (readFilter == 0 || (readFilter == 2) == alert.leida) &&
                                    (typeFilter == null || alert.tipo.name == typeFilter)
                            }
                            if (visible.isEmpty()) {
                                item {
                                    EmptyState(
                                        title = "No tienes avisos pendientes",
                                        message = if (readFilter == 1 && typeFilter == null) {
                                            "Todo está al día en este momento."
                                        } else {
                                            "No hay avisos para el filtro seleccionado."
                                        },
                                        actionLabel = if (readFilter != 0 || typeFilter != null) "Ver todos los avisos" else null,
                                        onAction = if (readFilter != 0 || typeFilter != null) ({ readFilter = 0; typeFilter = null }) else null,
                                    )
                                }
                            }
                            items(visible, key = { it.id }) { alert ->
                                ElderAlertCard(
                                    alert = alert,
                                    patientName = null,
                                    onRead = { vm.markRead(alert.id) },
                                    busy = operation.isRunning,
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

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

@Composable
private fun ElderFilterTab(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .heightIn(min = 58.dp)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) DispensaludColors.Primary.copy(alpha = 0.20f) else DispensaludColors.Card,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) DispensaludColors.Primary else DispensaludColors.Border),
    ) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) DispensaludColors.Primary else DispensaludColors.TextPrimary,
                textAlign = TextAlign.Center,
                softWrap = true,
            )
        }
    }
}

@Composable
private fun ElderAlertCard(
    alert: AppAlert,
    patientName: String?,
    onRead: () -> Unit,
    busy: Boolean,
) {
    val visual = alert.tipo.visual()
    DsCard(
        borderColor = if (alert.leida) DispensaludColors.Border else visual.color.copy(alpha = 0.65f),
        contentPadding = PaddingValues(20.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            GlowIcon(visual.icon, tint = visual.color, size = 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(visual.title),
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp),
                    fontWeight = FontWeight.Bold,
                )
                patientName?.let {
                    Text(it, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp), color = DispensaludColors.TextSecondary)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = alert.mensaje,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 28.sp),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = Formats.dateTime(alert.fecha),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 17.sp),
            color = DispensaludColors.TextSecondary,
        )
        Spacer(Modifier.height(14.dp))
        if (alert.leida) {
            StatusBadge("Aviso leído", DispensaludColors.TextSecondary)
        } else {
            PrimaryButton(
                text = "Marcar como leída",
                onClick = { if (!busy) onRead() },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
                icon = Icons.Outlined.CheckCircle,
            )
        }
    }
}
