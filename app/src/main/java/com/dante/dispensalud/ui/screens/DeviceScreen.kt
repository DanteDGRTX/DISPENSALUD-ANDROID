package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.data.devices.DispenserControl
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.util.Formats
import com.dante.dispensalud.viewmodel.DeviceUiState
import com.dante.dispensalud.viewmodel.DeviceViewModel
import com.dante.dispensalud.viewmodel.DispenserControlTexts
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

@Composable
fun DeviceScreen(
    model: DeviceViewModel = hiltViewModel(),
    presentationProfile: PresentationProfile = LocalPresentationProfile.current,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val isElderUser = presentationProfile == PresentationProfile.USUARIO
    val buttonHeight: Dp = if (isElderUser) 60.dp else 52.dp
    var showAdvanced by rememberSaveable(isElderUser) { mutableStateOf(!isElderUser) }
    var showElderSetup by rememberSaveable(isElderUser) { mutableStateOf(false) }
    var showElderLightsAndTests by rememberSaveable(isElderUser) { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var invitation by rememberSaveable { mutableStateOf("") }

    LifecycleEventEffect(Lifecycle.Event.ON_START) { model.setControlPolling(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.setControlPolling(false) }
    DisposableEffect(model) {
        onDispose {
            model.setControlPolling(false)
            model.clearCredential()
        }
    }

    val hasSelectedDevice = state.detail != null || state.control != null
    val hasAnyListedDevice = state.devices.length() > 0

    if (isElderUser) {
        ElderDeviceScreenContent(
            model = model,
            state = state,
            buttonHeight = buttonHeight,
            hasSelectedDevice = hasSelectedDevice,
            hasAnyListedDevice = hasAnyListedDevice,
            showSetup = showElderSetup,
            onToggleSetup = { showElderSetup = !showElderSetup },
            showLightsAndTests = showElderLightsAndTests,
            onToggleLightsAndTests = { showElderLightsAndTests = !showElderLightsAndTests },
            showAdvanced = showAdvanced,
            onToggleAdvanced = { showAdvanced = !showAdvanced },
            name = name,
            onNameChange = { name = it },
            invitation = invitation,
            onInvitationChange = { invitation = it },
        )
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Mi pastillero", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Cuatro casillas con sensores y recordatorios. Retiro manual, sin motor.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "La batería alimenta el equipo; su porcentaje no se mide. Un acceso no confirma una toma.",
            style = MaterialTheme.typography.bodySmall,
            color = DispensaludColors.TextSecondary,
        )
        if (state.busy || state.controlBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.message.isNotEmpty()) {
            Text(
                state.message,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (state.credential.isNotEmpty()) {
            DsCard(borderColor = DispensaludColors.Warning) {
                Text("Configuración privada del ESP32. Conserva esta clave fuera de capturas públicas.")
                Text(state.credential)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = model::refresh,
                enabled = !state.busy && !state.controlBusy,
                modifier = Modifier.weight(1f).heightIn(min = buttonHeight),
            ) {
                Text("Actualizar")
            }
            if (hasSelectedDevice) {
                OutlinedButton(
                    onClick = { model.refreshControl() },
                    enabled = !state.busy && !state.controlBusy,
                    modifier = Modifier.weight(1f).heightIn(min = buttonHeight),
                ) {
                    Text("Actualizar control")
                }
            }
        }

        if (!state.busy && !hasAnyListedDevice && !hasSelectedDevice) {
            Text("Aún no hay equipos vinculados. Crea uno o acepta una invitación.")
        }

        if (hasAnyListedDevice) {
            Text("Equipos vinculados", style = MaterialTheme.typography.titleMedium)
            state.devices.objects().forEach { d ->
                val id = d.getString("id")
                val selected = state.detail?.optString("id") == id || state.control?.deviceId == id
                OutlinedButton(
                    onClick = { model.select(id) },
                    enabled = !state.busy && !state.controlBusy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                ) {
                    val lowStockNotice = if (d.getJSONArray("lowStock").length() > 0) " · Reponer contenido" else ""
                    val activePrefix = if (selected) "Seleccionado: " else ""
                    Text(activePrefix + d.getString("name") + lowStockNotice)
                }
            }
        }

        // Control del dispensador section (always visible: shows unlinked preview with disabled controls before linking)
        val control = state.control
        val detail = state.detail
        if (control != null || detail != null) {
            DispenserControlSection(
                state = state,
                control = control,
                detail = detail,
                isElderUser = false,
                buttonHeight = buttonHeight,
                onSetLed = { slot, on -> model.setLed(slot, on) },
                onSilenceReminder = { slot -> model.silenceReminder(slot) },
                onRetryCommand = model::retryLastCommand,
                onDismissRetry = model::dismissRetryCommand,
            )
        } else {
            SectionTitle("Control del dispensador")
            CircularPillboxVisualController(
                deviceName = "Sin equipo vinculado",
                connectionBadgeText = "Sin equipo vinculado",
                control = null,
                slotInventories = emptyMap(),
                effectiveNow = 0L,
                busy = state.busy || state.controlBusy,
                isElderUser = false,
                buttonHeight = buttonHeight,
                onSetLed = { _, _ -> },
                onSilenceReminder = { _ -> },
                hasLinkedDevice = false,
                isOnlineForActions = false,
            )
        }

        DsCard {
            Text("Vincular o unirse a un pastillero", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nombre de nuevo equipo") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { model.create(name) },
                enabled = !state.busy && name.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
            ) {
                Text("Vincular equipo")
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = invitation,
                onValueChange = { invitation = it },
                label = { Text("Invitación familiar") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { model.accept(invitation) },
                enabled = !state.busy && invitation.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
            ) {
                Text("Unirme a la familia")
            }
        }

        if (control != null) {
            val nowElapsed = android.os.SystemClock.elapsedRealtime()
            DispenserTestAndDiagnosticsCard(
                control = control,
                effectiveNow = maxOf(state.controlNowMs, control.effectiveServerNow(nowElapsed)),
                isOnlineForActions = state.visibleConnectionStatus(nowElapsed) == "online",
                busy = state.busy || state.controlBusy,
                buttonHeight = buttonHeight,
                onRequestStatus = model::requestStatus,
                onRunLedTest = { model.runLedTest() },
                onRunBuzzerTest = { model.runBuzzerTest() },
                onSetTestMode = { enabled -> model.setTestMode(enabled) },
            )
        }

        detail?.let { d ->
            DeviceAdvancedConfigurationSection(
                detail = d,
                busy = state.busy,
                buttonHeight = buttonHeight,
                onSaveSlots = model::saveSlots,
                onSaveSchedule = model::saveSchedule,
                onInvite = model::invite,
                onRotate = model::rotate,
                onRemoveMember = model::removeMember,
            )
        }
    }
}

@Composable
private fun ElderDeviceScreenContent(
    model: DeviceViewModel,
    state: DeviceUiState,
    buttonHeight: Dp,
    hasSelectedDevice: Boolean,
    hasAnyListedDevice: Boolean,
    showSetup: Boolean,
    onToggleSetup: () -> Unit,
    showLightsAndTests: Boolean,
    onToggleLightsAndTests: () -> Unit,
    showAdvanced: Boolean,
    onToggleAdvanced: () -> Unit,
    name: String,
    onNameChange: (String) -> Unit,
    invitation: String,
    onInvitationChange: (String) -> Unit,
) {
    val control = state.control
    val detail = state.detail
    val slotAssignments = remember(detail?.toString()) { parseSlotAssignments(detail) }
    val slotInventories = remember(detail?.toString(), control?.inventory) { parseSlotInventories(detail, control) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text("Mi pastillero", style = MaterialTheme.typography.headlineMedium)

        if (state.busy || state.controlBusy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (state.message.isNotEmpty()) {
            Text(
                state.message,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        // Authorized one-time ESP32 credential must always remain visible when generated
        if (state.credential.isNotEmpty()) {
            DsCard(borderColor = DispensaludColors.Warning, contentPadding = PaddingValues(20.dp)) {
                Text(
                    "Configuración privada del ESP32. Conserva esta clave fuera de capturas públicas.",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(state.credential, style = MaterialTheme.typography.bodyLarge)
            }
        }

        // Case 1: No linked device yet
        if (!hasSelectedDevice && !hasAnyListedDevice) {
            DsCard(contentPadding = PaddingValues(22.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PillBoxImage(Modifier.width(76.dp).height(88.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Tu pastillero aún no está vinculado",
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 23.sp, lineHeight = 30.sp),
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "Cuando tengas el equipo o una invitación familiar, pulsa el botón para configurarlo.",
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 26.sp),
                            color = DispensaludColors.TextSecondary,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                PrimaryButton(
                    text = if (showSetup) "Ocultar configuración" else "Configurar pastillero",
                    onClick = onToggleSetup,
                    modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                    icon = if (showSetup) Icons.Outlined.ExpandLess else Icons.Outlined.Settings,
                )
            }

            if (showSetup) {
                DeviceLinkingFormCard(
                    name = name,
                    onNameChange = onNameChange,
                    invitation = invitation,
                    onInvitationChange = onInvitationChange,
                    busy = state.busy,
                    buttonHeight = buttonHeight,
                    onCreate = { model.create(name) },
                    onAccept = { model.accept(invitation) },
                    onRefresh = model::refresh,
                )
            }

            CircularPillboxVisualController(
                deviceName = "Sin equipo vinculado",
                connectionBadgeText = "Sin equipo vinculado",
                control = null,
                slotInventories = emptyMap(),
                effectiveNow = 0L,
                busy = state.busy || state.controlBusy,
                isElderUser = true,
                buttonHeight = buttonHeight,
                onSetLed = { _, _ -> },
                onSilenceReminder = { _ -> },
                hasLinkedDevice = false,
                isOnlineForActions = false,
            )
            return@Column
        }

        // If devices are listed and none is selected yet (or multiple exist), allow selecting
        if (hasAnyListedDevice && (!hasSelectedDevice || state.devices.length() > 1)) {
            DsCard(contentPadding = PaddingValues(18.dp)) {
                Text(
                    "Elige tu pastillero",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(10.dp))
                state.devices.objects().forEach { d ->
                    val id = d.getString("id")
                    val selected = detail?.optString("id") == id || control?.deviceId == id
                    OutlinedButton(
                        onClick = { model.select(id) },
                        enabled = !state.busy && !state.controlBusy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight).padding(vertical = 4.dp),
                    ) {
                        val lowStockNotice = if (d.getJSONArray("lowStock").length() > 0) " · Reponer contenido" else ""
                        val prefix = if (selected) "Activo: " else ""
                        Text(
                            prefix + d.getString("name") + lowStockNotice,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp),
                        )
                    }
                }
            }
            if (!hasSelectedDevice) {
                CircularPillboxVisualController(
                    deviceName = "Sin equipo vinculado",
                    connectionBadgeText = "Sin equipo vinculado",
                    control = null,
                    slotInventories = emptyMap(),
                    effectiveNow = 0L,
                    busy = state.busy || state.controlBusy,
                    isElderUser = true,
                    buttonHeight = buttonHeight,
                    onSetLed = { _, _ -> },
                    onSilenceReminder = { _ -> },
                    hasLinkedDevice = false,
                    isOnlineForActions = false,
                )
            }
        }

        // Case 2: Device selected -> Simple summary + 4 compartment cards + secondary sections
        if (control != null || detail != null) {
            val deviceName = control?.name ?: detail?.optString("name").orEmpty()
            val nowElapsed = android.os.SystemClock.elapsedRealtime()
            val effectiveNow = if (control != null) {
                maxOf(state.controlNowMs, control.effectiveServerNow(nowElapsed))
            } else {
                0L
            }

            // 1. Simple equipment summary card
            DsCard(glow = true, contentPadding = PaddingValues(20.dp)) {
                Text(
                    text = deviceName,
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp, lineHeight = 30.sp),
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(10.dp))
                if (control != null) {
                    val connStatus = state.visibleConnectionStatus(nowElapsed)
                    val (badgeText, badgeColor, badgeIcon) = when (connStatus) {
                        "online" -> Triple("En línea", DispensaludColors.Success, Icons.Outlined.Wifi)
                        "stale" -> Triple("Estado sin actualizar", DispensaludColors.Warning, Icons.Outlined.SyncProblem)
                        "unknown" -> Triple("Esperando primera conexión", DispensaludColors.Warning, Icons.AutoMirrored.Outlined.HelpOutline)
                        else -> Triple("Sin conexión", DispensaludColors.Warning, Icons.Outlined.WifiOff)
                    }
                    StatusBadge(badgeText, badgeColor, badgeIcon)
                    Spacer(Modifier.height(10.dp))
                    val lastComm = control.connection.lastReportAt ?: control.connection.lastCommunicationAt
                    Text(
                        text = if (lastComm != null) {
                            "Última actualización: ${Formats.dateTime(Instant.ofEpochMilli(lastComm))}"
                        } else {
                            "Última actualización: Aún sin conexión del pastillero"
                        },
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 26.sp),
                    )

                    if (state.controlSyncStale) {
                        val referenceTime = control.connection.lastReportAt ?: control.connection.lastCommunicationAt ?: control.serverNow
                        Spacer(Modifier.height(10.dp))
                        InfoBanner(
                            title = "Conexión sin actualizar",
                            text = "${state.controlSyncError.ifBlank { "No se pudo actualizar el estado del pastillero." }} Se conservan los últimos datos recibidos (${Formats.dateTime(Instant.ofEpochMilli(referenceTime))}).",
                            icon = Icons.Outlined.SyncProblem,
                            color = DispensaludColors.Warning,
                        )
                    } else if (connStatus == "offline") {
                        Spacer(Modifier.height(10.dp))
                        InfoBanner(
                            title = "Pastillero desconectado",
                            text = "El equipo no tiene comunicación reciente.",
                            icon = Icons.Outlined.WifiOff,
                            color = DispensaludColors.Warning,
                        )
                    }
                } else if (detail != null) {
                    Text(
                        text = if (detail.isNull("lastSeen")) "Aún no conectado"
                        else "Última actualización: " + Formats.dateTime(Instant.ofEpochMilli(detail.getLong("lastSeen"))),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                SecondaryButton(
                    text = "Actualizar estado",
                    onClick = { if (control != null) model.refreshControl() else model.refresh() },
                    enabled = !state.busy && !state.controlBusy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                    icon = Icons.Outlined.Refresh,
                )
            }

            // Command feedback / error / retry banner
            DispenserCommandFeedbackAndRetry(
                state = state,
                isElderUser = true,
                buttonHeight = buttonHeight,
                onRetryCommand = model::retryLastCommand,
                onDismissRetry = model::dismissRetryCommand,
            )

            if (state.liveActivityNotice.isNotEmpty()) {
                InfoBanner(
                    title = "Nueva actividad en el pastillero",
                    text = state.liveActivityItems.joinToString("\n").ifBlank { state.liveActivityNotice },
                    icon = Icons.Outlined.NotificationsActive,
                    color = DispensaludColors.Primary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Text(
                text = "Los avisos de órdenes y pulsaciones físicas se muestran mientras esta pantalla está abierta; no equivalen a notificaciones push con la aplicación cerrada.",
                style = MaterialTheme.typography.bodySmall,
                color = DispensaludColors.TextSecondary,
            )

            // 1b. 3D Circular 4-Module Dispenser Visual Controller
            val connStatusForController = if (control != null) state.visibleConnectionStatus(nowElapsed) else "unknown"
            val connLabelForController = when (connStatusForController) {
                "online" -> "En línea"
                "stale" -> "Estado sin actualizar"
                "unknown" -> "Esperando primera conexión"
                else -> "Sin conexión"
            }
            CircularPillboxVisualController(
                deviceName = deviceName,
                connectionBadgeText = connLabelForController,
                control = control,
                slotInventories = slotInventories,
                effectiveNow = effectiveNow,
                busy = state.busy || state.controlBusy,
                isElderUser = true,
                buttonHeight = buttonHeight,
                onSetLed = { slot, on -> model.setLed(slot, on) },
                onSilenceReminder = { slot -> model.silenceReminder(slot) },
                hasLinkedDevice = true,
                isOnlineForActions = connStatusForController == "online",
            )

            // 2. Four simple, understandable compartment cards (1..4) with estimated inventory counter
            Text(
                "Casillas de tu pastillero (1 a 4)",
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp),
                fontWeight = FontWeight.Bold,
            )
            (1..4).forEach { slot ->
                val index = slot - 1
                val rep = control?.reported
                val reportedLed = rep?.leds?.getOrNull(index)
                val reportedSensor = rep?.sensors?.getOrNull(index)
                val reminderActive = rep?.reminderActive?.getOrNull(index) == true
                val reminderSilenced = control?.isSlotReminderSilenced(slot) == true
                val otherAudible = control?.otherAudibleSlots(slot).orEmpty()
                val desiredSlot = control?.desired?.get(slot)
                val latestCommand = control?.commandForDesired(slot)
                val desiredEffectiveStatus = control?.desiredSlotEffectiveStatus(slot, effectiveNow)
                val assignmentText = slotAssignments[slot] ?: "Sin medicamento asignado"
                val inventory = slotInventories[slot]

                DsCard(
                    borderColor = when {
                        reminderActive || inventory?.isLowStock == true -> DispensaludColors.Warning
                        reportedLed == true -> DispensaludColors.Success
                        else -> DispensaludColors.Border
                    },
                    contentPadding = PaddingValues(20.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Casilla $slot",
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 23.sp),
                            fontWeight = FontWeight.Bold,
                        )
                        StatusBadge(
                            text = when (reportedLed) {
                                true -> "Luz encendida"
                                false -> "Luz apagada"
                                null -> "Sin reporte"
                            },
                            color = when (reportedLed) {
                                true -> DispensaludColors.Success
                                false -> DispensaludColors.TextSecondary
                                null -> DispensaludColors.Warning
                            },
                            icon = Icons.Outlined.Lightbulb,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = assignmentText,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 27.sp),
                    )
                    if (inventory != null && inventory.hasAssignedTreatment) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Quedan ${inventory.stock} estimadas",
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                            color = if (inventory.isLowStock) DispensaludColors.Warning else DispensaludColors.Primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Cada entrada de mano descuenta 1 unidad estimada (no confirma toma).",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                            color = DispensaludColors.TextSecondary,
                        )
                        if (inventory.isLowStock) {
                            Spacer(Modifier.height(6.dp))
                            StatusBadge(
                                text = "Pocas unidades · Pedir reposición a tu familiar",
                                color = DispensaludColors.Warning,
                                icon = Icons.Outlined.Inventory2,
                            )
                        }
                        if (inventory.handAccessPendingFirmware) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Descuento por mano configurado · Pendiente de actualizar firmware (2.1.0-hand-stock) para operar.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = DispensaludColors.Warning,
                            )
                        }
                    }
                    if (reminderActive) {
                        Spacer(Modifier.height(8.dp))
                        StatusBadge(
                            "Recordatorio de toma activo",
                            DispensaludColors.Warning,
                            Icons.Outlined.NotificationsActive,
                        )
                        if (otherAudible.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "El buzzer también suena por Casilla ${otherAudible.joinToString(", ")}.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = DispensaludColors.Warning,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Silenciar este aviso apaga su luz y sonido actual; no confirma que tomaste tu dosis ni descuenta stock.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DispensaludColors.TextSecondary,
                        )
                        if (control?.supports("SILENCE_REMINDER") != true) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Requiere actualización del equipo",
                                style = MaterialTheme.typography.bodyMedium,
                                color = DispensaludColors.Warning,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { model.silenceReminder(slot) },
                            enabled = connStatusForController == "online" && control != null && control.canSilenceReminder(slot, effectiveNow) && !state.busy && !state.controlBusy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                        ) {
                            Text("Apagar luz y silenciar aviso casilla $slot")
                        }
                    } else if (reminderSilenced) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Aviso actual silenciado en casilla $slot (no confirma toma ni descuenta stock).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DispensaludColors.Primary,
                        )
                        if (otherAudible.isNotEmpty()) {
                            Text(
                                text = "El buzzer sigue activo por Casilla ${otherAudible.joinToString(", ")}.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = DispensaludColors.Warning,
                            )
                        }
                    }
                    if (control != null) {
                        Spacer(Modifier.height(8.dp))
                        val requestedActionLabel = when {
                            latestCommand?.action == "SILENCE_REMINDER" -> "Apagar luz y silenciar aviso"
                            desiredSlot != null -> if (desiredSlot.on) "Encender luz" else "Apagar luz"
                            latestCommand?.requestedLedOn != null -> if (latestCommand.requestedLedOn == true) "Encender luz" else "Apagar luz"
                            else -> null
                        }
                        val requestedSummary = when {
                            requestedActionLabel == null -> "Estado solicitado: Sin solicitud activa"
                            desiredEffectiveStatus == "executed" -> "Estado solicitado: $requestedActionLabel (confirmada por el equipo)"
                            desiredEffectiveStatus == "error" -> "Estado solicitado: $requestedActionLabel (no aplicada por el equipo)"
                            desiredEffectiveStatus == "superseded" -> "Estado solicitado: $requestedActionLabel (reemplazada por orden más reciente)"
                            desiredEffectiveStatus == "expired" -> "Estado solicitado: $requestedActionLabel (plazo de entrega vencido sin confirmación)"
                            desiredEffectiveStatus == "received" -> "Estado solicitado: $requestedActionLabel (recibida por el equipo)"
                            else -> "Estado solicitado: $requestedActionLabel (pendiente de confirmación)"
                        }
                        Text(
                            text = requestedSummary,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 25.sp),
                            color = DispensaludColors.TextSecondary,
                        )
                        Text(
                            text = "Sensor: ${
                                when (reportedSensor) {
                                    true -> "Acceso detectado"
                                    false -> "Cerrado"
                                    null -> "Sin dato"
                                }
                            }",
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                            color = if (reportedSensor == true) DispensaludColors.Primary else DispensaludColors.TextSecondary,
                        )
                    }
                }
            }

            // 3. Secondary section: Luces y pruebas del pastillero (closed by default)
            DsCard(contentPadding = PaddingValues(20.dp)) {
                Text(
                    "Luces y pruebas del pastillero",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Encender o apagar cada luz, probar las 4 luces, modo de prueba y actividad de sensores.",
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                    color = DispensaludColors.TextSecondary,
                )
                Spacer(Modifier.height(12.dp))
                SecondaryButton(
                    text = if (showLightsAndTests) "Ocultar luces y pruebas" else "Abrir luces y pruebas",
                    onClick = onToggleLightsAndTests,
                    modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                    icon = if (showLightsAndTests) Icons.Outlined.ExpandLess else Icons.Outlined.Lightbulb,
                )
                if (showLightsAndTests) {
                    Spacer(Modifier.height(16.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        DispenserControlSection(
                            state = state,
                            control = control,
                            detail = detail,
                            isElderUser = true,
                            buttonHeight = buttonHeight,
                            onSetLed = { slot, on -> model.setLed(slot, on) },
                            onSilenceReminder = { slot -> model.silenceReminder(slot) },
                            onRetryCommand = model::retryLastCommand,
                            onDismissRetry = model::dismissRetryCommand,
                        )
                        if (control != null) {
                            DispenserTestAndDiagnosticsCard(
                                control = control,
                                effectiveNow = effectiveNow,
                                isOnlineForActions = connStatusForController == "online",
                                busy = state.busy || state.controlBusy,
                                buttonHeight = buttonHeight,
                                onRequestStatus = model::requestStatus,
                                onRunLedTest = { model.runLedTest() },
                                onRunBuzzerTest = { model.runBuzzerTest() },
                                onSetTestMode = { enabled -> model.setTestMode(enabled) },
                            )
                        }
                    }
                }
            }
        }

        // 4. Secondary section: Configuración y opciones avanzadas (closed by default)
        DsCard(contentPadding = PaddingValues(20.dp)) {
            Text(
                "Configuración y opciones avanzadas",
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Asignación de medicamentos a casillas, stock, horarios, familia, claves y vinculación.",
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                color = DispensaludColors.TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            SecondaryButton(
                text = if (showAdvanced) "Ocultar opciones avanzadas" else "Mostrar opciones avanzadas",
                onClick = onToggleAdvanced,
                modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                icon = if (showAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.Tune,
            )
        }

        if (showAdvanced) {
            detail?.let { d ->
                DeviceAdvancedConfigurationSection(
                    detail = d,
                    busy = state.busy,
                    buttonHeight = buttonHeight,
                    onSaveSlots = model::saveSlots,
                    onSaveSchedule = model::saveSchedule,
                    onInvite = model::invite,
                    onRotate = model::rotate,
                    onRemoveMember = model::removeMember,
                )
            }
            DeviceLinkingFormCard(
                name = name,
                onNameChange = onNameChange,
                invitation = invitation,
                onInvitationChange = onInvitationChange,
                busy = state.busy,
                buttonHeight = buttonHeight,
                onCreate = { model.create(name) },
                onAccept = { model.accept(invitation) },
                onRefresh = model::refresh,
            )
        }
    }
}

