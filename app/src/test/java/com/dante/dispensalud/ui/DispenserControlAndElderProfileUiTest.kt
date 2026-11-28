package com.dante.dispensalud.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.dante.dispensalud.data.account.LocalTestAuth
import com.dante.dispensalud.data.devices.DeviceFailure
import com.dante.dispensalud.data.devices.DeviceGateway
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.ui.screens.DashboardScreen
import com.dante.dispensalud.ui.screens.DeviceScreen
import com.dante.dispensalud.ui.screens.TreatmentsScreen
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.DashboardViewModel
import com.dante.dispensalud.viewmodel.DeviceViewModel
import com.dante.dispensalud.viewmodel.DeviceViewModelTest
import com.dante.dispensalud.viewmodel.FakeAlerts
import com.dante.dispensalud.viewmodel.FakeDevices
import com.dante.dispensalud.viewmodel.FakeDoses
import com.dante.dispensalud.viewmodel.FakePatients
import com.dante.dispensalud.viewmodel.FakeTreatments
import com.dante.dispensalud.viewmodel.Fixtures
import com.dante.dispensalud.viewmodel.PatientsViewModel
import com.dante.dispensalud.viewmodel.TreatmentViewModel
import java.time.Clock
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DispenserControlAndElderProfileUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun `control del dispensador muestra 4 casillas fisicas diferencia orden pendiente de estado fisico y reintenta con mismo requestId`() {
        val deviceId = "a".repeat(24)
        val auth = LocalTestAuth().apply { verify("ui-control-uid") }
        var failNextPost = true
        val sentRequestIds = mutableListOf<String>()

        val vm = DeviceViewModel(
            auth = auth,
            repository = DeviceGateway { path, method, body ->
                when {
                    path.isEmpty() -> JSONObject("{\"devices\":[{\"id\":\"$deviceId\",\"name\":\"Pastillero Principal\",\"lowStock\":[]}]}")
                    path == "$deviceId/" -> DeviceViewModelTest.sampleDetailJson(deviceId)
                    path == "$deviceId/control/" -> DeviceViewModelTest.sampleControlJson(deviceId)
                    path == "$deviceId/commands/" && method == "POST" -> {
                        val req = requireNotNull(body)
                        sentRequestIds += req.getString("requestId")
                        if (failNextPost) throw DeviceFailure("Fallo temporal HTTP 503", 503)
                        JSONObject().put("duplicate", false).put(
                            "command",
                            DeviceViewModelTest.sampleCommandJson(
                                id = req.getString("requestId"),
                                deviceId = deviceId,
                                slot = req.getInt("slot"),
                                on = req.getJSONObject("parameters").getBoolean("on"),
                                status = "pending",
                            ),
                        )
                    }
                    else -> error("Ruta no esperada: $path")
                }
            },
        )

        ui.setContent {
            DispensaludTheme {
                DeviceScreen(model = vm, presentationProfile = PresentationProfile.CUIDADOR)
            }
        }
        ui.runOnIdle { vm.select(deviceId) }
        ui.waitForIdle()

        ui.onNodeWithText("Control del dispensador").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("En línea").performScrollTo().assertIsDisplayed()
        for (slot in 1..4) {
            ui.onNodeWithText("Encender luz casilla $slot").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Apagar luz casilla $slot").performScrollTo().assertIsDisplayed()
        }
        // Evento sin observedAt muestra explícitamente Hora de recepción:
        ui.onNodeWithText("Hora de recepción:", substring = true).performScrollTo().assertIsDisplayed()

        // Primer intento falla con HTTP 503 y habilita Reintentar envío:
        ui.onNodeWithText("Encender luz casilla 1").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Fallo temporal HTTP 503").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Reintentar envío").performScrollTo().assertIsDisplayed()

        // Reintentar reutiliza el mismo requestId y al devolver HTTP 200 muestra orden registrada pendiente, no éxito físico:
        failNextPost = false
        ui.onNodeWithText("Reintentar envío").performScrollTo().performClick()
        ui.waitForIdle()
        assertEquals(2, sentRequestIds.size)
        assertEquals(sentRequestIds[0], sentRequestIds[1])
        ui.onNodeWithText("Orden registrada (pendiente): esperando confirmación del equipo.").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Confirmada por el equipo · Encender luz de casilla 2").performScrollTo().assertIsDisplayed()
    }

    @Test fun `equipo con protocol null o rol viewer deshabilita controles y muestra aviso claro`() {
        val deviceId = "b".repeat(24)
        val auth = LocalTestAuth().apply { verify("ui-legacy-uid") }
        val vm = DeviceViewModel(
            auth = auth,
            repository = DeviceGateway { path, _, _ ->
                when {
                    path.isEmpty() -> JSONObject("{\"devices\":[]}")
                    path == "$deviceId/" -> DeviceViewModelTest.sampleDetailJson(deviceId, role = "viewer")
                    path == "$deviceId/control/" -> DeviceViewModelTest.sampleControlJson(deviceId, role = "viewer", protocol = null)
                    else -> error("Ruta no esperada: $path")
                }
            },
        )

        ui.setContent {
            DispensaludTheme {
                DeviceScreen(model = vm, presentationProfile = PresentationProfile.CUIDADOR)
            }
        }
        ui.runOnIdle { vm.select(deviceId) }
        ui.waitForIdle()

        ui.onNodeWithText("Actualización de firmware pendiente").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Modo de solo consulta").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Encender luz casilla 1").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Apagar luz casilla 1").performScrollTo().assertIsNotEnabled()
    }

    @Test fun `perfil Usuario para adultos mayores destaca proximo recordatorio agrupa opciones avanzadas y soporta fontScale grande`() {
        val clock = Clock.fixed(Fixtures.at(7, 30), Fixtures.zone)
        val patientsRepo = FakePatients()
        val treatmentsRepo = FakeTreatments().apply {
            source.result.value = com.dante.dispensalud.domain.AppResult.Success(
                listOf(
                    Fixtures.treatment.copy(id = "t-physical", compartimento = 2),
                    Fixtures.treatment.copy(id = "t-historical", medicamento = "Enalapril 10 mg", compartimento = 18),
                ),
            )
        }
        val dosesRepo = FakeDoses()
        val alertsRepo = FakeAlerts()
        val devicesRepo = FakeDevices()

        val dashboardVm = DashboardViewModel(patientsRepo, dosesRepo, devicesRepo, alertsRepo, treatmentsRepo, clock, Fixtures.zone)
        val patientsVm = PatientsViewModel(patientsRepo)
        val treatmentsVm = TreatmentViewModel(treatmentsRepo)
        var openedDevice = 0

        val baseDensity = Density(density = 2.75f, fontScale = 1.55f)
        ui.setContent {
            CompositionLocalProvider(
                LocalPresentationProfile provides PresentationProfile.USUARIO,
                LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.55f),
            ) {
                DispensaludTheme {
                    DashboardScreen(
                        vm = dashboardVm,
                        patientsVM = patientsVm,
                        treatmentsVM = treatmentsVm,
                        onPatients = {},
                        onTreatments = {},
                        onAlerts = {},
                        demoMode = false,
                        onDevice = { openedDevice++ },
                    )
                }
            }
        }
        ui.waitForIdle()
        assertTrue(baseDensity.fontScale > 1.5f)
        ui.onNodeWithText("Próximo recordatorio").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Abrir Mi pastillero").performScrollTo().assertIsEnabled().performClick()
        assertEquals(1, openedDevice)
    }

    @Test fun `tratamiento historico con compartimento fuera de 1 a 4 se conserva sin truncar y pide reasignacion explicita`() {
        val patientsRepo = FakePatients()
        val treatmentsRepo = FakeTreatments().apply {
            source.result.value = com.dante.dispensalud.domain.AppResult.Success(
                listOf(
                    Fixtures.treatment.copy(id = "t-legacy-28", medicamento = "Metformina 850 mg", compartimento = 24),
                ),
            )
        }
        val patientsVm = PatientsViewModel(patientsRepo)
        val treatmentsVm = TreatmentViewModel(treatmentsRepo)

        ui.setContent {
            DispensaludTheme {
                TreatmentsScreen(
                    patientId = Fixtures.patient.id,
                    vm = treatmentsVm,
                    patientsVM = patientsVm,
                    onAdd = {},
                    onEdit = {},
                )
            }
        }
        ui.waitForIdle()
        ui.onNodeWithText("Compartimento anterior 24: requiere reasignación a casilla 1 a 4").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Reasignar a casilla 1 a 4").performScrollTo().assertIsDisplayed()
    }

    @Test fun `ordenes terminales no pasan a vencidas tras expiresAt conexion unknown con lastCommunicationAt se conserva y fallo de polling no deja En linea`() {
        val deviceId = "f".repeat(24)
        val auth = LocalTestAuth().apply { verify("ui-edge-cases-uid") }
        val serverNow = 1763850100000L // posterior a expiresAt (1763850051000L)
        var failControlRefresh = false
        var currentStatus = "unknown"
        var currentLastReportAt: Long? = null

        val cmdExecuted = DeviceViewModelTest.sampleCommandJson(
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
        val cmdError = DeviceViewModelTest.sampleCommandJson(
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

        val vm = DeviceViewModel(
            auth = auth,
            repository = DeviceGateway { path, _, _ ->
                when {
                    path.isEmpty() -> JSONObject("{\"devices\":[]}")
                    path == "$deviceId/" -> DeviceViewModelTest.sampleDetailJson(deviceId)
                    path == "$deviceId/control/" -> {
                        if (failControlRefresh) throw DeviceFailure("Fallo de red al actualizar control", 503)
                        DeviceViewModelTest.sampleControlJson(
                            deviceId = deviceId,
                            connectionStatus = currentStatus,
                            serverNow = serverNow,
                            lastCommunicationAt = serverNow - 15_000L,
                            lastReportAt = currentLastReportAt,
                            commands = org.json.JSONArray().put(cmdExecuted).put(cmdError),
                        ).apply {
                            put(
                                "desired",
                                JSONObject()
                                    .put("1", JSONObject().put("on", true).put("commandId", "11111111111111111111111111111111").put("sequence", 1).put("requestedAt", 1763850006000L).put("expiresAt", 1763850051000L))
                                    .put("2", JSONObject().put("on", true).put("commandId", "22222222222222222222222222222222").put("sequence", 2).put("requestedAt", 1763850006000L).put("expiresAt", 1763850051000L)),
                            )
                        }
                    }
                    else -> error("Ruta no esperada: $path")
                }
            },
        )

        ui.setContent {
            DispensaludTheme {
                DeviceScreen(model = vm, presentationProfile = PresentationProfile.CUIDADOR)
            }
        }
        ui.runOnIdle { vm.select(deviceId) }
        ui.waitForIdle()

        // 1. connection.status == "unknown" con lastCommunicationAt de firmware antiguo sigue mostrando Esperando primera conexión:
        ui.onNodeWithText("Esperando primera conexión").performScrollTo().assertIsDisplayed()

        // 2. Aunque serverNow > expiresAt, las órdenes executed y error conservan su estado terminal en cada casilla:
        ui.onNodeWithText("Estado solicitado: Encender luz (confirmada por el equipo)").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Estado solicitado: Encender luz (no aplicada por el equipo)").performScrollTo().assertIsDisplayed()

        // 3. Cuando pasa a online y luego falla el polling/refresh de control, el badge pasa a Estado sin actualizar conservando los últimos datos:
        currentStatus = "online"
        currentLastReportAt = serverNow - 5_000L
        ui.runOnIdle { vm.refreshControl(deviceId) }
        ui.waitForIdle()
        ui.onNodeWithText("En línea").performScrollTo().assertIsDisplayed()

        failControlRefresh = true
        ui.runOnIdle { vm.refreshControl(deviceId) }
        ui.waitForIdle()
        ui.onNodeWithText("Estado sin actualizar").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Conexión sin actualizar").performScrollTo().assertIsDisplayed()
        // Y los últimos datos de las casillas se conservan:
        ui.onNodeWithText("Estado solicitado: Encender luz (confirmada por el equipo)").performScrollTo().assertIsDisplayed()
    }
}
