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
import androidx.compose.ui.test.performTextReplacement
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
import com.dante.dispensalud.data.photos.PhotoFailure
import com.dante.dispensalud.data.photos.PhotoSnapshot
import com.dante.dispensalud.data.photos.PrivatePhotoSource
import com.dante.dispensalud.data.photos.SharedPhoto
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.model.AlertType
import com.dante.dispensalud.domain.model.AppAlert
import com.dante.dispensalud.domain.model.DoseStatus
import com.dante.dispensalud.ui.components.LocalPrivatePhotoModelFactory
import com.dante.dispensalud.ui.screens.AlertsScreen
import com.dante.dispensalud.ui.screens.DashboardScreen
import com.dante.dispensalud.ui.screens.DeviceScreen
import com.dante.dispensalud.ui.screens.PatientFormScreen
import com.dante.dispensalud.ui.screens.TreatmentsScreen
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.AlertsViewModel
import com.dante.dispensalud.viewmodel.DashboardViewModel
import com.dante.dispensalud.viewmodel.DeviceViewModel
import com.dante.dispensalud.viewmodel.DeviceViewModelTest
import com.dante.dispensalud.viewmodel.DoseActionsViewModel
import com.dante.dispensalud.viewmodel.FakeAlerts
import com.dante.dispensalud.viewmodel.FakeDevices
import com.dante.dispensalud.viewmodel.FakeDoses
import com.dante.dispensalud.viewmodel.FakePatients
import com.dante.dispensalud.viewmodel.FakeTreatments
import com.dante.dispensalud.viewmodel.Fixtures
import com.dante.dispensalud.viewmodel.PatientsViewModel
import com.dante.dispensalud.viewmodel.PrivatePhotoViewModel
import com.dante.dispensalud.viewmodel.TreatmentViewModel
import java.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    @Test fun `controlador visual circular de 4 modulos acciona SET_LED reales muestra Quedan N estimadas aviso de stock bajo y firmware 2_1_0 pendiente`() {
        val deviceId = "a".repeat(24)
        val auth = LocalTestAuth().apply { verify("ui-visual-controller-uid") }
        val sentLedActions = mutableListOf<Pair<Int, Boolean>>()
        var capturedPutBody: JSONObject? = null

        val detailJson = DeviceViewModelTest.sampleDetailJson(deviceId).apply {
            put(
                "treatments",
                org.json.JSONArray()
                    .put(JSONObject("""{"id":"t-1","patientId":"p-1","medicamento":"Losartán 50 mg","compartimento":1,"revision":1,"activo":true,"fechaInicio":20400,"fechaFin":null,"horarios":["08:00","20:00"]}"""))
                    .put(JSONObject("""{"id":"t-2","patientId":"p-1","medicamento":"Metformina 850 mg","compartimento":2,"revision":1,"activo":true,"fechaInicio":20400,"fechaFin":null,"horarios":["13:00"]}""")),
            )
            put(
                "slots",
                org.json.JSONArray()
                    .put(JSONObject("""{"slot":1,"stock":2,"units":1,"threshold":3,"decrementOnAccess":true,"stockMode":"HAND_ACCESS","treatmentId":"t-1"}"""))
                    .put(JSONObject("""{"slot":2,"stock":8,"units":1,"threshold":2,"decrementOnAccess":true,"stockMode":"HAND_ACCESS","treatmentId":"t-2"}"""))
                    .put(JSONObject("""{"slot":3,"stock":6,"units":1,"threshold":2,"decrementOnAccess":false,"stockMode":"SCHEDULED_ACCESS","treatmentId":null}"""))
                    .put(JSONObject("""{"slot":4,"stock":12,"units":1,"threshold":4,"decrementOnAccess":true,"stockMode":"SCHEDULED_ACCESS","treatmentId":null}""")),
            )
        }

        val controlJson = DeviceViewModelTest.sampleControlJson(deviceId).apply {
            put(
                "inventory",
                org.json.JSONArray()
                    .put(JSONObject("""{"slot":1,"stock":2,"threshold":3,"units":1,"decrementOnAccess":true,"stockMode":"HAND_ACCESS","stockSetAt":1763850000000,"lowStock":true,"handAccessSupported":true}"""))
                    .put(JSONObject("""{"slot":2,"stock":8,"threshold":2,"units":1,"decrementOnAccess":true,"stockMode":"HAND_ACCESS","stockSetAt":1763850000000,"lowStock":false,"handAccessSupported":false}"""))
                    .put(JSONObject("""{"slot":3,"stock":6,"threshold":2,"units":1,"decrementOnAccess":false,"stockMode":"SCHEDULED_ACCESS","stockSetAt":null,"lowStock":false,"handAccessSupported":true}"""))
                    .put(JSONObject("""{"slot":4,"stock":12,"threshold":4,"units":1,"decrementOnAccess":true,"stockMode":"SCHEDULED_ACCESS","stockSetAt":null,"lowStock":false,"handAccessSupported":true}""")),
            )
            put(
                "hardwareEvents",
                org.json.JSONArray().put(
                    JSONObject(
                        """
                        {
                          "id": "0123456789abcdef-15",
                          "bootId": "0123456789abcdef",
                          "sequence": 15,
                          "kind": "SENSOR_CHANGED",
                          "slot": 1,
                          "value": true,
                          "source": "IDLE",
                          "observedAt": 1763850004000,
                          "uptimeMs": 95000,
                          "receivedAt": 1763850004500,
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

        val vm = DeviceViewModel(
            auth = auth,
            repository = DeviceGateway { path, method, body ->
                when {
                    path.isEmpty() -> JSONObject("{\"devices\":[{\"id\":\"$deviceId\",\"name\":\"Pastillero Principal\",\"lowStock\":[1]}]}")
                    path == "$deviceId/" && method == "GET" -> detailJson
                    path == "$deviceId/" && method == "PUT" -> {
                        capturedPutBody = requireNotNull(body)
                        detailJson.apply {
                            put("revision", 4)
                            put("slots", body.getJSONArray("slots"))
                        }
                    }
                    path == "$deviceId/control/" -> controlJson
                    path == "$deviceId/commands/" && method == "POST" -> {
                        val req = requireNotNull(body)
                        val slot = req.getInt("slot")
                        val on = req.getJSONObject("parameters").getBoolean("on")
                        sentLedActions += (slot to on)
                        JSONObject().put("duplicate", false).put(
                            "command",
                            DeviceViewModelTest.sampleCommandJson(
                                id = req.getString("requestId"),
                                deviceId = deviceId,
                                slot = slot,
                                on = on,
                                status = "pending",
                            ),
                        )
                    }
                    else -> error("Ruta no esperada: $method $path")
                }
            },
        )

        ui.setContent {
            DispensaludTheme {
                DeviceScreen(model = vm, presentationProfile = PresentationProfile.USUARIO)
            }
        }
        ui.runOnIdle { vm.select(deviceId) }
        ui.waitForIdle()

        // 1. El controlador visual circular de 4 módulos se muestra con sus 4 botones táctiles e inventario estimado:
        ui.onNodeWithText("Controlador visual del pastillero (4 módulos)").performScrollTo().assertIsDisplayed()
        ui.onAllNodesWithText("Quedan 2 estimadas").onFirst().performScrollTo().assertIsDisplayed()
        ui.onAllNodesWithText("Quedan 8 estimadas").onFirst().performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Stock bajo (aviso en 3) · Pide reposición a tu familiar").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Pocas unidades · Pedir reposición a tu familiar").performScrollTo().assertIsDisplayed()
        ui.onAllNodesWithText("Pendiente de actualizar firmware (2.1.0-hand-stock)", substring = true).onFirst().performScrollTo().assertIsDisplayed()

        // 2. Pulsar el botón táctil del módulo 1 envía orden real SET_LED (slot=1, on=true) y no marca el LED como encendido hasta reported.leds:
        ui.onNodeWithText("Botón casilla 1: Encender LED").performScrollTo().performClick()
        ui.waitForIdle()
        assertEquals(listOf(1 to true), sentLedActions)
        ui.onNodeWithText("Orden registrada (pendiente): esperando confirmación del equipo.").performScrollTo().assertIsDisplayed()

        // 3. El familiar puede abrir las secciones secundarias y guardar inventario con HAND_ACCESS mediante PUT /{id}/:
        ui.onNodeWithText("Abrir luces y pruebas").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Retiro estimado por entrada de mano: -1 unidad estimada (no confirma toma).").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Mostrar opciones avanzadas").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Guardar casillas y reposición").performScrollTo().performClick()
        ui.waitForIdle()
        val sentPut = requireNotNull(capturedPutBody)
        assertEquals(3L, sentPut.getLong("revision"))
        assertEquals("HAND_ACCESS", sentPut.getJSONArray("slots").getJSONObject(0).getString("stockMode"))
    }

    @Test fun `boton grande Ya tome mi dosis confirma toma elegible con hora real de Lima sin doble confirmacion ni descontar stock del pastillero`() {
        val clock = Clock.fixed(Fixtures.at(12, 10), Fixtures.zone)
        val patientsRepo = FakePatients()
        val treatmentsRepo = FakeTreatments().apply {
            source.result.value = com.dante.dispensalud.domain.AppResult.Success(
                listOf(Fixtures.treatment.copy(id = Fixtures.treatment.id, compartimento = 1)),
            )
        }
        val dosesRepo = FakeDoses()
        val alertsRepo = FakeAlerts()
        val devicesRepo = FakeDevices()

        val dashboardVm = DashboardViewModel(patientsRepo, dosesRepo, devicesRepo, alertsRepo, treatmentsRepo, clock, Fixtures.zone)
        val patientsVm = PatientsViewModel(patientsRepo)
        val treatmentsVm = TreatmentViewModel(treatmentsRepo)
        val doseActionsVm = DoseActionsViewModel(dosesRepo)

        ui.setContent {
            CompositionLocalProvider(LocalPresentationProfile provides PresentationProfile.USUARIO) {
                DispensaludTheme {
                    DashboardScreen(
                        vm = dashboardVm,
                        patientsVM = patientsVm,
                        treatmentsVM = treatmentsVm,
                        onPatients = {},
                        onTreatments = {},
                        onAlerts = {},
                        demoMode = false,
                        doseActions = doseActionsVm,
                        onDevice = {},
                        onHistory = {},
                    )
                }
            }
        }
        ui.waitForIdle()

        // 1. Hay una dosis elegible pendiente (12:00 en demoDoses(), reloj en 12:10 Lima): el botón grande "Ya tomé mi dosis" está habilitado:
        ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().assertIsDisplayed().assertIsEnabled()

        // 2. Al pulsar "Ya tomé mi dosis" se abre el diálogo de confirmación manual explicando que el sensor no reemplaza la confirmación clínica:
        ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Confirmar toma manual").assertIsDisplayed()
        ui.onNodeWithText("El sensor de la casilla solo detecta entradas de mano", substring = true).assertIsDisplayed()

        // 3. Al confirmar, se persiste la toma con estado actualizado y aparece "Toma confirmada hoy":
        ui.onNodeWithText("Confirmar toma").performClick()
        ui.waitForIdle()

        val savedDose = requireNotNull(dosesRepo.lastUpdated)
        assertEquals(DoseStatus.TAKEN, savedDose.estado)
        assertNotNull(savedDose.fechaHoraReal)
        ui.onNodeWithText("Toma confirmada hoy", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun `flujo de fotos de paciente preserva id en alta sube foto privada a la web con ACK permite reintentar fallo y compartir foto local existente sin subida silenciosa`() {
        val patientsRepo = FakePatients()
        val patientsVm = PatientsViewModel(patientsRepo)
        val uidFlow = MutableStateFlow<String?>("photo-owner-uid")
        val uploadedSubjects = mutableListOf<Pair<String, String>>()
        var failNextUpload = true
        val remoteStateForExisting = "empty"

        val fakePhotoSource = object : PrivatePhotoSource {
            override val uid = uidFlow
            override suspend fun load(subject: String, force: Boolean): PhotoSnapshot {
                val meta = if (subject == "patient:p-existing" && remoteStateForExisting == "ready") {
                    SharedPhoto(subject, "ready", "a".repeat(32), "private-photo:v1:${"a".repeat(32)}", "a".repeat(32))
                } else {
                    SharedPhoto.empty(subject)
                }
                return PhotoSnapshot(meta, if (meta.state == "ready") byteArrayOf(1, 2, 3) else null)
            }

            override suspend fun upload(subject: String, uri: String, etag: String, mutation: String): SharedPhoto {
                uploadedSubjects += (subject to mutation)
                if (failNextUpload) {
                    throw PhotoFailure("Fallo temporal al subir foto a la web", 503)
                }
                val id = "b".repeat(32)
                return SharedPhoto(subject, "ready", id, "private-photo:v1:$id", id)
            }

            override suspend fun delete(subject: String, etag: String): SharedPhoto = SharedPhoto.empty(subject)
        }

        val factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                PrivatePhotoViewModel(fakePhotoSource) as T
        }

        var savedCallbackCount = 0
        var showExistingTreatmentsScreen by mutableStateOf(false)
        val existingPatientWithLocalOnlyPhoto = Fixtures.patient.copy(
            id = "p-existing",
            nombre = "Alberto Paredes",
            foto = "content://local/existing-only.jpg",
        )
        patientsRepo.source.result.value = com.dante.dispensalud.domain.AppResult.Success(listOf(existingPatientWithLocalOnlyPhoto))
        val treatmentsVm = TreatmentViewModel(FakeTreatments())

        ui.setContent {
            CompositionLocalProvider(LocalPrivatePhotoModelFactory provides factory) {
                DispensaludTheme {
                    if (!showExistingTreatmentsScreen) {
                        PatientFormScreen(
                            vm = patientsVm,
                            onSaved = { savedCallbackCount++ },
                            original = null,
                            initialSelectedPhotoOverride = "content://local/new-patient.jpg",
                        )
                    } else {
                        TreatmentsScreen(
                            patientId = existingPatientWithLocalOnlyPhoto.id,
                            vm = treatmentsVm,
                            patientsVM = patientsVm,
                            onAdd = {},
                            onEdit = {},
                            onEditPatient = {},
                        )
                    }
                }
            }
        }
        ui.waitForIdle()

        // 1. Completar alta de paciente nuevo con foto seleccionada:
        ui.onNodeWithText("Nombre completo *").performScrollTo().performTextReplacement("María Elena Soto")
        ui.onNodeWithText("Edad *").performScrollTo().performTextReplacement("74")
        ui.onNodeWithText("Contacto de emergencia *").performScrollTo().performTextReplacement("Luis Soto 999888777")
        ui.onNodeWithText("Guardar paciente").performScrollTo().performClick()
        ui.waitForIdle()

        // El paciente se creó conservando exactamente el mismo UUID usado para el subject "patient:{id}":
        val createdPatient = requireNotNull(patientsRepo.created)
        assertEquals("content://local/new-patient.jpg", createdPatient.foto)
        assertEquals(1, uploadedSubjects.size)
        assertEquals("patient:${createdPatient.id}", uploadedSubjects[0].first)
        // Como el primer intento de subida falló, NO se cerró el formulario como compartido exitoso y muestra acción clara de reintento:
        assertEquals(0, savedCallbackCount)
        ui.onNodeWithText("Reintentar compartir foto con la web").performScrollTo().assertIsDisplayed()

        // 2. Al pulsar "Reintentar compartir foto con la web" reutiliza el mismo Idempotency-Key (mutation) y tras ACK del servidor invoca onSaved():
        failNextUpload = false
        ui.onNodeWithText("Reintentar compartir foto con la web").performScrollTo().performClick()
        ui.waitForIdle()
        assertEquals(2, uploadedSubjects.size)
        assertEquals(uploadedSubjects[0].first, uploadedSubjects[1].first)
        assertEquals(uploadedSubjects[0].second, uploadedSubjects[1].second)
        assertEquals(1, savedCallbackCount)

        // 3. Para un paciente existente con foto solo local (estado remoto empty), NO sube silenciosamente al abrir TreatmentsScreen, sino que ofrece "Compartir foto con la web":
        uploadedSubjects.clear()
        ui.runOnIdle { showExistingTreatmentsScreen = true }
        ui.waitForIdle()
        assertTrue("No debe subir fotos locales antiguas de forma silenciosa", uploadedSubjects.isEmpty())
        ui.onNodeWithText("Compartir foto con la web").performScrollTo().assertIsDisplayed().performClick()
        ui.waitForIdle()
        assertEquals(1, uploadedSubjects.size)
        assertEquals("patient:p-existing", uploadedSubjects[0].first)
    }

    @Test fun `control del buzzer silencia aviso activo con occurrenceId avisa cuando otra casilla mantiene sonido prueba buzzer y deshabilita sin firmware compatible`() {
        val deviceId = "a".repeat(24)
        val occ1 = "a".repeat(64)
        val occ2 = "b".repeat(64)
        val auth = LocalTestAuth().apply { verify("ui-buzzer-uid") }
        val sentActions = mutableListOf<JSONObject>()

        // 1. Inicialmente el firmware NO anuncia SILENCE_REMINDER ni BUZZER_TEST: muestra "Requiere actualización del equipo" y mantiene deshabilitados esos botones:
        var controlJson = DeviceViewModelTest.sampleControlJson(deviceId)

        val vm = DeviceViewModel(
            auth = auth,
            repository = DeviceGateway { path, method, body ->
                when {
                    path.isEmpty() -> JSONObject("{\"devices\":[{\"id\":\"$deviceId\",\"name\":\"Pastillero Principal\",\"lowStock\":[]}]}")
                    path == "$deviceId/" -> DeviceViewModelTest.sampleDetailJson(deviceId)
                    path == "$deviceId/control/" -> JSONObject(controlJson.toString())
                    path == "$deviceId/commands/" && method == "POST" -> {
                        val req = requireNotNull(body)
                        sentActions += JSONObject(req.toString())
                        val cmd = JSONObject()
                            .put("id", req.getString("requestId"))
                            .put("deviceId", deviceId)
                            .put("sequence", (sentActions.size + 10).toLong())
                            .put("action", req.getString("action"))
                            .put("slot", if (req.isNull("slot")) JSONObject.NULL else req.getInt("slot"))
                            .put("parameters", req.getJSONObject("parameters"))
                            .put("requestedByUid", "ui-buzzer-uid")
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

        ui.setContent {
            DispensaludTheme {
                DeviceScreen(model = vm, presentationProfile = PresentationProfile.CUIDADOR)
            }
        }
        ui.runOnIdle { vm.select(deviceId) }
        ui.waitForIdle()

        ui.onNodeWithText("Control remoto de sonido: Requiere actualización del equipo").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Apagar luz y silenciar aviso casilla 1").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Probar sonido").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Probar sonido: Requiere actualización del equipo").performScrollTo().assertIsDisplayed()

        // 2. El equipo se actualiza a firmware con SILENCE_REMINDER + BUZZER_TEST y reporta 2 recordatorios activos simultáneos (casillas 1 y 2):
        controlJson = DeviceViewModelTest.sampleControlJson(deviceId).apply {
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
        }
        ui.runOnIdle { vm.refreshControl(deviceId) }
        ui.waitForIdle()

        ui.onAllNodesWithText("Buzzer activo por recordatorio (emitiendo tono): Casilla 1, Casilla 2", substring = true).onFirst().performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Aviso simultáneo: Casilla 2 también mantiene el buzzer activo.").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Probar sonido").performScrollTo().assertIsNotEnabled()

        // 3. Pulsar "Apagar luz y silenciar aviso casilla 1" envía SILENCE_REMINDER con occurrenceId=occ1 y muestra orden pendiente sin afirmar éxito físico ni descontar stock:
        ui.onNodeWithText("Apagar luz y silenciar aviso casilla 1").performScrollTo().assertIsEnabled().performClick()
        ui.waitForIdle()
        assertEquals(1, sentActions.size)
        assertEquals("SILENCE_REMINDER", sentActions[0].getString("action"))
        assertEquals(1, sentActions[0].getInt("slot"))
        assertEquals(occ1, sentActions[0].getJSONObject("parameters").getString("occurrenceId"))
        ui.onNodeWithText("Orden registrada (pendiente): esperando confirmación del equipo.").performScrollTo().assertIsDisplayed()
        ui.onAllNodesWithText("Quedan 10 estimadas", substring = true).onFirst().performScrollTo().assertIsDisplayed()

        // 4. Cuando el equipo confirma el silencio de casilla 1 pero casilla 2 sigue con recordatorio activo, muestra aviso de que el buzzer sigue activo por Casilla 2:
        controlJson.getJSONObject("reported").apply {
            put("leds", org.json.JSONArray().put(false).put(true).put(false).put(false))
            put("reminderActive", org.json.JSONArray().put(false).put(true).put(false).put(false))
            put("reminderSilenced", org.json.JSONArray().put(true).put(false).put(false).put(false))
            getJSONObject("buzzer").put("activeSlots", org.json.JSONArray().put(false).put(true).put(false).put(false))
        }
        ui.runOnIdle { vm.refreshControl(deviceId) }
        ui.waitForIdle()

        ui.onNodeWithText("Aviso actual silenciado en casilla 1 (no confirma toma ni descuenta stock).").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("El buzzer sigue activo por Casilla 2.").performScrollTo().assertIsDisplayed()

        // 5. Cuando ya no hay recordatorios activos, "Probar sonido" se habilita y envía BUZZER_TEST:
        controlJson.getJSONObject("reported").apply {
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
        ui.runOnIdle { vm.refreshControl(deviceId) }
        ui.waitForIdle()

        ui.onNodeWithText("Probar sonido").performScrollTo().assertIsEnabled().performClick()
        ui.waitForIdle()
        assertEquals(2, sentActions.size)
        assertEquals("BUZZER_TEST", sentActions[1].getString("action"))
        assertEquals(500, sentActions[1].getJSONObject("parameters").getInt("durationMs"))
    }

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test fun `controlador siempre visible en Mi pastillero sin equipo vinculado en Usuario y Cuidador con 4 casillas y 4 botones deshabilitados sin inventar datos ni emitir POST`() {
        val auth = LocalTestAuth().apply { verify("unlinked-uid") }
        val networkCalls = mutableListOf<String>()

        val vm = DeviceViewModel(
            auth = auth,
            repository = DeviceGateway { path, method, _ ->
                networkCalls += "$method /$path"
                when {
                    path.isEmpty() -> JSONObject("{\"devices\":[]}")
                    else -> error("No debe llamar endpoints de equipo o control sin equipo vinculado: $method $path")
                }
            },
        )

        var currentProfile by mutableStateOf(PresentationProfile.USUARIO)
        var currentFontScale by mutableFloatStateOf(1.0f)
        ui.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale = currentFontScale),
            ) {
                DispensaludTheme {
                    DeviceScreen(model = vm, presentationProfile = currentProfile)
                }
            }
        }
        ui.waitForIdle()

        // 1. En perfil Usuario sin dispositivos vinculados (probando 320dp y fontScale 1.0 y 2.0 sin superposición en cabecera OLED):
        for (fs in listOf(1.0f, 2.0f)) {
            ui.runOnIdle { currentFontScale = fs }
            ui.waitForIdle()
            ui.onNodeWithText("Controlador visual del pastillero (4 módulos)").performScrollTo().assertIsDisplayed()
            val oledNode = ui.onNodeWithText("OLED · Sin equipo vinculado").performScrollTo().assertIsDisplayed()
                .assertNoTextOverflowAndWithinRoot("OLED badge fontScale=$fs")
                .fetchSemanticsNode()
            val helperNode = ui.onNodeWithText("Vincula o selecciona un pastillero para consultar inventario y activar controles.").performScrollTo().assertIsDisplayed()
                .fetchSemanticsNode()
            assertTrue(
                "OLED · Sin equipo vinculado no debe superponerse con el subtítulo a fontScale=$fs",
                oledNode.boundsInRoot.bottom <= helperNode.boundsInRoot.top + 2f,
            )
            for (slot in 1..4) {
                ui.onNodeWithText("Módulo $slot").performScrollTo().assertIsDisplayed()
                ui.onNodeWithText("Botón casilla $slot: Encender LED").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
            }
        }
        assertEquals(0, ui.onAllNodesWithText("Quedan", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, ui.onAllNodesWithText("Losartán", substring = true).fetchSemanticsNodes().size)
        assertTrue("No debe emitir llamadas POST ni control/", networkCalls.none { it.startsWith("POST") || it.contains("control/") })

        // 2. En perfil Cuidador sin dispositivos vinculados: también muestra el controlador con sus 4 módulos y 4 botones deshabilitados:
        ui.runOnIdle {
            currentProfile = PresentationProfile.CUIDADOR
            currentFontScale = 2.0f
        }
        ui.waitForIdle()
        ui.onNodeWithText("Controlador visual del pastillero (4 módulos)").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("OLED · Sin equipo vinculado").performScrollTo().assertIsDisplayed()
            .assertNoTextOverflowAndWithinRoot("OLED badge Cuidador fontScale=2.0")
        for (slot in 1..4) {
            ui.onNodeWithText("Módulo $slot").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Botón casilla $slot: Encender LED").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        }
        assertEquals(0, ui.onAllNodesWithText("Quedan", substring = true).fetchSemanticsNodes().size)
        assertTrue("No debe emitir llamadas POST ni control/", networkCalls.none { it.startsWith("POST") || it.contains("control/") })
    }

    @Test fun `equipo vinculado offline muestra inventario con controles deshabilitados al reconectar habilita 4 botones y muestra aviso vivo de boton fisico sin duplicar`() {
        val deviceId = "c".repeat(24)
        val auth = LocalTestAuth().apply { verify("offline-online-uid") }
        val postCalls = mutableListOf<JSONObject>()

        var controlJson = DeviceViewModelTest.sampleControlJson(
            deviceId = deviceId,
            connectionStatus = "offline",
            serverNow = 1763850100000L,
            lastCommunicationAt = 1763849900000L,
            lastReportAt = 1763849900000L,
        )

        val vm = DeviceViewModel(
            auth = auth,
            repository = DeviceGateway { path, method, body ->
                when {
                    path.isEmpty() -> JSONObject("{\"devices\":[{\"id\":\"$deviceId\",\"name\":\"Pastillero Principal\",\"lowStock\":[]}]}")
                    path == "$deviceId/" -> DeviceViewModelTest.sampleDetailJson(deviceId)
                    path == "$deviceId/control/" -> JSONObject(controlJson.toString())
                    path == "$deviceId/commands/" && method == "POST" -> {
                        val req = requireNotNull(body)
                        postCalls += JSONObject(req.toString())
                        error("No se esperaba POST en este test")
                    }
                    else -> error("Ruta no esperada: $method $path")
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

        // 1. Vinculado pero offline: el inventario y medicamento configurados se muestran, mientras los 4 botones físicos están deshabilitados:
        ui.onAllNodesWithText("Losartán 50 mg", substring = true).onFirst().performScrollTo().assertIsDisplayed()
        ui.onAllNodesWithText("Quedan 10 estimadas", substring = true).onFirst().performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Botón casilla 1: Encender LED").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Botón casilla 2: Apagar LED").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Botón casilla 3: Encender LED").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Botón casilla 4: Encender LED").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("Encender luz casilla 1").performScrollTo().assertIsNotEnabled()
        assertEquals(0, ui.onAllNodesWithText("Nueva actividad en el pastillero").fetchSemanticsNodes().size)

        // 2. Reconexión con un LED_CHANGED de parpadeo: NO genera aviso vivo principal pero sí se conserva en Actividad reciente:
        controlJson = DeviceViewModelTest.sampleControlJson(
            deviceId = deviceId,
            connectionStatus = "online",
            serverNow = 1763850108000L,
            lastCommunicationAt = 1763850107000L,
            lastReportAt = 1763850107000L,
        ).apply {
            getJSONArray("hardwareEvents").put(
                JSONObject()
                    .put("id", "0123456789abcdef-98")
                    .put("bootId", "0123456789abcdef")
                    .put("sequence", 98L)
                    .put("kind", "LED_CHANGED")
                    .put("slot", 1)
                    .put("value", true)
                    .put("source", "REMINDER")
                    .put("observedAt", JSONObject.NULL)
                    .put("uptimeMs", 140000L)
                    .put("receivedAt", 1763850107000L),
            )
        }
        ui.runOnIdle { vm.refreshControl(deviceId) }
        ui.waitForIdle()
        assertEquals(0, ui.onAllNodesWithText("Nueva actividad en el pastillero").fetchSemanticsNodes().size)
        ui.onNodeWithText("Casilla 1 · Luz LED encendida").performScrollTo().assertIsDisplayed()

        // 3. Cuando llega un nuevo evento BUTTON_PRESSED, los 4 controles siguen habilitados y aparece el aviso vivo accesible sin duplicarse en el siguiente polling:
        controlJson.getJSONArray("hardwareEvents").put(
            JSONObject()
                .put("id", "0123456789abcdef-99")
                .put("bootId", "0123456789abcdef")
                .put("sequence", 99L)
                .put("kind", "BUTTON_PRESSED")
                .put("slot", 1)
                .put("value", true)
                .put("source", "BUTTON_TEST")
                .put("observedAt", JSONObject.NULL)
                .put("uptimeMs", 145000L)
                .put("receivedAt", 1763850109000L),
        )
        ui.runOnIdle { vm.refreshControl(deviceId) }
        ui.waitForIdle()

        assertTrue(postCalls.isEmpty())
        ui.onNodeWithText("Botón casilla 1: Encender LED").performScrollTo().assertIsEnabled()
        ui.onNodeWithText("Botón casilla 2: Apagar LED").performScrollTo().assertIsEnabled()
        ui.onNodeWithText("Botón casilla 3: Encender LED").performScrollTo().assertIsEnabled()
        ui.onNodeWithText("Botón casilla 4: Encender LED").performScrollTo().assertIsEnabled()
        ui.onNodeWithText("Nueva actividad en el pastillero").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Nueva pulsación de botón físico en Casilla 1: Botón físico presionado", substring = true).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("no equivalen a notificaciones push con la aplicación cerrada", substring = true).performScrollTo().assertIsDisplayed()

        // Un ciclo adicional de polling con los mismos IDs no duplica el ítem:
        ui.runOnIdle { vm.refreshControl(deviceId) }
        ui.waitForIdle()
        assertEquals(1, vm.state.value.liveActivityItems.size)
    }

    @Test fun `confirmacion manual Ya tome mi dosis tambien esta disponible en perfil Cuidador y persiste sin descontar stock`() {
        val clock = Clock.fixed(Fixtures.at(12, 10), Fixtures.zone)
        val patientsRepo = FakePatients()
        val treatmentsRepo = FakeTreatments().apply {
            source.result.value = com.dante.dispensalud.domain.AppResult.Success(
                listOf(Fixtures.treatment.copy(id = Fixtures.treatment.id, compartimento = 1)),
            )
        }
        val dosesRepo = FakeDoses()
        val alertsRepo = FakeAlerts()
        val devicesRepo = FakeDevices()

        val dashboardVm = DashboardViewModel(patientsRepo, dosesRepo, devicesRepo, alertsRepo, treatmentsRepo, clock, Fixtures.zone)
        val patientsVm = PatientsViewModel(patientsRepo)
        val treatmentsVm = TreatmentViewModel(treatmentsRepo)
        val doseActionsVm = DoseActionsViewModel(dosesRepo)

        ui.setContent {
            CompositionLocalProvider(LocalPresentationProfile provides PresentationProfile.CUIDADOR) {
                DispensaludTheme {
                    DashboardScreen(
                        vm = dashboardVm,
                        patientsVM = patientsVm,
                        treatmentsVM = treatmentsVm,
                        onPatients = {},
                        onTreatments = {},
                        onAlerts = {},
                        demoMode = false,
                        doseActions = doseActionsVm,
                        onDevice = {},
                        onHistory = {},
                    )
                }
            }
        }
        ui.waitForIdle()

        ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Confirmar toma manual").assertIsDisplayed()
        ui.onNodeWithText("Confirmar toma").performClick()
        ui.waitForIdle()

        val savedDose = requireNotNull(dosesRepo.lastUpdated)
        assertEquals(DoseStatus.TAKEN, savedDose.estado)
        assertNotNull(savedDose.fechaHoraReal)
    }
}