private fun parseSlotAssignments(detail: JSONObject?): Map<Int, String> {
    if (detail == null) return emptyMap()
    val treatments = detail.getJSONArray("treatments").objects().associateBy { it.getString("id") }
    val patients = detail.getJSONArray("patients").objects().associateBy { it.getString("id") }
    return detail.getJSONArray("slots").objects().associate { s ->
        val slotNum = s.getInt("slot")
        val tId = if (s.isNull("treatmentId")) null else s.getString("treatmentId")
        val t = tId?.let { treatments[it] }
        val p = t?.let { patients[it.getString("patientId")] }
        val label = if (t != null) {
            "${t.getString("medicamento")} · ${p?.getString("name") ?: "Paciente asignado"}"
        } else {
            "Sin medicamento asignado"
        }
        slotNum to label
    }
}

private fun parseSlotInventories(detail: JSONObject?, control: DispenserControl? = null): Map<Int, PillboxSlotInventory> {
    if (detail == null && (control == null || control.inventory.isEmpty())) return emptyMap()
    val treatments = detail?.optJSONArray("treatments")?.objects()?.associateBy { it.getString("id") }.orEmpty()
    val patients = detail?.optJSONArray("patients")?.objects()?.associateBy { it.getString("id") }.orEmpty()
    val lowStockSet = detail?.optJSONArray("lowStock")?.let { arr ->
        (0 until arr.length()).map { arr.getInt(it) }.toSet()
    }.orEmpty()
    val detailSlots = detail?.optJSONArray("slots")?.objects()?.associateBy { it.getInt("slot") }.orEmpty()
    val controlInv = control?.inventory.orEmpty()
    val handSupportedFromCaps = control?.supportsHandAccessEstimate == true

    return (1..4).associateWith { slotNum ->
        val s = detailSlots[slotNum]
        val cInv = controlInv[slotNum]
        val tId = if (s != null && !s.isNull("treatmentId")) s.getString("treatmentId") else null
        val t = tId?.let { treatments[it] }
        val p = t?.let { patients[it.getString("patientId")] }
        val label = if (t != null) {
            "${t.getString("medicamento")} · ${p?.getString("name") ?: "Paciente asignado"}"
        } else {
            "Sin medicamento asignado"
        }
        val stock = cInv?.stock ?: s?.optInt("stock", 0) ?: 0
        val threshold = cInv?.threshold ?: s?.optInt("threshold", 3) ?: 3
        val units = cInv?.units ?: s?.optInt("units", 1) ?: 1
        val decrement = cInv?.decrementOnAccess ?: s?.optBoolean("decrementOnAccess", false) ?: false
        val stockMode = cInv?.stockMode ?: s?.optString("stockMode", "SCHEDULED_ACCESS")?.ifBlank { "SCHEDULED_ACCESS" } ?: "SCHEDULED_ACCESS"
        val handSupported = cInv?.handAccessSupported ?: handSupportedFromCaps
        val isLow = cInv?.lowStock ?: (tId != null && (slotNum in lowStockSet || stock <= threshold))
        PillboxSlotInventory(
            slot = slotNum,
            treatmentId = tId,
            medicineLabel = label,
            stock = stock,
            threshold = threshold,
            units = units,
            decrementOnAccess = decrement,
            isLowStock = isLow,
            stockMode = stockMode,
            handAccessSupported = handSupported,
        )
    }
}

