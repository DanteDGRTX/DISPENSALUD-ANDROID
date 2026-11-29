package com.dante.dispensalud.viewmodel

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.data.devices.DeviceContract
import com.dante.dispensalud.data.devices.DeviceFailure
import com.dante.dispensalud.data.devices.DeviceGateway
import com.dante.dispensalud.data.devices.DispenserCommand
import com.dante.dispensalud.data.devices.DispenserCommandDraft
import com.dante.dispensalud.data.devices.DispenserControl
import com.dante.dispensalud.data.devices.DispenserHardwareEvent
import com.dante.dispensalud.domain.auth.AuthRepository
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.ui.util.Formats
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class DeviceUiState(
    val devices: JSONArray = JSONArray(),
    val detail: JSONObject? = null,
    val busy: Boolean = false,
    val message: String = "",
    val credential: String = "",
    val control: DispenserControl? = null,
    val controlBusy: Boolean = false,
    val controlMessage: String = "",
    val controlError: String = "",
    val controlSyncStale: Boolean = false,
    val controlSyncError: String = "",
    val controlNowMs: Long = 0L,
    val pendingRetryCommand: DispenserCommandDraft? = null,
    val liveActivityNotice: String = "",
    val liveActivityItems: List<String> = emptyList(),
) {
    /**
     * Estado de conexión visible para la UI:
     * - Si el último polling de control falló teniendo datos previos (controlSyncStale), no mantiene
     *   "online" con un serverNow congelado: devuelve "stale" (o "unknown" si aún no hubo primer reporte),
     *   preservando los últimos datos y su fecha.
     * - Un error al enviar un comando (controlError) NO altera este estado de conexión.
     */
    val visibleConnectionStatus: String
        get() = visibleConnectionStatus(control?.syncedAtElapsedMs ?: 0L)

    fun visibleConnectionStatus(currentElapsedMs: Long): String {
        val ctrl = control ?: return "unknown"
        val anchoredNow = maxOf(controlNowMs, ctrl.effectiveServerNow(currentElapsedMs))
        val base = ctrl.connection.effectiveStatus(anchoredNow)
        return if (controlSyncStale && base == "online") "stale" else base
    }
}

object DispenserControlTexts {
    fun commandStatusLabel(status: String): String = when (status) {
        "pending" -> "Orden pendiente"
        "received" -> "Recibida por el equipo"
        "executed" -> "Confirmada por el equipo"
        "error" -> "Orden fallida"
        "expired" -> "Orden vencida"
        "superseded" -> "Reemplazada"
        else -> "Estado desconocido"
    }

    fun commandActionLabel(command: DispenserCommand): String = when (command.action) {
        "SET_LED" -> {
            val slotText = command.slot?.let { "casilla $it" } ?: "casilla"
            when (command.requestedLedOn) {
                true -> "Encender luz de $slotText"
                false -> "Apagar luz de $slotText"
                null -> "Control de luz en $slotText"
            }
        }
        "GET_STATUS" -> "Solicitar reporte del pastillero"
        "LED_TEST" -> "Probar las 4 luces del pastillero"
        "BUZZER_TEST" -> "Probar sonido del pastillero"
        "SILENCE_REMINDER" -> {
            val slotText = command.slot?.let { "casilla $it" } ?: "casilla"
            "Apagar luz y silenciar aviso de $slotText"
        }
        "TEST_MODE" -> {
            val enabled = command.parameters.optBoolean("enabled", true)
            if (enabled) "Activar modo de prueba" else "Desactivar modo de prueba"
        }
        else -> "Orden al pastillero"
    }

    fun draftActionLabel(draft: DispenserCommandDraft): String = when (draft.action) {
        "SET_LED" -> {
            val slotText = draft.slot?.let { "casilla $it" } ?: "casilla"
            if (draft.on == true) "Encender luz de $slotText" else "Apagar luz de $slotText"
        }
        "SILENCE_REMINDER" -> {
            val slotText = draft.slot?.let { "casilla $it" } ?: "casilla"
            "Apagar luz y silenciar aviso de $slotText"
        }
        "BUZZER_TEST" -> "Probar sonido del pastillero"
        "GET_STATUS" -> "Solicitar reporte del pastillero"
        "LED_TEST" -> "Probar las 4 luces del pastillero"
        "TEST_MODE" -> if (draft.enabled == true) "Activar modo de prueba" else "Desactivar modo de prueba"
        else -> "Orden al pastillero"
    }

