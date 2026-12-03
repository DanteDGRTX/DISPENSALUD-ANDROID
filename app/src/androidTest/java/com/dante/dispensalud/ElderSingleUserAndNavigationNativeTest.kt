package com.dante.dispensalud

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dante.dispensalud.data.account.AccountDataSession
import com.dante.dispensalud.data.auth.InMemoryElderPatientLocalStore
import com.dante.dispensalud.data.devices.DeviceGateway
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.remote.RemoteDataSource
import com.dante.dispensalud.data.repository.*
import com.dante.dispensalud.data.sync.SyncJournal
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.auth.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.ui.AccountWorkspace
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.*
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Prueba nativa aislada (Room en memoria, sin Firebase ni datos personales) en emulador Android real:
 * - Selección explícita en Cuidador ("Mostrar en Usuario" / "Visible en Usuario") con reemplazo A -> B
 * - Navegación repetida en las 3 pestañas de Usuario (Inicio ↔ Mi pastillero ↔ Avisos) + Atrás + restauración de estado
 * - Paleta coherente de los 4 módulos (Azul, Verde, Rojo, Amarillo)
 * - Diálogo simple "Ya tomé mi dosis" en Usuario (sin campos de fecha/hora) y cierre automático al eliminar la ficha
 * - Eliminación lógica de paciente con confirmación, conservación histórica, invalidación de selección y sin regenerar dosis
 * - Cambio de cuenta/UID con aislamiento completo
 */
