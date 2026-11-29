package com.dante.dispensalud.data.devices

import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class DispenserConnection(
    val status: String,
    val lastCommunicationAt: Long?,
    val lastReportAt: Long?,
    val staleAfterMs: Long,
) {
    /**
     * La antigüedad del control protocolo 2 depende de lastReportAt (no de lastCommunicationAt,
     * que en firmware antiguo puede provenir del endpoint anterior).
     */
    fun isReportStale(nowMs: Long): Boolean =
        lastReportAt == null || (nowMs - lastReportAt) >= staleAfterMs

    fun effectiveStatus(nowMs: Long): String = when {
        status == "unknown" || lastReportAt == null -> "unknown"
        status == "online" && !isReportStale(nowMs) -> "online"
        else -> "offline"
    }
}

data class DispenserBuzzerState(
    val active: Boolean,
    val output: Boolean,
    val source: String,
    val activeSlots: List<Boolean>,
    val testUntil: Long?,
) {
    val audibleSlots: List<Int>
        get() = (1..4).filter { slot -> activeSlots.getOrNull(slot - 1) == true }

    fun isTestActive(nowMs: Long): Boolean =
        source == "TEST" && (testUntil == null || testUntil > nowMs)
}

data class DispenserReported(
    val leds: List<Boolean>,
    val sensors: List<Boolean?>,
    val buttons: List<Boolean?>,
    val reminderActive: List<Boolean>,
    val ledOrigins: List<String>,
    val testModeUntil: Long?,
    val telemetryError: String?,
    val bootId: String,
    val sessionId: String,
    val reportSequence: Long,
    val uptimeMs: Long,
    val receivedAt: Long,
    val activeOccurrences: List<String?> = listOf(null, null, null, null),
    val reminderSilenced: List<Boolean> = listOf(false, false, false, false),
    val buzzer: DispenserBuzzerState? = null,
) {
    fun isTestModeActive(serverNow: Long): Boolean = testModeUntil != null && testModeUntil > serverNow
}

data class DispenserDesiredSlot(
    val slot: Int,
    val on: Boolean,
    val commandId: String,
    val sequence: Long,
    val requestedAt: Long,
    val expiresAt: Long,
) {
    /** expiresAt es el plazo máximo de entrega para órdenes aún no confirmadas; no invalida órdenes ya terminales. */
    fun isDeliveryWindowElapsed(nowMs: Long): Boolean = nowMs >= expiresAt
}

data class DispenserCommand(
    val id: String,
    val sequence: Long,
    val action: String,
    val slot: Int?,
    val parameters: JSONObject,
    val status: String,
    val createdAt: Long,
    val expiresAt: Long,
    val receivedAt: Long?,
    val completedAt: Long?,
    val resultCode: String?,
    val deviceId: String? = null,
    val requestedByUid: String? = null,
    val fingerprint: String? = null,
    val sessionId: String? = null,
) {
    /** En el contrato productivo (schema 2), el id de la orden es exactamente el requestId de 32 hex enviado al crearla. */
    val requestId: String get() = id

    val isTerminal: Boolean
        get() = status in TERMINAL_STATUSES

    /**
     * Mantiene intactos los estados terminales (executed, error, expired, superseded) aunque haya
     * pasado expiresAt; solo vence por reloj si seguía en pending o received.
     */
    fun effectiveStatus(nowMs: Long): String =
        if (!isTerminal && nowMs >= expiresAt) "expired" else status

    fun effectiveResultCode(nowMs: Long): String? =
        if (!isTerminal && nowMs >= expiresAt && resultCode == null) "NO_CONFIRMATION" else resultCode

    val requestedLedOn: Boolean?
        get() = when (action) {
            "SET_LED" -> if (parameters.has("on") && !parameters.isNull("on")) parameters.getBoolean("on") else null
            "SILENCE_REMINDER" -> false
            else -> null
        }

    val requestedOccurrenceId: String?
        get() = if (action == "SILENCE_REMINDER" && parameters.has("occurrenceId") && !parameters.isNull("occurrenceId")) {
            parameters.getString("occurrenceId")
        } else null

    companion object {
        val TERMINAL_STATUSES = setOf("executed", "error", "expired", "superseded")
    }
}