@Composable
private fun DeviceLinkingFormCard(
    name: String,
    onNameChange: (String) -> Unit,
    invitation: String,
    onInvitationChange: (String) -> Unit,
    busy: Boolean,
    buttonHeight: Dp,
    onCreate: () -> Unit,
    onAccept: () -> Unit,
    onRefresh: () -> Unit,
) {
    DsCard(contentPadding = PaddingValues(20.dp)) {
        Text("Vincular o unirse a un pastillero", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            label = { Text("Nombre de nuevo equipo") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onCreate,
            enabled = !busy && name.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Text("Vincular equipo")
        }
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = invitation,
            onValueChange = onInvitationChange,
            label = { Text("Invitación familiar") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onAccept,
            enabled = !busy && invitation.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Text("Unirme a la familia")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onRefresh,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Text("Actualizar")
        }
    }
}

@Composable
private fun DeviceAdvancedConfigurationSection(
    detail: JSONObject,
    busy: Boolean,
    buttonHeight: Dp,
    onSaveSlots: (JSONArray) -> Unit,
    onSaveSchedule: (JSONObject, String, Boolean) -> Unit,
    onInvite: (String) -> Unit,
    onRotate: () -> Unit,
    onRemoveMember: (String) -> Unit,
) {
    val edit = detail.getString("role") != "viewer"
    val slots = remember(detail.toString()) { detail.getJSONArray("slots").objects().map { JSONObject(it.toString()) } }
    val treatments = detail.getJSONArray("treatments").objects()
    val legacyTreatments = treatments.filter { it.getInt("compartimento") !in 1..4 }
    if (legacyTreatments.isNotEmpty()) {
        InfoBanner(
            title = "Tratamientos con numeración histórica (1 a 28)",
            text = "El pastillero físico tiene 4 casillas (1 a 4). Estos tratamientos conservan un compartimento histórico fuera de 1 a 4 y deben editarse en Tratamientos antes de asignarlos a una casilla física: " +
                legacyTreatments.joinToString { "${it.getString("medicamento")} (compartimento ${it.getInt("compartimento")})" },
            icon = Icons.Outlined.WarningAmber,
            color = DispensaludColors.Warning,
        )
    }
    if (detail.getJSONArray("lowStock").length() > 0) {
        Text("Quedan pocas unidades. Revisa y repón las casillas " + detail.getJSONArray("lowStock"))
    }
    Text("Asignación de casillas y reposición", style = MaterialTheme.typography.titleLarge)
    slots.forEach { slot ->
        key(detail.getString("id"), detail.getLong("revision"), slot.getInt("slot")) {
            SlotEditor(
                slot = slot,
                treatments = treatments,
                patients = detail.getJSONArray("patients").objects(),
                enabled = edit && !busy,
                canAssign = detail.getString("role") == "owner",
            )
        }
    }
    if (edit) {
        Button(
            onClick = { onSaveSlots(JSONArray(slots)) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Text("Guardar casillas y reposición")
        }
    }
    if (edit) {
        slots.filter { !it.isNull("treatmentId") }.forEach { slot ->
            treatments.find { it.getString("id") == slot.getString("treatmentId") }?.let { t ->
                key(t.toString()) { ScheduleEditor(t, !busy, onSaveSchedule) }
            }
        }
    }
    if (detail.getString("role") == "owner") {
        Text("Familia", style = MaterialTheme.typography.titleLarge)
        OutlinedButton(
            onClick = { onInvite("caregiver") },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Text("Invitar cuidador")
        }
        OutlinedButton(
            onClick = { onInvite("viewer") },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Text("Invitar usuario de consulta")
        }
        OutlinedButton(
            onClick = onRotate,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Text("Renovar clave del equipo")
        }
        val members = detail.getJSONObject("members")
        members.keys().asSequence().filter { it != detail.getString("ownerUid") }.forEach { uid ->
            Text("$uid · ${members.getString(uid)}")
            TextButton(onClick = { onRemoveMember(uid) }, enabled = !busy) {
                Text("Retirar acceso")
            }
        }
    }
    Text("Actividad reciente del equipo", style = MaterialTheme.typography.titleLarge)
    Text("Acceso detectado no equivale a una toma confirmada.")
    detail.getJSONArray("events").objects().forEach { event ->
        val observed = event.optLong("observedAt", 0)
        Text(
            if (observed > 0) "Observado (Perú): " + Formats.dateTime(Instant.ofEpochMilli(observed))
            else "Hora de observación desconocida",
        )
        val received = event.optLong("receivedAt", 0)
        if (received > 0) Text("Recibido (Perú): " + Formats.dateTime(Instant.ofEpochMilli(received)))
        Text(
            "Casilla " + event.getInt("slot") + " · " + when (event.getString("kind")) {
                "ACCESS" -> if (event.optBoolean("late")) "Acceso tardío detectado" else "Acceso detectado"
                "ALERT" -> "Recordatorio"
                "SILENCED" -> "Sonido silenciado"
                else -> "Sin acceso dentro del plazo"
            } + if (event.optBoolean("stockApplied")) " · Stock estimado actualizado" else "",
        )
        if (event.optBoolean("stockReviewRequired")) {
            Text("Revisa el saldo: este acceso no se descontó porque su hora o reposición requiere comprobación.")
        }
    }
}

@Composable
private fun DispenserCommandFeedbackAndRetry(
    state: DeviceUiState,
    isElderUser: Boolean,
    buttonHeight: Dp,
    onRetryCommand: () -> Unit,
    onDismissRetry: () -> Unit,
) {
    if (state.controlMessage.isNotEmpty()) {
        InfoBanner(
            title = "Estado de la orden",
            text = state.controlMessage,
            icon = Icons.Outlined.Schedule,
            color = DispensaludColors.Primary,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }

    if (state.controlError.isNotEmpty()) {
        DsCard(borderColor = DispensaludColors.Error) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            ) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = DispensaludColors.Error)
                Text(
                    state.controlError,
                    style = if (isElderUser) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                    color = DispensaludColors.TextPrimary,
                )
            }
            val retryDraft = state.pendingRetryCommand
            if (retryDraft != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Orden lista para reintentar sin duplicar: ${DispenserControlTexts.draftActionLabel(retryDraft)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = DispensaludColors.TextSecondary,
                )
                Spacer(Modifier.height(8.dp))
                PrimaryButton(
                    text = "Reintentar envío",
                    onClick = onRetryCommand,
                    enabled = !state.controlBusy && !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                    icon = Icons.Outlined.Refresh,
                )
                TextButton(
                    onClick = onDismissRetry,
                    enabled = !state.controlBusy && !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Descartar reintento")
                }
            }
        }
    }
}