    fun resultCodeDescription(code: String?): String = when (code) {
        null, "" -> ""
        "OK" -> "Salida aplicada por el programa del equipo (la observación visual del LED físico corresponde a Luis)."
        "REMINDER_ACTIVE" -> "Hay un recordatorio de toma activo en esa casilla. Atiende primero el recordatorio."
        "NO_ACTIVE_REMINDER" -> "La casilla ya no tenía un aviso activo cuando el equipo recibió la orden."
        "REMINDER_CHANGED" -> "El aviso cambió a una nueva ocurrencia; la orden anterior no silenció la nueva alarma."
        "TEST_MODE_ACTIVE" -> "El modo de prueba está activo y bloquea el control individual de casillas."
        "EXPIRED" -> "La orden venció antes de aplicarse en el equipo."
        "STALE_SEQUENCE" -> "El equipo ignoró la orden porque ya procesó una orden más reciente."
        "STORAGE_ERROR" -> "El equipo reportó un problema en su memoria interna."
        "INVALID_COMMAND" -> "El equipo rechazó la orden por parámetros no válidos."
        "CLOCK_UNTRUSTED" -> "El reloj del equipo aún no está sincronizado para validar la orden."
        "NO_CONFIRMATION" -> "No se recibió confirmación dentro del plazo."
        "NEWER_COMMAND" -> "Otra orden más reciente reemplazó esta solicitud."
        "CONNECTION_RESET" -> "El equipo se reinició o reconectó en una nueva sesión y se cancelaron las órdenes o pruebas anteriores."
        "ACCESS_REVOKED" -> "Se retiró el permiso de control al solicitante antes de completar la orden."
        else -> "El equipo informó un aviso al procesar la orden."
    }

    fun commandFeedbackMessage(command: DispenserCommand, duplicate: Boolean): String = when (command.status) {
        "pending" -> if (duplicate) {
            "Orden ya registrada (sin duplicar): esperando confirmación del equipo."
        } else {
            "Orden registrada (pendiente): esperando confirmación del equipo."
        }
        "received" -> "Orden recibida por el equipo: pendiente de aplicar la salida en el programa."
        "executed" -> "Confirmada por el equipo: salida aplicada por el programa. La observación del LED físico corresponde a Luis."
        "error" -> {
            val detail = resultCodeDescription(command.resultCode)
            if (detail.isNotBlank()) "Orden fallida: $detail" else "Orden fallida: el equipo no pudo aplicarla."
        }
        "expired" -> {
            val detail = resultCodeDescription(command.resultCode)
            if (detail.isNotBlank()) "Orden vencida: $detail" else "Orden vencida: No se recibió confirmación dentro del plazo."
        }
        "superseded" -> "Orden reemplazada por una solicitud más reciente."
        else -> "Orden procesada."
    }

    fun ledOriginLabel(origin: String?): String = when (origin) {
        "IDLE" -> "En reposo"
        "REMINDER" -> "Recordatorio de dosis"
        "REMOTE" -> "Control desde la app"
        "TEST" -> "Prueba de luces"
        "BUTTON_TEST" -> "Prueba con botón físico"
        "SAFETY" -> "Apagado automático de seguridad"
        else -> "Sin reporte"
    }

    fun telemetryErrorLabel(error: String?): String? = when (error) {
        null, "" -> null
        "HARDWARE_LOG_FULL" -> "La cola de eventos del pastillero se llenó temporalmente; algunos eventos antiguos pudieron omitirse."
        "HARDWARE_STORAGE_ERROR" -> "El pastillero informó una incidencia en su almacenamiento interno."
        else -> "El pastillero informó una incidencia de diagnóstico."
    }

    fun hardwareEventTitle(kind: String, slot: Int, value: Boolean): String {
        val target = if (slot in 1..4) "Casilla $slot" else "Equipo general"
        val action = when (kind) {
            "BUTTON_PRESSED" -> if (value) "Botón físico presionado" else "Botón físico liberado"
            "SENSOR_CHANGED" -> if (value) "Acceso detectado en sensor" else "Sensor cerrado / en reposo"
            "LED_CHANGED" -> if (value) "Luz LED encendida" else "Luz LED apagada"
            "MODE_CHANGED" -> if (value) "Modo de prueba activado" else "Modo de prueba finalizado"
            "BUZZER_CHANGED" -> if (value) "Buzzer compartido activado" else "Buzzer compartido en silencio"
            "REMINDER_SILENCED" -> "Aviso actual silenciado y luz apagada"
            "HARDWARE_ERROR" -> "Aviso interno del hardware"
            else -> "Actividad del pastillero"
        }
        return "$target · $action"
    }