data class DispenserHardwareEvent(
    val id: String,
    val bootId: String,
    val sequence: Long,
    val kind: String,
    val slot: Int,
    val value: Boolean,
    val source: String,
    val observedAt: Long?,
    val uptimeMs: Long,
    val receivedAt: Long,
    val stockApplied: Boolean = false,
    val stockReviewRequired: Boolean = false,
    val estimatedUnits: Int = 0,
    val meaning: String? = null,
)

data class DispenserSlotInventory(
    val slot: Int,
    val stock: Int,
    val threshold: Int,
    val units: Int,
    val decrementOnAccess: Boolean,
    val stockMode: String,
    val stockSetAt: Long,
    val lowStock: Boolean,
    val handAccessSupported: Boolean,
) {
    val isHandAccessMode: Boolean get() = stockMode == "HAND_ACCESS"
    val handAccessPendingFirmware: Boolean
        get() = isHandAccessMode && decrementOnAccess && !handAccessSupported
}

data class DispenserControl(
    val schema: Int,
    val serverNow: Long,
    val deviceId: String,
    val name: String,
    val role: String,
    val connection: DispenserConnection,
    val protocol: Int?,
    val firmware: String?,
    val capabilities: Set<String>,
    val reported: DispenserReported?,
    val desired: Map<Int, DispenserDesiredSlot>,
    val commands: List<DispenserCommand>,
    val hardwareEvents: List<DispenserHardwareEvent>,
    val pollAfterMs: Long,
    val lastSequence: Long = 0L,
    val expectedLatencyMs: Long = 25_000L,
    val gpioFeedback: String = "REPORTED_OUTPUT_NOT_PHYSICAL_PROOF",
    val syncedAtElapsedMs: Long = 0L,
    val inventory: Map<Int, DispenserSlotInventory> = emptyMap(),
) {
    val canControlRole: Boolean get() = role in setOf("owner", "caregiver")
    val isProtocol2: Boolean get() = protocol == 2
    val supportsHandAccessEstimate: Boolean get() = "HAND_ACCESS_ESTIMATE" in capabilities

    /** Calcula la hora del servidor anclada al tiempo monótono transcurrido desde la última respuesta válida. */
    fun effectiveServerNow(currentElapsedMs: Long = syncedAtElapsedMs): Long =
        serverNow + (currentElapsedMs - syncedAtElapsedMs).coerceAtLeast(0L)

    fun effectiveConnectionStatus(currentElapsedMs: Long = syncedAtElapsedMs): String =
        connection.effectiveStatus(effectiveServerNow(currentElapsedMs))

    val effectiveConnectionStatus: String get() = effectiveConnectionStatus(syncedAtElapsedMs)
    val isOnline: Boolean get() = effectiveConnectionStatus == "online"
    val isTestModeActive: Boolean get() = reported?.isTestModeActive(serverNow) == true
    fun isTestModeActiveAt(nowMs: Long): Boolean = reported?.isTestModeActive(nowMs) == true
    val hasAnyActiveReminder: Boolean get() = reported?.reminderActive?.any { it } == true

    fun supports(capability: String): Boolean = isProtocol2 && capability in capabilities
    val supportsBuzzerControl: Boolean get() = supports("SILENCE_REMINDER") || supports("BUZZER_TEST")
    fun isConnectionFreshAt(nowMs: Long = serverNow): Boolean = connection.effectiveStatus(nowMs) == "online"

    fun isSlotReminderActive(slot: Int): Boolean = reported?.reminderActive?.getOrNull(slot - 1) == true
    fun isSlotReminderSilenced(slot: Int): Boolean = reported?.reminderSilenced?.getOrNull(slot - 1) == true
    fun activeOccurrenceForSlot(slot: Int): String? = reported?.activeOccurrences?.getOrNull(slot - 1)

    /** Casillas actualmente audibles en el buzzer compartido (según reported.buzzer.activeSlots o reminderActive). */
    val audibleReminderSlots: List<Int>
        get() {
            val buzzerSlots = reported?.buzzer?.audibleSlots
            if (buzzerSlots != null) return buzzerSlots
            return (1..4).filter { slot -> isSlotReminderActive(slot) && !isSlotReminderSilenced(slot) }
        }

    fun otherAudibleSlots(excludingSlot: Int): List<Int> =
        audibleReminderSlots.filter { it != excludingSlot }

    fun canSetLed(slot: Int, nowMs: Long = serverNow): Boolean =
        slot in 1..4 &&
            canControlRole &&
            supports("SET_LED") &&
            isConnectionFreshAt(nowMs) &&
            !isTestModeActiveAt(nowMs) &&
            !isSlotReminderActive(slot)

    fun canSilenceReminder(slot: Int, nowMs: Long = serverNow): Boolean =
        slot in 1..4 &&
            canControlRole &&
            supports("SILENCE_REMINDER") &&
            isConnectionFreshAt(nowMs) &&
            isSlotReminderActive(slot) &&
            !activeOccurrenceForSlot(slot).isNullOrBlank()

    fun canRunBuzzerTest(nowMs: Long = serverNow): Boolean =
        canControlRole &&
            supports("BUZZER_TEST") &&
            isConnectionFreshAt(nowMs) &&
            !hasAnyActiveReminder

    fun canRunLedTest(nowMs: Long = serverNow): Boolean =
        canControlRole && supports("LED_TEST") && isConnectionFreshAt(nowMs) && !hasAnyActiveReminder

    fun canToggleTestMode(nowMs: Long = serverNow): Boolean =
        canControlRole && supports("TEST_MODE") && isConnectionFreshAt(nowMs) && !hasAnyActiveReminder

    fun canRequestStatus(nowMs: Long = serverNow): Boolean =
        canControlRole && supports("GET_STATUS") && isConnectionFreshAt(nowMs)

    fun latestCommandForSlot(slot: Int): DispenserCommand? =
        commands.firstOrNull { it.slot == slot && it.action in setOf("SET_LED", "SILENCE_REMINDER") }

    fun latestSilenceCommandForSlot(slot: Int): DispenserCommand? =
        commands.firstOrNull { it.slot == slot && it.action == "SILENCE_REMINDER" }

    fun latestBuzzerTestCommand(): DispenserCommand? =
        commands.firstOrNull { it.action == "BUZZER_TEST" }

    fun commandForDesired(slot: Int): DispenserCommand? {
        val desiredSlot = desired[slot] ?: return latestCommandForSlot(slot)
        return commands.firstOrNull { it.id == desiredSlot.commandId } ?: latestCommandForSlot(slot)
    }

    /**
     * Evalúa el estado de la solicitud deseada en una casilla respetando órdenes terminales:
     * si la orden ya fue executed, error o superseded, no pasa a vencida aunque nowMs >= expiresAt.
     */
    fun desiredSlotEffectiveStatus(slot: Int, nowMs: Long = serverNow): String? {
        val desiredSlot = desired[slot]
        val cmd = commandForDesired(slot)
        if (cmd != null) {
            return cmd.effectiveStatus(nowMs)
        }
        if (desiredSlot != null) {
            return if (desiredSlot.isDeliveryWindowElapsed(nowMs)) "expired" else "pending"
        }
        return null
    }

    fun withUpdatedCommand(command: DispenserCommand): DispenserControl {
        val updatedCommands = (listOf(command) + commands.filterNot { it.id == command.id })
            .take(16)
        val updatedDesired = if (command.action in setOf("SET_LED", "SILENCE_REMINDER") &&
            command.slot != null && command.requestedLedOn != null &&
            command.status in setOf("pending", "received", "executed")
        ) {
            desired + (command.slot to DispenserDesiredSlot(
                slot = command.slot,
                on = command.requestedLedOn!!,
                commandId = command.id,
                sequence = command.sequence,
                requestedAt = command.createdAt,
                expiresAt = command.expiresAt,
            ))
        } else {
            desired
        }
        return copy(commands = updatedCommands, desired = updatedDesired)
    }
}