@Composable
private fun DispenserControlSection(
    state: DeviceUiState,
    control: DispenserControl?,
    detail: JSONObject?,
    isElderUser: Boolean,
    buttonHeight: Dp,
    onSetLed: (slot: Int, on: Boolean) -> Unit,
    onSilenceReminder: (slot: Int) -> Unit,
    onRetryCommand: () -> Unit,
    onDismissRetry: () -> Unit,
) {
    val deviceName = control?.name ?: detail?.optString("name").orEmpty()
    val role = control?.role ?: detail?.optString("role").orEmpty()
    val roleLabel = when (role) {
        "owner" -> "Propietario"
        "caregiver" -> "Cuidador"
        else -> "Usuario de consulta"
    }

    val slotAssignments = remember(detail?.toString()) { parseSlotAssignments(detail) }
    val slotInventories = remember(detail?.toString(), control?.inventory) { parseSlotInventories(detail, control) }
    val nowElapsedForSummary = android.os.SystemClock.elapsedRealtime()
    val effectiveNowForSummary = if (control != null) maxOf(state.controlNowMs, control.effectiveServerNow(nowElapsedForSummary)) else 0L
    val connStatusForSummary = if (control != null) state.visibleConnectionStatus(nowElapsedForSummary) else "unknown"
    val connLabelForSummary = when (connStatusForSummary) {
        "online" -> "En línea"
        "stale" -> "Estado sin actualizar"
        "unknown" -> "Esperando primera conexión"
        else -> "Sin conexión"
    }

    SectionTitle("Control del dispensador")

    if (state.liveActivityNotice.isNotEmpty() && !isElderUser) {
        InfoBanner(
            title = "Nueva actividad en el pastillero",
            text = state.liveActivityItems.joinToString("\n").ifBlank { state.liveActivityNotice },
            icon = Icons.Outlined.NotificationsActive,
            color = DispensaludColors.Primary,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    if (!isElderUser) {
        Text(
            text = "Los avisos de órdenes y pulsaciones físicas se muestran mientras esta pantalla está abierta; no equivalen a notificaciones push con la aplicación cerrada.",
            style = MaterialTheme.typography.bodySmall,
            color = DispensaludColors.TextSecondary,
        )
        CircularPillboxVisualController(
            deviceName = deviceName,
            connectionBadgeText = connLabelForSummary,
            control = control,
            slotInventories = slotInventories,
            effectiveNow = effectiveNowForSummary,
            busy = state.busy || state.controlBusy,
            isElderUser = false,
            buttonHeight = buttonHeight,
            onSetLed = onSetLed,
            onSilenceReminder = onSilenceReminder,
            hasLinkedDevice = control != null || detail != null,
            isOnlineForActions = connStatusForSummary == "online",
        )
    }

    // Device & Connection Summary Card
    DsCard(glow = true) {
        Text(deviceName, style = MaterialTheme.typography.titleLarge)
        Text("Permiso: $roleLabel", style = if (isElderUser) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))

        if (control != null) {
            val nowElapsed = android.os.SystemClock.elapsedRealtime()
            val effectiveNow = maxOf(state.controlNowMs, control.effectiveServerNow(nowElapsed))
            val connStatus = state.visibleConnectionStatus(nowElapsed)
            val (badgeText, badgeColor, badgeIcon) = when (connStatus) {
                "online" -> Triple("En línea", DispensaludColors.Success, Icons.Outlined.Wifi)
                "stale" -> Triple("Estado sin actualizar", DispensaludColors.Warning, Icons.Outlined.SyncProblem)
                "unknown" -> Triple("Esperando primera conexión", DispensaludColors.Warning, Icons.AutoMirrored.Outlined.HelpOutline)
                else -> Triple("Sin conexión", DispensaludColors.Warning, Icons.Outlined.WifiOff)
            }
            StatusBadge(badgeText, badgeColor, badgeIcon)
            Spacer(Modifier.height(8.dp))

            val lastComm = control.connection.lastCommunicationAt
            Text(
                if (lastComm != null) {
                    "Última comunicación: ${Formats.dateTime(Instant.ofEpochMilli(lastComm))}"
                } else {
                    "Última comunicación: Aún no conectado"
                },
                style = if (isElderUser) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
            )
            control.connection.lastReportAt?.let { lastRep ->
                Text(
                    "Último reporte de sensores: ${Formats.dateTime(Instant.ofEpochMilli(lastRep))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = DispensaludColors.TextSecondary,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Estado informado del buzzer: ${DispenserControlTexts.buzzerStatusTitle(control, effectiveNow)}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (control.reported?.buzzer?.active == true) DispensaludColors.Warning else DispensaludColors.TextSecondary,
            )
            if (control.isProtocol2 && (!control.supports("SILENCE_REMINDER") || !control.supports("BUZZER_TEST"))) {
                Text(
                    text = "Control remoto de sonido: Requiere actualización del equipo",
                    style = MaterialTheme.typography.bodySmall,
                    color = DispensaludColors.Warning,
                )
            }

            if (state.controlSyncStale) {
                val referenceTime = control.connection.lastReportAt ?: control.connection.lastCommunicationAt ?: control.serverNow
                Spacer(Modifier.height(8.dp))
                InfoBanner(
                    title = "Conexión sin actualizar",
                    text = "${state.controlSyncError.ifBlank { "No se pudo actualizar el estado del pastillero." }} Se conservan los últimos datos recibidos (${Formats.dateTime(Instant.ofEpochMilli(referenceTime))}).",
                    icon = Icons.Outlined.SyncProblem,
                    color = DispensaludColors.Warning,
                )
            } else if (connStatus == "offline") {
                Spacer(Modifier.height(8.dp))
                InfoBanner(
                    title = "Pastillero desconectado",
                    text = "El equipo no tiene comunicación reciente. Si envías una orden, quedará pendiente hasta que el pastillero se conecte o vencerá si no responde a tiempo.",
                    icon = Icons.Outlined.WifiOff,
                    color = DispensaludColors.Warning,
                )
            } else if (connStatus == "unknown") {
                Spacer(Modifier.height(8.dp))
                InfoBanner(
                    title = "Estado de control pendiente del primer reporte",
                    text = "Aún no se ha recibido un reporte del protocolo de control actual.",
                    icon = Icons.AutoMirrored.Outlined.HelpOutline,
                    color = DispensaludColors.Warning,
                )
            }

            if (!control.isProtocol2) {
                Spacer(Modifier.height(8.dp))
                InfoBanner(
                    title = "Actualización de firmware pendiente",
                    text = "Este pastillero aún no informa protocolo 2. Actualiza el firmware del ESP32 para encender o apagar las luces y usar el modo de prueba desde la app.",
                    icon = Icons.Outlined.SystemUpdateAlt,
                    color = DispensaludColors.Warning,
                )
            }

            if (!control.canControlRole) {
                Spacer(Modifier.height(8.dp))
                InfoBanner(
                    title = "Modo de solo consulta",
                    text = "Tu cuenta tiene permiso de consulta. Puedes revisar el estado de las 4 casillas, sensores y actividad, pero los controles de luces están deshabilitados.",
                    icon = Icons.Outlined.Visibility,
                    color = DispensaludColors.Primary,
                )
            }

            if (control.isTestModeActiveAt(effectiveNow)) {
                val untilText = control.reported?.testModeUntil?.let { Formats.dateTime(Instant.ofEpochMilli(it)) } ?: "finalizar"
                Spacer(Modifier.height(8.dp))
                InfoBanner(
                    title = "Modo de prueba activo",
                    text = "El modo de prueba está activo hasta $untilText. Durante la prueba, el control individual de casillas permanece en pausa.",
                    icon = Icons.Outlined.Science,
                    color = DispensaludColors.Warning,
                )
            }

            DispenserControlTexts.telemetryErrorLabel(control.reported?.telemetryError)?.let { telemetryWarning ->
                Spacer(Modifier.height(8.dp))
                InfoBanner(
                    title = "Aviso del pastillero",
                    text = telemetryWarning,
                    icon = Icons.Outlined.WarningAmber,
                    color = DispensaludColors.Warning,
                )
            }
        } else if (detail != null) {
            Text(
                if (detail.isNull("lastSeen")) "Aún no conectado"
                else "Última conexión (Perú): " + Formats.dateTime(Instant.ofEpochMilli(detail.getLong("lastSeen"))),
            )
        }
    }

    // Command feedback, error, and idempotent retry UI
    if (state.controlMessage.isNotEmpty()) {
        InfoBanner(
            title = "Estado de la orden",
            text = state.controlMessage,
            icon = Icons.Outlined.Schedule,
            color = DispensaludColors.Primary,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }

    if (state.controlError.isNotEmpty()) {
        DsCard(borderColor = DispensaludColors.Error) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            ) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = DispensaludColors.Error)
                Text(
                    state.controlError,
                    style = if (isElderUser) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                    color = DispensaludColors.TextPrimary,
                )
            }
            val retryDraft = state.pendingRetryCommand
            if (retryDraft != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Orden lista para reintentar sin duplicar: ${DispenserControlTexts.draftActionLabel(retryDraft)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = DispensaludColors.TextSecondary,
                )
                Spacer(Modifier.height(8.dp))
                PrimaryButton(
                    text = "Reintentar envío",
                    onClick = onRetryCommand,
                    enabled = !state.controlBusy && !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                    icon = Icons.Outlined.Refresh,
                )
                TextButton(
                    onClick = onDismissRetry,
                    enabled = !state.controlBusy && !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Descartar reintento")
                }
            }
        }
    }

    // 4 Physical Compartments (1..4) — visible whenever a device is linked (control or detail), even offline
    if (control != null || detail != null) {
        Text(
            "Cuatro compartimentos físicos (casillas 1 a 4)",
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            "El equipo informa la salida aplicada por su programa; la observación visual del LED físico corresponde a Luis.",
            style = MaterialTheme.typography.bodySmall,
            color = DispensaludColors.TextSecondary,
        )

        val nowElapsedForSlots = android.os.SystemClock.elapsedRealtime()
        val effectiveNow = if (control != null) maxOf(state.controlNowMs, control.effectiveServerNow(nowElapsedForSlots)) else 0L
        val isOnlineForSlots = control != null && state.visibleConnectionStatus(nowElapsedForSlots) == "online"
        (1..4).forEach { slot ->
            val index = slot - 1
            val rep = control?.reported
            val reportedLed = rep?.leds?.getOrNull(index)
            val reportedSensor = rep?.sensors?.getOrNull(index)
            val reportedButton = rep?.buttons?.getOrNull(index)
            val reminderActive = rep?.reminderActive?.getOrNull(index) == true
            val reminderSilenced = control?.isSlotReminderSilenced(slot) == true
            val otherAudible = control?.otherAudibleSlots(slot).orEmpty()
            val ledOrigin = rep?.ledOrigins?.getOrNull(index)
            val desiredSlot = control?.desired?.get(slot)
            val latestCommand = control?.commandForDesired(slot)
            val effectiveCommandStatus = latestCommand?.effectiveStatus(effectiveNow)
            val effectiveCommandCode = latestCommand?.effectiveResultCode(effectiveNow)
            val desiredEffectiveStatus = control?.desiredSlotEffectiveStatus(slot, effectiveNow)
            val canControlSlot = isOnlineForSlots && control != null && control.canSetLed(slot, effectiveNow) && !state.controlBusy && !state.busy
            val canSilenceSlot = isOnlineForSlots && control != null && control.canSilenceReminder(slot, effectiveNow) && !state.controlBusy && !state.busy
            val assignmentText = slotAssignments[slot] ?: "Compartimento físico $slot de 4"
            val slotInventory = slotInventories[slot]

            DsCard(
                borderColor = when {
                    reminderActive || slotInventory?.isLowStock == true -> DispensaludColors.Warning
                    reportedLed == true -> DispensaludColors.Success
                    else -> DispensaludColors.Border
                },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Casilla $slot", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Compartimento físico $slot de 4 · $assignmentText",
                            style = MaterialTheme.typography.bodySmall,
                            color = DispensaludColors.TextSecondary,
                        )
                    }
                    StatusBadge(
                        text = when (reportedLed) {
                            true -> "Luz informada: Encendida"
                            false -> "Luz informada: Apagada"
                            null -> "Luz informada: Sin reporte"
                        },
                        color = when (reportedLed) {
                            true -> DispensaludColors.Success
                            false -> DispensaludColors.TextSecondary
                            null -> DispensaludColors.Warning
                        },
                        icon = Icons.Outlined.Lightbulb,
                    )
                }

                if (slotInventory != null && slotInventory.hasAssignedTreatment) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Quedan ${slotInventory.stock} estimadas (umbral de aviso: ${slotInventory.threshold})",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (slotInventory.isLowStock) DispensaludColors.Warning else DispensaludColors.Primary,
                        fontWeight = FontWeight.Bold,
                    )
                    if (slotInventory.isLowStock) {
                        StatusBadge(
                            text = "Pocas unidades · Reponer casilla $slot",
                            color = DispensaludColors.Warning,
                            icon = Icons.Outlined.Inventory2,
                        )
                    }
                    if (slotInventory.handAccessPendingFirmware) {
                        Text(
                            text = "Descuento por entrada de mano configurado · Pendiente de actualizar firmware (2.1.0-hand-stock).",
                            style = MaterialTheme.typography.bodySmall,
                            color = DispensaludColors.Warning,
                        )
                    }
                }

                if (reminderActive) {
                    Spacer(Modifier.height(8.dp))
                    StatusBadge("Recordatorio de toma activo en casilla $slot", DispensaludColors.Warning, Icons.Outlined.NotificationsActive)
                    Text(
                        "Atiende primero el recordatorio en el pastillero antes de controlar esta luz manualmente. Silenciar un aviso no confirma toma ni descuenta stock.",
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.Warning,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (otherAudible.isNotEmpty()) {
                        Text(
                            "Aviso simultáneo: Casilla ${otherAudible.joinToString(", ")} también mantiene el buzzer activo.",
                            style = MaterialTheme.typography.bodySmall,
                            color = DispensaludColors.Warning,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                } else if (reminderSilenced) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Aviso actual silenciado en casilla $slot (no confirma toma ni descuenta stock).",
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.Primary,
                    )
                    if (otherAudible.isNotEmpty()) {
                        Text(
                            "El buzzer sigue activo por Casilla ${otherAudible.joinToString(", ")}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = DispensaludColors.Warning,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Requested vs Reported state (terminal statuses executed/error/superseded never turn into expired after expiresAt)
                val requestedActionLabel = when {
                    latestCommand?.action == "SILENCE_REMINDER" -> "Apagar luz y silenciar aviso"
                    desiredSlot != null -> if (desiredSlot.on) "Encender luz" else "Apagar luz"
                    latestCommand?.requestedLedOn != null -> if (latestCommand.requestedLedOn == true) "Encender luz" else "Apagar luz"
                    else -> null
                }
                val requestedText = when {
                    requestedActionLabel == null -> "Estado solicitado: Sin solicitud activa"
                    desiredEffectiveStatus == "executed" -> "Estado solicitado: $requestedActionLabel (confirmada por el equipo)"
                    desiredEffectiveStatus == "error" -> "Estado solicitado: $requestedActionLabel (no aplicada por el equipo)"
                    desiredEffectiveStatus == "superseded" -> "Estado solicitado: $requestedActionLabel (reemplazada por orden más reciente)"
                    desiredEffectiveStatus == "expired" -> "Estado solicitado: $requestedActionLabel (plazo de entrega vencido sin confirmación)"
                    desiredEffectiveStatus == "received" -> "Estado solicitado: $requestedActionLabel (recibida por el equipo)"
                    else -> "Estado solicitado: $requestedActionLabel (pendiente de confirmación)"
                }
                Text(
                    requestedText,
                    style = if (isElderUser) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Estado informado por el equipo: ${
                        when (reportedLed) {
                            true -> "Luz encendida (${DispenserControlTexts.ledOriginLabel(ledOrigin)})"
                            false -> "Luz apagada (${DispenserControlTexts.ledOriginLabel(ledOrigin)})"
                            null -> "Aún sin reporte del pastillero"
                        }
                    }",
                    style = if (isElderUser) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                )

                // Sensor and button state
                Spacer(Modifier.height(6.dp))
                Text(
                    "Sensor casilla $slot: ${
                        when (reportedSensor) {
                            true -> "Acceso detectado"
                            false -> "Cerrado / En reposo"
                            null -> "Sin dato"
                        }
                    }",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (reportedSensor == true) DispensaludColors.Primary else DispensaludColors.TextSecondary,
                )
                Text(
                    "Botón casilla $slot: ${
                        when (reportedButton) {
                            true -> "Presionado"
                            false -> "Libre"
                            null -> "Sin dato"
                        }
                    }",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (reportedButton == true) DispensaludColors.Primary else DispensaludColors.TextSecondary,
                )

                // Latest command status for this slot
                if (latestCommand != null && effectiveCommandStatus != null) {
                    Spacer(Modifier.height(8.dp))
                    val cmdColor = when (effectiveCommandStatus) {
                        "executed" -> DispensaludColors.Success
                        "pending", "received" -> DispensaludColors.Primary
                        "error", "expired" -> DispensaludColors.Error
                        else -> DispensaludColors.TextSecondary
                    }
                    StatusBadge(
                        text = "${DispenserControlTexts.commandStatusLabel(effectiveCommandStatus)} · ${DispenserControlTexts.commandActionLabel(latestCommand)}",
                        color = cmdColor,
                    )
                    val codeDescription = DispenserControlTexts.resultCodeDescription(effectiveCommandCode)
                    if (codeDescription.isNotBlank() && (effectiveCommandStatus in setOf("error", "expired", "superseded") || effectiveCommandCode != "OK")) {
                        Text(
                            codeDescription,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (effectiveCommandStatus in setOf("error", "expired")) DispensaludColors.Error else DispensaludColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (latestCommand.receivedAt != null) {
                        Text(
                            "Recibida por el equipo: ${Formats.dateTime(Instant.ofEpochMilli(latestCommand.receivedAt))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = DispensaludColors.TextSecondary,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { onSetLed(slot, true) },
                        enabled = canControlSlot,
                        modifier = Modifier.weight(1f).heightIn(min = buttonHeight),
                    ) {
                        Text("Encender luz casilla $slot")
                    }
                    OutlinedButton(
                        onClick = { onSetLed(slot, false) },
                        enabled = canControlSlot,
                        modifier = Modifier.weight(1f).heightIn(min = buttonHeight),
                    ) {
                        Text("Apagar luz casilla $slot")
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { onSilenceReminder(slot) },
                    enabled = canSilenceSlot,
                    modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                ) {
                    Icon(Icons.Outlined.VolumeOff, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Apagar luz y silenciar aviso casilla $slot")
                }
                if (control != null && !control.supports("SILENCE_REMINDER")) {
                    Text(
                        text = "Apagar luz y silenciar aviso: Requiere actualización del equipo",
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.Warning,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        // Recent orders & recent hardware events
        if (control != null && control.commands.isNotEmpty()) {
            Text("Órdenes recientes al dispensador", style = MaterialTheme.typography.titleLarge)
            control.commands.take(6).forEach { cmd ->
                val cmdEffectiveStatus = cmd.effectiveStatus(effectiveNow)
                val cmdEffectiveCode = cmd.effectiveResultCode(effectiveNow)
                val cmdColor = when (cmdEffectiveStatus) {
                    "executed" -> DispensaludColors.Success
                    "pending", "received" -> DispensaludColors.Primary
                    "error", "expired" -> DispensaludColors.Error
                    else -> DispensaludColors.TextSecondary
                }
                DsCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            DispenserControlTexts.commandActionLabel(cmd),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        StatusBadge(DispenserControlTexts.commandStatusLabel(cmdEffectiveStatus), cmdColor)
                    }
                    Text(
                        text = if (cmdEffectiveStatus == "executed") {
                            "Categoría: Solicitud remota · Confirmación del programa del equipo"
                        } else {
                            "Categoría: Solicitud remota · ${DispenserControlTexts.commandStatusLabel(cmdEffectiveStatus)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.Primary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    val detailText = DispenserControlTexts.resultCodeDescription(cmdEffectiveCode)
                    if (detailText.isNotBlank()) {
                        Text(
                            detailText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (cmdEffectiveStatus in setOf("error", "expired")) DispensaludColors.Error else DispensaludColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    Text(
                        "Solicitada: ${Formats.dateTime(Instant.ofEpochMilli(cmd.createdAt))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (cmd.receivedAt != null) {
                        Text(
                            "Recibida por el equipo: ${Formats.dateTime(Instant.ofEpochMilli(cmd.receivedAt))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = DispensaludColors.TextSecondary,
                        )
                    }
                }
            }
        }

        if (control != null) {
            Text("Actividad reciente de botones y sensores", style = MaterialTheme.typography.titleLarge)
            if (control.hardwareEvents.isEmpty()) {
                DsCard {
                    Text(
                        "Aún no hay actividad reciente de botones o sensores reportada por el pastillero.",
                        color = DispensaludColors.TextSecondary,
                    )
                }
            } else {
                control.hardwareEvents.take(10).forEach { event ->
                    DsCard {
                        Text(
                            DispenserControlTexts.hardwareEventTitle(event.kind, event.slot, event.value),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (event.kind == "BUTTON_PRESSED") {
                                "Categoría: Botón físico en Casilla ${event.slot} (no clasifica dosis omitida ni confirma ingesta)"
                            } else {
                                "Categoría: Actividad física del hardware (${if (event.slot in 1..4) "Casilla ${event.slot}" else "Equipo compartido slot 0"})"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = DispensaludColors.Primary,
                        )
                        Text(
                            "Origen: ${DispenserControlTexts.hardwareEventSourceLabel(event.source)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = DispensaludColors.TextSecondary,
                        )
                        if (event.observedAt != null) {
                            Text(
                                "Hora observada: ${Formats.dateTime(Instant.ofEpochMilli(event.observedAt))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = DispensaludColors.TextSecondary,
                            )
                        } else {
                            Text(
                                "Hora de recepción: ${Formats.dateTime(Instant.ofEpochMilli(event.receivedAt))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = DispensaludColors.TextSecondary,
                            )
                        }
                        if (event.stockApplied || event.meaning == "ESTIMATED_HAND_REMOVAL") {
                            Text(
                                "Retiro estimado por entrada de mano: -${if (event.estimatedUnits > 0) event.estimatedUnits else 1} unidad estimada (no confirma toma).",
                                style = MaterialTheme.typography.bodySmall,
                                color = DispensaludColors.Primary,
                            )
                        }
                        if (event.stockReviewRequired) {
                            Text(
                                "Revisa el stock de la casilla: este acceso de sensor no descontó unidades automáticamente.",
                                style = MaterialTheme.typography.bodySmall,
                                color = DispensaludColors.Warning,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DispenserTestAndDiagnosticsCard(
    control: DispenserControl,
    effectiveNow: Long,
    isOnlineForActions: Boolean,
    busy: Boolean,
    buttonHeight: Dp,
    onRequestStatus: () -> Unit,
    onRunLedTest: () -> Unit,
    onRunBuzzerTest: () -> Unit,
    onSetTestMode: (Boolean) -> Unit,
) {
    val latestBuzzerCmd = control.latestBuzzerTestCommand()
    val latestBuzzerCmdStatus = latestBuzzerCmd?.effectiveStatus(effectiveNow)
    DsCard {
        Text("Modo de prueba y diagnóstico del pastillero", style = MaterialTheme.typography.titleMedium)
        Text(
            "Permite comprobar las 4 luces LED, el buzzer compartido y los botones físicos sin alterar tus tratamientos ni descontar stock.",
            style = MaterialTheme.typography.bodySmall,
            color = DispensaludColors.TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Firmware: ${control.firmware ?: "No informado"} · Protocolo: ${control.protocol?.toString() ?: "Pendiente de actualización"}",
            style = MaterialTheme.typography.bodySmall,
            color = DispensaludColors.TextSecondary,
        )
        Text(
            text = DispenserControlTexts.buzzerStatusTitle(control, effectiveNow),
            style = MaterialTheme.typography.bodySmall,
            color = if (control.reported?.buzzer?.active == true) DispensaludColors.Warning else DispensaludColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (latestBuzzerCmd != null && latestBuzzerCmdStatus != null) {
            Text(
                text = "Orden (Probar sonido): ${DispenserControlTexts.commandStatusLabel(latestBuzzerCmdStatus)}",
                style = MaterialTheme.typography.bodySmall,
                color = DispensaludColors.TextSecondary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onRequestStatus,
            enabled = isOnlineForActions && control.canRequestStatus(effectiveNow) && !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Text("Solicitar reporte al equipo")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onRunLedTest,
            enabled = isOnlineForActions && control.canRunLedTest(effectiveNow) && !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Text("Probar las 4 luces")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onRunBuzzerTest,
            enabled = isOnlineForActions && control.canRunBuzzerTest(effectiveNow) && !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Icon(Icons.Outlined.VolumeUp, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Probar sonido")
        }
        if (!control.supports("BUZZER_TEST")) {
            Text(
                text = "Probar sonido: Requiere actualización del equipo",
                style = MaterialTheme.typography.bodySmall,
                color = DispensaludColors.Warning,
                modifier = Modifier.padding(top = 4.dp),
            )
        } else if (control.hasAnyActiveReminder) {
            Text(
                text = "Probar sonido en pausa: hay un recordatorio activo con prioridad.",
                style = MaterialTheme.typography.bodySmall,
                color = DispensaludColors.Warning,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { onSetTestMode(true) },
                enabled = isOnlineForActions && control.canToggleTestMode(effectiveNow) && !busy,
                modifier = Modifier.weight(1f).heightIn(min = buttonHeight),
            ) {
                Text("Activar modo de prueba")
            }
            OutlinedButton(
                onClick = { onSetTestMode(false) },
                enabled = isOnlineForActions && control.canToggleTestMode(effectiveNow) && !busy,
                modifier = Modifier.weight(1f).heightIn(min = buttonHeight),
            ) {
                Text("Desactivar modo de prueba")
            }
        }
    }
}

@Composable
private fun SlotEditor(slot: JSONObject,treatments: List<JSONObject>,patients: List<JSONObject>,enabled: Boolean,canAssign: Boolean) {
    val initialStockMode = remember(slot.toString()) {
        if (slot.has("stockMode") && !slot.isNull("stockMode")) slot.getString("stockMode") else null
    }
    var stock by rememberSaveable { mutableStateOf(slot.getInt("stock").toString()) }
    var units by rememberSaveable { mutableStateOf(slot.getInt("units").toString()) }
    var threshold by rememberSaveable { mutableStateOf(slot.getInt("threshold").toString()) }
    var automatic by rememberSaveable { mutableStateOf(slot.getBoolean("decrementOnAccess")) }
    var stockMode by rememberSaveable { mutableStateOf(initialStockMode) }
    var recount by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(slot.optString("treatmentId","")) }
    val isHandAccess = stockMode == "HAND_ACCESS"
    SideEffect {
        val effectiveUnits = if (isHandAccess) 1 else (units.toIntOrNull() ?: -1)
        val effectiveAuto = if (isHandAccess) true else automatic
        slot.put("stock",stock.toIntOrNull() ?: -1).put("units",effectiveUnits)
            .put("threshold",threshold.toIntOrNull() ?: -1).put("decrementOnAccess",effectiveAuto)
            .put("recount",recount).put("treatmentId",selected.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
        if (stockMode != null) {
            slot.put("stockMode", stockMode)
        } else {
            slot.remove("stockMode")
        }
    }
    var expanded by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("Casilla "+slot.getInt("slot"),style=MaterialTheme.typography.titleMedium)
            Box {
                OutlinedButton(onClick={expanded=true},enabled=enabled&&canAssign) { Text(treatments.find { it.getString("id")==selected }?.let{t->t.getString("medicamento")+" · "+(patients.find { it.getString("id")==t.getString("patientId") }?.getString("name")?:"Persona asignada") }?:"Sin asignar") }
                DropdownMenu(expanded,{expanded=false}) {
                    DropdownMenuItem(text={Text("Sin asignar")},onClick={selected="";slot.put("treatmentId",JSONObject.NULL);expanded=false})
                    treatments.filter { it.getInt("compartimento")==slot.getInt("slot") }.forEach { t ->
                        DropdownMenuItem(text={Text(t.getString("medicamento")+" · "+(patients.find{it.getString("id")==t.getString("patientId")}?.getString("name")?:"Persona asignada"))},onClick={selected=t.getString("id");slot.put("treatmentId",selected);expanded=false})
                    }
                }
            }
            OutlinedTextField(stock,{stock=it;slot.put("stock",it.toIntOrNull()?:-1)},label={Text("Unidades restantes estimadas")},enabled=enabled,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            OutlinedTextField(units,{units=it;slot.put("units",it.toIntOrNull()?:-1)},label={Text("Unidades por acceso")},enabled=enabled&&!isHandAccess,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            OutlinedTextField(threshold,{threshold=it;slot.put("threshold",it.toIntOrNull()?:-1)},label={Text("Avisar cuando queden")},enabled=enabled,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = isHandAccess,
                    onCheckedChange = { checked ->
                        if (checked) {
                            stockMode = "HAND_ACCESS"
                            units = "1"
                            automatic = true
                            slot.put("stockMode", "HAND_ACCESS").put("units", 1).put("decrementOnAccess", true)
                        } else {
                            stockMode = "SCHEDULED_ACCESS"
                            slot.put("stockMode", "SCHEDULED_ACCESS")
                        }
                    },
                    enabled = enabled,
                )
                Text("Descontar 1 unidad estimada por cada entrada de mano (HAND_ACCESS)")
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(automatic,{automatic=it;slot.put("decrementOnAccess",it)},enabled=enabled&&!isHandAccess);Text("Descontar stock estimado por acceso") }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(recount,{recount=it;slot.put("recount",it)},enabled=enabled);Text("He contado o repuesto esta casilla") }
            Text("El sensor detecta entradas de la mano y no cuenta pastillas individuales ni confirma ingesta. Puedes cambiar el medicamento o corregir la cantidad al reponer sin borrar el historial anterior.")
        }
    }
}

@Composable
private fun ScheduleEditor(t: JSONObject,enabled: Boolean,save: (JSONObject,String,Boolean)->Unit) {
    var hours by rememberSaveable { mutableStateOf((0 until t.getJSONArray("horarios").length()).joinToString(", ") { t.getJSONArray("horarios").getString(it) }) }
    var active by rememberSaveable { mutableStateOf(t.getBoolean("activo")) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("Horario: "+t.getString("medicamento"))
            OutlinedTextField(hours,{hours=it},label={Text("Hora de Perú: 08:00, 20:00")},enabled=enabled)
            Row { Checkbox(active,{active=it},enabled=enabled);Text("Tratamiento activo") }
            Button(onClick={save(t,hours,active)},enabled=enabled) { Text("Guardar horarios") }
        }
    }
}
