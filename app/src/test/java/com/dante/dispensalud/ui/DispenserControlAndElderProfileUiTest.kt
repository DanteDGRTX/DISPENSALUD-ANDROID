package com.dante.dispensalud.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.dante.dispensalud.data.account.LocalTestAuth
import com.dante.dispensalud.data.devices.DeviceFailure
import com.dante.dispensalud.data.devices.DeviceGateway
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.model.AlertType
import com.dante.dispensalud.domain.model.AppAlert
import com.dante.dispensalud.ui.screens.AlertsScreen
import com.dante.dispensalud.ui.screens.DashboardScreen
import com.dante.dispensalud.ui.screens.DeviceScreen
import com.dante.dispensalud.ui.screens.TreatmentsScreen
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.AlertsViewModel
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

    private fun SemanticsNodeInteraction.assertNoTextOverflowAndWithinRoot(label: String): SemanticsNodeInteraction {
        val node = fetchSemanticsNode()
        val rootBounds = ui.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "$label se sale horizontalmente (${node.boundsInRoot.left}..${node.boundsInRoot.right} vs 0..${rootBounds.right})",
            node.boundsInRoot.left >= -0.5f && node.boundsInRoot.right <= rootBounds.right + 0.5f,
        )
        val layouts = mutableListOf<TextLayoutResult>()
        val action = node.config.getOrElseNullable(SemanticsActions.GetTextLayoutResult) { null }
        action?.action?.invoke(layouts)
        assertTrue("$label no expuso TextLayoutResult", layouts.isNotEmpty())
        layouts.forEach { result ->
            assertTrue(
                "$label tiene recorte/overflow visual (size=${result.size}, mpWidth=${result.multiParagraph.width}, didOverflowWidth=${result.didOverflowWidth}, didOverflowHeight=${result.didOverflowHeight}, lines=${result.lineCount})",
                !result.hasVisualOverflow,
            )
        }
        return this
    }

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

    @Test fun `perfil Usuario para adultos mayores destaca proximo recordatorio tres accesos grandes agrupa opciones avanzadas y soporta fontScale 1_0 1_55 y 2_0`() {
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
        var openedMedicamentos = 0
        var openedDevice = 0
        var openedAvisos = 0
        var openedHistory = 0
        var openedPatients = 0
        var scale by mutableFloatStateOf(1.0f)

        ui.setContent {
            CompositionLocalProvider(
                LocalPresentationProfile provides PresentationProfile.USUARIO,
                LocalDensity provides Density(LocalDensity.current.density, fontScale = scale),
            ) {
                DispensaludTheme {
                    DashboardScreen(
                        vm = dashboardVm,
                        patientsVM = patientsVm,
                        treatmentsVM = treatmentsVm,
                        onPatients = { openedPatients++ },
                        onTreatments = { openedMedicamentos++ },
                        onAlerts = { openedAvisos++ },
                        demoMode = false,
                        onDevice = { openedDevice++ },
                        onHistory = { openedHistory++ },
                    )
                }
            }
        }

        // Comprueba en fontScale 1.0, 1.55 y 2.0 que el recordatorio y los 3 accesos grandes son visibles, sin overflow visual, y accionables:
        for (currentScale in listOf(1.0f, 1.55f, 2.0f)) {
            ui.runOnIdle { scale = currentScale }
            ui.waitForIdle()
            ui.onNodeWithText("Próximo recordatorio").performScrollTo().assertIsDisplayed()
                .assertNoTextOverflowAndWithinRoot("Próximo recordatorio @$currentScale")
            ui.onNodeWithText("Mis medicamentos").performScrollTo().assertIsDisplayed()
                .assertNoTextOverflowAndWithinRoot("Mis medicamentos @$currentScale")
            ui.onNodeWithText("Mi pastillero").performScrollTo().assertIsDisplayed()
                .assertNoTextOverflowAndWithinRoot("Mi pastillero @$currentScale")
            ui.onNodeWithText("Mis avisos").performScrollTo().assertIsDisplayed()
                .assertNoTextOverflowAndWithinRoot("Mis avisos @$currentScale")
            // Sin estadísticas técnicas ni barra de progreso en la vista inicial:
            ui.onNodeWithText("Progreso registrado hoy").assertDoesNotExist()
            ui.onNodeWithText("Ver historial de tomas").assertDoesNotExist()
        }

        ui.onNodeWithText("Mis medicamentos").performScrollTo().performClick()
        ui.onNodeWithText("Mi pastillero").performScrollTo().performClick()
        ui.onNodeWithText("Mis avisos").performScrollTo().performClick()
        assertEquals(1, openedMedicamentos)
        assertEquals(1, openedDevice)
        assertEquals(1, openedAvisos)

        // Las rutas secundarias (Historial, Pacientes) siguen accesibles al abrir Opciones avanzadas:
        ui.onNodeWithText("Mostrar opciones avanzadas").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Ver historial de tomas").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithText("Pacientes y personas").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, openedHistory)
        assertEquals(1, openedPatients)

        // Cuando no hay próxima dosis ni dosis pendiente, muestra mensaje descriptivo neutro (sin afirmar cumplimiento clínico):
        ui.runOnIdle {
            dosesRepo.source.result.value = com.dante.dispensalud.domain.AppResult.Success(emptyList())
        }
        ui.waitForIdle()
        ui.onNodeWithText("No hay próximos recordatorios programados").performScrollTo().assertIsDisplayed()
            .assertNoTextOverflowAndWithinRoot("Vacío próximo recordatorio")
        ui.onNodeWithText("Tus medicamentos de hoy están al día.").assertDoesNotExist()
        ui.onNodeWithText("Ver mis medicamentos").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(2, openedMedicamentos)
    }

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test fun `barra inferior en perfil Usuario muestra exactamente 3 destinos legibles sin overflow en 320dp y fontScale 2_0 mientras Cuidador mantiene 4`() {
        var profile by mutableStateOf(PresentationProfile.USUARIO)
        ui.setContent {
            CompositionLocalProvider(
                LocalPresentationProfile provides profile,
                LocalDensity provides Density(LocalDensity.current.density, fontScale = 2.0f),
            ) {
                DispensaludTheme {
                    val nav = rememberNavController()
                    val entry by nav.currentBackStackEntryAsState()
                    Column {
                        NavHost(nav, startDestination = HOME_ROUTE) {
                            composable("home") { androidx.compose.material3.Text("Vista Inicio") }
                            composable("device") { androidx.compose.material3.Text("Vista Pastillero") }
                            composable("alerts") { androidx.compose.material3.Text("Vista Avisos") }
                            composable("patients") { androidx.compose.material3.Text("Vista Pacientes") }
                            composable("history") { androidx.compose.material3.Text("Vista Historial") }
                        }
                        DispensaludBottomBar(entry?.destination, nav::navigateToMainTab, profile = profile)
                    }
                }
            }
        }
        ui.waitForIdle()
        // En Usuario (320dp, fontScale 2.0): exactamente 3 destinos, sin hasVisualOverflow y con altura >= 56dp:
        ui.onNodeWithText("Inicio").assertIsDisplayed().assertIsSelected().assertHeightIsAtLeast(56.dp)
            .assertNoTextOverflowAndWithinRoot("Tab Inicio 320dp@2.0")
        ui.onNodeWithText("Mi pastillero").assertIsDisplayed().assertHeightIsAtLeast(56.dp)
            .assertNoTextOverflowAndWithinRoot("Tab Mi pastillero 320dp@2.0")
        ui.onNodeWithText("Avisos").assertIsDisplayed().assertHeightIsAtLeast(56.dp)
            .assertNoTextOverflowAndWithinRoot("Tab Avisos 320dp@2.0")
        ui.onNodeWithText("Pacientes").assertDoesNotExist()
        ui.onNodeWithText("Historial").assertDoesNotExist()

        ui.onNodeWithText("Mi pastillero").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Vista Pastillero").assertIsDisplayed()
        ui.onNodeWithText("Mi pastillero").assertIsSelected()

        ui.onNodeWithText("Avisos").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Vista Avisos").assertIsDisplayed()
        ui.onNodeWithText("Avisos").assertIsSelected()

        // Al cambiar a Cuidador se restauran los 4 destinos originales:
        ui.runOnIdle { profile = PresentationProfile.CUIDADOR }
        ui.waitForIdle()
        ui.onNodeWithText("Pacientes").assertIsDisplayed()
        ui.onNodeWithText("Historial").assertIsDisplayed()
        ui.onNodeWithText("Alertas").assertIsDisplayed()
    }

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test fun `avisos en perfil Usuario muestra solo Pendientes y Todos sin overflow en 320dp y fontScale 2_0 vacio simple y filtros detallados cerrados`() {
        val fakeAlerts = FakeAlerts().apply {
            source.result.value = com.dante.dispensalud.domain.AppResult.Success(
                listOf(
                    AppAlert("alert-read-1", Fixtures.patient.id, AlertType.BATERIA_BAJA, "Aviso antiguo ya leído", Fixtures.at(9), leida = true),
                ),
            )
        }
        val alertsVm = AlertsViewModel(fakeAlerts)
        val patientsVm = PatientsViewModel(FakePatients())

        ui.setContent {
            CompositionLocalProvider(
                LocalPresentationProfile provides PresentationProfile.USUARIO,
                LocalDensity provides Density(LocalDensity.current.density, fontScale = 2.0f),
            ) {
                DispensaludTheme {
                    AlertsScreen(alertsVm, patientsVm)
                }
            }
        }
        ui.waitForIdle()

        // Solo dos filtros principales visibles, sin overflow en 320dp@2.0, y vacío simple porque no hay pendientes:
        ui.onNodeWithText("Pendientes").performScrollTo().assertIsDisplayed()
            .assertNoTextOverflowAndWithinRoot("Filtro Pendientes 320dp@2.0")
        ui.onNodeWithText("Todos").performScrollTo().assertIsDisplayed()
            .assertNoTextOverflowAndWithinRoot("Filtro Todos 320dp@2.0")
        ui.onNodeWithText("No tienes avisos pendientes").performScrollTo().assertIsDisplayed()
            .assertNoTextOverflowAndWithinRoot("Vacío avisos 320dp@2.0")
        // Los chips técnicos de tipos están ocultos inicialmente:
        ui.onNodeWithText("Todos los tipos").assertDoesNotExist()
        ui.onNodeWithText("Todos los pacientes").assertDoesNotExist()

        // Al pulsar Todos se muestra el aviso leído:
        ui.onNodeWithText("Todos").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Aviso antiguo ya leído").performScrollTo().assertIsDisplayed()

        // Al abrir Filtrar y opciones aparecen los filtros detallados:
        ui.onNodeWithText("Filtrar y opciones").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Todos los tipos").performScrollTo().assertIsDisplayed()
    }

    @Test fun `mi pastillero en perfil Usuario oculta formularios tecnicos sin equipo y separa luces y configuracion con equipo`() {
        val deviceId = "a".repeat(24)
        val auth = LocalTestAuth().apply { verify("elder-device-uid") }
        var hasDevice = false
        val vm = DeviceViewModel(
            auth = auth,
            repository = DeviceGateway { path, _, _ ->
                when {
                    path.isEmpty() -> if (!hasDevice) {
                        JSONObject("{\"devices\":[]}")
                    } else {
                        JSONObject("{\"devices\":[{\"id\":\"$deviceId\",\"name\":\"Pastillero Dormitorio\",\"lowStock\":[]}]}")
                    }
                    path == "$deviceId/" -> DeviceViewModelTest.sampleDetailJson(deviceId)
                    path == "$deviceId/control/" -> DeviceViewModelTest.sampleControlJson(deviceId)
                    else -> error("Ruta no esperada: $path")
                }
            },
        )

        ui.setContent {
            CompositionLocalProvider(LocalPresentationProfile provides PresentationProfile.USUARIO) {
                DispensaludTheme {
                    DeviceScreen(model = vm, presentationProfile = PresentationProfile.USUARIO)
                }
            }
        }
        ui.waitForIdle()

        // 1. Sin equipo vinculado: mensaje corto y botón Configurar pastillero; sin campos técnicos ni 4 casillas falsas:
        ui.onNodeWithText("Tu pastillero aún no está vinculado").assertIsDisplayed()
        ui.onNodeWithText("Configurar pastillero").assertIsDisplayed()
        ui.onNodeWithText("Nombre de nuevo equipo").assertDoesNotExist()
        ui.onNodeWithText("Casilla 1").assertDoesNotExist()
        ui.onNodeWithText("Perfil Usuario · Vista simplificada", substring = true).assertDoesNotExist()

        // Al pulsar Configurar pastillero se abre el formulario de vinculación:
        ui.onNodeWithText("Configurar pastillero").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Nombre de nuevo equipo").performScrollTo().assertIsDisplayed()

        // 2. Con equipo seleccionado: muestra resumen y las 4 tarjetas Casilla 1..4; luces y opciones avanzadas cerradas de entrada:
        hasDevice = true
        ui.runOnIdle { vm.select(deviceId) }
        ui.waitForIdle()

        for (slot in 1..4) {
            ui.onNodeWithText("Casilla $slot").performScrollTo().assertIsDisplayed()
        }
        ui.onNodeWithText("Encender luz casilla 1").assertDoesNotExist()
        ui.onNodeWithText("Guardar casillas y reposición").assertDoesNotExist()

        // Al abrir Luces y pruebas aparecen los 4 controles individuales y modo de prueba:
        ui.onNodeWithText("Abrir luces y pruebas").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Encender luz casilla 1").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Probar las 4 luces").performScrollTo().assertIsDisplayed()

        // Al abrir Mostrar opciones avanzadas aparece la configuración de stock y familia:
        ui.onNodeWithText("Mostrar opciones avanzadas").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Guardar casillas y reposición").performScrollTo().assertIsDisplayed()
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