data class DispenserCommandDraft(
    val deviceId: String,
    val requestId: String = newRequestId(),
    val action: String,
    val slot: Int? = null,
    val on: Boolean? = null,
    val enabled: Boolean? = null,
    val durationMs: Int? = null,
    val occurrenceId: String? = null,
    val expiresInMs: Int = 45_000,
) {
    init {
        require(deviceId.matches(Regex("[a-f0-9]{24}"))) { "Identificador de pastillero inválido" }
        require(requestId.matches(Regex("[a-f0-9]{32}"))) { "Identificador de solicitud inválido" }
        require(action in setOf("SET_LED", "GET_STATUS", "LED_TEST", "TEST_MODE", "SILENCE_REMINDER", "BUZZER_TEST")) { "Acción no soportada" }
        require(expiresInMs in 5_000..60_000) { "Tiempo de expiración fuera de rango" }
        when (action) {
            "SET_LED" -> {
                require(slot in 1..4) { "La casilla física debe estar entre 1 y 4" }
                require(on != null) { "Indica si la luz debe encenderse o apagarse" }
                require((durationMs ?: 30_000) in 1_000..30_000) { "Duración de luz fuera de rango" }
            }
            "SILENCE_REMINDER" -> {
                require(slot in 1..4) { "La casilla física debe estar entre 1 y 4" }
                require(!occurrenceId.isNullOrBlank() && occurrenceId.matches(Regex("[a-f0-9]{64}"))) { "Identidad de aviso inválida" }
            }
            "BUZZER_TEST" -> {
                require(slot == null) { "La prueba del buzzer es compartida y no lleva casilla" }
                require((durationMs ?: 500) in 100..2_000) { "Prueba de sonido de 100 a 2.000 milisegundos" }
            }
            "GET_STATUS" -> require(slot == null) { "La consulta de estado no lleva casilla" }
            "LED_TEST" -> {
                require(slot == null) { "La prueba general de luces no lleva casilla" }
                require((durationMs ?: 5_000) in 1_000..10_000) { "Duración de prueba fuera de rango" }
            }
            "TEST_MODE" -> {
                require(slot == null) { "El modo de prueba no lleva casilla" }
                require(enabled != null) { "Indica si el modo de prueba se activa o desactiva" }
                require((durationMs ?: 60_000) in 1_000..120_000) { "Duración de modo de prueba fuera de rango" }
            }
        }
    }

    fun toJson(): JSONObject {
        val parameters = when (action) {
            "SET_LED" -> JSONObject()
                .put("on", requireNotNull(on))
                .put("durationMs", durationMs ?: 30_000)
            "SILENCE_REMINDER" -> JSONObject()
                .put("occurrenceId", requireNotNull(occurrenceId))
            "BUZZER_TEST" -> JSONObject()
                .put("durationMs", durationMs ?: 500)
            "GET_STATUS" -> JSONObject()
            "LED_TEST" -> JSONObject()
                .put("durationMs", durationMs ?: 5_000)
            "TEST_MODE" -> JSONObject()
                .put("enabled", requireNotNull(enabled))
                .put("durationMs", durationMs ?: 60_000)
            else -> JSONObject()
        }
        return JSONObject()
            .put("requestId", requestId)
            .put("action", action)
            .put("slot", slot ?: JSONObject.NULL)
            .put("parameters", parameters)
            .put("expiresInMs", expiresInMs)
    }

    companion object {
        fun newRequestId(): String = UUID.randomUUID().toString().replace("-", "").lowercase()
    }
}