    fun buzzerStatusTitle(control: DispenserControl?, effectiveNow: Long): String {
        val bz = control?.reported?.buzzer ?: return if (control?.supportsBuzzerControl == true) {
            "Sonido del buzzer: sin reporte reciente"
        } else {
            "Sonido del buzzer: requiere actualización del equipo"
        }
        val audible = bz.audibleSlots
        return when {
            bz.source == "TEST" && bz.active -> "Buzzer sonando en prueba breve (apagado automático)"
            audible.isNotEmpty() -> {
                val slotsLabel = audible.joinToString(", ") { "Casilla $it" }
                val pulseNote = if (bz.output) "emitiendo tono" else "activo entre pulsos"
                "Buzzer activo por recordatorio ($pulseNote): $slotsLabel"
            }
            bz.active -> "Buzzer compartido activo"
            else -> "Buzzer compartido en silencio"
        }
    }

    fun hardwareEventSourceLabel(source: String): String = when (source.uppercase()) {
        "IDLE" -> "Estado en reposo"
        "REMINDER" -> "Recordatorio programado"
        "REMOTE" -> "Orden desde la app"
        "TEST" -> "Modo de prueba"
        "BUTTON_TEST" -> "Prueba con botón físico"
        "SAFETY" -> "Apagado automático de seguridad"
        "BUTTON" -> "Botón físico"
        "SENSOR" -> "Sensor de casilla"
        "SYSTEM", "BOOT", "FIRMWARE" -> "Sistema del pastillero"
        else -> "Pastillero"
    }

    fun liveCommandNotice(cmd: DispenserCommand, effectiveStatus: String): String {
        val ts = Formats.dateTime(Instant.ofEpochMilli(cmd.completedAt ?: cmd.receivedAt ?: cmd.createdAt))
        val actionLabel = commandActionLabel(cmd)
        val statusLabel = commandStatusLabel(effectiveStatus)
        return if (effectiveStatus == "executed") {
            "Confirmación del programa del equipo: $actionLabel · $statusLabel ($ts)."
        } else {
            "Nueva solicitud remota: $actionLabel · $statusLabel ($ts)."
        }
    }

    fun liveCommandTransitionNotice(cmd: DispenserCommand, effectiveStatus: String): String {
        val ts = Formats.dateTime(Instant.ofEpochMilli(cmd.completedAt ?: cmd.receivedAt ?: cmd.createdAt))
        val actionLabel = commandActionLabel(cmd)
        val statusLabel = commandStatusLabel(effectiveStatus)
        return if (effectiveStatus == "executed") {
            "Confirmación del programa del equipo: $actionLabel · $statusLabel ($ts)."
        } else {
            "Actualización de solicitud remota: $actionLabel · $statusLabel ($ts)."
        }
    }

    fun isPrimaryLiveHardwareEvent(event: DispenserHardwareEvent): Boolean = when (event.kind) {
        "BUTTON_PRESSED" -> true
        "REMINDER_SILENCED" -> true
        "HARDWARE_ERROR" -> true
        "MODE_CHANGED" -> true
        "SENSOR_CHANGED" -> event.value || event.stockApplied || event.meaning == "ESTIMATED_HAND_REMOVAL" || event.stockReviewRequired
        "LED_CHANGED", "BUZZER_CHANGED" -> false
        else -> false
    }

    fun liveHardwareEventNotice(event: DispenserHardwareEvent): String {
        val ts = Formats.dateTime(Instant.ofEpochMilli(event.observedAt ?: event.receivedAt))
        val target = if (event.slot in 1..4) "Casilla ${event.slot}" else "Equipo compartido (slot 0)"
        val sourceLabel = hardwareEventSourceLabel(event.source)
        return when (event.kind) {
            "BUTTON_PRESSED" -> {
                val stateText = if (event.value) "Botón físico presionado" else "Botón físico liberado"
                "Nueva pulsación de botón físico en $target: $stateText (origen: $sourceLabel · $ts). No confirma toma ni clasifica dosis omitida."
            }
            "REMINDER_SILENCED" -> {
                "Aviso actual silenciado en $target (origen: $sourceLabel · $ts). No confirma toma ni descuenta stock."
            }
            "SENSOR_CHANGED" -> {
                val stockNote = when {
                    event.stockApplied || event.meaning == "ESTIMATED_HAND_REMOVAL" ->
                        " · Descuento estimado: -${if (event.estimatedUnits > 0) event.estimatedUnits else 1} unidad"
                    event.stockReviewRequired ->
                        " · Requiere revisar el stock de la casilla"
                    else -> ""
                }
                "Nueva actividad de sensor físico en $target (${if (event.value) "acceso detectado" else "cerrado"} · $ts$stockNote)."
            }
            "HARDWARE_ERROR" -> {
                "Aviso interno del hardware en $target (origen: $sourceLabel · $ts)."
            }
            else -> {
                "Nueva actividad física del equipo: ${hardwareEventTitle(event.kind, event.slot, event.value)} (origen: $sourceLabel · $ts)."
            }
        }
    }
}

