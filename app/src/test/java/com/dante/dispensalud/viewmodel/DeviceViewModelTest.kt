package com.dante.dispensalud.viewmodel

import androidx.lifecycle.*
import com.dante.dispensalud.data.account.LocalTestAuth
import com.dante.dispensalud.data.devices.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk=[35],application=android.app.Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceViewModelTest {
    @get:Rule val main=MainDispatcherRule()
    private val store=ViewModelStore()
    private val auth=LocalTestAuth().apply { verify("device-account") }
    private var elapsedMs = 1_000L
    private fun vm(gateway:DeviceGateway):DeviceViewModel=ViewModelProvider(store,object:ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>)=DeviceViewModel(auth,gateway) { elapsedMs } as T
    })[DeviceViewModel::class.java]
    @After fun clear() { store.clear() }
    @Test fun creationSecretSurvivesFailureOfTheFollowingDetailRequest()=runTest {
        val vm=vm(DeviceGateway { path,method,_ -> when {
            method=="POST" -> JSONObject().put("id","a".repeat(24)).put("secret","one-time-test-secret")
            path.isNotEmpty() -> throw DeviceFailure("Detalle no disponible",503)
            else -> JSONObject("{\"devices\":[]}")
        } });runCurrent();vm.create("Casa");runCurrent()
        assertTrue(vm.state.value.credential.contains("one-time-test-secret"))
        assertEquals("Detalle no disponible",vm.state.value.message)
    }
    @Test fun logoutCancelsThePendingRequestAndClearsAllDeviceState()=runTest {
        var cancelled=false
        val vm=vm(DeviceGateway { _,_,_ -> try { awaitCancellation() } finally { cancelled=true } })
        runCurrent();auth.signOut();runCurrent()
        assertTrue(cancelled);assertFalse(vm.state.value.busy);assertTrue(vm.state.value.credential.isEmpty())
        assertEquals(0,vm.state.value.devices.length())
    }
    @Test fun rapidRepeatedActionsDoNotCreateTwoDevices()=runTest {
        var posts=0
        val vm=vm(DeviceGateway { _,method,_ -> if(method=="POST") { posts++;awaitCancellation() } else JSONObject("{\"devices\":[]}") })
        runCurrent();vm.create("Casa");vm.create("Casa");runCurrent();assertEquals(1,posts)
    }
    @Test fun incompleteApiDetailIsAnErrorAndNeverReachesTheScreen()=runTest {
        val vm=vm(DeviceGateway { path,_,_ -> if(path.isEmpty()) JSONObject("{\"devices\":[]}") else JSONObject("{\"id\":\"invalid\"}") })
        runCurrent();vm.select("a".repeat(24));runCurrent()
        assertNull(vm.state.value.detail);assertTrue(vm.state.value.message.isNotEmpty())
    }

    @Test fun realContractCommandResponseWithoutRequestIdAndControlWithNonEmptyCommandsMapIdAndReceivedAt() {
        val pendingResponse = JSONObject(
            """
            {
             "command":{
              "id":"11111111111111111111111111111111",
              "deviceId":"aaaaaaaaaaaaaaaaaaaaaaaa",
              "sequence":1,
              "action":"SET_LED",
              "slot":1,
              "parameters":{"on":true,"durationMs":30000},
              "requestedByUid":"uid-ficticio",
              "createdAt":1795780000000,
              "expiresAt":1795780045000,
              "status":"pending",
              "receivedAt":null,
              "completedAt":null,
              "resultCode":null,
              "fingerprint":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
              "sessionId":"cccccccccccccccc"
             },
             "duplicate":false
            }
            """.trimIndent(),
        )
        assertFalse(pendingResponse.getJSONObject("command").has("requestId"))
        val (pendingCmd, duplicate) = DeviceContract.commandResponse(pendingResponse)
        assertFalse(duplicate)
        assertEquals("11111111111111111111111111111111", pendingCmd.id)
        assertEquals("11111111111111111111111111111111", pendingCmd.requestId)
        assertNull(pendingCmd.receivedAt)
        assertNull(pendingCmd.completedAt)
        assertNull(pendingCmd.resultCode)

        val executedCmdJson = JSONObject(pendingResponse.getJSONObject("command").toString())
            .put("status", "executed")
            .put("receivedAt", 1795780002000L)
            .put("completedAt", 1795780003000L)
            .put("resultCode", "OK")
        val controlJson = sampleControlJson(
            deviceId = "a".repeat(24),
            commands = org.json.JSONArray().put(executedCmdJson),
        )
        val parsedControl = DeviceContract.control(controlJson)
        assertEquals(1, parsedControl.commands.size)
        val historyCmd = parsedControl.commands.single()
        assertEquals("11111111111111111111111111111111", historyCmd.id)
        assertEquals("executed", historyCmd.status)
        assertEquals(1795780002000L, historyCmd.receivedAt)
        assertEquals(1795780003000L, historyCmd.completedAt)
        assertEquals("OK", historyCmd.resultCode)
        assertEquals("REPORTED_OUTPUT_NOT_PHYSICAL_PROOF", parsedControl.gpioFeedback)

        // Verify accurate contract result code descriptions:
        assertTrue(DispenserControlTexts.resultCodeDescription("OK").contains("Salida aplicada por el programa"))
        assertTrue(DispenserControlTexts.resultCodeDescription("OK").contains("Luis"))
        assertEquals("No se recibió confirmación dentro del plazo.", DispenserControlTexts.resultCodeDescription("NO_CONFIRMATION"))
        assertTrue(DispenserControlTexts.resultCodeDescription("ACCESS_REVOKED").contains("solicitante"))
        assertFalse(DispenserControlTexts.resultCodeDescription("ACCESS_REVOKED").contains("clave"))
        assertTrue(DispenserControlTexts.resultCodeDescription("CONNECTION_RESET").contains("reinició o reconectó"))
        assertTrue(DispenserControlTexts.resultCodeDescription("CONNECTION_RESET").contains("pruebas anteriores"))
    }

    @Test fun controlLoadsFourSlotsAndSendsSetLedForEachCompartmentWithoutClaimingPhysicalSuccessOnPending() = runTest {
        val deviceId = "a".repeat(24)
        val postedBodies = mutableListOf<JSONObject>()
        var seq = 1L
        val vm = vm(DeviceGateway { path, method, body ->
            when {
                path.isEmpty() -> JSONObject("{\"devices\":[{\"id\":\"$deviceId\",\"name\":\"Pastillero Sala\",\"lowStock\":[]}]}")
                path == "$deviceId/" && method == "GET" -> sampleDetailJson(deviceId)
                path == "$deviceId/control/" && method == "GET" -> sampleControlJson(deviceId)
                path == "$deviceId/commands/" && method == "POST" -> {
                    val req = requireNotNull(body)
                    postedBodies += req
                    val slot = req.optInt("slot", 1)
                    val on = req.getJSONObject("parameters").optBoolean("on", true)
                    JSONObject().put("duplicate", false).put(
                        "command",
                        sampleCommandJson(
                            id = req.getString("requestId"),
                            deviceId = deviceId,
                            sequence = seq++,
                            action = req.getString("action"),
                            slot = slot,
                            on = on,
                            status = "pending",
                        ),
                    )
                }
                else -> error("Ruta no esperada: $method $path")
            }
        })
        runCurrent()
        vm.select(deviceId)
        runCurrent()

        val control = requireNotNull(vm.state.value.control)
        assertEquals(2, control.schema)
        assertEquals(2, control.protocol)
        assertEquals("online", control.effectiveConnectionStatus)
        assertEquals(listOf(false, true, false, false), control.reported?.leds)
        assertEquals(listOf(false, true, null, false), control.reported?.sensors)
        assertEquals(listOf(false, false, true, null), control.reported?.buttons)
        assertEquals(1, control.commands.size)
        assertEquals(1763850001000L, control.commands.first().receivedAt)

        for (slot in 1..4) {
            vm.setLed(slot, on = true)
            runCurrent()
            vm.setLed(slot, on = false)
            runCurrent()
        }
        assertEquals(8, postedBodies.size)
        val requestIds = postedBodies.map { it.getString("requestId") }
        assertEquals(8, requestIds.distinct().size)
        assertTrue(requestIds.all { it.matches(Regex("[a-f0-9]{32}")) })
        assertTrue(vm.state.value.controlMessage.contains("pendiente", ignoreCase = true))
        assertFalse(vm.state.value.controlMessage.contains("Confirmada por el equipo", ignoreCase = true))
    }

    @Test fun failedCommandSubmissionPreservesSameRequestIdOnManualRetryAndSwitchingDeviceClearsPendingRetry() = runTest {
        val deviceA = "a".repeat(24)
        val deviceB = "b".repeat(24)
        var failPosts = true
        val postedBodies = mutableListOf<JSONObject>()
        var latestCommandsForA = org.json.JSONArray()
        val vm = vm(DeviceGateway { path, method, body ->
            when {
                path.isEmpty() -> JSONObject("{\"devices\":[]}")
                path == "$deviceA/" -> sampleDetailJson(deviceA)
                path == "$deviceB/" -> sampleDetailJson(deviceB)
                path == "$deviceA/control/" -> sampleControlJson(deviceA, commands = latestCommandsForA)
                path == "$deviceB/control/" -> sampleControlJson(deviceB)
                path == "$deviceA/commands/" && method == "POST" -> {
                    val req = requireNotNull(body)
                    postedBodies += JSONObject(req.toString())
                    if (failPosts) throw DeviceFailure("Servicio temporalmente no disponible", 503)
                    val executed = sampleCommandJson(
                        id = req.getString("requestId"),
                        deviceId = deviceA,
                        sequence = 10L,
                        action = req.getString("action"),
                        slot = req.getInt("slot"),
                        on = req.getJSONObject("parameters").getBoolean("on"),
                        status = "executed",
                        receivedAt = 1763850007000L,
                        completedAt = 1763850008000L,
                        resultCode = "OK",
                    )
                    latestCommandsForA = org.json.JSONArray().put(executed)
                    JSONObject().put("duplicate", true).put("command", executed)
                }
                else -> error("Ruta no esperada: $method $path")
            }
        })
        runCurrent()
        vm.select(deviceA)
        runCurrent()

        vm.setLed(slot = 3, on = true)
        runCurrent()

        assertEquals(1, postedBodies.size)
        val firstRequestId = postedBodies.first().getString("requestId")
        assertNotNull(vm.state.value.pendingRetryCommand)
        assertEquals(firstRequestId, vm.state.value.pendingRetryCommand?.requestId)
        assertEquals("Servicio temporalmente no disponible", vm.state.value.controlError)

        // Manual retry reuses the exact same requestId, action, slot, and parameters, and matches command.id:
        failPosts = false
        vm.retryLastCommand()
        runCurrent()

        assertEquals(2, postedBodies.size)
        assertEquals(firstRequestId, postedBodies[1].getString("requestId"))
        assertEquals("SET_LED", postedBodies[1].getString("action"))
        assertEquals(3, postedBodies[1].getInt("slot"))
        assertNull(vm.state.value.pendingRetryCommand)
        val commandsAfterRetry = requireNotNull(vm.state.value.control).commands
        assertEquals(1, commandsAfterRetry.count { it.id == firstRequestId })
        assertEquals(1763850007000L, commandsAfterRetry.first { it.id == firstRequestId }.receivedAt)
        assertTrue(vm.state.value.controlMessage.contains("Confirmada por el equipo", ignoreCase = true))
        assertTrue(vm.state.value.controlMessage.contains("salida aplicada por el programa", ignoreCase = true))

        // If another command fails and the user switches to deviceB, the pending retry is cleared and never auto-sent:
        failPosts = true
        vm.setLed(slot = 1, on = false)
        runCurrent()
        assertNotNull(vm.state.value.pendingRetryCommand)
        vm.select(deviceB)
        runCurrent()
        assertNull(vm.state.value.pendingRetryCommand)
        assertEquals(deviceB, vm.state.value.control?.deviceId)
    }

    @Test fun viewerRoleAndLegacyProtocolBlockControlCommandsWithClearMessages() = runTest {
        val deviceId = "c".repeat(24)
        var currentRole = "viewer"
        var currentProtocol: Int? = 2
        var commandPosts = 0
        val vm = vm(DeviceGateway { path, method, _ ->
            when {
                path.isEmpty() -> JSONObject("{\"devices\":[]}")
                path == "$deviceId/" -> sampleDetailJson(deviceId, role = currentRole)
                path == "$deviceId/control/" -> sampleControlJson(deviceId, role = currentRole, protocol = currentProtocol)
                path == "$deviceId/commands/" && method == "POST" -> {
                    commandPosts++
                    JSONObject()
                }
                else -> error("Ruta no esperada: $path")
            }
        })
        runCurrent()
        vm.select(deviceId)
        runCurrent()

        vm.setLed(1, true)
        runCurrent()
        assertEquals(0, commandPosts)
        assertTrue(vm.state.value.controlError.contains("solo consulta", ignoreCase = true))

        currentRole = "owner"
        currentProtocol = null
        vm.refreshControl(deviceId)
        runCurrent()
        assertNull(vm.state.value.control?.protocol)

        vm.setLed(1, true)
        runCurrent()
        assertEquals(0, commandPosts)
        assertTrue(vm.state.value.controlError.contains("firmware pendiente", ignoreCase = true))
    }

    @Test fun pollingRunsOnlyWhileControlScreenIsVisibleAndStopsOnPause() = runTest {
        val deviceId = "d".repeat(24)
        var controlCalls = 0
        val vm = vm(DeviceGateway { path, _, _ ->
            when {
                path.isEmpty() -> JSONObject("{\"devices\":[]}")
                path == "$deviceId/" -> sampleDetailJson(deviceId)
                path == "$deviceId/control/" -> {
                    controlCalls++
                    sampleControlJson(deviceId)
                }
                else -> error("Ruta no esperada: $path")
            }
        })
        runCurrent()
        vm.select(deviceId)
        runCurrent()
        assertEquals(1, controlCalls)

        vm.setControlPolling(true)
        advanceTimeBy(5_100)
        runCurrent()
        assertEquals(2, controlCalls)

        vm.setControlPolling(false)
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(2, controlCalls)
    }

    @Test fun terminalCommandsStayTerminalAfterExpiresAtWhilePendingExpiresByDeliveryDeadline() {
        val deviceId = "a".repeat(24)
        val serverNow = 1763850100000L // past expiresAt (1763850051000L) for all commands below
        val cmdExecuted = sampleCommandJson(
            id = "11111111111111111111111111111111",
            deviceId = deviceId,
            sequence = 1L,
            slot = 1,
            on = true,
            status = "executed",
            receivedAt = 1763850007000L,
            completedAt = 1763850008000L,
            resultCode = "OK",
        )
        val cmdError = sampleCommandJson(
            id = "22222222222222222222222222222222",
            deviceId = deviceId,
            sequence = 2L,
            slot = 2,
            on = true,
            status = "error",
            receivedAt = 1763850007000L,
            completedAt = 1763850008000L,
            resultCode = "REMINDER_ACTIVE",
        )
        val cmdSuperseded = sampleCommandJson(
            id = "33333333333333333333333333333333",
            deviceId = deviceId,
            sequence = 3L,
            slot = 3,
            on = true,
            status = "superseded",
            completedAt = 1763850009000L,
            resultCode = "NEWER_COMMAND",
        )
        val cmdPendingPastDeadline = sampleCommandJson(
            id = "44444444444444444444444444444444",
            deviceId = deviceId,
            sequence = 4L,
            slot = 4,
            on = true,
            status = "pending",
            receivedAt = null,
            completedAt = null,
            resultCode = null,
        )
        val controlJson = sampleControlJson(
            deviceId = deviceId,
            serverNow = serverNow,
            lastCommunicationAt = serverNow - 5_000L,
            commands = org.json.JSONArray()
                .put(cmdExecuted)
                .put(cmdError)
                .put(cmdSuperseded)
                .put(cmdPendingPastDeadline),
        ).apply {
            put(
                "desired",
                JSONObject()
                    .put("1", JSONObject().put("on", true).put("commandId", "11111111111111111111111111111111").put("sequence", 1).put("requestedAt", 1763850006000L).put("expiresAt", 1763850051000L))
                    .put("2", JSONObject().put("on", true).put("commandId", "22222222222222222222222222222222").put("sequence", 2).put("requestedAt", 1763850006000L).put("expiresAt", 1763850051000L))
                    .put("3", JSONObject().put("on", true).put("commandId", "33333333333333333333333333333333").put("sequence", 3).put("requestedAt", 1763850006000L).put("expiresAt", 1763850051000L))
                    .put("4", JSONObject().put("on", true).put("commandId", "44444444444444444444444444444444").put("sequence", 4).put("requestedAt", 1763850006000L).put("expiresAt", 1763850051000L)),
            )
        }
        val control = DeviceContract.control(controlJson)
        assertEquals("executed", control.desiredSlotEffectiveStatus(1, serverNow))
        assertEquals("error", control.desiredSlotEffectiveStatus(2, serverNow))
        assertEquals("superseded", control.desiredSlotEffectiveStatus(3, serverNow))
        assertEquals("expired", control.desiredSlotEffectiveStatus(4, serverNow))
        assertEquals("NO_CONFIRMATION", control.commandForDesired(4)?.effectiveResultCode(serverNow))
    }

    @Test fun unknownConnectionPreservesUnknownStatusWithLegacyLastCommunicationAtAndUsesLastReportAtForStaleness() {
        val deviceId = "a".repeat(24)
        val serverNow = 1763850100000L
        val legacyUnknownJson = sampleControlJson(
            deviceId = deviceId,
            connectionStatus = "unknown",
            serverNow = serverNow,
            lastCommunicationAt = serverNow - 10_000L,
            lastReportAt = null,
        )
        val unknownControl = DeviceContract.control(legacyUnknownJson)
        assertEquals("unknown", unknownControl.effectiveConnectionStatus)
        assertEquals(serverNow - 10_000L, unknownControl.connection.lastCommunicationAt)
        assertNull(unknownControl.connection.lastReportAt)

        // When status is online, staleness uses lastReportAt (not lastCommunicationAt):
        val staleReportJson = sampleControlJson(
            deviceId = deviceId,
            connectionStatus = "online",
            serverNow = serverNow,
            lastCommunicationAt = serverNow - 2_000L,
            lastReportAt = serverNow - 95_000L, // > 90000 staleAfterMs
        )
        val staleControl = DeviceContract.control(staleReportJson)
        assertEquals("offline", staleControl.effectiveConnectionStatus)
    }

    @Test fun pollingFailureAndMonotonicElapsedTimeDoNotLeaveOnlineForeverWhileCommandFailureKeepsConnectionOnline() = runTest {
        val deviceId = "e".repeat(24)
        var failControlPoll = false
        var failCommandPost = true
        val serverNow = 1763850010000L
        val lastReportAt = 1763850005000L
        val vm = vm(DeviceGateway { path, method, _ ->
            when {
                path.isEmpty() -> JSONObject("{\"devices\":[]}")
                path == "$deviceId/" -> sampleDetailJson(deviceId)
                path == "$deviceId/control/" -> {
                    if (failControlPoll) throw DeviceFailure("Sin conexión con el servidor", 503)
                    sampleControlJson(deviceId, serverNow = serverNow, lastCommunicationAt = lastReportAt, lastReportAt = lastReportAt)
                }
                path == "$deviceId/commands/" && method == "POST" -> {
                    if (failCommandPost) throw DeviceFailure("Fallo al registrar orden", 503)
                    JSONObject()
                }
                else -> error("Ruta no esperada: $path")
            }
        })
        runCurrent()
        vm.select(deviceId)
        runCurrent()
        assertEquals("online", vm.state.value.visibleConnectionStatus)
        assertFalse(vm.state.value.controlSyncStale)

        // 1. A command error does NOT mark the connection as stale or offline:
        vm.setLed(1, true)
        runCurrent()
        assertEquals("Fallo al registrar orden", vm.state.value.controlError)
        assertFalse(vm.state.value.controlSyncStale)
        assertEquals("online", vm.state.value.visibleConnectionStatus)

        // 2. When polling fails, last data and dates are preserved, but connection status is no longer "online":
        failControlPoll = true
        elapsedMs += 6_000L
        vm.setControlPolling(true)
        advanceTimeBy(5_100)
        runCurrent()
        assertTrue(vm.state.value.controlSyncStale)
        assertNotNull(vm.state.value.control)
        assertEquals(lastReportAt, vm.state.value.control?.connection?.lastReportAt)
        assertEquals("stale", vm.state.value.visibleConnectionStatus)

        // 3. When monotonic elapsed time advances past staleAfterMs (90_000 ms), connection ages to "offline":
        elapsedMs += 90_000L
        advanceTimeBy(5_100)
        runCurrent()
        assertEquals("offline", vm.state.value.visibleConnectionStatus(elapsedMs))
        vm.setControlPolling(false)
    }

    @Test fun `control parser soporta contrato aditivo de inventario HAND_ACCESS eventos ESTIMATED_HAND_REMOVAL y sigue tolerante si inventory se omite`() {
        val deviceId = "a".repeat(24)

        // 1. Respuesta de servidor anterior sin inventory ni campos aditivos sigue siendo válida:
        val legacyJson = sampleControlJson(deviceId)
        assertFalse(legacyJson.has("inventory"))
        val legacySnapshot = DeviceContract.control(legacyJson)
        assertTrue(legacySnapshot.inventory.isEmpty())
        assertFalse(legacySnapshot.hardwareEvents.first().stockApplied)
        assertFalse(legacySnapshot.hardwareEvents.first().stockReviewRequired)
        assertEquals(0, legacySnapshot.hardwareEvents.first().estimatedUnits)
        assertNull(legacySnapshot.hardwareEvents.first().meaning)

        // 2. Respuesta con inventory (4 casillas), HAND_ACCESS_ESTIMATE y campos aditivos en hardwareEvents:
        val additiveJson = sampleControlJson(deviceId).apply {
            put("firmware", "2.1.0-hand-stock")
            put(
                "capabilities",
                org.json.JSONArray()
                    .put("SET_LED")
                    .put("GET_STATUS")
                    .put("LED_TEST")
                    .put("TEST_MODE")
                    .put("HARDWARE_EVENTS")
                    .put("HAND_ACCESS_ESTIMATE"),
            )
            put(
                "inventory",
                org.json.JSONArray()
                    .put(JSONObject("""{"slot":1,"stock":2,"threshold":3,"units":1,"decrementOnAccess":true,"stockMode":"HAND_ACCESS","stockSetAt":1763850000000,"lowStock":true,"handAccessSupported":true}"""))
                    .put(JSONObject("""{"slot":2,"stock":8,"threshold":2,"units":1,"decrementOnAccess":true,"stockMode":"HAND_ACCESS","stockSetAt":1763850000000,"lowStock":false,"handAccessSupported":false}"""))
                    .put(JSONObject("""{"slot":3,"stock":6,"threshold":2,"units":1,"decrementOnAccess":false,"stockMode":"SCHEDULED_ACCESS","stockSetAt":null,"lowStock":false,"handAccessSupported":true}"""))
                    .put(JSONObject("""{"slot":4,"stock":12,"threshold":4,"units":1,"decrementOnAccess":true,"stockMode":"SCHEDULED_ACCESS","stockSetAt":1763840000000,"lowStock":false,"handAccessSupported":true}""")),
            )
            put(
                "hardwareEvents",
                org.json.JSONArray()
                    .put(
                        JSONObject(
                            """
                            {
                              "id": "0123456789abcdef-11",
                              "bootId": "0123456789abcdef",
                              "sequence": 11,
                              "kind": "SENSOR_CHANGED",
                              "slot": 1,
                              "value": true,
                              "source": "IDLE",
                              "observedAt": 1763850008000,
                              "uptimeMs": 99000,
                              "receivedAt": 1763850009000,
                              "stockApplied": true,
                              "stockReviewRequired": false,
                              "estimatedUnits": 1,
                              "meaning": "ESTIMATED_HAND_REMOVAL"
                            }
                            """.trimIndent(),
                        ),
                    ),
            )
        }
        val snapshot = DeviceContract.control(additiveJson)
        assertTrue(snapshot.capabilities.contains("HAND_ACCESS_ESTIMATE"))
        val inv1 = requireNotNull(snapshot.inventory[1])
        assertEquals(2, inv1.stock)
        assertEquals(3, inv1.threshold)
        assertEquals("HAND_ACCESS", inv1.stockMode)
        assertTrue(inv1.lowStock)
        assertTrue(inv1.handAccessSupported)
        assertTrue(inv1.isHandAccessMode)
        assertFalse(inv1.handAccessPendingFirmware)

        val inv2 = requireNotNull(snapshot.inventory[2])
        assertTrue(inv2.isHandAccessMode)
        assertFalse(inv2.handAccessSupported)
        assertTrue(inv2.handAccessPendingFirmware)

        val event = snapshot.hardwareEvents.single()
        assertTrue(event.stockApplied)
        assertFalse(event.stockReviewRequired)
        assertEquals(1, event.estimatedUnits)
        assertEquals("ESTIMATED_HAND_REMOVAL", event.meaning)
    }

    @Test fun `detail y saveSlots validan stockMode HAND_ACCESS con units igual a 1 y envian PUT con revision CAS`() = runTest {
        val deviceId = "a".repeat(24)
        var capturedPutBody: JSONObject? = null
        val vm = vm(
            DeviceGateway { path, method, body ->
                when {
                    path.isEmpty() -> JSONObject("{\"devices\":[]}")
                    path == "$deviceId/" && method == "GET" -> sampleDetailJson(deviceId)
                    path == "$deviceId/" && method == "PUT" -> {
                        capturedPutBody = requireNotNull(body)
                        sampleDetailJson(deviceId).apply {
                            put("revision", 4)
                            put("slots", body.getJSONArray("slots"))
                        }
                    }
                    path == "$deviceId/control/" -> sampleControlJson(deviceId)
                    else -> error("Ruta no esperada: $method $path")
                }
            },
        )
        runCurrent()
        vm.select(deviceId)
        runCurrent()

        val slots = org.json.JSONArray()
            .put(JSONObject().put("slot", 1).put("stock", 14).put("units", 1).put("threshold", 4).put("decrementOnAccess", true).put("stockMode", "HAND_ACCESS").put("treatmentId", "t-1"))
            .put(JSONObject().put("slot", 2).put("stock", 8).put("units", 1).put("threshold", 2).put("decrementOnAccess", true).put("stockMode", "SCHEDULED_ACCESS").put("treatmentId", JSONObject.NULL))
            .put(JSONObject().put("slot", 3).put("stock", 6).put("units", 1).put("threshold", 2).put("decrementOnAccess", false).put("treatmentId", JSONObject.NULL))
            .put(JSONObject().put("slot", 4).put("stock", 12).put("units", 1).put("threshold", 4).put("decrementOnAccess", true).put("treatmentId", JSONObject.NULL))

        vm.saveSlots(slots)
        runCurrent()

        val sent = requireNotNull(capturedPutBody)
        assertEquals(3L, sent.getLong("revision"))
        assertEquals("HAND_ACCESS", sent.getJSONArray("slots").getJSONObject(0).getString("stockMode"))
        assertEquals(14, sent.getJSONArray("slots").getJSONObject(0).getInt("stock"))
        assertEquals("Casillas guardadas. El equipo recibirá los cambios al sincronizar.", vm.state.value.message)

        // HAND_ACCESS con units != 1 es rechazado por el contrato:
        val invalidDetail = sampleDetailJson(deviceId).apply {
            getJSONArray("slots").getJSONObject(0).put("stockMode", "HAND_ACCESS").put("units", 2)
        }
        try {
            DeviceContract.detail(invalidDetail)
            fail("Debió rechazar HAND_ACCESS con units != 1")
        } catch (_: IllegalArgumentException) {
            // Esperado
        }
    }

    @Test fun `buzzer control soporta SILENCE_REMINDER BUZZER_TEST multiples avisos ocurrencia cambiada desconexion caducidad y cambio de cuenta`() = runTest {
        val deviceId = "a".repeat(24)
        val occ1 = "1".repeat(64)
        val occ2 = "2".repeat(64)
        val occ1New = "3".repeat(64)
        val postedCommands = mutableListOf<JSONObject>()
        var failNextPost = false
        var currentControlJson = sampleControlJson(deviceId).apply {
            put("firmware", "2.2.0-buzzer")
            put(
                "capabilities",
                org.json.JSONArray()
                    .put("SET_LED")
                    .put("GET_STATUS")
                    .put("LED_TEST")
                    .put("TEST_MODE")
                    .put("HARDWARE_EVENTS")
                    .put("SILENCE_REMINDER")
                    .put("BUZZER_TEST"),
            )
            getJSONObject("reported").apply {
                put("leds", org.json.JSONArray().put(true).put(true).put(false).put(false))
                put("reminderActive", org.json.JSONArray().put(true).put(true).put(false).put(false))
                put("ledOrigins", org.json.JSONArray().put("REMINDER").put("REMINDER").put("IDLE").put("IDLE"))
                put("activeOccurrences", org.json.JSONArray().put(occ1).put(occ2).put(JSONObject.NULL).put(JSONObject.NULL))
                put("reminderSilenced", org.json.JSONArray().put(false).put(false).put(false).put(false))
                put(
                    "buzzer",
                    JSONObject()
                        .put("active", true)
                        .put("output", true)
                        .put("source", "REMINDER")
                        .put("activeSlots", org.json.JSONArray().put(true).put(true).put(false).put(false))
                        .put("testUntil", JSONObject.NULL),
                )
            }
            put(
                "hardwareEvents",
                org.json.JSONArray()
                    .put(
                        JSONObject(
                            """
                            {
                              "id": "0123456789abcdef-20",
                              "bootId": "0123456789abcdef",
                              "sequence": 20,
                              "kind": "BUZZER_CHANGED",
                              "slot": 0,
                              "value": true,
                              "source": "REMINDER",
                              "observedAt": 1763850004000,
                              "uptimeMs": 95000,
                              "receivedAt": 1763850004500
                            }
                            """.trimIndent(),
                        ),
                    )
                    .put(
                        JSONObject(
                            """
                            {
                              "id": "0123456789abcdef-21",
                              "bootId": "0123456789abcdef",
                              "sequence": 21,
                              "kind": "REMINDER_SILENCED",
                              "slot": 1,
                              "value": true,
                              "source": "REMOTE",
                              "observedAt": 1763850005000,
                              "uptimeMs": 96000,
                              "receivedAt": 1763850005500
                            }
                            """.trimIndent(),
                        ),
                    ),
            )
        }

        val vm = vm(
            DeviceGateway { path, method, body ->
                when {
                    path.isEmpty() -> JSONObject("{\"devices\":[]}")
                    path == "$deviceId/" -> sampleDetailJson(deviceId)
                    path == "$deviceId/control/" -> JSONObject(currentControlJson.toString())
                    path == "$deviceId/commands/" && method == "POST" -> {
                        val req = requireNotNull(body)
                        postedCommands += JSONObject(req.toString())
                        if (failNextPost) throw DeviceFailure("Fallo temporal HTTP 503", 503)
                        val cmd = JSONObject()
                            .put("id", req.getString("requestId"))
                            .put("deviceId", deviceId)
                            .put("sequence", 12L)
                            .put("action", req.getString("action"))
                            .put("slot", if (req.isNull("slot")) JSONObject.NULL else req.getInt("slot"))
                            .put("parameters", req.getJSONObject("parameters"))
                            .put("requestedByUid", "device-account")
                            .put("createdAt", 1763850006000L)
                            .put("expiresAt", 1763850051000L)
                            .put("status", "pending")
                            .put("receivedAt", JSONObject.NULL)
                            .put("completedAt", JSONObject.NULL)
                            .put("resultCode", JSONObject.NULL)
                            .put("fingerprint", "b".repeat(64))
                            .put("sessionId", "cccccccccccccccc")
                        JSONObject().put("duplicate", false).put("command", cmd)
                    }
                    else -> error("Ruta no esperada: $method $path")
                }
            },
        )
        runCurrent()
        vm.select(deviceId)
        runCurrent()

        val ctrl0 = requireNotNull(vm.state.value.control)
        assertTrue(ctrl0.supports("SILENCE_REMINDER"))
        assertTrue(ctrl0.supports("BUZZER_TEST"))
        assertEquals(listOf(1, 2), ctrl0.audibleReminderSlots)
        assertEquals(listOf(2), ctrl0.otherAudibleSlots(1))

        // 1. Mientras haya un recordatorio activo, BUZZER_TEST se bloquea porque el recordatorio tiene prioridad:
        vm.runBuzzerTest()
        runCurrent()
        assertEquals(0, postedCommands.size)
        assertTrue(vm.state.value.controlError.contains("recordatorio activo"))

        // 2. Silenciar casilla 1 envía SILENCE_REMINDER con occurrenceId exacto; HTTP 200 pendiente NO marca el aviso como silenciado hasta reported:
        vm.silenceReminder(1)
        runCurrent()
        assertEquals(1, postedCommands.size)
        assertEquals("SILENCE_REMINDER", postedCommands[0].getString("action"))
        assertEquals(1, postedCommands[0].getInt("slot"))
        assertEquals(occ1, postedCommands[0].getJSONObject("parameters").getString("occurrenceId"))
        assertEquals("Orden registrada (pendiente): esperando confirmación del equipo.", vm.state.value.controlMessage)
        assertFalse(requireNotNull(vm.state.value.control).isSlotReminderSilenced(1))

        // 3. Si un intento falla y mientras tanto la casilla 1 cambia a un nuevo aviso (occ1New), el reintento antiguo se bloquea para no silenciar la nueva alarma:
        failNextPost = true
        vm.silenceReminder(1)
        runCurrent()
        assertNotNull(vm.state.value.pendingRetryCommand)
        currentControlJson.getJSONObject("reported").put(
            "activeOccurrences",
            org.json.JSONArray().put(occ1New).put(occ2).put(JSONObject.NULL).put(JSONObject.NULL),
        )
        vm.refreshControl(deviceId)
        runCurrent()
        failNextPost = false
        vm.retryLastCommand()
        runCurrent()
        assertTrue(vm.state.value.controlError.contains("El aviso cambió o ya fue silenciado"))

        // 4. Cuando el equipo informa casilla 1 silenciada pero casilla 2 sigue activa, el buzzer permanece activo por casilla 2:
        currentControlJson.getJSONObject("reported").apply {
            put("leds", org.json.JSONArray().put(false).put(true).put(false).put(false))
            put("reminderActive", org.json.JSONArray().put(false).put(true).put(false).put(false))
            put("reminderSilenced", org.json.JSONArray().put(true).put(false).put(false).put(false))
            getJSONObject("buzzer").put("activeSlots", org.json.JSONArray().put(false).put(true).put(false).put(false))
        }
        vm.refreshControl(deviceId)
        runCurrent()
        val ctrlSilenced1 = requireNotNull(vm.state.value.control)
        assertTrue(ctrlSilenced1.isSlotReminderSilenced(1))
        assertEquals(listOf(2), ctrlSilenced1.otherAudibleSlots(1))
        assertTrue(ctrlSilenced1.reported?.buzzer?.active == true)

        // 5. Al terminar todos los recordatorios, Probar sonido (BUZZER_TEST) queda habilitado y envía durationMs=500:
        currentControlJson.getJSONObject("reported").apply {
            put("leds", org.json.JSONArray().put(false).put(false).put(false).put(false))
            put("reminderActive", org.json.JSONArray().put(false).put(false).put(false).put(false))
            put("activeOccurrences", org.json.JSONArray().put(JSONObject.NULL).put(JSONObject.NULL).put(JSONObject.NULL).put(JSONObject.NULL))
            put("reminderSilenced", org.json.JSONArray().put(false).put(false).put(false).put(false))
            getJSONObject("buzzer")
                .put("active", false)
                .put("output", false)
                .put("source", "IDLE")
                .put("activeSlots", org.json.JSONArray().put(false).put(false).put(false).put(false))
        }
        vm.refreshControl(deviceId)
        runCurrent()
        val countBeforeTest = postedCommands.size
        vm.runBuzzerTest()
        runCurrent()
        assertEquals(countBeforeTest + 1, postedCommands.size)
        val lastBuzzerReq = postedCommands.last()
        assertEquals("BUZZER_TEST", lastBuzzerReq.getString("action"))
        assertTrue(lastBuzzerReq.isNull("slot"))
        assertEquals(500, lastBuzzerReq.getJSONObject("parameters").getInt("durationMs"))

        // 6. Caducidad: una orden SILENCE_REMINDER o BUZZER_TEST pendiente pasa a expired tras expiresAt, pero si es executed se mantiene executed:
        val pendingBuzzerCmd = requireNotNull(vm.state.value.control?.latestBuzzerTestCommand())
        assertEquals("expired", pendingBuzzerCmd.effectiveStatus(pendingBuzzerCmd.expiresAt + 1_000L))
        assertEquals("NO_CONFIRMATION", pendingBuzzerCmd.effectiveResultCode(pendingBuzzerCmd.expiresAt + 1_000L))

        // 7. Desconexión / reporte vencido bloquea nuevas órdenes de sonido:
        elapsedMs += 95_000L
        vm.runBuzzerTest()
        runCurrent()
        assertTrue(vm.state.value.controlError.contains("comunicación reciente"))

        // 8. Cambio de cuenta limpia inmediatamente el estado de control y cualquier reintento pendiente:
        auth.verify("other-account-uid")
        runCurrent()
        assertNull(vm.state.value.control)
        assertNull(vm.state.value.pendingRetryCommand)
    }

    @Test
    fun offlineGatingReconnectionAndLiveActivityDeduplicationWorkWithoutDuplicatesOrFakeAutoResend() = runTest {
        val deviceId = "e".repeat(24)
        val otherDeviceId = "f".repeat(24)
        val auth = LocalTestAuth().apply { verify("device-account") }
        val commandRequests = mutableListOf<JSONObject>()
        var elapsedMs = 1_000L

        // Snapshot inicial en estado offline:
        var controlResponse = sampleControlJson(
            deviceId = deviceId,
            connectionStatus = "offline",
            serverNow = 1763850100000L,
            lastCommunicationAt = 1763849900000L,
            lastReportAt = 1763849900000L,
        )

        val gateway = DeviceGateway { path, method, body ->
            when {
                path.isEmpty() -> JSONObject()
                    .put(
                        "devices",
                        org.json.JSONArray()
                            .put(JSONObject().put("id", deviceId).put("name", "Pastillero Principal").put("lowStock", org.json.JSONArray()))
                            .put(JSONObject().put("id", otherDeviceId).put("name", "Pastillero Secundario").put("lowStock", org.json.JSONArray())),
                    )
                path == "$deviceId/" -> sampleDetailJson(deviceId)
                path == "$otherDeviceId/" -> sampleDetailJson(otherDeviceId)
                path == "$deviceId/control/" -> JSONObject(controlResponse.toString())
                path == "$otherDeviceId/control/" -> sampleControlJson(otherDeviceId)
                path == "$deviceId/commands/" && method == "POST" -> {
                    val req = requireNotNull(body)
                    commandRequests += JSONObject(req.toString())
                    val cmd = sampleCommandJson(
                        id = req.getString("requestId"),
                        deviceId = deviceId,
                        sequence = (commandRequests.size + 40).toLong(),
                        action = req.getString("action"),
                        slot = if (req.isNull("slot")) null else req.getInt("slot"),
                        on = req.getJSONObject("parameters").optBoolean("on", false),
                        status = "pending",
                    )
                    JSONObject().put("duplicate", false).put("command", cmd)
                }
                else -> error("Ruta no esperada: $method $path")
            }
        }

        val vm = vm(gateway)
        runCurrent()
        vm.select(deviceId)
        runCurrent()

        // 1. La carga inicial NO emite aviso de actividad nueva para órdenes o eventos históricos:
        assertEquals("", vm.state.value.liveActivityNotice)
        assertTrue(vm.state.value.liveActivityItems.isEmpty())

        // 2. Con el equipo desconectado (offline), el inventario sigue disponible pero los controles físicos se deshabilitan y NO envían POST:
        val offlineControl = requireNotNull(vm.state.value.control)
        assertEquals(4, requireNotNull(vm.state.value.detail).getJSONArray("slots").length())
        assertFalse(offlineControl.canSetLed(1))
        assertFalse(offlineControl.canRunLedTest())
        assertFalse(offlineControl.canToggleTestMode())
        assertFalse(offlineControl.canRequestStatus())

        vm.setLed(1, true)
        runCurrent()
        assertTrue(commandRequests.isEmpty())
        assertTrue(vm.state.value.controlError.contains("comunicación reciente"))

        // 3. Un segundo refresco con los mismos IDs de comandos y eventos históricos NO genera avisos duplicados:
        vm.refreshControl(deviceId)
        runCurrent()
        assertEquals("", vm.state.value.liveActivityNotice)
        assertTrue(vm.state.value.liveActivityItems.isEmpty())

        // 4. Al reconectarse el equipo (online con reporte reciente), los controles físicos vuelven a habilitarse sin reenviar comandos fallidos automáticamente:
        controlResponse = sampleControlJson(
            deviceId = deviceId,
            connectionStatus = "online",
            serverNow = 1763850105000L,
            lastCommunicationAt = 1763850104000L,
            lastReportAt = 1763850104000L,
        )
        vm.refreshControl(deviceId)
        runCurrent()
        assertTrue(commandRequests.isEmpty())
        val onlineControl = requireNotNull(vm.state.value.control)
        assertTrue(onlineControl.canSetLed(1))
        assertEquals("", vm.state.value.liveActivityNotice)

        // 4b. Un evento LED_CHANGED de parpadeo automático se conserva en control.hardwareEvents pero NO inunda el aviso vivo principal:
        controlResponse.getJSONArray("hardwareEvents").put(
            JSONObject()
                .put("id", "0123456789abcdef-87")
                .put("bootId", "0123456789abcdef")
                .put("sequence", 87L)
                .put("kind", "LED_CHANGED")
                .put("slot", 3)
                .put("value", true)
                .put("source", "REMINDER")
                .put("observedAt", JSONObject.NULL)
                .put("uptimeMs", 129500L)
                .put("receivedAt", 1763850105500L),
        )
        vm.refreshControl(deviceId)
        runCurrent()
        assertEquals("", vm.state.value.liveActivityNotice)
        assertTrue(vm.state.value.liveActivityItems.isEmpty())
        assertTrue(requireNotNull(vm.state.value.control).hardwareEvents.any { it.id == "0123456789abcdef-87" && it.kind == "LED_CHANGED" })

        // 5. Cuando llega un nuevo evento físico de botón (ID nuevo) y una nueva orden remota (ID nuevo), se publica aviso deduplicado diferenciando solicitud remota y pulsación física:
        val newCmdId = "99999999999999999999999999999999"
        controlResponse.getJSONArray("commands").put(
            sampleCommandJson(
                id = newCmdId,
                deviceId = deviceId,
                sequence = 15L,
                action = "SET_LED",
                slot = 3,
                on = true,
                status = "pending",
            ).put("expiresAt", 1763850150000L),
        )
        controlResponse.getJSONArray("hardwareEvents").put(
            JSONObject()
                .put("id", "0123456789abcdef-88")
                .put("bootId", "0123456789abcdef")
                .put("sequence", 88L)
                .put("kind", "BUTTON_PRESSED")
                .put("slot", 3)
                .put("value", true)
                .put("source", "BUTTON_TEST")
                .put("observedAt", JSONObject.NULL)
                .put("uptimeMs", 130000L)
                .put("receivedAt", 1763850106000L),
        )
        vm.refreshControl(deviceId)
        runCurrent()

        val firstNotice = vm.state.value.liveActivityNotice
        assertTrue(firstNotice.contains("Nueva solicitud remota: Encender luz de casilla 3"))
        assertEquals(2, vm.state.value.liveActivityItems.size)
        assertTrue(vm.state.value.liveActivityItems.any { it.contains("Nueva pulsación de botón físico en Casilla 3: Botón físico presionado") })

        // 6. El siguiente ciclo de polling con los mismos IDs NO vuelve a duplicar los avisos en la lista:
        vm.refreshControl(deviceId)
        runCurrent()
        assertEquals(2, vm.state.value.liveActivityItems.size)

        // 7. Cuando el comando cambia a estado terminal (executed), emite aviso de confirmación del programa del equipo una sola vez:
        val cmds = org.json.JSONArray()
        cmds.put(
            sampleCommandJson(
                id = newCmdId,
                deviceId = deviceId,
                sequence = 15L,
                action = "SET_LED",
                slot = 3,
                on = true,
                status = "executed",
                receivedAt = 1763850106500L,
                completedAt = 1763850107000L,
                resultCode = "OK",
            ),
        )
        controlResponse.put("commands", cmds)
        vm.refreshControl(deviceId)
        runCurrent()
        assertTrue(vm.state.value.liveActivityNotice.contains("Confirmación del programa del equipo: Encender luz de casilla 3"))
        assertEquals(3, vm.state.value.liveActivityItems.size)

        // 8. Cambiar de dispositivo o cuenta limpia inmediatamente los avisos vivos de actividad:
        vm.select(otherDeviceId)
        runCurrent()
        assertEquals("", vm.state.value.liveActivityNotice)
        assertTrue(vm.state.value.liveActivityItems.isEmpty())
    }

    companion object {
        fun sampleDetailJson(deviceId: String, role: String = "owner"): JSONObject = JSONObject(
            """
            {
              "id": "$deviceId",
              "name": "Pastillero Principal",
              "role": "$role",
              "revision": 3,
              "ownerUid": "device-account",
              "members": {"device-account": "owner"},
              "lastSeen": 1763850000000,
              "lowStock": [],
              "slots": [
                {"slot": 1, "stock": 10, "units": 1, "threshold": 3, "decrementOnAccess": true, "treatmentId": "t-1"},
                {"slot": 2, "stock": 8, "units": 1, "threshold": 2, "decrementOnAccess": true, "treatmentId": null},
                {"slot": 3, "stock": 6, "units": 1, "threshold": 2, "decrementOnAccess": false, "treatmentId": null},
                {"slot": 4, "stock": 12, "units": 1, "threshold": 4, "decrementOnAccess": true, "treatmentId": null}
              ],
              "patients": [{"id": "p-1", "name": "Rosa Quispe"}],
              "treatments": [
                {"id": "t-1", "patientId": "p-1", "medicamento": "Losartán 50 mg", "compartimento": 1, "revision": 1, "activo": true, "fechaInicio": 20400, "fechaFin": null, "horarios": ["08:00", "20:00"]}
              ],
              "events": []
            }
            """.trimIndent(),
        )

        fun sampleControlJson(
            deviceId: String,
            role: String = "owner",
            protocol: Int? = 2,
            connectionStatus: String = "online",
            serverNow: Long = 1763850010000L,
            lastCommunicationAt: Long? = 1763850005000L,
            lastReportAt: Long? = lastCommunicationAt,
            commands: org.json.JSONArray? = null,
        ): JSONObject {
            val protocolValue = protocol?.toString() ?: "null"
            val lastCommValue = lastCommunicationAt?.toString() ?: "null"
            val lastReportValue = lastReportAt?.toString() ?: "null"
            val capabilities = if (protocol == 2) {
                """["SET_LED", "GET_STATUS", "LED_TEST", "TEST_MODE", "HARDWARE_EVENTS"]"""
            } else {
                """[]"""
            }
            val commandsArray = commands ?: org.json.JSONArray().put(
                sampleCommandJson(
                    id = "22222222222222222222222222222222",
                    deviceId = deviceId,
                    sequence = 4L,
                    action = "SET_LED",
                    slot = 2,
                    on = true,
                    status = "executed",
                    receivedAt = 1763850001000L,
                    completedAt = 1763850002000L,
                    resultCode = "OK",
                ),
            )
            return JSONObject(
                """
                {
                  "schema": 2,
                  "serverNow": $serverNow,
                  "deviceId": "$deviceId",
                  "name": "Pastillero Principal",
                  "role": "$role",
                  "connection": {
                    "status": "$connectionStatus",
                    "lastCommunicationAt": $lastCommValue,
                    "lastReportAt": $lastReportValue,
                    "staleAfterMs": 90000
                  },
                  "protocol": $protocolValue,
                  "firmware": "2.0.0-esp32",
                  "capabilities": $capabilities,
                  "reported": {
                    "leds": [false, true, false, false],
                    "sensors": [false, true, null, false],
                    "buttons": [false, false, true, null],
                    "reminderActive": [false, false, false, false],
                    "ledOrigins": ["IDLE", "REMOTE", "IDLE", "IDLE"],
                    "testModeUntil": null,
                    "telemetryError": null,
                    "bootId": "0123456789abcdef",
                    "sessionId": "cccccccccccccccc",
                    "reportSequence": 14,
                    "uptimeMs": 120000,
                    "receivedAt": 1763850005000
                  },
                  "desired": {
                    "2": {
                      "on": true,
                      "commandId": "22222222222222222222222222222222",
                      "sequence": 4,
                      "requestedAt": 1763850000000,
                      "expiresAt": 1763850045000
                    }
                  },
                  "lastSequence": 4,
                  "commands": $commandsArray,
                  "hardwareEvents": [
                    {
                      "id": "0123456789abcdef-7",
                      "bootId": "0123456789abcdef",
                      "sequence": 7,
                      "kind": "BUTTON_PRESSED",
                      "slot": 1,
                      "value": true,
                      "source": "BUTTON_TEST",
                      "observedAt": null,
                      "uptimeMs": 95000,
                      "receivedAt": 1763850004000
                    }
                  ],
                  "pollAfterMs": 5000,
                  "expectedLatencyMs": 25000,
                  "gpioFeedback": "REPORTED_OUTPUT_NOT_PHYSICAL_PROOF"
                }
                """.trimIndent(),
            )
        }

        fun sampleCommandJson(
            id: String,
            deviceId: String = "a".repeat(24),
            sequence: Long = 10L,
            action: String = "SET_LED",
            slot: Int? = 1,
            on: Boolean = true,
            status: String = "pending",
            receivedAt: Long? = if (status in setOf("received", "executed")) 1763850007000L else null,
            completedAt: Long? = if (status in setOf("executed", "error", "expired", "superseded")) 1763850008000L else null,
            resultCode: String? = if (status in setOf("received", "executed")) "OK" else null,
        ): JSONObject = JSONObject().apply {
            put("id", id)
            put("deviceId", deviceId)
            put("sequence", sequence)
            put("action", action)
            put("slot", slot ?: JSONObject.NULL)
            put("parameters", JSONObject().put("on", on).put("durationMs", 30000))
            put("requestedByUid", "device-account")
            put("createdAt", 1763850006000L)
            put("expiresAt", 1763850051000L)
            put("status", status)
            put("receivedAt", receivedAt ?: JSONObject.NULL)
            put("completedAt", completedAt ?: JSONObject.NULL)
            put("resultCode", resultCode ?: JSONObject.NULL)
            put("fingerprint", "b".repeat(64))
            put("sessionId", "cccccccccccccccc")
        }
    }
}