/** Validate before exposing JSON to the screen; incomplete upstream data stays an operation error. */
object DeviceContract {
    private val validRoles = setOf("owner", "caregiver", "viewer")
    private val validConnectionStatuses = setOf("online", "offline", "unknown")
    private val validCapabilities = setOf(
        "SET_LED",
        "GET_STATUS",
        "LED_TEST",
        "TEST_MODE",
        "HARDWARE_EVENTS",
        "HAND_ACCESS_ESTIMATE",
        "SILENCE_REMINDER",
        "BUZZER_TEST",
    )
    private val validStockModes = setOf("SCHEDULED_ACCESS", "HAND_ACCESS")
    private val validLedOrigins = setOf("IDLE", "REMINDER", "REMOTE", "TEST", "BUTTON_TEST", "SAFETY")
    private val validBuzzerSources = setOf("IDLE", "REMINDER", "TEST", "SAFETY")
    private val validTelemetryErrors = setOf("HARDWARE_LOG_FULL", "HARDWARE_STORAGE_ERROR")
    private val validCommandActions = setOf("SET_LED", "GET_STATUS", "LED_TEST", "TEST_MODE", "SILENCE_REMINDER", "BUZZER_TEST")
    private val validCommandStatuses = setOf("pending", "received", "executed", "error", "expired", "superseded")
    private val validHardwareEventKinds = setOf(
        "BUTTON_PRESSED",
        "SENSOR_CHANGED",
        "LED_CHANGED",
        "MODE_CHANGED",
        "HARDWARE_ERROR",
        "BUZZER_CHANGED",
        "REMINDER_SILENCED",
    )

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONObject.optNullableLong(key: String): Long? =
        if (!has(key) || isNull(key)) null else getLong(key)
    private fun JSONObject.optNullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else getString(key)

