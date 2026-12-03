package com.dante.dispensalud.ui

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.account.*
import com.dante.dispensalud.data.auth.LocalElderPatientStore
import com.dante.dispensalud.data.devices.DeviceGateway
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.auth.AuthUser
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.model.AlertType
import com.dante.dispensalud.domain.model.AppAlert
import com.dante.dispensalud.domain.model.DoseRecordSource
import com.dante.dispensalud.domain.model.Patient
import com.dante.dispensalud.domain.repository.ElderPatientSelectionState
import com.dante.dispensalud.ui.screens.AlertsScreen
import com.dante.dispensalud.ui.screens.DashboardScreen
import com.dante.dispensalud.ui.screens.DeviceScreen
import com.dante.dispensalud.ui.screens.TreatmentsScreen
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.theme.DispenserModulePalette
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.*
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SingleUserScopeAndPaletteTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val auth = LocalTestAuth()
    private val sessions = mutableListOf<AccountDataSession>()
    private val createdUids = mutableListOf<String>()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val clock = Clock.fixed(Fixtures.at(7, 30), Fixtures.zone)

    private fun openSession(uid: String): AccountDataSession {
        createdUids += uid
        auth.verify(uid)
        return runBlocking(Dispatchers.IO) {
            AccountDataSessionFactory(context, auth, Fixtures.zone).open(uid)
        }.also { sessions += it }
    }

    private fun waitText(text: String, substring: Boolean = false) {
        ui.waitUntil(15_000) {
            ui.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @After
    fun cleanup() {
        runBlocking {
            sessions.forEach { it.close() }
            createdUids.distinct().forEach { uid -> context.deleteDatabase(accountDatabaseName(uid)) }
            context.getSharedPreferences(LocalElderPatientStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test
    fun `paleta coherente 1 Azul 2 Verde 3 Rojo 4 Amarillo con alto contraste en ambos perfiles`() {
        val m1 = requireNotNull(DispenserModulePalette.forSlot(1))
        val m2 = requireNotNull(DispenserModulePalette.forSlot(2))
        val m3 = requireNotNull(DispenserModulePalette.forSlot(3))
        val m4 = requireNotNull(DispenserModulePalette.forSlot(4))
        assertNull(DispenserModulePalette.forSlot(0))
        assertNull(DispenserModulePalette.forSlot(5))

        assertEquals("Azul", m1.colorName)
        assertEquals(DispensaludColors.Module1Blue, m1.accent)
        assertEquals(DispensaludColors.Module1BlueContainer, m1.container)
        assertEquals(DispensaludColors.OnPrimary, m1.onContainer)

        assertEquals("Verde", m2.colorName)
        assertEquals(DispensaludColors.Module2Green, m2.accent)
        assertEquals(DispensaludColors.Module2GreenContainer, m2.container)
        assertEquals(DispensaludColors.OnPrimary, m2.onContainer)

        assertEquals("Rojo", m3.colorName)
        assertEquals(DispensaludColors.Module3Red, m3.accent)
        assertEquals(DispensaludColors.Module3RedContainer, m3.container)
        assertEquals(DispensaludColors.OnPrimary, m3.onContainer)

        assertEquals("Amarillo", m4.colorName)
        assertEquals(DispensaludColors.Module4Yellow, m4.accent)
        assertEquals(DispensaludColors.Module4YellowContainer, m4.container)
        assertEquals(DispensaludColors.OnStatus, m4.onContainer)

        val deviceId = "d".repeat(24)
        val deviceAuth = LocalTestAuth().apply { verify("palette-uid") }
        val deviceVm = DeviceViewModel(
            auth = deviceAuth,
            repository = DeviceGateway { path, _, _ ->
                when (path) {
                    "" -> JSONObject("{\"devices\":[{\"id\":\"$deviceId\",\"name\":\"Pastillero Paleta\",\"lowStock\":[]}]}")
                    "$deviceId/" -> DeviceViewModelTest.sampleDetailJson(deviceId)
                    "$deviceId/control/" -> DeviceViewModelTest.sampleControlJson(deviceId)
                    else -> error("Ruta no esperada: $path")
                }
            },
        )

        var profile by mutableStateOf(PresentationProfile.USUARIO)
        ui.setContent {
            CompositionLocalProvider(
                LocalPresentationProfile provides profile,
                LocalDensity provides Density(LocalDensity.current.density, fontScale = 2.0f),
            ) {
                DispensaludTheme {
                    DeviceScreen(model = deviceVm, presentationProfile = profile)
                }
            }
        }
        ui.runOnIdle { deviceVm.select(deviceId) }
        ui.waitForIdle()

        for (targetProfile in listOf(PresentationProfile.USUARIO, PresentationProfile.CUIDADOR)) {
            ui.runOnIdle { profile = targetProfile }
            ui.waitForIdle()
            for (colorText in listOf("Color Azul", "Color Verde", "Color Rojo", "Color Amarillo")) {
                ui.onAllNodesWithText(colorText).onFirst().performScrollTo().assertIsDisplayed()
            }
        }
    }

    @Test
    fun elderExplicitScopeSelectionAndSwitch() {
        val patient1 = Fixtures.patient.copy(id = "p-1", nombre = "Ana Ruiz")
        val patient2 = Fixtures.patient.copy(id = "p-2", nombre = "Carlos Vera")
        val patientsRepo = FakePatients().apply {
            source.result.value = AppResult.Success(emptyList())
        }
        val elderRepo = FakeElderPatientRepository(initialPatientId = null)
        val treatmentsRepo = FakeTreatments().apply {
            source.result.value = AppResult.Success(
                listOf(
                    Fixtures.treatment.copy(id = "t-1", patientId = patient1.id, medicamento = "Losartán 50 mg", compartimento = 2),
                    Fixtures.treatment.copy(id = "t-2", patientId = patient2.id, medicamento = "Metformina 850 mg", compartimento = 3),
                ),
            )
        }
        val dosesRepo = FakeDoses().apply {
            source.result.value = AppResult.Success(
                listOf(
                    Fixtures.dose(8).copy(id = "d-1", patientId = patient1.id, treatmentId = "t-1"),
                    Fixtures.dose(8).copy(id = "d-2", patientId = patient2.id, treatmentId = "t-2"),
                ),
            )
        }
        val alertsRepo = FakeAlerts().apply {
            source.result.value = AppResult.Success(
                listOf(
                    AppAlert("al-1", patient1.id, AlertType.STOCK_BAJO, "Aviso propio de Ana", Fixtures.at(7), leida = false),
                    AppAlert("al-2", patient2.id, AlertType.DOSIS_OMITIDA, "Aviso propio de Carlos", Fixtures.at(7), leida = false),
                ),
            )
        }
        val devicesRepo = FakeDevices()

        val dashboardVm = DashboardViewModel(patientsRepo, dosesRepo, devicesRepo, alertsRepo, treatmentsRepo, clock, Fixtures.zone)
        val patientsVm = PatientsViewModel(patientsRepo, elderRepo)
        val treatmentsVm = TreatmentViewModel(treatmentsRepo)
        val alertsVm = AlertsViewModel(alertsRepo)

        var activeScreen by mutableStateOf("dashboard")
        ui.setContent {
            CompositionLocalProvider(LocalPresentationProfile provides PresentationProfile.USUARIO) {
                DispensaludTheme {
                    when (activeScreen) {
                        "dashboard" -> DashboardScreen(
                            vm = dashboardVm,
                            patientsVM = patientsVm,
                            treatmentsVM = treatmentsVm,
                            onPatients = {},
                            onTreatments = {},
                            onAlerts = {},
                            demoMode = false,
                        )
                        "alerts" -> AlertsScreen(vm = alertsVm, patientsVM = patientsVm)
                        "treatments" -> TreatmentsScreen(
                            patientId = patient1.id,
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

        // 1. 0 fichas: mensaje simple al familiar en Inicio y Avisos, sin selector ni gestión:
        ui.onNodeWithText("Aún no hay una ficha registrada").assertIsDisplayed()
        ui.onNodeWithText("Cambiar persona").assertDoesNotExist()
        ui.onNodeWithText("Opciones avanzadas").assertDoesNotExist()

        ui.runOnIdle { activeScreen = "alerts" }
        ui.waitForIdle()
        ui.onNodeWithText("Aún no hay una ficha registrada").assertIsDisplayed()
        ui.onNodeWithText("Aviso propio de Ana").assertDoesNotExist()
        ui.onNodeWithText("Aviso propio de Carlos").assertDoesNotExist()

        // 2. Varias fichas sin elección explícita: mensaje simple "Falta elegir tu ficha" (sin MultipleConflict ni firstOrNull):
        ui.runOnIdle {
            patientsRepo.source.result.value = AppResult.Success(listOf(patient1, patient2))
            activeScreen = "dashboard"
        }
        ui.waitForIdle()
        ui.onNodeWithText("Falta elegir tu ficha").assertIsDisplayed()
        ui.onNodeWithText("Esta cuenta tiene varias fichas registradas").assertDoesNotExist()
        ui.onNodeWithText("Ana Ruiz", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Carlos Vera", substring = true).assertDoesNotExist()

        ui.runOnIdle { activeScreen = "alerts" }
        ui.waitForIdle()
        ui.onNodeWithText("Falta elegir tu ficha").assertIsDisplayed()
        ui.onNodeWithText("Aviso propio de Ana").assertDoesNotExist()
        ui.onNodeWithText("Aviso propio de Carlos").assertDoesNotExist()

        ui.runOnIdle { activeScreen = "treatments" }
        ui.waitForIdle()
        ui.onNodeWithText("Falta elegir tu ficha").assertIsDisplayed()
        ui.onNodeWithText("Losartán 50 mg", substring = true).assertDoesNotExist()

        // 3. Cuidador elige Ana Ruiz: Usuario consulta exclusivamente Ana en Inicio, Avisos y Mis medicamentos (solo lectura):
        ui.runOnIdle {
            elderRepo.state.value = ElderPatientSelectionState.Ready(patient1.id)
            activeScreen = "dashboard"
        }
        ui.waitForIdle()
        ui.onNodeWithText("Hola, Ana Ruiz").assertIsDisplayed()
        ui.onNodeWithText("Casilla 2 de 4 · Verde").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Carlos Vera", substring = true).assertDoesNotExist()

        ui.runOnIdle { activeScreen = "alerts" }
        ui.waitForIdle()
        ui.onNodeWithText("Aviso propio de Ana").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Aviso propio de Carlos").assertDoesNotExist()

        ui.runOnIdle { activeScreen = "treatments" }
        ui.waitForIdle()
        ui.onNodeWithText("Mis medicamentos").assertIsDisplayed()
        ui.onNodeWithText("Ana Ruiz").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Losartán 50 mg").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Metformina 850 mg").assertDoesNotExist()
        ui.onNodeWithText("Editar paciente").assertDoesNotExist()
        ui.onNodeWithText("Eliminar paciente").assertDoesNotExist()
        ui.onNodeWithText("Agregar tratamiento").assertDoesNotExist()

        // 4. Mientras la selección entra en Loading (p. ej. cambio de UID): enmascara al instante sin fuga de Ana:
        ui.runOnIdle {
            elderRepo.state.value = ElderPatientSelectionState.Loading
            activeScreen = "dashboard"
        }
        ui.waitForIdle()
        ui.onNodeWithText("Ana Ruiz", substring = true).assertDoesNotExist()

        // 5. Cambiar elección a Carlos Vera reemplaza a Ana en Inicio y Avisos:
        ui.runOnIdle {
            elderRepo.state.value = ElderPatientSelectionState.Ready(patient2.id)
        }
        ui.waitForIdle()
        ui.onNodeWithText("Hola, Carlos Vera").assertIsDisplayed()
        ui.onNodeWithText("Casilla 3 de 4 · Rojo").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Ana Ruiz", substring = true).assertDoesNotExist()

        ui.runOnIdle { activeScreen = "alerts" }
        ui.waitForIdle()
        ui.onNodeWithText("Aviso propio de Carlos").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Aviso propio de Ana").assertDoesNotExist()
    }

    @Test
    fun deviceScreenMasksUnselectedAndForeignSlots() {
        val deviceId = "e".repeat(24)
        val deviceAuth = LocalTestAuth().apply { verify("device-scope-uid") }
        val multiDetailJson = DeviceViewModelTest.sampleDetailJson(deviceId).apply {
            put(
                "patients",
                JSONArray()
                    .put(JSONObject().put("id", "p-1").put("name", "Ana Ruiz"))
                    .put(JSONObject().put("id", "p-2").put("name", "Carlos Ajeno")),
            )
            put(
                "treatments",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("id", "t-1")
                            .put("patientId", "p-1")
                            .put("medicamento", "Losartán 50 mg")
                            .put("compartimento", 1)
                            .put("revision", 1)
                            .put("activo", true)
                            .put("fechaInicio", 20400)
                            .put("fechaFin", JSONObject.NULL)
                            .put("horarios", JSONArray().put("08:00")),
                    )
                    .put(
                        JSONObject()
                            .put("id", "t-2")
                            .put("patientId", "p-2")
                            .put("medicamento", "Metformina Ajena")
                            .put("compartimento", 2)
                            .put("revision", 1)
                            .put("activo", true)
                            .put("fechaInicio", 20400)
                            .put("fechaFin", JSONObject.NULL)
                            .put("horarios", JSONArray().put("20:00")),
                    ),
            )
            put(
                "slots",
                JSONArray()
                    .put(JSONObject().put("slot", 1).put("treatmentId", "t-1").put("stock", 10).put("units", 1).put("threshold", 3).put("decrementOnAccess", true))
                    .put(JSONObject().put("slot", 2).put("treatmentId", "t-2").put("stock", 5).put("units", 1).put("threshold", 2).put("decrementOnAccess", true))
                    .put(JSONObject().put("slot", 3).put("treatmentId", JSONObject.NULL).put("stock", 0).put("units", 1).put("threshold", 0).put("decrementOnAccess", false))
                    .put(JSONObject().put("slot", 4).put("treatmentId", JSONObject.NULL).put("stock", 0).put("units", 1).put("threshold", 0).put("decrementOnAccess", false)),
            )
        }
        val vm = DeviceViewModel(
            auth = deviceAuth,
            repository = DeviceGateway { path, _, _ ->
                when (path) {
                    "" -> JSONObject("{\"devices\":[{\"id\":\"$deviceId\",\"name\":\"Pastillero Familiar\",\"lowStock\":[]}]}")
                    "$deviceId/" -> JSONObject(multiDetailJson.toString())
                    "$deviceId/control/" -> DeviceViewModelTest.sampleControlJson(deviceId)
                    else -> error("Ruta no esperada: $path")
                }
            },
        )

        var scope by mutableStateOf<ElderPatientScope>(ElderPatientScope.Unselected)
        ui.setContent {
            CompositionLocalProvider(LocalPresentationProfile provides PresentationProfile.USUARIO) {
                DispensaludTheme {
                    DeviceScreen(model = vm, presentationProfile = PresentationProfile.USUARIO, elderScope = scope)
                }
            }
        }
        ui.runOnIdle { vm.select(deviceId) }
        ui.waitForIdle()

        // Sin ficha elegida: oculta todos los medicamentos y saldos ajenos:
        ui.onNodeWithText("Falta elegir tu ficha").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Losartán 50 mg", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Metformina Ajena", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Carlos Ajeno", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Quedan", substring = true).assertDoesNotExist()

        // Con ficha elegida p-1: muestra solo la casilla de p-1 y enmascara la casilla asignada a p-2:
        ui.runOnIdle { scope = ElderPatientScope.Selected(Fixtures.patient.copy(id = "p-1", nombre = "Ana Ruiz")) }
        ui.waitForIdle()
        ui.onAllNodesWithText("Losartán 50 mg").onFirst().performScrollTo().assertIsDisplayed()
        ui.onAllNodesWithText("Quedan 10 estimadas").onFirst().performScrollTo().assertIsDisplayed()
        ui.onAllNodesWithText("Casilla reservada para otra persona").onFirst().performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Metformina Ajena", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Carlos Ajeno", substring = true).assertDoesNotExist()
    }

    @Test
    fun elderWorkspaceFlow() {
        val uidA = "test-v13-A-${UUID.randomUUID().toString().take(8)}"
        val uidB = "test-v13-B-${UUID.randomUUID().toString().take(8)}"
        val uidC = "test-v13-C-${UUID.randomUUID().toString().take(8)}"
        val sessionA = openSession(uidA)
        runBlocking(Dispatchers.IO) {
            sessionA.patients.create(Patient(id = "pa-1", nombre = "Ana Primera", edad = 74, contactoEmergencia = "Hija 999111222"))
            sessionA.patients.create(Patient(id = "pa-2", nombre = "Carlos Segundo", edad = 78, contactoEmergencia = "Hijo 999222333"))
            sessionA.treatments.create(
                Fixtures.treatment.copy(id = "ta-1", patientId = "pa-1", medicamento = "Losartán 50 mg", compartimento = 1),
            )
            sessionA.treatments.create(
                Fixtures.treatment.copy(id = "ta-2", patientId = "pa-2", medicamento = "Enalapril 10 mg", compartimento = 2),
            )
        }

        val readyA = AccountWorkspaceState.Ready(sessionA, AccountViewModelFactory(sessionA, clock, Fixtures.zone))
        val deviceVm = DeviceViewModel(
            auth = auth,
            repository = DeviceGateway { path, _, _ ->
                if (path.isEmpty()) JSONObject("{\"devices\":[]}") else error("Ruta no esperada: $path")
            },
        )

        var activeUser by mutableStateOf<AuthUser>(auth.user(uidA))
        var activeState by mutableStateOf<AccountWorkspaceState>(readyA)
        var activeProfile by mutableStateOf(PresentationProfile.CUIDADOR)
        var mounted by mutableStateOf(true)

        ui.setContent {
            if (mounted) {
                CompositionLocalProvider(LocalPresentationProfile provides activeProfile) {
                    DispensaludTheme {
                        AccountWorkspace(
                            user = activeUser,
                            state = activeState,
                            onRetry = {},
                            signingOut = false,
                            onSignOut = {},
                            accountContent = { Text("Vista Mi Cuenta") },
                            deviceViewModel = deviceVm,
                        )
                    }
                }
            }
        }

        fun clickTab(title: String) {
            ui.onNode(hasText(title) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        }

        // 1. En Cuidador → Pacientes: elige "Ana Primera" con "Mostrar en Usuario":
        waitText("Pacientes")
        clickTab("Pacientes")
        waitText("Ana Primera")
        waitText("Carlos Segundo")
        ui.onAllNodesWithText("Mostrar en Usuario")[0].performClick()
        waitText("Visible en Usuario")

        // 2. Cambia a Usuario: protege ruta Pacientes, muestra solo Ana Primera y navega 3 pestañas sin bloqueo:
        ui.runOnUiThread { activeProfile = PresentationProfile.USUARIO }
        ui.waitForIdle()
        waitText("Hola, Ana Primera")
        ui.onNodeWithText("Carlos Segundo", substring = true).assertDoesNotExist()
        clickTab("Mi pastillero")
        waitText("Tu pastillero aún no está vinculado")
        clickTab("Avisos")
        waitText("No tienes avisos pendientes")
        clickTab("Inicio")
        waitText("Hola, Ana Primera")
        ui.onNodeWithText("Mis medicamentos").performScrollTo().performClick()
        waitText("Consulta tus horarios, dosis y casillas del pastillero.")
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Losartán 50 mg"))
        ui.onNodeWithText("Losartán 50 mg").assertIsDisplayed()
        ui.onNodeWithText("Enalapril 10 mg").assertDoesNotExist()
        ui.onNodeWithText("Eliminar paciente").assertDoesNotExist()

        // Volver a Inicio antes de cambiar a Cuidador:
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
        waitText("Hola, Ana Primera")

        // 3. Cambia a Cuidador → elige "Carlos Segundo" (reemplaza a Ana) → verifica en Usuario:
        ui.runOnUiThread { activeProfile = PresentationProfile.CUIDADOR }
        ui.waitForIdle()
        clickTab("Pacientes")
        waitText("Carlos Segundo")
        // Solo Carlos Segundo tiene el botón "Mostrar en Usuario" (Ana ya muestra "Visible en Usuario"):
        ui.onNodeWithText("Mostrar en Usuario").performClick()
        ui.waitForIdle()
        ui.runOnUiThread { activeProfile = PresentationProfile.USUARIO }
        ui.waitForIdle()
        waitText("Hola, Carlos Segundo")
        ui.onNodeWithText("Ana Primera", substring = true).assertDoesNotExist()

        // 4. En Cuidador abre detalle de Carlos Segundo y usa "Eliminar paciente" (cancelar y luego confirmar):
        ui.runOnUiThread { activeProfile = PresentationProfile.CUIDADOR }
        ui.waitForIdle()
        clickTab("Pacientes")
        waitText("Carlos Segundo")
        ui.onNodeWithText("Carlos Segundo").performClick()
        waitText("Eliminar paciente")
        ui.onNodeWithText("Eliminar paciente").performScrollTo().performClick()
        waitText("¿Eliminar a Carlos Segundo?")
        ui.onNodeWithText("baja lógica", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Esta ficha dejará de mostrarse en el perfil Usuario", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Cancelar").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Carlos Segundo").assertIsDisplayed()

        // Ahora confirmar eliminación:
        ui.onNodeWithText("Eliminar paciente").performScrollTo().performClick()
        waitText("¿Eliminar a Carlos Segundo?")
        ui.onNodeWithText("Confirmar eliminación").performScrollTo().performClick()
        waitText("Ana Primera")
        ui.onNodeWithText("Carlos Segundo").assertDoesNotExist()

        // Al volver a Usuario tras eliminar la ficha elegida: muestra "Falta elegir tu ficha" sin seleccionar Ana automáticamente:
        ui.runOnUiThread { activeProfile = PresentationProfile.USUARIO }
        ui.waitForIdle()
        waitText("Falta elegir tu ficha")
        ui.onNodeWithText("Ana Primera", substring = true).assertDoesNotExist()
        runBlocking(Dispatchers.IO) {
            val active = (sessionA.patients.observeAll().first() as AppResult.Success).data
            assertEquals(listOf("pa-1"), active.map { it.id })
        }

        // 5. Cambio de UID a cuenta C (0 fichas):
        val sessionC = openSession(uidC)
        val readyC = AccountWorkspaceState.Ready(sessionC, AccountViewModelFactory(sessionC, clock, Fixtures.zone))
        ui.runOnUiThread {
            activeUser = auth.user(uidC)
            activeState = readyC
        }
        ui.waitForIdle()
        waitText("Aún no hay una ficha registrada")

        // 6. Cambio de UID a cuenta B (1 ficha elegida) y recreación de Activity conservando la selección durable:
        val sessionB = openSession(uidB)
        runBlocking(Dispatchers.IO) {
            sessionB.patients.create(Patient(id = "pb-1", nombre = "Rosa Independiente", edad = 80, contactoEmergencia = "Hijo 999333444"))
            sessionB.elderPatient.selectPatient("pb-1")
        }
        val readyB = AccountWorkspaceState.Ready(sessionB, AccountViewModelFactory(sessionB, clock, Fixtures.zone))
        ui.runOnUiThread {
            activeUser = auth.user(uidB)
            activeState = readyB
        }
        ui.waitForIdle()
        waitText("Hola, Rosa Independiente")
        ui.runOnUiThread { mounted = false }
        ui.waitForIdle()
        ui.runOnUiThread { mounted = true }
        ui.waitForIdle()
        waitText("Hola, Rosa Independiente")

        ui.runOnUiThread {
            readyA.viewModelStore.clear()
            readyB.viewModelStore.clear()
            readyC.viewModelStore.clear()
        }
    }

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test
    fun `navegacion Usuario permite secuencias repetidas Inicio Pastillero Avisos volver y recupera pila contaminada con fuente grande`() {
        var controller: androidx.navigation.NavHostController? = null
        ui.setContent {
            CompositionLocalProvider(
                LocalPresentationProfile provides PresentationProfile.USUARIO,
                LocalDensity provides Density(LocalDensity.current.density, fontScale = 2.0f),
            ) {
                DispensaludTheme {
                    val nav = rememberNavController()
                    controller = nav
                    val entry by nav.currentBackStackEntryAsState()
                    androidx.compose.material3.Scaffold(
                        bottomBar = {
                            if (isMainDestination(entry?.destination, PresentationProfile.USUARIO)) {
                                DispensaludBottomBar(
                                    entry?.destination,
                                    nav::navigateToMainTab,
                                    profile = PresentationProfile.USUARIO,
                                )
                            }
                        },
                    ) { padding ->
                        NavHost(
                            nav,
                            startDestination = HOME_ROUTE,
                            modifier = Modifier.padding(padding),
                        ) {
                            userMainDestinations.forEach { destination ->
                                composable(destination.route) {
                                    Text("VistaUsuario ${destination.route}")
                                }
                            }
                        }
                    }
                }
            }
        }
        ui.waitForIdle()

        val sequence = listOf(
            "Mi pastillero" to "device",
            "Avisos" to "alerts",
            "Inicio" to "home",
            "Avisos" to "alerts",
            "Mi pastillero" to "device",
            "Inicio" to "home",
            "Mi pastillero" to "device",
            "Avisos" to "alerts",
            "Mi pastillero" to "device",
        )
        sequence.forEach { (title, expectedRoute) ->
            ui.onNodeWithText(title).performClick()
            ui.waitForIdle()
            ui.onNodeWithText("VistaUsuario $expectedRoute").assertIsDisplayed()
            ui.onNodeWithText(title).assertIsSelected()
        }

        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
        ui.onNodeWithText("VistaUsuario home").assertIsDisplayed()
        ui.onNodeWithText("Inicio").assertIsSelected()

        ui.runOnUiThread {
            controller?.navigate("alerts")
            controller?.navigate("device")
        }
        ui.waitForIdle()
        ui.onNodeWithText("VistaUsuario device").assertIsDisplayed()

        ui.onNodeWithText("Avisos").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("VistaUsuario alerts").assertIsDisplayed()
        ui.onNodeWithText("Avisos").assertIsSelected()

        ui.onNodeWithText("Mi pastillero").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("VistaUsuario device").assertIsDisplayed()
        ui.onNodeWithText("Mi pastillero").assertIsSelected()

        ui.onNodeWithText("Inicio").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("VistaUsuario home").assertIsDisplayed()
        ui.onNodeWithText("Inicio").assertIsSelected()
    }

    @Test
    fun elderManualDoseDialogClosesOnSelectionChangeOrDeletion() {
        val fixedClock = Clock.fixed(Fixtures.at(12, 10), Fixtures.zone)
        val p1 = Fixtures.patient.copy(id = "p-1", nombre = "Ana Elegida")
        val p2 = Fixtures.patient.copy(id = "p-2", nombre = "Carlos Otro")
        val patientsRepo = FakePatients().apply { source.result.value = AppResult.Success(listOf(p1, p2)) }
        val elderRepo = FakeElderPatientRepository(initialPatientId = p1.id)
        val treatmentsRepo = FakeTreatments().apply {
            source.result.value = AppResult.Success(
                listOf(Fixtures.treatment.copy(id = "t-1", patientId = p1.id, medicamento = "Losartán 50 mg", compartimento = 1)),
            )
        }
        val dueDose = Fixtures.dose(12).copy(id = "dose-due-1", patientId = p1.id, treatmentId = "t-1")
        val dosesRepo = FakeDoses().apply { source.result.value = AppResult.Success(listOf(dueDose)) }
        val alertsRepo = FakeAlerts()
        val devicesRepo = FakeDevices()

        val dashboardVm = DashboardViewModel(patientsRepo, dosesRepo, devicesRepo, alertsRepo, treatmentsRepo, fixedClock, Fixtures.zone)
        val patientsVm = PatientsViewModel(patientsRepo, elderRepo)
        val treatmentsVm = TreatmentViewModel(treatmentsRepo)
        val doseActionsVm = DoseActionsViewModel(dosesRepo, fixedClock)

        var profile by mutableStateOf(PresentationProfile.USUARIO)
        ui.setContent {
            CompositionLocalProvider(LocalPresentationProfile provides profile) {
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
                    )
                }
            }
        }
        ui.waitForIdle()

        // 1. Diálogo simple en Usuario (sin campos de fecha/hora):
        ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Confirmar toma manual").assertIsDisplayed()
        ui.onAllNodesWithText("Losartán 50 mg").onFirst().assertIsDisplayed()
        ui.onNodeWithText("Horario programado:", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Fecha real (AAAA-MM-DD)").assertDoesNotExist()
        ui.onNodeWithText("Hora real (HH:mm, Lima)").assertDoesNotExist()

        // 2. Si el cuidador cambia la selección a p2 mientras el diálogo está abierto, el diálogo se cierra sin confirmar:
        ui.runOnIdle { elderRepo.state.value = ElderPatientSelectionState.Ready(p2.id) }
        ui.waitForIdle()
        ui.onNodeWithText("Confirmar toma manual").assertDoesNotExist()
        ui.onNodeWithText("Hola, Carlos Otro").assertIsDisplayed()
        assertNull(dosesRepo.lastUpdated)

        // 3. Vuelve a p1, abre diálogo y se elimina p1 -> el diálogo se cierra y pide elegir otra ficha:
        ui.runOnIdle { elderRepo.state.value = ElderPatientSelectionState.Ready(p1.id) }
        ui.waitForIdle()
        ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Confirmar toma manual").assertIsDisplayed()

        ui.runOnIdle {
            patientsRepo.source.result.value = AppResult.Success(listOf(p2))
            elderRepo.state.value = ElderPatientSelectionState.Ready(null)
        }
        ui.waitForIdle()
        ui.onNodeWithText("Confirmar toma manual").assertDoesNotExist()
        ui.onNodeWithText("Falta elegir tu ficha").assertIsDisplayed()
        assertNull(dosesRepo.lastUpdated)

        // 4. Al restaurar p1 y confirmar, guarda hora exacta del reloj y procedencia MANUAL:
        ui.runOnIdle {
            patientsRepo.source.result.value = AppResult.Success(listOf(p1, p2))
            elderRepo.state.value = ElderPatientSelectionState.Ready(p1.id)
        }
        ui.waitForIdle()
        ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Confirmar toma").performScrollTo().performClick()
        ui.waitForIdle()
        val saved = requireNotNull(dosesRepo.lastUpdated)
        assertEquals(fixedClock.instant(), saved.fechaHoraReal)
        assertEquals(DoseRecordSource.MANUAL, saved.recordSource)

        // 5. En Cuidador, el diálogo conserva los campos detallados de fecha y hora:
        val secondDue = Fixtures.dose(12).copy(id = "dose-due-2", patientId = p1.id, treatmentId = "t-1")
        ui.runOnIdle {
            dosesRepo.source.result.value = AppResult.Success(listOf(secondDue))
            profile = PresentationProfile.CUIDADOR
        }
        ui.waitForIdle()
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Ya tomé mi dosis"))
        ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Fecha real (AAAA-MM-DD)").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Hora real (HH:mm, Lima)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun deletePatientDialogGuardsDoubleClickRetryAndDemoMode() {
        val patient = Fixtures.patient.copy(id = "p-del-ui", nombre = "Elena Pruebas")
        val patientsRepo = FakePatients().apply {
            source.result.value = AppResult.Success(listOf(patient))
        }
        val elderRepo = FakeElderPatientRepository(initialPatientId = null)
        val treatmentsRepo = FakeTreatments().apply {
            source.result.value = AppResult.Success(emptyList())
        }
        val pendingDelete = CompletableDeferred<AppResult<Unit>>()
        var deleteAttempts = 0
        patientsRepo.onDelete = { id ->
            deleteAttempts++
            if (deleteAttempts == 1) {
                pendingDelete.await()
            } else {
                patientsRepo.deletedIds += id
                patientsRepo.source.result.value = AppResult.Success(emptyList())
                AppResult.Success(Unit)
            }
        }

        val patientsVm = PatientsViewModel(patientsRepo, elderRepo)
        val treatmentsVm = TreatmentViewModel(treatmentsRepo)
        var deletedCallbackCount = 0
        var isDemo by mutableStateOf(false)
        var activePatientId by mutableStateOf(patient.id)

        ui.setContent {
            CompositionLocalProvider(LocalPresentationProfile provides PresentationProfile.CUIDADOR) {
                DispensaludTheme {
                    TreatmentsScreen(
                        patientId = activePatientId,
                        vm = treatmentsVm,
                        patientsVM = patientsVm,
                        onAdd = {},
                        onEdit = {},
                        onEditPatient = {},
                        demoMode = isDemo,
                        onPatientDeleted = { deletedCallbackCount++ },
                    )
                }
            }
        }
        ui.waitForIdle()

        // En cuenta normal muestra "Mostrar en Usuario" y "Eliminar paciente":
        ui.onNodeWithText("Mostrar en Usuario").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Eliminar paciente").performScrollTo().assertIsDisplayed().performClick()
        ui.waitForIdle()

        // Mientras la primera petición está en curso: botón deshabilitado con "Eliminando…" (evita doble clic):
        ui.onNodeWithText("¿Eliminar a Elena Pruebas?").assertIsDisplayed()
        ui.onNodeWithText("Confirmar eliminación").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Eliminando…").assertIsDisplayed().assertIsNotEnabled()
        assertEquals(1, deleteAttempts)

        // Si falla el intento, muestra el mensaje localizado de error y botón "Reintentar eliminación":
        pendingDelete.complete(AppResult.Failure(AppError(ErrorCode.STORAGE, "Error temporal de almacenamiento")))
        ui.waitForIdle()
        ui.onNodeWithText(context.getString(com.dante.dispensalud.R.string.error_storage)).assertIsDisplayed()
        ui.onNodeWithText("Reintentar eliminación").performScrollTo().assertIsEnabled().performClick()
        ui.waitForIdle()

        assertEquals(2, deleteAttempts)
        assertEquals(1, deletedCallbackCount)
        assertEquals(listOf(patient.id), patientsRepo.deletedIds)

        // En modo demo: oculta "Mostrar en Usuario" pero mantiene "Eliminar paciente" funcional:
        val demoPatient = Fixtures.patient.copy(id = "demo-patient-1", nombre = "Paciente Demo")
        ui.runOnIdle {
            patientsRepo.onDelete = null
            patientsRepo.source.result.value = AppResult.Success(listOf(demoPatient))
            activePatientId = demoPatient.id
            isDemo = true
        }
        ui.waitForIdle()
        ui.onNodeWithText("Mostrar en Usuario").assertDoesNotExist()
        ui.onNodeWithText("Eliminar paciente").performScrollTo().assertIsDisplayed().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("¿Eliminar a Paciente Demo?").assertIsDisplayed()
        ui.onNodeWithText("Confirmar eliminación").performScrollTo().performClick()
        ui.waitForIdle()
        assertEquals(2, deletedCallbackCount)
        assertTrue(demoPatient.id in patientsRepo.deletedIds)
    }

    @Test
    fun patientWorkspaceSyncScopeNoStaleFrameOnSwitchOrDelete() {
        val fixedClock = Clock.fixed(Fixtures.at(12, 10), Fixtures.zone)
        val pA = Fixtures.patient.copy(id = "p-a", nombre = "Ana Retenida")
        val pB = Fixtures.patient.copy(id = "p-b", nombre = "Bruno Nuevo")
        val patientsRepo = FakePatients().apply { source.result.value = AppResult.Success(listOf(pA, pB)) }
        val elderRepo = FakeElderPatientRepository(initialPatientId = pA.id)
        val treatmentsRepo = FakeTreatments().apply {
            source.result.value = AppResult.Success(
                listOf(
                    Fixtures.treatment.copy(id = "t-a", patientId = pA.id, medicamento = "Losartán de Ana", compartimento = 1),
                    Fixtures.treatment.copy(id = "t-b", patientId = pB.id, medicamento = "Metformina de Bruno", compartimento = 2),
                ),
            )
        }
        val dosesRepo = FakeDoses().apply {
            source.result.value = AppResult.Success(
                listOf(
                    Fixtures.dose(12).copy(id = "d-a", patientId = pA.id, treatmentId = "t-a"),
                    Fixtures.dose(12).copy(id = "d-b", patientId = pB.id, treatmentId = "t-b"),
                ),
            )
        }
        val alertsRepo = FakeAlerts().apply {
            source.result.value = AppResult.Success(
                listOf(
                    AppAlert("al-a", pA.id, AlertType.STOCK_BAJO, "Aviso de Ana", Fixtures.at(11), leida = false),
                    AppAlert("al-b", pB.id, AlertType.STOCK_BAJO, "Aviso de Bruno", Fixtures.at(11), leida = false),
                ),
            )
        }
        val devicesRepo = FakeDevices()
        val deviceVm = DeviceViewModel(
            auth = LocalTestAuth().apply { verify("sync-scope-uid") },
            repository = DeviceGateway { path, _, _ ->
                if (path.isEmpty()) JSONObject("{\"devices\":[]}") else error("Ruta no esperada: $path")
            },
        )

        var createdDashboardVm: DashboardViewModel? = null
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
                PatientsViewModel::class.java -> PatientsViewModel(patientsRepo, elderRepo) as T
                DashboardViewModel::class.java -> DashboardViewModel(
                    patientsRepo,
                    dosesRepo,
                    devicesRepo,
                    alertsRepo,
                    treatmentsRepo,
                    fixedClock,
                    Fixtures.zone,
                ).also { createdDashboardVm = it } as T
                TreatmentViewModel::class.java -> TreatmentViewModel(treatmentsRepo) as T
                AlertsViewModel::class.java -> AlertsViewModel(alertsRepo) as T
                DoseActionsViewModel::class.java -> DoseActionsViewModel(dosesRepo, fixedClock) as T
                CareSummaryViewModel::class.java -> CareSummaryViewModel(
                    treatmentsRepo,
                    dosesRepo,
                    alertsRepo,
                    com.dante.dispensalud.domain.model.UnavailableCareSummaryRepository,
                    fixedClock,
                    Fixtures.zone,
                ) as T
                else -> error("ViewModel inesperado: ${modelClass.name}")
            }
        }

        val recordedScopes = mutableListOf<ElderPatientScope?>()
        ui.setContent {
            CompositionLocalProvider(LocalPresentationProfile provides PresentationProfile.USUARIO) {
                DispensaludTheme {
                    PatientWorkspace(
                        demoMode = false,
                        onExit = {},
                        factory = factory,
                        syncContent = {
                            val currentScope = LocalElderPatientScope.current
                            SideEffect { recordedScopes += currentScope }
                        },
                        deviceViewModel = deviceVm,
                    )
                }
            }
        }

        // 1. Estado inicial con A seleccionada y diálogo de toma abierto sobre A:
        waitText("Hola, Ana Retenida")
        ui.onNodeWithText("Losartán de Ana").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Confirmar toma manual").assertIsDisplayed()
        assertEquals(pA.id, (createdDashboardVm?.uiState?.value as? UiState.Success)?.data?.patient?.id)

        // 2. Cambio de selección A -> B: pausamos el reloj (sin waitForIdle) y comprobamos el PRIMER FRAME
        //    mientras DashboardViewModel todavía retenía datos de A:
        ui.mainClock.autoAdvance = false
        try {
            recordedScopes.clear()
            ui.runOnUiThread {
                elderRepo.state.value = ElderPatientSelectionState.Ready(pB.id)
            }
            ui.mainClock.advanceTimeByFrame()

            assertTrue("Debe recomponer el scope en el primer frame", recordedScopes.isNotEmpty())
            assertTrue(
                "Ningún frame posterior al cambio puede proveer Selected(A): $recordedScopes",
                recordedScopes.none { it == ElderPatientScope.Selected(pA) },
            )
            assertEquals(ElderPatientScope.Selected(pB), recordedScopes.last())
            ui.onNodeWithText("Hola, Ana Retenida").assertDoesNotExist()
            ui.onNodeWithText("Losartán de Ana").assertDoesNotExist()
            ui.onNodeWithText("Confirmar toma manual").assertDoesNotExist()
            ui.onNodeWithText("Hola, Bruno Nuevo").assertIsDisplayed()
            assertNull(dosesRepo.lastUpdated)
        } finally {
            ui.mainClock.autoAdvance = true
        }

        // 3. Dejar asentar B y abrir diálogo de toma manual sobre B:
        waitText("Metformina de Bruno")
        ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Confirmar toma manual").assertIsDisplayed()
        assertEquals(pB.id, (createdDashboardVm?.uiState?.value as? UiState.Success)?.data?.patient?.id)

        // 4. Baja lógica de B en patientsRepo ANTES de que clearStaleElderSelectionIfNeeded limpie elderRepo:
        //    En el PRIMER FRAME (sin waitForIdle), el scope pasa síncronamente a Unselected, cierra el diálogo y no pinta B ni A:
        ui.mainClock.autoAdvance = false
        try {
            recordedScopes.clear()
            ui.runOnUiThread {
                patientsRepo.source.result.value = AppResult.Success(listOf(pA))
            }
            ui.mainClock.advanceTimeByFrame()

            assertTrue("Debe recomponer el scope en el primer frame tras baja", recordedScopes.isNotEmpty())
            assertTrue(
                "Ningún frame tras eliminar B puede proveer Selected(B) ni Selected(A): $recordedScopes",
                recordedScopes.none { it is ElderPatientScope.Selected },
            )
            assertEquals(ElderPatientScope.Unselected, recordedScopes.last())
            ui.onNodeWithText("Hola, Bruno Nuevo").assertDoesNotExist()
            ui.onNodeWithText("Metformina de Bruno").assertDoesNotExist()
            ui.onNodeWithText("Ana Retenida", substring = true).assertDoesNotExist()
            ui.onNodeWithText("Confirmar toma manual").assertDoesNotExist()
            ui.onNodeWithText("Falta elegir tu ficha").assertIsDisplayed()
            assertNull(dosesRepo.lastUpdated)
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test
    fun standaloneScreensMaskRetainedAOnFirstFrame() {
        val fixedClock = Clock.fixed(Fixtures.at(12, 10), Fixtures.zone)
        val pA = Fixtures.patient.copy(id = "p-a", nombre = "Ana Aislada")
        val pB = Fixtures.patient.copy(id = "p-b", nombre = "Bruno Aislado")
        val patientsRepo = FakePatients().apply { source.result.value = AppResult.Success(listOf(pA, pB)) }
        val elderRepo = FakeElderPatientRepository(initialPatientId = pA.id)
        val treatmentsRepo = FakeTreatments().apply {
            source.result.value = AppResult.Success(
                listOf(
                    Fixtures.treatment.copy(id = "t-a", patientId = pA.id, medicamento = "Losartán de Ana", compartimento = 1),
                    Fixtures.treatment.copy(id = "t-b", patientId = pB.id, medicamento = "Metformina de Bruno", compartimento = 2),
                ),
            )
        }
        val dosesRepo = FakeDoses().apply {
            source.result.value = AppResult.Success(
                listOf(
                    Fixtures.dose(12).copy(id = "d-a", patientId = pA.id, treatmentId = "t-a"),
                    Fixtures.dose(12).copy(id = "d-b", patientId = pB.id, treatmentId = "t-b"),
                ),
            )
        }
        val alertsRepo = FakeAlerts().apply {
            source.result.value = AppResult.Success(
                listOf(
                    AppAlert("al-a", pA.id, AlertType.STOCK_BAJO, "Aviso exclusivo de Ana", Fixtures.at(11), leida = false),
                    AppAlert("al-b", pB.id, AlertType.STOCK_BAJO, "Aviso exclusivo de Bruno", Fixtures.at(11), leida = false),
                ),
            )
        }
        val devicesRepo = FakeDevices()
        val patientsVm = PatientsViewModel(patientsRepo, elderRepo)
        val dashboardVm = DashboardViewModel(patientsRepo, dosesRepo, devicesRepo, alertsRepo, treatmentsRepo, fixedClock, Fixtures.zone)
        val treatmentsVm = TreatmentViewModel(treatmentsRepo)
        val alertsVm = AlertsViewModel(alertsRepo)
        val doseActionsVm = DoseActionsViewModel(dosesRepo, fixedClock)

        var screen by mutableStateOf("dashboard")
        ui.setContent {
            CompositionLocalProvider(LocalPresentationProfile provides PresentationProfile.USUARIO) {
                DispensaludTheme {
                    if (screen == "dashboard") {
                        DashboardScreen(
                            vm = dashboardVm,
                            patientsVM = patientsVm,
                            treatmentsVM = treatmentsVm,
                            onPatients = {},
                            onTreatments = {},
                            onAlerts = {},
                            demoMode = false,
                            doseActions = doseActionsVm,
                        )
                    } else {
                        AlertsScreen(vm = alertsVm, patientsVM = patientsVm)
                    }
                }
            }
        }

        // 1. DashboardScreen aislada (sin LocalElderPatientScope): A visible y diálogo abierto; al cambiar a B en el primer frame no filtra A:
        ui.waitForIdle()
        ui.onNodeWithText("Hola, Ana Aislada").assertIsDisplayed()
        ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Confirmar toma manual").assertIsDisplayed()

        ui.mainClock.autoAdvance = false
        try {
            ui.runOnUiThread { elderRepo.state.value = ElderPatientSelectionState.Ready(pB.id) }
            ui.mainClock.advanceTimeByFrame()
            ui.onNodeWithText("Hola, Ana Aislada").assertDoesNotExist()
            ui.onNodeWithText("Losartán de Ana").assertDoesNotExist()
            ui.onNodeWithText("Confirmar toma manual").assertDoesNotExist()
            ui.onNodeWithText("Hola, Bruno Aislado").assertIsDisplayed()
        } finally {
            ui.mainClock.autoAdvance = true
        }

        // 2. AlertsScreen aislada: con Bruno visible, al eliminarlo de patientsRepo, en el primer frame desaparecen sus avisos y pide elegir ficha:
        ui.runOnIdle { screen = "alerts" }
        ui.waitForIdle()
        ui.onNodeWithText("Aviso exclusivo de Bruno").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Aviso exclusivo de Ana").assertDoesNotExist()

        ui.mainClock.autoAdvance = false
        try {
            ui.runOnUiThread { patientsRepo.source.result.value = AppResult.Success(listOf(pA)) }
            ui.mainClock.advanceTimeByFrame()
            ui.onNodeWithText("Aviso exclusivo de Bruno").assertDoesNotExist()
            ui.onNodeWithText("Aviso exclusivo de Ana").assertDoesNotExist()
            ui.onNodeWithText("Falta elegir tu ficha").assertIsDisplayed()
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }
}