@RunWith(AndroidJUnit4::class)
class ElderSingleUserAndNavigationNativeTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private class MutableTestClock(var current: Instant, private val zoneId: ZoneId) : Clock() {
        override fun instant(): Instant = current
        override fun getZone(): ZoneId = zoneId
        override fun withZone(zone: ZoneId): Clock = this
    }

    private class LocalFakeAuth(initial: AuthSession) : AuthRepository {
        override val session = MutableStateFlow(initial)
        override suspend fun signIn(email: String, password: String) = AuthResult.Success()
        override suspend fun register(name: String, email: String, password: String) = AuthResult.Success()
        override suspend fun resetPassword(email: String) = AuthResult.Success()
        override suspend fun resendVerification() = AuthResult.Success()
        override suspend fun refreshSession() = AuthResult.Success()
        override suspend fun signOut() = AuthResult.Success()
    }

    private fun openInMemorySession(
        uid: String,
        authState: MutableStateFlow<AuthSession>,
        clock: Clock,
        zone: ZoneId,
        elderStore: InMemoryElderPatientLocalStore,
    ): Pair<AccountDataSession, AppDatabase> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        val session = AccountDataSession(
            uid = uid,
            database = db,
            authSession = authState,
            patients = RoomPatientRepository(db),
            treatments = RoomTreatmentRepository(db),
            doses = RoomDoseRepository(db, zone, clock),
            devices = RoomDeviceRepository(db, RemoteDataSource { AppResult.Failure(AppError(ErrorCode.REMOTE, "Sin equipo")) }),
            alerts = RoomAlertRepository(db),
            clock = clock,
            zone = zone,
            dosePolicy = DoseGenerationPolicy(),
            careSummary = CareSummaryRepository { AppResult.Failure(AppError(ErrorCode.REMOTE, "Sin resumen")) },
            elderPatientStore = elderStore,
        )
        return session to db
    }

    @Test
    fun elderExplicitSelectionDeletionTabsDialogUidSwitchAndStateRestoration() {
        val zone = DataConventions.zone
        val now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
        val dueScheduled = now.minusSeconds(180).atZone(zone).truncatedTo(ChronoUnit.MINUTES)
        val clock = MutableTestClock(now.minusSeconds(360), zone)

        val uidA = "native-v13-uid-a"
        val uidB = "native-v13-uid-b"
        val uidC = "native-v13-uid-c"
        val userA = AuthUser(uidA, "Cuenta A", "a@example.test", true)
        val userB = AuthUser(uidB, "Cuenta B", "b@example.test", true)
        val userC = AuthUser(uidC, "Cuenta C", "c@example.test", true)
        val authRepo = LocalFakeAuth(AuthSession.Verified(userA))
        val elderStore = InMemoryElderPatientLocalStore()
        val deviceVm = DeviceViewModel(
            auth = authRepo,
            repository = DeviceGateway { path, _, _ ->
                if (path.isEmpty()) JSONObject("{\"devices\":[]}") else error("Ruta inesperada: $path")
            },
        )

        val sessions = mutableListOf<AccountDataSession>()
        val readyStates = mutableListOf<AccountWorkspaceState.Ready>()
        val restorationTester = StateRestorationTester(ui)

        fun waitText(text: String, substring: Boolean = false) {
            ui.waitUntil(20_000) {
                ui.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
            }
        }

        fun clickTab(title: String) {
            ui.onNode(hasText(title) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        }

        try {
            val (sessionA, dbA) = openInMemorySession(uidA, authRepo.session, clock, zone, elderStore)
            sessions += sessionA
            runBlocking(Dispatchers.IO) {
                sessionA.patients.create(Patient(id = "pa-1", nombre = "Ana Nativa", edad = 76, contactoEmergencia = "Hija 999111222"))
                sessionA.patients.create(Patient(id = "pa-2", nombre = "Carlos Segundo", edad = 79, contactoEmergencia = "Hijo 999222333"))
                sessionA.treatments.create(
                    Treatment(
                        id = "ta-1",
                        patientId = "pa-1",
                        medicamento = "Losartán Nativo",
                        dosis = "50 mg",
                        horarios = listOf(dueScheduled.toLocalTime()),
                        compartimento = 1,
                        fechaInicio = dueScheduled.toLocalDate(),
                    ),
                )
                sessionA.treatments.create(
                    Treatment(
                        id = "ta-2",
                        patientId = "pa-2",
                        medicamento = "Metformina Nativa",
                        dosis = "850 mg",
                        horarios = listOf(dueScheduled.toLocalTime()),
                        compartimento = 3,
                        fechaInicio = dueScheduled.toLocalDate(),
                    ),
                )
            }
            clock.current = now
            val readyA = AccountWorkspaceState.Ready(sessionA, AccountViewModelFactory(sessionA, clock, zone)).also { readyStates += it }

            var activeUser by mutableStateOf(userA)
            var activeState by mutableStateOf<AccountWorkspaceState>(readyA)
            var activeProfile by mutableStateOf(PresentationProfile.CUIDADOR)

            restorationTester.setContent {
                CompositionLocalProvider(LocalPresentationProfile provides activeProfile) {
                    DispensaludTheme {
                        AccountWorkspace(
                            user = activeUser,
                            state = activeState,
                            onRetry = {},
                            signingOut = false,
                            onSignOut = {},
                            accountContent = { Text("Cuenta nativa de prueba") },
                            deviceViewModel = deviceVm,
                        )
                    }
                }
            }

            // 1. En Cuidador → Pacientes: elige "Ana Nativa" mediante "Mostrar en Usuario":
            waitText("Pacientes")
            clickTab("Pacientes")
            waitText("Ana Nativa")
            waitText("Carlos Segundo")
            ui.onAllNodesWithText("Mostrar en Usuario")[0].performClick()
            waitText("Visible en Usuario")

            // 2. Cambia a Usuario: muestra Ana Nativa, color Azul en casilla 1, sin selector ni Opciones avanzadas:
            ui.runOnUiThread { activeProfile = PresentationProfile.USUARIO }
            waitText("Hola, Ana Nativa")
            ui.onNodeWithText("Casilla 1 de 4 · Azul").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Carlos Segundo", substring = true).assertDoesNotExist()
            ui.onNodeWithText("Opciones avanzadas").assertDoesNotExist()
            ui.onNodeWithText("Cambiar persona").assertDoesNotExist()

            // 3. Diálogo simple "Ya tomé mi dosis" en Usuario (sin fecha/hora editables) persiste MANUAL en Room:
            ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().performClick()
            waitText("Confirmar toma manual")
            ui.onNodeWithText("Horario programado:", substring = true).assertIsDisplayed()
            ui.onNodeWithText("Fecha real (AAAA-MM-DD)").assertDoesNotExist()
            ui.onNodeWithText("Hora real (HH:mm, Lima)").assertDoesNotExist()
            ui.onNodeWithText("Confirmar toma").performScrollTo().performClick()
            waitText("Toma tardía confirmada hoy", substring = true)
            runBlocking(Dispatchers.IO) {
                val doses = (sessionA.doses.observeAll().first() as AppResult.Success).data
                assertEquals(1, doses.count { it.patientId == "pa-1" && it.recordSource == DoseRecordSource.MANUAL && it.fechaHoraReal != null })
            }

            // 4. Navegación repetida por las 3 pestañas de Usuario + paleta de 4 colores + restauración de estado + Atrás:
            clickTab("Mi pastillero")
            waitText("Tu pastillero aún no está vinculado")
            for (colorLabel in listOf("Color Azul", "Color Verde", "Color Rojo", "Color Amarillo")) {
                ui.onAllNodesWithText(colorLabel).onFirst().performScrollTo().assertIsDisplayed()
            }
            clickTab("Avisos")
            waitText("No tienes avisos pendientes")
            clickTab("Inicio")
            waitText("Hola, Ana Nativa")
            clickTab("Avisos")
            waitText("No tienes avisos pendientes")
            clickTab("Mi pastillero")
            waitText("Tu pastillero aún no está vinculado")

            restorationTester.emulateSavedInstanceStateRestore()
            waitText("Tu pastillero aún no está vinculado")
            clickTab("Avisos")
            waitText("No tienes avisos pendientes")
            clickTab("Mi pastillero")
            waitText("Tu pastillero aún no está vinculado")
            ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.waitForIdle()
            waitText("Hola, Ana Nativa")

            // 5. Mis medicamentos en solo lectura:
            ui.onNodeWithText("Mis medicamentos").performScrollTo().performClick()
            waitText("Consulta tus horarios, dosis y casillas del pastillero.")
            ui.onNodeWithText("Editar paciente").assertDoesNotExist()
            ui.onNodeWithText("Eliminar paciente").assertDoesNotExist()
            ui.onNodeWithText("Agregar tratamiento").assertDoesNotExist()

            // Volver desde Mis medicamentos a Inicio antes de cambiar a Cuidador:
            ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.waitForIdle()
            waitText("Hola, Ana Nativa")

            // 6. En Cuidador: reemplaza selección a "Carlos Segundo" y prueba eliminación lógica de "Ana Nativa" (cancelar y confirmar):
            ui.runOnUiThread { activeProfile = PresentationProfile.CUIDADOR }
            waitText("Pacientes")
            clickTab("Pacientes")
            waitText("Ana Nativa")
            ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Mostrar en Usuario"))
            ui.onNodeWithText("Mostrar en Usuario").performClick()
            ui.waitUntil(15_000) {
                sessionA.elderPatient.observeSelection().value ==
                    com.dante.dispensalud.domain.repository.ElderPatientSelectionState.Ready("pa-2")
            }

            // Abrir detalle de Ana Nativa y eliminar lógicamente:
            ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Ana Nativa"))
            ui.onNodeWithText("Ana Nativa").performClick()
            waitText("Eliminar paciente")
            ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Eliminar paciente"))
            ui.onNodeWithText("Eliminar paciente").performClick()
            waitText("¿Eliminar a Ana Nativa?")
            ui.onNodeWithText("Cancelar").performScrollTo().performClick()
            ui.waitForIdle()
            ui.onNodeWithText("Ana Nativa").assertIsDisplayed()

            ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Eliminar paciente"))
            ui.onNodeWithText("Eliminar paciente").performClick()
            waitText("¿Eliminar a Ana Nativa?")
            ui.onNodeWithText("Confirmar eliminación").performScrollTo().performClick()
            waitText("Carlos Segundo")
            ui.onNodeWithText("Ana Nativa").assertDoesNotExist()
            runBlocking(Dispatchers.IO) {
                assertNotNull("Fila histórica de Ana Nativa debe conservarse en Room", dbA.patientDao().find("pa-1"))
                assertEquals(listOf("pa-2"), (sessionA.patients.observeAll().first() as AppResult.Success).data.map { it.id })
            }

            // 7. En Usuario sobre "Carlos Segundo": abrir "Ya tomé mi dosis" y eliminar a Carlos lógicamente -> diálogo se cierra sin confirmar:
            ui.runOnUiThread { activeProfile = PresentationProfile.USUARIO }
            waitText("Hola, Carlos Segundo")
            ui.onNodeWithText("Casilla 3 de 4 · Rojo").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Ya tomé mi dosis").performScrollTo().performClick()
            waitText("Confirmar toma manual")

            runBlocking(Dispatchers.IO) {
                assertTrue(sessionA.patients.delete("pa-2") is AppResult.Success)
                val countBefore = dbA.doseDao().snapshot().size
                dbA.withTransaction { SyncJournal(dbA, uidA, clock = clock, policy = DoseGenerationPolicy()).reconcileDoses() }
                assertEquals("No debe generar nuevas dosis tras baja lógica", countBefore, dbA.doseDao().snapshot().size)
            }
            waitText("Aún no hay una ficha registrada")
            ui.onNodeWithText("Confirmar toma manual").assertDoesNotExist()
            runBlocking(Dispatchers.IO) {
                val carlosDoses = dbA.doseDao().snapshot().filter { it.patientId == "pa-2" }
                assertTrue("La dosis de Carlos no debió confirmarse tras eliminar la ficha", carlosDoses.all { it.recordSource == null })
            }

            // 8. Cambio de UID a cuenta B (0 fichas):
            authRepo.session.value = AuthSession.Verified(userB)
            val (sessionB, _) = openInMemorySession(uidB, authRepo.session, clock, zone, elderStore)
            sessions += sessionB
            val readyB = AccountWorkspaceState.Ready(sessionB, AccountViewModelFactory(sessionB, clock, zone)).also { readyStates += it }
            ui.runOnUiThread {
                activeUser = userB
                activeState = readyB
            }
            waitText("Aún no hay una ficha registrada")

            // 9. Cambio de UID a cuenta C (ficha elegida explícitamente):
            clock.current = now.minusSeconds(360)
            authRepo.session.value = AuthSession.Verified(userC)
            val (sessionC, _) = openInMemorySession(uidC, authRepo.session, clock, zone, elderStore)
            sessions += sessionC
            runBlocking(Dispatchers.IO) {
                sessionC.patients.create(Patient(id = "pc-1", nombre = "Rosa Nativa", edad = 81, contactoEmergencia = "Hijo 999444555"))
                sessionC.treatments.create(
                    Treatment(
                        id = "tc-1",
                        patientId = "pc-1",
                        medicamento = "Enalapril Nativo",
                        dosis = "10 mg",
                        horarios = listOf(dueScheduled.toLocalTime()),
                        compartimento = 2,
                        fechaInicio = dueScheduled.toLocalDate(),
                    ),
                )
                sessionC.elderPatient.selectPatient("pc-1")
            }
            clock.current = now
            val readyC = AccountWorkspaceState.Ready(sessionC, AccountViewModelFactory(sessionC, clock, zone)).also { readyStates += it }
            ui.runOnUiThread {
                activeUser = userC
                activeState = readyC
            }
            waitText("Hola, Rosa Nativa")
            ui.onNodeWithText("Casilla 2 de 4 · Verde").performScrollTo().assertIsDisplayed()
        } finally {
            ui.runOnUiThread { readyStates.forEach { it.viewModelStore.clear() } }
            runBlocking { sessions.forEach { it.close() } }
        }
    }
}