    private fun JSONObject.identity() {
        require(getString("id").matches(Regex("[a-f0-9]{24}")))
        require(getString("name").isNotBlank())
        getJSONArray("lowStock")
    }

    fun list(result: JSONObject): JSONArray = result.getJSONArray("devices").also { rows ->
        rows.objects().forEach { it.identity() }
    }

    fun detail(result: JSONObject): JSONObject = result.also { d ->
        d.identity(); require(d.getString("role") in validRoles)
        require(d.getLong("revision") >= 0); d.getString("ownerUid"); d.getJSONObject("members")
        if (!d.isNull("lastSeen")) d.getLong("lastSeen")
        val slots = d.getJSONArray("slots").objects(); require(slots.size == 4)
        require(slots.map { it.getInt("slot") }.toSet() == setOf(1, 2, 3, 4))
        slots.forEach { s ->
            s.getInt("stock"); s.getInt("units"); s.getInt("threshold"); s.getBoolean("decrementOnAccess")
            if (!s.isNull("treatmentId")) s.getString("treatmentId")
            if (s.has("stockSetAt") && !s.isNull("stockSetAt")) require(s.getLong("stockSetAt") >= 0)
            if (s.has("stockMode") && !s.isNull("stockMode")) {
                val mode = s.getString("stockMode")
                require(mode in validStockModes)
                require(mode != "HAND_ACCESS" || s.getInt("units") == 1)
            }
        }
        d.getJSONArray("patients").objects().forEach { it.getString("id"); it.getString("name") }
        d.getJSONArray("treatments").objects().forEach { t ->
            t.getString("id"); t.getString("patientId"); t.getString("medicamento"); t.getInt("compartimento")
            t.getLong("revision"); t.getBoolean("activo"); t.getLong("fechaInicio")
            if (!t.isNull("fechaFin")) t.getLong("fechaFin")
            val hours = t.getJSONArray("horarios"); (0 until hours.length()).forEach { hours.getString(it) }
        }
        d.getJSONArray("events").objects().forEach { event ->
            require(event.getString("kind") in setOf("ACCESS", "ALERT", "SILENCED", "MISSED"))
            require(event.getInt("slot") in 1..4)
        }
    }

    fun parseCommand(cmd: JSONObject): DispenserCommand {
        val id = cmd.getString("id")
        require(id.matches(Regex("[a-f0-9]{32}"))) { "Identificador de orden inválido" }
        val sequence = cmd.getLong("sequence")
        require(sequence >= 0)
        val action = cmd.getString("action")
        require(action in validCommandActions)
        val slot = if (cmd.has("slot") && !cmd.isNull("slot")) {
            cmd.getInt("slot").also { require(it in 1..4) }
        } else null
        val parameters = cmd.getJSONObject("parameters")
        val status = cmd.getString("status")
        require(status in validCommandStatuses)
        val createdAt = cmd.getLong("createdAt")
        val expiresAt = cmd.getLong("expiresAt")
        require(createdAt > 0 && expiresAt >= createdAt)
        val deviceId = cmd.optNullableString("deviceId")?.also {
            require(it.matches(Regex("[a-f0-9]{24}")))
        }
        return DispenserCommand(
            id = id,
            sequence = sequence,
            action = action,
            slot = slot,
            parameters = JSONObject(parameters.toString()),
            status = status,
            createdAt = createdAt,
            expiresAt = expiresAt,
            receivedAt = cmd.optNullableLong("receivedAt"),
            completedAt = cmd.optNullableLong("completedAt"),
            resultCode = cmd.optNullableString("resultCode"),
            deviceId = deviceId,
            requestedByUid = cmd.optNullableString("requestedByUid"),
            fingerprint = cmd.optNullableString("fingerprint"),
            sessionId = cmd.optNullableString("sessionId"),
        )
    }

