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
    private fun vm(gateway:DeviceGateway):DeviceViewModel=ViewModelProvider(store,object:ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>)=DeviceViewModel(auth,gateway) as T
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

    @Test fun controlLoadsFourSlotsAndSendsSetLedForEachCompartmentWithoutClaimingPhysicalSuccessOnPending() = runTest {
        val deviceId = "a".repeat(24)
        val postedBodies = mutableListOf<JSONObject>()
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
                            id = "cmd-$slot-$on",
                            requestId = req.getString("requestId"),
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
        assertFalse(vm.state.value.controlMessage.contains("Confirmada físicamente", ignoreCase = true))
    }

    @Test fun failedCommandSubmissionPreservesSameRequestIdOnManualRetryAndSwitchingDeviceClearsPendingRetry() = runTest {
        val deviceA = "a".repeat(24)
        val deviceB = "b".repeat(24)
        var failPosts = true
        val postedBodies = mutableListOf<JSONObject>()
        val vm = vm(DeviceGateway { path, method, body ->
            when {
                path.isEmpty() -> JSONObject("{\"devices\":[]}")
                path == "$deviceA/" -> sampleDetailJson(deviceA)
                path == "$deviceB/" -> sampleDetailJson(deviceB)
                path == "$deviceA/control/" -> sampleControlJson(deviceA)
                path == "$deviceB/control/" -> sampleControlJson(deviceB)
                path == "$deviceA/commands/" && method == "POST" -> {
                    val req = requireNotNull(body)
                    postedBodies += JSONObject(req.toString())
                    if (failPosts) throw DeviceFailure("Servicio temporalmente no disponible", 503)
                    JSONObject().put("duplicate", true).put(
                        "command",
                        sampleCommandJson(
                            id = "cmd-retry-1",
                            requestId = req.getString("requestId"),
                            action = req.getString("action"),
                            slot = req.getInt("slot"),
                            on = req.getJSONObject("parameters").getBoolean("on"),
                            status = "executed",
                            resultCode = "OK",
                        ),
                    )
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

        // Manual retry reuses the exact same requestId, action, slot, and parameters:
        failPosts = false
        vm.retryLastCommand()
        runCurrent()

        assertEquals(2, postedBodies.size)
        assertEquals(firstRequestId, postedBodies[1].getString("requestId"))
        assertEquals("SET_LED", postedBodies[1].getString("action"))
        assertEquals(3, postedBodies[1].getInt("slot"))
        assertNull(vm.state.value.pendingRetryCommand)
        assertTrue(vm.state.value.controlMessage.contains("confirmada físicamente", ignoreCase = true))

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
        ): JSONObject {
            val protocolValue = protocol?.toString() ?: "null"
            val lastCommValue = lastCommunicationAt?.toString() ?: "null"
            val capabilities = if (protocol == 2) {
                """["SET_LED", "GET_STATUS", "LED_TEST", "TEST_MODE", "HARDWARE_EVENTS"]"""
            } else {
                """[]"""
            }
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
                    "lastReportAt": $lastCommValue,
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
                    "bootId": "boot-01",
                    "sessionId": "sess-01",
                    "reportSequence": 14,
                    "uptimeMs": 120000,
                    "receivedAt": 1763850005000
                  },
                  "desired": {
                    "2": {
                      "on": true,
                      "commandId": "cmd-existing-2",
                      "sequence": 4,
                      "requestedAt": 1763850000000,
                      "expiresAt": 1763850045000
                    }
                  },
                  "commands": [],
                  "hardwareEvents": [
                    {
                      "id": "ev-1",
                      "bootId": "boot-01",
                      "sequence": 7,
                      "kind": "BUTTON_PRESSED",
                      "slot": 1,
                      "value": true,
                      "source": "BUTTON",
                      "observedAt": null,
                      "uptimeMs": 95000,
                      "receivedAt": 1763850004000
                    }
                  ],
                  "pollAfterMs": 5000
                }
                """.trimIndent(),
            )
        }

        fun sampleCommandJson(
            id: String,
            requestId: String,
            action: String = "SET_LED",
            slot: Int? = 1,
            on: Boolean = true,
            status: String = "pending",
            resultCode: String? = null,
            resultMessage: String? = null,
        ): JSONObject = JSONObject().apply {
            put("id", id)
            put("requestId", requestId)
            put("sequence", 10L)
            put("action", action)
            put("slot", slot ?: JSONObject.NULL)
            put("parameters", JSONObject().put("on", on).put("durationMs", 30000))
            put("status", status)
            put("createdAt", 1763850006000L)
            put("expiresAt", 1763850051000L)
            put("acknowledgedAt", if (status in setOf("received", "executed")) 1763850007000L else JSONObject.NULL)
            put("completedAt", if (status in setOf("executed", "error", "expired")) 1763850008000L else JSONObject.NULL)
            put("deviceObservedAt", JSONObject.NULL)
            put("resultCode", resultCode ?: JSONObject.NULL)
            put("resultMessage", resultMessage ?: JSONObject.NULL)
        }
    }
}