@HiltViewModel
class DeviceViewModel(
    private val auth: AuthRepository,
    private val repository: DeviceGateway,
    private val monotonicClock: () -> Long = { SystemClock.elapsedRealtime() },
) : ViewModel() {
    @Inject constructor(
        auth: AuthRepository,
        repository: DeviceGateway,
    ) : this(auth, repository, { SystemClock.elapsedRealtime() })
    private val mutable = MutableStateFlow(DeviceUiState())
    val state = mutable.asStateFlow()
    private var uid = (auth.session.value as? AuthSession.Verified)?.user?.uid
    private var activeJob: Job? = null
    private var controlJob: Job? = null
    private var pollJob: Job? = null
    private var controlPollingActive: Boolean = false
    private var trackedActivityDeviceId: String? = null
    private val seenCommandIds = LinkedHashSet<String>()
    private val seenCommandStatuses = LinkedHashMap<String, String>()
    private val seenHardwareEventIds = LinkedHashSet<String>()

    private fun recordSeenCommand(id: String, status: String) {
        if (id !in seenCommandIds && seenCommandIds.size >= MAX_SEEN_ACTIVITY_IDS) {
            val oldest = seenCommandIds.firstOrNull()
            if (oldest != null) {
                seenCommandIds.remove(oldest)
                seenCommandStatuses.remove(oldest)
            }
        }
        seenCommandIds.add(id)
        seenCommandStatuses[id] = status
        while (seenCommandStatuses.size > MAX_SEEN_ACTIVITY_IDS) {
            val oldestKey = seenCommandStatuses.keys.firstOrNull() ?: break
            seenCommandStatuses.remove(oldestKey)
        }
    }

    private fun recordSeenHardwareEvent(id: String) {
        if (id !in seenHardwareEventIds && seenHardwareEventIds.size >= MAX_SEEN_ACTIVITY_IDS) {
            val oldest = seenHardwareEventIds.firstOrNull()
            if (oldest != null) {
                seenHardwareEventIds.remove(oldest)
            }
        }
        seenHardwareEventIds.add(id)
    }

    private fun resetTrackedActivity() {
        trackedActivityDeviceId = null
        seenCommandIds.clear()
        seenCommandStatuses.clear()
        seenHardwareEventIds.clear()
    }

    private fun processIncomingActivity(id: String, snapshot: DispenserControl): List<String> {
        val effectiveNow = snapshot.serverNow
        if (trackedActivityDeviceId != id) {
            trackedActivityDeviceId = id
            seenCommandIds.clear()
            seenCommandStatuses.clear()
            seenHardwareEventIds.clear()
            snapshot.commands.forEach { cmd ->
                recordSeenCommand(cmd.id, cmd.effectiveStatus(effectiveNow))
            }
            snapshot.hardwareEvents.forEach { ev ->
                recordSeenHardwareEvent(ev.id)
            }
            return emptyList()
        }
        val notices = mutableListOf<String>()
        snapshot.commands.forEach { cmd ->
            val effStatus = cmd.effectiveStatus(effectiveNow)
            if (cmd.id !in seenCommandIds) {
                recordSeenCommand(cmd.id, effStatus)
                notices += DispenserControlTexts.liveCommandNotice(cmd, effStatus)
            } else if (seenCommandStatuses[cmd.id] != effStatus) {
                recordSeenCommand(cmd.id, effStatus)
                if (effStatus in setOf("executed", "error", "expired", "superseded")) {
                    notices += DispenserControlTexts.liveCommandTransitionNotice(cmd, effStatus)
                }
            }
        }
        snapshot.hardwareEvents.forEach { ev ->
            if (ev.id !in seenHardwareEventIds) {
                recordSeenHardwareEvent(ev.id)
                if (DispenserControlTexts.isPrimaryLiveHardwareEvent(ev)) {
                    notices += DispenserControlTexts.liveHardwareEventNotice(ev)
                }
            }
        }
        return notices
    }

    companion object {
        const val MAX_SEEN_ACTIVITY_IDS = 512
    }

    init {
        viewModelScope.launch {
            auth.session.collect {
                val current = (it as? AuthSession.Verified)?.user?.uid
                if (current != uid) {
                    activeJob?.cancel()
                    controlJob?.cancel()
                    pollJob?.cancel()
                    resetTrackedActivity()
                    uid = current
                    mutable.value = DeviceUiState()
                    if (current != null) {
                        refresh()
                        if (controlPollingActive) startPollLoop()
                    }
                }
            }
        }
        refresh()
    }

    private fun currentDeviceId(): String? =
        mutable.value.detail?.optString("id")?.takeIf { it.matches(Regex("[a-f0-9]{24}")) }
            ?: mutable.value.control?.deviceId

    private suspend fun request(path: String = "", method: String = "GET", body: JSONObject? = null): JSONObject =
        repository.request(path, method, body)

    private fun operation(block: suspend () -> Unit) {
        if (mutable.value.busy || activeJob?.isActive == true) return
        val expected = uid
        activeJob = viewModelScope.launch {
            mutable.update { it.copy(busy = true, message = "") }
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (uid == expected) {
                    mutable.update {
                        it.copy(
                            message = (error as? DeviceFailure)?.message
                                ?: "No se pudo completar la operación. Reintenta.",
                        )
                    }
                }
            } finally {
                if (uid == expected) mutable.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun list() {
        val result = DeviceContract.list(request())
        mutable.update { it.copy(devices = result) }
    }

    private suspend fun detail(id: String) {
        require(id.matches(Regex("[a-f0-9]{24}")))
        val previousId = currentDeviceId()
        if (previousId != null && previousId != id) {
            controlJob?.cancel()
            resetTrackedActivity()
            mutable.update {
                it.copy(
                    control = null,
                    controlBusy = false,
                    controlMessage = "",
                    controlError = "",
                    controlSyncStale = false,
                    controlSyncError = "",
                    controlNowMs = 0L,
                    pendingRetryCommand = null,
                    liveActivityNotice = "",
                    liveActivityItems = emptyList(),
                )
            }
        }
        val expected = uid
        val result = DeviceContract.detail(request("$id/"))
        mutable.update { it.copy(detail = result) }
        fetchControlSnapshot(id, expected)
    }

    private suspend fun fetchControlSnapshot(id: String, expectedUid: String?, preserveCommand: DispenserCommand? = null) {
        try {
            val raw = request("$id/control/")
            val elapsed = monotonicClock()
            val parsed = DeviceContract.control(raw).copy(syncedAtElapsedMs = elapsed)
            val merged = if (preserveCommand != null && parsed.commands.none { it.id == preserveCommand.id }) {
                parsed.withUpdatedCommand(preserveCommand)
            } else {
                parsed
            }
            if (uid == expectedUid && (currentDeviceId() == null || currentDeviceId() == id)) {
                val newNotices = processIncomingActivity(id, merged)
                mutable.update {
                    val updatedItems = if (newNotices.isNotEmpty()) {
                        (newNotices + it.liveActivityItems).distinct().take(5)
                    } else {
                        it.liveActivityItems
                    }
                    it.copy(
                        control = merged,
                        controlNowMs = merged.serverNow,
                        controlSyncStale = false,
                        controlSyncError = "",
                        liveActivityNotice = newNotices.firstOrNull() ?: it.liveActivityNotice,
                        liveActivityItems = updatedItems,
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (uid == expectedUid && (currentDeviceId() == null || currentDeviceId() == id)) {
                val msg = (error as? DeviceFailure)?.message
                    ?: "No se pudo consultar el control del dispensador. Reintenta."
                val elapsed = monotonicClock()
                mutable.update {
                    val existing = it.control
                    val anchoredNow = existing?.effectiveServerNow(elapsed) ?: it.controlNowMs
                    it.copy(
                        controlNowMs = anchoredNow,
                        controlSyncStale = existing != null,
                        controlSyncError = msg,
                        controlError = if (existing == null) msg else it.controlError,
                    )
                }
            }
        }
    }

    fun clearCredential() {
        mutable.update { it.copy(credential = "") }
    }

    fun dismissLiveActivityNotice() {
        mutable.update { it.copy(liveActivityNotice = "", liveActivityItems = emptyList()) }
    }

    fun refresh() = operation {
        list()
        currentDeviceId()?.let { id ->
            if (mutable.value.detail != null) detail(id)
            else fetchControlSnapshot(id, uid)
        }
    }

    fun select(id: String) = operation {
        if (currentDeviceId() != id) {
            controlJob?.cancel()
            resetTrackedActivity()
            mutable.update {
                it.copy(
                    credential = "",
                    control = null,
                    controlBusy = false,
                    controlMessage = "",
                    controlError = "",
                    controlSyncStale = false,
                    controlSyncError = "",
                    controlNowMs = 0L,
                    pendingRetryCommand = null,
                    liveActivityNotice = "",
                    liveActivityItems = emptyList(),
                )
            }
        } else {
            mutable.update { it.copy(credential = "") }
        }
        detail(id)
    }

    fun refreshControl(deviceId: String? = currentDeviceId()) {
        val id = deviceId?.takeIf { it.matches(Regex("[a-f0-9]{24}")) } ?: return
        if (mutable.value.controlBusy || controlJob?.isActive == true) return
        val expected = uid
        val previousId = currentDeviceId()
        if (previousId != null && previousId != id) {
            resetTrackedActivity()
            mutable.update {
                it.copy(
                    control = null,
                    controlMessage = "",
                    controlError = "",
                    controlSyncStale = false,
                    controlSyncError = "",
                    controlNowMs = 0L,
                    pendingRetryCommand = null,
                    liveActivityNotice = "",
                    liveActivityItems = emptyList(),
                )
            }
        }
        controlJob = viewModelScope.launch {
            mutable.update { it.copy(controlBusy = true, controlSyncError = "") }
            try {
                val raw = request("$id/control/")
                val elapsed = monotonicClock()
                val parsed = DeviceContract.control(raw).copy(syncedAtElapsedMs = elapsed)
                if (uid == expected) {
                    val newNotices = processIncomingActivity(id, parsed)
                    mutable.update {
                        val updatedItems = if (newNotices.isNotEmpty()) {
                            (newNotices + it.liveActivityItems).distinct().take(5)
                        } else {
                            it.liveActivityItems
                        }
                        it.copy(
                            control = parsed,
                            controlNowMs = parsed.serverNow,
                            controlSyncStale = false,
                            controlSyncError = "",
                            liveActivityNotice = newNotices.firstOrNull() ?: it.liveActivityNotice,
                            liveActivityItems = updatedItems,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (uid == expected) {
                    val msg = (error as? DeviceFailure)?.message
                        ?: "No se pudo consultar el control del dispensador. Reintenta."
                    val elapsed = monotonicClock()
                    mutable.update {
                        val existing = it.control
                        val anchoredNow = existing?.effectiveServerNow(elapsed) ?: it.controlNowMs
                        it.copy(
                            controlNowMs = anchoredNow,
                            controlSyncStale = existing != null,
                            controlSyncError = msg,
                            controlError = if (existing == null) msg else it.controlError,
                        )
                    }
                }
            } finally {
                if (uid == expected) mutable.update { it.copy(controlBusy = false) }
            }
        }
    }

    fun setControlPolling(active: Boolean) {
        if (controlPollingActive == active) return
        controlPollingActive = active
        if (active) {
            startPollLoop()
        } else {
            pollJob?.cancel()
            pollJob = null
        }
    }

    private fun startPollLoop() {
        pollJob?.cancel()
        if (!controlPollingActive) return
        val expected = uid ?: return
        pollJob = viewModelScope.launch {
            while (isActive && controlPollingActive && uid == expected) {
                val delayMs = (mutable.value.control?.pollAfterMs ?: 5_000L).coerceIn(1_000L, 60_000L)
                delay(delayMs)
                if (!controlPollingActive || uid != expected) break
                val id = currentDeviceId()
                if (id != null && !mutable.value.busy && !mutable.value.controlBusy && controlJob?.isActive != true) {
                    fetchControlSnapshot(id, expected)
                }
            }
        }
    }

    fun setLed(slot: Int, on: Boolean, durationMs: Int = 30_000) {
        val id = currentDeviceId() ?: return
        if (!validatePreconditions(action = "SET_LED", slot = slot)) return
        val draft = DispenserCommandDraft(
            deviceId = id,
            action = "SET_LED",
            slot = slot,
            on = on,
            durationMs = durationMs.coerceIn(1_000, 30_000),
        )
        submitCommand(draft)
    }

    fun requestStatus() {
        val id = currentDeviceId() ?: return
        if (!validatePreconditions(action = "GET_STATUS", slot = null)) return
        val draft = DispenserCommandDraft(
            deviceId = id,
            action = "GET_STATUS",
        )
        submitCommand(draft)
    }

    fun runLedTest(durationMs: Int = 5_000) {
        val id = currentDeviceId() ?: return
        if (!validatePreconditions(action = "LED_TEST", slot = null)) return
        val draft = DispenserCommandDraft(
            deviceId = id,
            action = "LED_TEST",
            durationMs = durationMs.coerceIn(1_000, 10_000),
        )
        submitCommand(draft)
    }

    fun setTestMode(enabled: Boolean, durationMs: Int = 60_000) {
        val id = currentDeviceId() ?: return
        if (!validatePreconditions(action = "TEST_MODE", slot = null)) return
        val draft = DispenserCommandDraft(
            deviceId = id,
            action = "TEST_MODE",
            enabled = enabled,
            durationMs = durationMs.coerceIn(1_000, 120_000),
        )
        submitCommand(draft)
    }

    fun silenceReminder(slot: Int, occurrenceId: String? = mutable.value.control?.activeOccurrenceForSlot(slot)) {
        val id = currentDeviceId() ?: return
        if (!validatePreconditions(action = "SILENCE_REMINDER", slot = slot, occurrenceId = occurrenceId)) return
        val validOccurrence = requireNotNull(occurrenceId)
        val draft = DispenserCommandDraft(
            deviceId = id,
            action = "SILENCE_REMINDER",
            slot = slot,
            occurrenceId = validOccurrence,
        )
        submitCommand(draft)
    }

    fun runBuzzerTest(durationMs: Int = 500) {
        val id = currentDeviceId() ?: return
        if (!validatePreconditions(action = "BUZZER_TEST", slot = null)) return
        val draft = DispenserCommandDraft(
            deviceId = id,
            action = "BUZZER_TEST",
            durationMs = durationMs.coerceIn(100, 2_000),
        )
        submitCommand(draft)
    }

    fun retryLastCommand() {
        val draft = mutable.value.pendingRetryCommand ?: return
        val currentId = currentDeviceId()
        if (currentId != null && draft.deviceId != currentId) {
            mutable.update { it.copy(pendingRetryCommand = null) }
            return
        }
        if (!validatePreconditions(action = draft.action, slot = draft.slot, occurrenceId = draft.occurrenceId)) return
        submitCommand(draft)
    }

    fun dismissRetryCommand() {
        mutable.update { it.copy(pendingRetryCommand = null, controlError = "") }
    }

    private fun validatePreconditions(action: String, slot: Int?, occurrenceId: String? = null): Boolean {
        val ctrl = mutable.value.control ?: return true
        val elapsed = monotonicClock()
        val effectiveNow = maxOf(mutable.value.controlNowMs, ctrl.effectiveServerNow(elapsed))
        if (!ctrl.canControlRole) {
            mutable.update {
                it.copy(
                    controlError = "Modo de solo consulta: tu cuenta no tiene permiso para enviar órdenes al pastillero.",
                    controlMessage = "",
                )
            }
            return false
        }
        if (!ctrl.isProtocol2) {
            mutable.update {
                it.copy(
                    controlError = "Actualización de firmware pendiente: el pastillero debe actualizarse al protocolo 2.",
                    controlMessage = "",
                )
            }
            return false
        }
        if (!ctrl.supports(action)) {
            mutable.update {
                it.copy(
                    controlError = if (action in setOf("SILENCE_REMINDER", "BUZZER_TEST")) {
                        "Requiere actualización del equipo: el firmware actual no admite órdenes remotas de sonido."
                    } else {
                        "Esta función no está disponible en la versión actual del pastillero."
                    },
                    controlMessage = "",
                )
            }
            return false
        }
        if (!ctrl.isConnectionFreshAt(effectiveNow) || mutable.value.controlSyncStale) {
            mutable.update {
                it.copy(
                    controlError = "Espera una comunicación reciente del equipo antes de enviar una orden física.",
                    controlMessage = "",
                )
            }
            return false
        }
        if (action == "SILENCE_REMINDER" && slot != null) {
            val currentOccurrence = ctrl.activeOccurrenceForSlot(slot)
            if (!ctrl.isSlotReminderActive(slot) || currentOccurrence.isNullOrBlank() ||
                occurrenceId.isNullOrBlank() || currentOccurrence != occurrenceId
            ) {
                mutable.update {
                    it.copy(
                        controlError = "El aviso cambió o ya fue silenciado. Actualiza antes de enviar otra orden.",
                        controlMessage = "",
                    )
                }
                return false
            }
        }
        if (action == "BUZZER_TEST" && ctrl.hasAnyActiveReminder) {
            mutable.update {
                it.copy(
                    controlError = "Hay un recordatorio activo. Tiene prioridad sobre la prueba de sonido.",
                    controlMessage = "",
                )
            }
            return false
        }
        if (action == "SET_LED" && slot != null) {
            if (ctrl.isTestModeActive) {
                mutable.update {
                    it.copy(
                        controlError = "El modo de prueba está activo. Desactívalo antes de controlar una casilla individual.",
                        controlMessage = "",
                    )
                }
                return false
            }
            if (ctrl.isSlotReminderActive(slot)) {
                mutable.update {
                    it.copy(
                        controlError = "Hay un recordatorio de toma activo en la casilla $slot. Atiende primero el recordatorio.",
                        controlMessage = "",
                    )
                }
                return false
            }
        }
        if ((action == "LED_TEST" || action == "TEST_MODE") && ctrl.hasAnyActiveReminder) {
            mutable.update {
                it.copy(
                    controlError = "Hay un recordatorio de toma activo en el pastillero. Atiéndelo antes de iniciar el modo de prueba.",
                    controlMessage = "",
                )
            }
            return false
        }
        return true
    }

    private fun submitCommand(draft: DispenserCommandDraft) {
        if (mutable.value.busy || mutable.value.controlBusy || controlJob?.isActive == true) return
        val expected = uid
        controlJob = viewModelScope.launch {
            mutable.update { it.copy(controlBusy = true, controlMessage = "", controlError = "") }
            try {
                val raw = request("${draft.deviceId}/commands/", "POST", draft.toJson())
                val (command, duplicate) = DeviceContract.commandResponse(raw)
                if (uid == expected && (currentDeviceId() == null || currentDeviceId() == draft.deviceId)) {
                    val feedback = DispenserControlTexts.commandFeedbackMessage(command, duplicate)
                    val isFailureState = command.status in setOf("error", "expired")
                    mutable.update {
                        it.copy(
                            control = it.control?.withUpdatedCommand(command),
                            pendingRetryCommand = null,
                            controlMessage = if (isFailureState) "" else feedback,
                            controlError = if (isFailureState) feedback else "",
                        )
                    }
                    fetchControlSnapshot(draft.deviceId, expected, preserveCommand = command)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (uid == expected && (currentDeviceId() == null || currentDeviceId() == draft.deviceId)) {
                    val failure = error as? DeviceFailure
                    val retryable = failure == null || failure.status == 0 ||
                        failure.status == 408 || failure.status == 429 || failure.status >= 500
                    val msg = failure?.message ?: "No se pudo enviar la orden al pastillero. Reintenta."
                    mutable.update {
                        it.copy(
                            controlError = msg,
                            controlMessage = "",
                            pendingRetryCommand = if (retryable) draft else null,
                        )
                    }
                }
            } finally {
                if (uid == expected) mutable.update { it.copy(controlBusy = false) }
            }
        }
    }

    fun create(name: String) = operation {
        val result = request(method = "POST", body = JSONObject().put("name", name))
        mutable.update { it.copy(credential = "ID: " + result.getString("id") + "\nClave: " + result.getString("secret")) }
        // The creation is committed remotely: preserve its one-time secret even if the following GET fails.
        detail(result.getString("id")); list()
    }

    fun accept(token: String) = operation {
        val result = request("accept/", "POST", JSONObject().put("invitation", token.trim()))
        detail(result.getString("id")); list()
    }

    fun saveSlots(slots: JSONArray) = operation {
        val current = mutable.value.detail ?: return@operation
        val result = DeviceContract.detail(
            request(
                current.getString("id") + "/",
                "PUT",
                JSONObject().put("revision", current.getLong("revision")).put("slots", slots),
            ),
        )
        mutable.update { it.copy(detail = result, message = "Casillas guardadas. El equipo recibirá los cambios al sincronizar.") }
        list()
    }

    fun saveSchedule(treatment: JSONObject, hours: String, active: Boolean) = operation {
        val current = mutable.value.detail ?: return@operation
        val body = JSONObject().put("treatmentId", treatment.getString("id"))
            .put("revision", treatment.getLong("revision"))
            .put("horarios", JSONArray(hours.split(',').map { it.trim() }))
            .put("fechaInicio", treatment.getLong("fechaInicio"))
            .put("fechaFin", treatment.opt("fechaFin") ?: JSONObject.NULL).put("activo", active)
        val result = DeviceContract.detail(request(current.getString("id") + "/schedule/", "POST", body))
        mutable.update { it.copy(detail = result, message = "Horarios guardados en Firebase.") }
    }

    fun invite(role: String) = operation {
        val id = mutable.value.detail?.getString("id") ?: return@operation
        val result = request("$id/invitations/", "POST", JSONObject().put("role", role))
        mutable.update { it.copy(message = "Invitación privada, válida una hora y un solo uso:\n" + result.getString("invitation")) }
    }

    fun rotate() = operation {
        val id = mutable.value.detail?.getString("id") ?: return@operation
        val result = request("$id/credential/", "POST")
        mutable.update {
            it.copy(
                credential = "ID: $id\nNueva clave: " + result.getString("secret"),
                message = "La clave anterior quedó revocada. Configura la nueva en el equipo.",
            )
        }
    }

    fun removeMember(member: String) = operation {
        val id = mutable.value.detail?.getString("id") ?: return@operation
        request("$id/remove-member/", "POST", JSONObject().put("memberUid", member))
        detail(id)
    }

    override fun onCleared() {
        activeJob?.cancel()
        controlJob?.cancel()
        pollJob?.cancel()
        super.onCleared()
    }
}