    fun commandResponse(result: JSONObject): Pair<DispenserCommand, Boolean> {
        val command = parseCommand(result.getJSONObject("command"))
        val duplicate = result.getBoolean("duplicate")
        return command to duplicate
    }

    fun control(result: JSONObject): DispenserControl {
        val schema = result.getInt("schema")
        require(schema == 2) { "Esquema de control no soportado: $schema" }
        val serverNow = result.getLong("serverNow")
        require(serverNow > 0)
        val deviceId = result.getString("deviceId")
        require(deviceId.matches(Regex("[a-f0-9]{24}")))
        val name = result.getString("name")
        require(name.isNotBlank())
        val role = result.getString("role")
        require(role in validRoles)

        val connObj = result.getJSONObject("connection")
        val connStatus = connObj.getString("status")
        require(connStatus in validConnectionStatuses)
        val staleAfterMs = connObj.getLong("staleAfterMs")
        require(staleAfterMs > 0)
        val connection = DispenserConnection(
            status = connStatus,
            lastCommunicationAt = connObj.optNullableLong("lastCommunicationAt"),
            lastReportAt = connObj.optNullableLong("lastReportAt"),
            staleAfterMs = staleAfterMs,
        )

        val protocol = if (result.has("protocol") && !result.isNull("protocol")) {
            result.getInt("protocol").also { require(it == 2) }
        } else null
        val firmware = result.optNullableString("firmware")

        val capsArr = result.getJSONArray("capabilities")
        val capabilities = (0 until capsArr.length()).map { idx ->
            capsArr.getString(idx).also { require(it in validCapabilities) }
        }.toSet()

        val reported = if (result.has("reported") && !result.isNull("reported")) {
            val rep = result.getJSONObject("reported")
            val ledsArr = rep.getJSONArray("leds")
            require(ledsArr.length() == 4)
            val leds = (0 until 4).map { ledsArr.getBoolean(it) }

            val sensorsArr = rep.getJSONArray("sensors")
            require(sensorsArr.length() == 4)
            val sensors = (0 until 4).map { if (sensorsArr.isNull(it)) null else sensorsArr.getBoolean(it) }

            val buttonsArr = rep.getJSONArray("buttons")
            require(buttonsArr.length() == 4)
            val buttons = (0 until 4).map { if (buttonsArr.isNull(it)) null else buttonsArr.getBoolean(it) }

            val remindersArr = rep.getJSONArray("reminderActive")
            require(remindersArr.length() == 4)
            val reminders = (0 until 4).map { remindersArr.getBoolean(it) }

            val originsArr = rep.getJSONArray("ledOrigins")
            require(originsArr.length() == 4)
            val origins = (0 until 4).map { idx ->
                originsArr.getString(idx).also { require(it in validLedOrigins) }
            }

            val telemetryError = rep.optNullableString("telemetryError")?.also {
                require(it in validTelemetryErrors)
            }
            val reportSequence = rep.getLong("reportSequence")
            require(reportSequence >= 0)
            val uptimeMs = rep.getLong("uptimeMs")
            require(uptimeMs >= 0)
            val receivedAt = rep.getLong("receivedAt")
            require(receivedAt > 0)

            val hasBuzzerCapabilities = capabilities.any { it in setOf("SILENCE_REMINDER", "BUZZER_TEST") }
            val hasBuzzerFields = rep.has("buzzer") || rep.has("activeOccurrences") || rep.has("reminderSilenced")
            val activeOccurrences: List<String?>
            val reminderSilenced: List<Boolean>
            val buzzerState: DispenserBuzzerState?
            if (hasBuzzerCapabilities || hasBuzzerFields) {
                val occArr = rep.getJSONArray("activeOccurrences")
                require(occArr.length() == 4) { "Se esperan cuatro identidades de aviso o null." }
                activeOccurrences = (0 until 4).map { idx ->
                    if (occArr.isNull(idx)) null else occArr.getString(idx).also {
                        require(it.matches(Regex("[a-f0-9]{64}"))) { "Identidad de aviso inválida" }
                    }
                }
                val silArr = rep.getJSONArray("reminderSilenced")
                require(silArr.length() == 4) { "Se esperan cuatro estados de silencio." }
                reminderSilenced = (0 until 4).map { silArr.getBoolean(it) }

                val bz = rep.getJSONObject("buzzer")
                val bzActive = bz.getBoolean("active")
                val bzOutput = bz.getBoolean("output")
                val bzSource = bz.getString("source").also { require(it in validBuzzerSources) { "Origen del buzzer inválido." } }
                val bzSlotsArr = bz.getJSONArray("activeSlots")
                require(bzSlotsArr.length() == 4)
                val bzActiveSlots = (0 until 4).map { bzSlotsArr.getBoolean(it) }
                val bzTestUntil = bz.optNullableLong("testUntil")?.also { require(it > 0L) }

                require(!bzOutput || bzActive) { "Salida de sonido incoherente." }
                require(bzActive == (bzActiveSlots.any { it } || bzSource == "TEST")) { "Actividad de sonido incoherente." }
                require(!bzActiveSlots.any { it } || bzSource == "REMINDER") { "Origen de aviso incoherente." }
                for (index in 0 until 4) {
                    require(!reminderSilenced[index] || (activeOccurrences[index] != null && !reminders[index])) {
                        "Silencio de aviso incoherente."
                    }
                    require(!bzActiveSlots[index] || (activeOccurrences[index] != null && reminders[index] && !reminderSilenced[index])) {
                        "Casilla audible incoherente."
                    }
                }
                buzzerState = DispenserBuzzerState(
                    active = bzActive,
                    output = bzOutput,
                    source = bzSource,
                    activeSlots = bzActiveSlots,
                    testUntil = bzTestUntil,
                )
            } else {
                activeOccurrences = listOf(null, null, null, null)
                reminderSilenced = listOf(false, false, false, false)
                buzzerState = null
            }

            DispenserReported(
                leds = leds,
                sensors = sensors,
                buttons = buttons,
                reminderActive = reminders,
                ledOrigins = origins,
                testModeUntil = rep.optNullableLong("testModeUntil"),
                telemetryError = telemetryError,
                bootId = rep.getString("bootId"),
                sessionId = rep.getString("sessionId"),
                reportSequence = reportSequence,
                uptimeMs = uptimeMs,
                receivedAt = receivedAt,
                activeOccurrences = activeOccurrences,
                reminderSilenced = reminderSilenced,
                buzzer = buzzerState,
            )
        } else null

        val desiredObj = result.getJSONObject("desired")
        val desired = mutableMapOf<Int, DispenserDesiredSlot>()
        desiredObj.keys().asSequence().forEach { key ->
            require(key in setOf("1", "2", "3", "4"))
            if (!desiredObj.isNull(key)) {
                val slotNum = key.toInt()
                val d = desiredObj.getJSONObject(key)
                val seq = d.getLong("sequence")
                require(seq >= 0)
                val reqAt = d.getLong("requestedAt")
                val expAt = d.getLong("expiresAt")
                require(reqAt > 0 && expAt >= reqAt)
                val commandId = d.getString("commandId")
                require(commandId.isNotBlank())
                desired[slotNum] = DispenserDesiredSlot(
                    slot = slotNum,
                    on = d.getBoolean("on"),
                    commandId = commandId,
                    sequence = seq,
                    requestedAt = reqAt,
                    expiresAt = expAt,
                )
            }
        }

        val commandsArr = result.getJSONArray("commands")
        require(commandsArr.length() <= 16)
        val commands = commandsArr.objects().map { parseCommand(it) }

        val eventsArr = result.getJSONArray("hardwareEvents")
        require(eventsArr.length() <= 24)
        val hardwareEvents = eventsArr.objects().map { e ->
            val id = e.getString("id")
            require(id.isNotBlank())
            val bootId = e.getString("bootId")
            val seq = e.getLong("sequence")
            require(seq >= 0)
            val kind = e.getString("kind")
            require(kind in validHardwareEventKinds)
            val slot = e.getInt("slot")
            if (kind in setOf("MODE_CHANGED", "HARDWARE_ERROR", "BUZZER_CHANGED")) {
                require(slot in 0..4)
                if (kind == "BUZZER_CHANGED") require(slot == 0) { "El buzzer es compartido." }
            } else {
                require(slot in 1..4)
            }
            val value = e.getBoolean("value")
            val source = e.getString("source")
            require(source.isNotBlank())
            val observedAt = e.optNullableLong("observedAt")
            val uptimeMs = e.getLong("uptimeMs")
            require(uptimeMs >= 0)
            val receivedAt = e.getLong("receivedAt")
            require(receivedAt > 0)
            val stockApplied = if (e.has("stockApplied") && !e.isNull("stockApplied")) e.getBoolean("stockApplied") else false
            val stockReviewRequired = if (e.has("stockReviewRequired") && !e.isNull("stockReviewRequired")) e.getBoolean("stockReviewRequired") else false
            val estimatedUnits = if (e.has("estimatedUnits") && !e.isNull("estimatedUnits")) {
                e.getInt("estimatedUnits").also { require(it in 0..1) }
            } else 0
            val meaning = e.optNullableString("meaning")?.also {
                require(it == "ESTIMATED_HAND_REMOVAL")
            }
            DispenserHardwareEvent(
                id = id,
                bootId = bootId,
                sequence = seq,
                kind = kind,
                slot = slot,
                value = value,
                source = source,
                observedAt = observedAt,
                uptimeMs = uptimeMs,
                receivedAt = receivedAt,
                stockApplied = stockApplied,
                stockReviewRequired = stockReviewRequired,
                estimatedUnits = estimatedUnits,
                meaning = meaning,
            )
        }

        val inventory = if (result.has("inventory") && !result.isNull("inventory")) {
            val invArr = result.getJSONArray("inventory").objects()
            require(invArr.size == 4) { "El inventario de control debe incluir exactamente 4 casillas" }
            require(invArr.map { it.getInt("slot") } == listOf(1, 2, 3, 4)) { "Casillas de inventario deben ir de 1 a 4" }
            invArr.associate { row ->
                val slotNum = row.getInt("slot")
                val stock = row.getInt("stock").also { require(it in 0..10_000) }
                val threshold = row.getInt("threshold").also { require(it in 0..10_000) }
                val units = row.getInt("units").also { require(it in 1..100) }
                val decrementOnAccess = row.getBoolean("decrementOnAccess")
                val stockMode = row.getString("stockMode").also {
                    require(it in validStockModes)
                    require(it != "HAND_ACCESS" || units == 1)
                }
                val stockSetAt = if (row.has("stockSetAt") && !row.isNull("stockSetAt")) {
                    row.getLong("stockSetAt").also { require(it >= 0L) }
                } else 0L
                val lowStock = row.getBoolean("lowStock")
                val handAccessSupported = row.getBoolean("handAccessSupported")
                slotNum to DispenserSlotInventory(
                    slot = slotNum,
                    stock = stock,
                    threshold = threshold,
                    units = units,
                    decrementOnAccess = decrementOnAccess,
                    stockMode = stockMode,
                    stockSetAt = stockSetAt,
                    lowStock = lowStock,
                    handAccessSupported = handAccessSupported,
                )
            }
        } else {
            emptyMap()
        }

        val pollAfterMs = result.getLong("pollAfterMs")
        require(pollAfterMs > 0)
        val lastSequence = result.optLong("lastSequence", 0L)
        require(lastSequence >= 0L)
        val expectedLatencyMs = result.optLong("expectedLatencyMs", 25_000L)
        require(expectedLatencyMs > 0L)
        val gpioFeedback = result.optString("gpioFeedback", "REPORTED_OUTPUT_NOT_PHYSICAL_PROOF")

        return DispenserControl(
            schema = schema,
            serverNow = serverNow,
            deviceId = deviceId,
            name = name,
            role = role,
            connection = connection,
            protocol = protocol,
            firmware = firmware,
            capabilities = capabilities,
            reported = reported,
            desired = desired,
            commands = commands,
            hardwareEvents = hardwareEvents,
            pollAfterMs = pollAfterMs,
            lastSequence = lastSequence,
            expectedLatencyMs = expectedLatencyMs,
            gpioFeedback = gpioFeedback,
            inventory = inventory,
        )
    }
}
