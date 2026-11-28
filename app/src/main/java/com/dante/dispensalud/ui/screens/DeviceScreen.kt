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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
    val buttonHeight: Dp = if (isElderUser) 58.dp else 52.dp
    var showAdvanced by rememberSaveable(isElderUser) { mutableStateOf(!isElderUser) }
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

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(if (isElderUser) 20.dp else 18.dp),
        verticalArrangement = Arrangement.spacedBy(if (isElderUser) 18.dp else 14.dp),
    ) {
        Text("Mi pastillero", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Cuatro casillas con sensores y recordatorios. Retiro manual, sin motor.",
            style = if (isElderUser) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
        )
        Text(
            "La batería alimenta el equipo; su porcentaje no se mide. Un acceso no confirma una toma.",
            style = MaterialTheme.typography.bodySmall,
            color = DispensaludColors.TextSecondary,
        )
        if (isElderUser) {
            StatusBadge(
                "Perfil Usuario · Vista simplificada con letra y botones grandes",
                DispensaludColors.Primary,
                Icons.Outlined.AccessibilityNew,
            )
        }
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

        // Control del dispensador section
        val control = state.control
        val detail = state.detail
        if (control != null || detail != null) {
            DispenserControlSection(
                state = state,
                control = control,
                detail = detail,
                isElderUser = isElderUser,
                buttonHeight = buttonHeight,
                onSetLed = { slot, on -> model.setLed(slot, on) },
                onRetryCommand = model::retryLastCommand,
                onDismissRetry = model::dismissRetryCommand,
            )
        }

        // Advanced & configuration section
        if (isElderUser && (hasSelectedDevice || hasAnyListedDevice)) {
            DsCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Opciones avanzadas", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Modo de prueba, ajuste de stock, horarios, familia y vinculación técnica.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DispensaludColors.TextSecondary,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                SecondaryButton(
                    text = if (showAdvanced) "Ocultar opciones avanzadas" else "Mostrar opciones avanzadas",
                    onClick = { showAdvanced = !showAdvanced },
                    modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                    icon = if (showAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.Tune,
                )
            }
        }

        val showLinkingForms = !isElderUser || !hasSelectedDevice || showAdvanced
        if (showLinkingForms) {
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
        }

        if (showAdvanced) {
            if (control != null) {
                DispenserTestAndDiagnosticsCard(
                    control = control,
                    busy = state.busy || state.controlBusy,
                    buttonHeight = buttonHeight,
                    onRequestStatus = model::requestStatus,
                    onRunLedTest = { model.runLedTest() },
                    onSetTestMode = { enabled -> model.setTestMode(enabled) },
                )
            }

            detail?.let { d ->
                val edit = d.getString("role") != "viewer"
                val slots = remember(d.toString()) { d.getJSONArray("slots").objects().map { JSONObject(it.toString()) } }
                val treatments = d.getJSONArray("treatments").objects()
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
                if (d.getJSONArray("lowStock").length() > 0) {
                    Text("Quedan pocas unidades. Revisa y repón las casillas " + d.getJSONArray("lowStock"))
                }
                Text("Asignación de casillas y reposición", style = MaterialTheme.typography.titleLarge)
                slots.forEach { slot ->
                    key(d.getString("id"), d.getLong("revision"), slot.getInt("slot")) {
                        SlotEditor(
                            slot = slot,
                            treatments = treatments,
                            patients = d.getJSONArray("patients").objects(),
                            enabled = edit && !state.busy,
                            canAssign = d.getString("role") == "owner",
                        )
                    }
                }
                if (edit) {
                    Button(
                        onClick = { model.saveSlots(JSONArray(slots)) },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                    ) {
                        Text("Guardar casillas y reposición")
                    }
                }
                if (edit) {
                    slots.filter { !it.isNull("treatmentId") }.forEach { slot ->
                        treatments.find { it.getString("id") == slot.getString("treatmentId") }?.let { t ->
                            key(t.toString()) { ScheduleEditor(t, !state.busy, model::saveSchedule) }
                        }
                    }
                }
                if (d.getString("role") == "owner") {
                    Text("Familia", style = MaterialTheme.typography.titleLarge)
                    OutlinedButton(
                        onClick = { model.invite("caregiver") },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                    ) {
                        Text("Invitar cuidador")
                    }
                    OutlinedButton(
                        onClick = { model.invite("viewer") },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                    ) {
                        Text("Invitar usuario de consulta")
                    }
                    OutlinedButton(
                        onClick = model::rotate,
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                    ) {
                        Text("Renovar clave del equipo")
                    }
                    val members = d.getJSONObject("members")
                    members.keys().asSequence().filter { it != d.getString("ownerUid") }.forEach { uid ->
                        Text("$uid · ${members.getString(uid)}")
                        TextButton(onClick = { model.removeMember(uid) }, enabled = !state.busy) {
                            Text("Retirar acceso")
                        }
                    }
                }
                Text("Actividad reciente del equipo", style = MaterialTheme.typography.titleLarge)
                Text("Acceso detectado no equivale a una toma confirmada.")
                d.getJSONArray("events").objects().forEach { event ->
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

    val slotAssignments = remember(detail?.toString()) {
        if (detail == null) emptyMap()
        else {
            val treatments = detail.getJSONArray("treatments").objects().associateBy { it.getString("id") }
            val patients = detail.getJSONArray("patients").objects().associateBy { it.getString("id") }
            detail.getJSONArray("slots").objects().associate { s ->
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
    }

    SectionTitle("Control del dispensador")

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

    // 4 Physical Compartments (1..4)
    if (control != null) {
        Text(
            "Cuatro compartimentos físicos (casillas 1 a 4)",
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            "El equipo informa la salida aplicada por su programa; la observación visual del LED físico corresponde a Luis.",
            style = MaterialTheme.typography.bodySmall,
            color = DispensaludColors.TextSecondary,
        )

        val effectiveNow = maxOf(state.controlNowMs, control.effectiveServerNow(android.os.SystemClock.elapsedRealtime()))
        (1..4).forEach { slot ->
            val index = slot - 1
            val rep = control.reported
            val reportedLed = rep?.leds?.getOrNull(index)
            val reportedSensor = rep?.sensors?.getOrNull(index)
            val reportedButton = rep?.buttons?.getOrNull(index)
            val reminderActive = rep?.reminderActive?.getOrNull(index) == true
            val ledOrigin = rep?.ledOrigins?.getOrNull(index)
            val desiredSlot = control.desired[slot]
            val latestCommand = control.commandForDesired(slot)
            val effectiveCommandStatus = latestCommand?.effectiveStatus(effectiveNow)
            val effectiveCommandCode = latestCommand?.effectiveResultCode(effectiveNow)
            val desiredEffectiveStatus = control.desiredSlotEffectiveStatus(slot, effectiveNow)
            val canControlSlot = control.canSetLed(slot, effectiveNow) && !state.controlBusy && !state.busy
            val assignmentText = slotAssignments[slot] ?: "Compartimento físico $slot de 4"

            DsCard(
                borderColor = when {
                    reminderActive -> DispensaludColors.Warning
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

                if (reminderActive) {
                    Spacer(Modifier.height(8.dp))
                    StatusBadge("Recordatorio de toma activo en casilla $slot", DispensaludColors.Warning, Icons.Outlined.NotificationsActive)
                    Text(
                        "Atiende primero el recordatorio en el pastillero antes de controlar esta luz manualmente.",
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.Warning,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Requested vs Reported state (terminal statuses executed/error/superseded never turn into expired after expiresAt)
                val requestedActionLabel = when {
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
            }
        }

        // Recent orders & recent hardware events
        if (control.commands.isNotEmpty()) {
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
                }
            }
        }
    }
}

@Composable
private fun DispenserTestAndDiagnosticsCard(
    control: DispenserControl,
    busy: Boolean,
    buttonHeight: Dp,
    onRequestStatus: () -> Unit,
    onRunLedTest: () -> Unit,
    onSetTestMode: (Boolean) -> Unit,
) {
    DsCard {
        Text("Modo de prueba y diagnóstico del pastillero", style = MaterialTheme.typography.titleMedium)
        Text(
            "Permite comprobar las 4 luces LED y los botones físicos sin alterar tus tratamientos ni descontar stock.",
            style = MaterialTheme.typography.bodySmall,
            color = DispensaludColors.TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Firmware: ${control.firmware ?: "No informado"} · Protocolo: ${control.protocol?.toString() ?: "Pendiente de actualización"}",
            style = MaterialTheme.typography.bodySmall,
            color = DispensaludColors.TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onRequestStatus,
            enabled = control.canRequestStatus() && !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Text("Solicitar reporte al equipo")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onRunLedTest,
            enabled = control.canRunLedTest() && !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
        ) {
            Text("Probar las 4 luces")
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { onSetTestMode(true) },
                enabled = control.canToggleTestMode() && !busy,
                modifier = Modifier.weight(1f).heightIn(min = buttonHeight),
            ) {
                Text("Activar modo de prueba")
            }
            OutlinedButton(
                onClick = { onSetTestMode(false) },
                enabled = control.canToggleTestMode() && !busy,
                modifier = Modifier.weight(1f).heightIn(min = buttonHeight),
            ) {
                Text("Desactivar modo de prueba")
            }
        }
    }
}

@Composable
private fun SlotEditor(slot: JSONObject,treatments: List<JSONObject>,patients: List<JSONObject>,enabled: Boolean,canAssign: Boolean) {
    var stock by rememberSaveable { mutableStateOf(slot.getInt("stock").toString()) }
    var units by rememberSaveable { mutableStateOf(slot.getInt("units").toString()) }
    var threshold by rememberSaveable { mutableStateOf(slot.getInt("threshold").toString()) }
    var automatic by rememberSaveable { mutableStateOf(slot.getBoolean("decrementOnAccess")) }
    var recount by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(slot.optString("treatmentId","")) }
    SideEffect {
        slot.put("stock",stock.toIntOrNull() ?: -1).put("units",units.toIntOrNull() ?: -1)
            .put("threshold",threshold.toIntOrNull() ?: -1).put("decrementOnAccess",automatic)
            .put("recount",recount).put("treatmentId",selected.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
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
            OutlinedTextField(units,{units=it;slot.put("units",it.toIntOrNull()?:-1)},label={Text("Unidades por acceso")},enabled=enabled,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            OutlinedTextField(threshold,{threshold=it;slot.put("threshold",it.toIntOrNull()?:-1)},label={Text("Avisar cuando queden")},enabled=enabled,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            Row { Checkbox(automatic,{automatic=it;slot.put("decrementOnAccess",it)},enabled=enabled);Text("Descontar stock estimado por acceso") }
            Row { Checkbox(recount,{recount=it;slot.put("recount",it)},enabled=enabled);Text("He contado o repuesto esta casilla") }
            Text("El sensor no cuenta pastillas. Corrige la cantidad al reponer.")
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
