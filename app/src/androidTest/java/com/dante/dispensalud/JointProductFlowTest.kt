package com.dante.dispensalud

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dante.dispensalud.data.account.*
import com.dante.dispensalud.data.auth.*
import com.dante.dispensalud.data.ai.*
import com.dante.dispensalud.data.devices.*
import com.dante.dispensalud.data.sync.*
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.auth.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.repository.UnavailablePrescriptionAssistantRepository
import com.dante.dispensalud.domain.sync.*
import com.dante.dispensalud.ui.AccountWorkspace
import com.dante.dispensalud.ui.components.AccountSyncPanel
import com.dante.dispensalud.ui.screens.*
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.*
import com.google.firebase.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.io.File
import java.io.IOException
import java.time.*
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

/** Web-created records, real Auth SDK, account Room + production sync, actual UI actions.
 * Run only through the explicit joint runner. Faults are controlled connection failures,
 * never simulated AI answers, and the ESP32 peer is an API test client only. */
class JointProductFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun waitText(text: String, timeout: Long = 45000) = ui.waitUntil(timeout) {
        ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
    private fun click(text: String) {
        reveal(text); ui.onNodeWithText(text).performClick()
    }
    private fun reveal(text: String) {
        ui.waitUntil(30000) {
            try {
                if (ui.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty())
                    ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
                ui.onNodeWithText(text).performScrollTo();true
            } catch (_: AssertionError) { false }
        }
    }
    private fun screenshot(name: String) {
        File(context.cacheDir,"joint-$name.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
        }
    }
    private fun fill(text: String, value: String) = ui.onNodeWithText(text).performScrollTo().performTextReplacement(value)

    @Test fun sharedWebAndroidProduct() {
        val production = InstrumentationRegistry.getArguments().getString("jointProductionServices") == "true"
        Assume.assumeTrue(production || InstrumentationRegistry.getArguments().getString("jointLocalServices") == "true")
        runBlocking {
            val fixture = JSONObject(File(context.cacheDir,"joint-fixture.json").readText())
            val phase = InstrumentationRegistry.getArguments().getString("jointPhase") ?: "sync"
            val options = if (production) FirebaseApp.getInstance().options else FirebaseOptions.Builder()
                .setProjectId("demo-dispensalud-web").setApiKey("demo-key")
                .setApplicationId("1:123456789:android:abcdef123456").build()
            if (production) {
                assertEquals("dispensalud-130f5",options.projectId)
                assertTrue(fixture.getString("uidA").startsWith("at-"))
                assertTrue(fixture.getString("uidB").startsWith("at-"))
            }
            val app = FirebaseApp.initializeApp(context,options,"joint-"+UUID.randomUUID())
            val firebaseAuth = FirebaseAuth.getInstance(app).apply { if (!production) useEmulator("127.0.0.1",9098) }
            val firestore = FirebaseFirestore.getInstance(app).apply { if (!production) useEmulator("127.0.0.1",8089) }
            val apiBase = if (production) "https://www.dispensalud.site" else "http://127.0.0.1:8005"
            val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
            val auth = FirebaseAuthRepository(FirebaseAuthClient(firebaseAuth),scope)
            val profiles = LocalProfilePreferences(context)
            val lifecycle = ForegroundSyncLifecycle()
            val clock = Clock.systemUTC()
            val networkDown = AtomicBoolean(false)
            val aiDown = AtomicBoolean(phase == "sync" || phase == "rubric")
            val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).addInterceptor { chain ->
                if (networkDown.get() || (aiDown.get() && chain.request().url.encodedPath.endsWith("/care-summary/")))
                    throw IOException("Controlled joint verification connection failure")
                chain.proceed(chain.request())
            }.build()
            val remote = RemoteCareSummaryRepository(auth,FirebasePrescriptionTokenProvider(firebaseAuth),
                CareSummaryHttp(apiBase,http,!production))
            val snapshots = CopyOnWriteArrayList<CareSnapshot>()
            val answers = CopyOnWriteArrayList<CareSummary>()
            val assistant = CareSummaryRepository { snapshot ->
                snapshots += snapshot
                remote.summarize(snapshot).also { result ->
                    if (result is AppResult.Success) result.data?.let { answers += it }
                }
            }
            val sync = if (production) AccountSyncFactory(firebaseAuth,firestore,profiles,lifecycle,clock,http)
                else AccountSyncFactory.forLocalEmulator(firebaseAuth,firestore,profiles,lifecycle,clock,http,
                    "http://127.0.0.1:8089/".toHttpUrl())
            for (endpoint in listOf("https://127.0.0.1:8089/","http://example.com:8089/","http://127.0.0.1:8089/foreign"))
                assertThrows(IllegalArgumentException::class.java) {
                    AccountSyncFactory.forLocalEmulator(firebaseAuth,firestore,profiles,lifecycle,clock,http,endpoint.toHttpUrl())
                }
            val sessions = AccountDataSessionFactory(context,auth,DataConventions.zone,sync,clock,null,
                UnavailablePrescriptionAssistantRepository,assistant)
            val store = ViewModelStore()
            lateinit var authVM: AuthViewModel
            lateinit var workspace: AccountWorkspaceViewModel
            lateinit var device: DeviceViewModel
            val photos = com.dante.dispensalud.data.photos.PrivatePhotoRepository(context,auth,firebaseAuth,http,scope,
                com.dante.dispensalud.data.photos.PhotoHttp(apiBase,http,!production))
            val photoModel = withContext(Dispatchers.Main) { PrivatePhotoViewModel(photos).also { store.put("photos",it) } }
            val photoFactory=object:androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST") override fun <T:androidx.lifecycle.ViewModel> create(modelClass:Class<T>)=photoModel as T
            }
            val localPhoto=File(context.cacheDir,"production-photo-fiction.png")
            if(phase=="photos")localPhoto.outputStream().use { stream ->
                android.graphics.Bitmap.createBitmap(80,80,android.graphics.Bitmap.Config.ARGB_8888)
                    .apply { eraseColor(android.graphics.Color.rgb(30,120,180)) }
                    .compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream)
            }
            withContext(Dispatchers.Main) {
                lifecycle.onActivityStarted(ui.activity)
                authVM = AuthViewModel(auth,profiles);store.put("auth",authVM)
                workspace = AccountWorkspaceViewModel(auth,sessions,clock,DataConventions.zone);store.put("workspace",workspace)
                device = DeviceViewModel(auth,DeviceRepository(auth,FirebasePrescriptionTokenProvider(firebaseAuth),
                    DeviceHttp(apiBase,http,!production)));store.put("device",device)
            }
            val result = JSONObject().put("phase",phase).put("firebaseEmulators",!production).put("apiBase",apiBase).put("physicalHardware",false)
            var currentStep = "init"
            var rubricUiProfile by mutableStateOf(PresentationProfile.CUIDADOR)
            var showRubricDeviceScreen by mutableStateOf(false)
            fun markStep(name: String) {
                currentStep = name
                result.put("lastStep", name)
                File(context.cacheDir, "joint-step.txt").writeText("STEP=$name\nSYNC=${workspace.syncState.value}\n")
            }
            try {
                ui.setContent { DispensaludTheme {
                    val session by authVM.session.collectAsStateWithLifecycle()
                    val operation by authVM.operation.collectAsStateWithLifecycle()
                    val state by workspace.state.collectAsStateWithLifecycle()
                    val current = session
                    if (current is AuthSession.Verified) {
                        val activeProfile = if (phase == "rubric") rubricUiProfile else PresentationProfile.CUIDADOR
                        if (phase == "photos") CompositionLocalProvider(
                            com.dante.dispensalud.ui.components.LocalPrivatePhotoModelFactory provides photoFactory
                        ) { com.dante.dispensalud.ui.components.PrivatePhotoControls("patient:${fixture.getString("patientId")}",
                            "Paciente ficticio",android.net.Uri.fromFile(localPhoto).toString(),allowPick=false) }
                        else if (phase == "device" || showRubricDeviceScreen) DeviceScreen(device, presentationProfile = activeProfile)
                        else CompositionLocalProvider(LocalPresentationProfile provides activeProfile) {
                            AccountWorkspace(current.user,state,workspace::retry,operation.loading,authVM::signOut,
                                accountContent={},syncContent={ AccountSyncPanel(workspace) })
                        }
                    } else AuthScreen(session,operation,authVM::signIn,authVM::register,authVM::resetPassword,
                        authVM::resendVerification,authVM::refreshSession,authVM::signOut,authVM::clearMessage,{},
                        selectedProfile=PresentationProfile.USUARIO,
                        onProfileSelected=authVM::selectProfile)
                } }
                markStep("auth_screen_ready")
                waitText("Ingresar")
                click("Usuario")
                fill("Correo electrónico",fixture.getString("emailA"));fill("Contraseña","invalid-password")
                click("Ingresar")
                ui.waitUntil(20000) { authVM.operation.value.error != null }
                waitText(requireNotNull(authVM.operation.value.error));assertTrue(auth.session.value is AuthSession.SignedOut)
                fill("Contraseña",fixture.getString("password"));click("Ingresar")
                ui.waitUntil(30000) { auth.session.value is AuthSession.Verified && workspace.state.value is AccountWorkspaceState.Ready }
                assertEquals(fixture.getString("uidA"),(auth.session.value as AuthSession.Verified).user.uid)
                result.put("actualAuthUi",true).put("invalidPasswordVisible",true)
                if (phase == "photos") {
                    ui.waitUntil(30000) { !photoModel.state.value.busy && photoModel.state.value.metadata.photoId!=null }
                    assertEquals(fixture.getString("photoId"),photoModel.state.value.metadata.photoId)
                    assertNotNull(photos.load("patient:${fixture.getString("patientId")}",true).bytes)
                    ui.onNodeWithText("Subir foto local / reintentar").performClick()
                    ui.waitUntil(30000) { !photoModel.state.value.busy && photoModel.state.value.confirmedMutation!=null }
                    ui.onNodeWithText("Foto compartida y confirmada.").assertExists()
                    val changed=requireNotNull(photoModel.state.value.metadata.photoId)
                    assertNotEquals(fixture.getString("photoId"),changed)
                    assertTrue(localPhoto.exists())
                    result.put("webPhotoReadByAndroid",true).put("nativeUiUploadConfirmed",true)
                        .put("photoId",changed).put("localFileRetained",true)
                } else if (phase == "device") {
                    ui.waitUntil(20000) { !device.state.value.busy && device.state.value.devices.length() == 1 }
                    click("FICTICIO · Prueba API conjunta")
                    ui.waitUntil(20000) { device.state.value.detail != null && !device.state.value.busy }
                    val detail = requireNotNull(device.state.value.detail)
                    assertEquals(fixture.getString("deviceId"),detail.getString("id"))
                    assertEquals(4,detail.getJSONArray("slots").length())
                    assertEquals(4,detail.getJSONArray("slots").getJSONObject(0).getInt("stock"))
                    assertEquals(4,detail.getJSONArray("events").length())
                    ui.onNodeWithText("Actividad reciente del equipo").performScrollTo().assertIsDisplayed()
                    screenshot("device")
                    result.put("apiActivityVisible",true).put("events",4).put("stock",4)
                    networkDown.set(true);withContext(Dispatchers.Main) { device.refresh() }
                    ui.waitUntil(20000) { !device.state.value.busy && device.state.value.message.isNotEmpty() }
                    waitText(device.state.value.message)
                    networkDown.set(false);withContext(Dispatchers.Main) { device.refresh() }
                    ui.waitUntil(20000) { !device.state.value.busy && device.state.value.message.isEmpty() }
                    result.put("deviceConnectionErrorVisibleAndRecovered",true)
                } else if (phase == "rubric") {
                    markStep("rubric_after_login")
                    assertTrue(fixture.getString("emailA").endsWith("@example.test"))
                    assertTrue(fixture.getString("emailB").endsWith("@example.test"))
                    val ready = workspace.state.value as AccountWorkspaceState.Ready
                    markStep("rubric_wait_initial_sync")
                    withTimeout(45000) {
                        while (workspace.syncState.value.status != SyncStatus.SYNCED || workspace.syncState.value.pendingCount != 0) {
                            if (workspace.syncState.value.status == SyncStatus.ERROR) {
                                error("Initial sync failed with state=${workspace.syncState.value}")
                            }
                            delay(300)
                        }
                    }
                    markStep("rubric_initial_sync_completed")
                    suspend fun observePatients() = (ready.session.patients.observeAll().first { it is AppResult.Success } as AppResult.Success).data
                    val currentPatients = observePatients()
                    val todayLima = LocalDate.now(DataConventions.zone)
                    val patient = if (currentPatients.isNotEmpty()) {
                        currentPatients.first().also {
                            assertTrue("Cuenta de prueba debe contener solo paciente ficticio", it.nombre.contains("FICTICIO", ignoreCase = true))
                        }
                    } else {
                        markStep("rubric_create_fictitious_patient")
                        val created = Patient(
                            id = "rubric-patient-${fixture.getString("uidA").takeLast(8)}",
                            nombre = "FICTICIO · Rúbrica Móviles",
                            edad = 68,
                            notas = "Registro ficticio aislado para verificación de rúbrica",
                            contactoEmergencia = "Contacto ficticio 000000000",
                        )
                        assertTrue(withContext(Dispatchers.IO) { ready.session.patients.create(created) } is AppResult.Success)
                        withTimeout(30000) { while (observePatients().none { it.id == created.id }) delay(200) }
                        created
                    }
                    markStep("rubric_check_treatments")
                    suspend fun observeTreatments() = (ready.session.treatments.observeAll(patient.id).first { it is AppResult.Success } as AppResult.Success).data
                    val existingTreatments = observeTreatments()
                    val targetSchedule = listOf(LocalTime.of(0, 1), LocalTime.of(23, 58))
                    val treatment = if (existingTreatments.isNotEmpty()) {
                        val base = existingTreatments.first()
                        val updated = base.copy(
                            horarios = targetSchedule,
                            fechaInicio = if (base.fechaInicio.isAfter(todayLima)) todayLima else base.fechaInicio,
                            fechaFin = null,
                            activo = true,
                        )
                        if (updated != base) {
                            assertTrue(withContext(Dispatchers.IO) { ready.session.treatments.update(updated) } is AppResult.Success)
                        }
                        updated
                    } else {
                        val createdT = Treatment(
                            id = "rubric-treatment-${fixture.getString("uidA").takeLast(8)}",
                            patientId = patient.id,
                            medicamento = "FICTICIO · Control Rúbrica 10 mg",
                            dosis = "1 tableta ficticia",
                            horarios = targetSchedule,
                            compartimento = 1,
                            fechaInicio = todayLima,
                            activo = true,
                        )
                        assertTrue(withContext(Dispatchers.IO) { ready.session.treatments.create(createdT) } is AppResult.Success)
                        createdT
                    }
                    markStep("rubric_wait_treatment_sync")
                    withTimeout(45000) {
                        while (workspace.syncState.value.pendingCount != 0 || workspace.syncState.value.status != SyncStatus.SYNCED) {
                            if (workspace.syncState.value.status == SyncStatus.ERROR) {
                                error("Treatment sync failed with state=${workspace.syncState.value}")
                            }
                            delay(300)
                        }
                    }
                    // Ensure at least one due dose exists today in Room for live Gemini summary
                    markStep("rubric_check_doses")
                    suspend fun observeDoses() = (ready.session.doses.observeAll().first { it is AppResult.Success } as AppResult.Success).data
                    val allDosesAfterSync = ready.session.doses.observeAll(HistoryFilter()).first { it is AppResult.Success } as AppResult.Success
                    val rawDosesCount = allDosesAfterSync.data.size
                    result.put("syncedPatientsCount", currentPatients.size)
                        .put("syncedDosesVisibleCount", rawDosesCount)
                        .put("historicalCollisionId1Present", allDosesAfterSync.data.any { it.id == "76403db3-823e-4ce8-b142-7cbd68463f81" })
                        .put("historicalCollisionId2Present", allDosesAfterSync.data.any { it.id == "b42a9b4e-63e7-4cd8-8e9e-c6cb35c1841f" })
                    val nowInstant = clock.instant()
                    val scheduledDue = todayLima.atTime(0, 1).atZone(DataConventions.zone).toInstant()
                    val patientDosesToday = observeDoses().filter {
                        it.patientId == patient.id && it.fechaHoraProgramada.atZone(DataConventions.zone).toLocalDate() == todayLima
                    }
                    if (patientDosesToday.none { !it.fechaHoraProgramada.isAfter(nowInstant) }) {
                        val dueDose = DoseEvent(
                            id = "rubric-dose-$todayLima-${patient.id.takeLast(6)}",
                            treatmentId = treatment.id,
                            patientId = patient.id,
                            fechaHoraProgramada = scheduledDue,
                            estado = DoseStatus.PENDING,
                        )
                        val createRes = withContext(Dispatchers.IO) { ready.session.doses.create(dueDose) }
                        assertTrue("Fallo al crear dueDose: $createRes", createRes is AppResult.Success)
                        markStep("rubric_wait_dose_sync")
                        withTimeout(45000) {
                            while (workspace.syncState.value.pendingCount != 0 || workspace.syncState.value.status != SyncStatus.SYNCED) {
                                if (workspace.syncState.value.status == SyncStatus.ERROR) {
                                    error("Dose sync failed with state=${workspace.syncState.value}")
                                }
                                delay(300)
                            }
                        }
                    }
                    markStep("rubric_wait_patient_visible_on_dashboard")
                    waitText(patient.nombre)
                    screenshot("rubric-01-cuidador-synced")
                    result.put("firestoreToRoomSynced", true)
                        .put("patientId", patient.id)
                        .put("treatmentId", treatment.id)
                        .put("limaZone", DataConventions.zone.id)

                    // Controlled sync error and recovery
                    markStep("rubric_controlled_sync_error")
                    networkDown.set(true)
                    withContext(Dispatchers.Main) { workspace.syncNow() }
                    ui.waitUntil(20000) { workspace.syncState.value.status == SyncStatus.ERROR }
                    ui.onNodeWithText("Error de sincronización", substring = true).assertExists()
                    assertTrue(observePatients().isNotEmpty())
                    screenshot("rubric-02-sync-error")
                    markStep("rubric_controlled_sync_recovery")
                    networkDown.set(false)
                    withContext(Dispatchers.Main) { workspace.syncNow() }
                    ui.waitUntil(25000) { workspace.syncState.value.status == SyncStatus.SYNCED }
                    result.put("syncConnectionErrorAndRecovery", true)

                    // Controlled Gemini AI connection failure and visible error on DashboardScreen
                    markStep("rubric_controlled_ai_error")
                    click("Generar resumen con IA")
                    waitText("Reintentar resumen")
                    screenshot("rubric-03-ai-error")
                    result.put("aiConnectionErrorVisible", true)

                    // Live Gemini inference recovery with real Room counts
                    markStep("rubric_live_gemini_inference")
                    aiDown.set(false)
                    click("Reintentar resumen")
                    ui.waitUntil(120000) { answers.isNotEmpty() }
                    val summary = answers.last()
                    assertTrue("El proveedor debe ser Gemini real: ${summary.provider}", summary.provider.startsWith("gemini-"))
                    reveal(summary.text)
                    ui.onNodeWithText(summary.text).assertIsDisplayed()
                    screenshot("rubric-04-gemini-live-summary")
                    val snapshot = snapshots.last()
                    assertEquals(patient.id, snapshot.patientId)
                    assertTrue(snapshot.activeTreatments >= 1)
                    assertTrue(snapshot.due >= 1)
                    result.put("realProvider", summary.provider)
                        .put("summaryFingerprint", summary.fingerprint)
                        .put("summaryLength", summary.text.length)
                        .put("dueFromSyncedRoom", snapshot.due)
                        .put("takenFromSyncedRoom", snapshot.taken)
                        .put("pendingFromSyncedRoom", snapshot.pending)

                    // Verify Elder Usuario 3-tab navigation and always-visible CircularPillboxVisualController in Mi pastillero
                    markStep("rubric_elder_profile_navigation")
                    ui.runOnIdle { rubricUiProfile = PresentationProfile.USUARIO }
                    ui.waitForIdle()
                    waitText("Mi pastillero")
                    ui.onNodeWithText("Inicio").assertIsDisplayed()
                    ui.onNodeWithText("Mi pastillero").assertIsDisplayed()
                    ui.onNodeWithText("Avisos").assertIsDisplayed()
                    ui.runOnIdle { showRubricDeviceScreen = true }
                    ui.waitForIdle()
                    waitText("Controlador visual del pastillero (4 módulos)")
                    ui.onNodeWithText("Controlador visual del pastillero (4 módulos)").performScrollTo().assertIsDisplayed()
                    screenshot("rubric-05-usuario-mi-pastillero")
                    ui.runOnIdle {
                        showRubricDeviceScreen = false
                        rubricUiProfile = PresentationProfile.CUIDADOR
                    }
                    ui.waitForIdle()
                    result.put("elderProfileThreeTabsAndControllerVerified", true)

                    // Sign out, verify old session write denial, and verify second account isolation
                    markStep("rubric_sign_out_and_account_b_isolation")
                    ui.onNodeWithContentDescription("Cerrar sesión").performClick()
                    waitText("Ingresar")
                    assertFalse(ready.session.isActive)
                    assertTrue(ready.session.patients.update(patient) is AppResult.Failure)
                    ui.runOnIdle { rubricUiProfile = PresentationProfile.CUIDADOR }
                    click("Usuario")
                    fill("Correo electrónico", fixture.getString("emailB"))
                    fill("Contraseña", fixture.optString("passwordB", fixture.getString("password")))
                    click("Ingresar")
                    ui.waitUntil(30000) {
                        (auth.session.value as? AuthSession.Verified)?.user?.uid == fixture.getString("uidB") &&
                            (workspace.state.value as? AccountWorkspaceState.Ready)?.session?.uid == fixture.getString("uidB")
                    }
                    val other = (workspace.state.value as AccountWorkspaceState.Ready).session
                    ui.waitUntil(30000) { workspace.syncState.value.status == SyncStatus.SYNCED }
                    val otherPatients = (other.patients.observeAll().first { it is AppResult.Success } as AppResult.Success).data
                    assertTrue(otherPatients.none { it.id == patient.id })
                    assertTrue(ui.onAllNodesWithText(patient.nombre).fetchSemanticsNodes().isEmpty())
                    screenshot("rubric-06-account-b-isolated")
                    result.put("secondAccountIsolated", true)
                        .put("oldSessionWriteDenied", true)
                    markStep("rubric_completed")
                } else {
                    val ready = workspace.state.value as AccountWorkspaceState.Ready
                    suspend fun patients() = ready.session.patients.observeAll().first { it is AppResult.Success }
                    withTimeout(45000) {
                        while ((patients() as AppResult.Success).data.none { it.id == fixture.getString("patientId") }) delay(300)
                    }
                    val patient = (patients() as AppResult.Success).data.single()
                    assertEquals(fixture.getString("patientName"),patient.nombre)
                    val treatments = ready.session.treatments.observeAll(patient.id).first { it is AppResult.Success && it.data.isNotEmpty() }
                    val treatment = (treatments as AppResult.Success).data.single()
                    assertEquals(fixture.getString("treatmentId"),treatment.id)
                    assertEquals(listOf(LocalTime.MIDNIGHT,LocalTime.of(23,59)),treatment.horarios)
                    assertEquals(LocalDate.parse(fixture.getString("date")),treatment.fechaInicio)
                    assertEquals("America/Lima",DataConventions.zone.id)
                    ui.onNodeWithText("Pacientes",useUnmergedTree=true).performClick()
                    waitText(patient.nombre);ui.onNode(hasText(patient.nombre) and !hasSetTextAction()).performScrollTo().performClick()
                    click("Editar tratamiento");fill("Horarios *","00:01, 23:58");click("Guardar tratamiento")
                    reveal("Horarios: 00:01, 23:58");screenshot("schedule")
                    withTimeout(45000) {
                        while (workspace.syncState.value.pendingCount != 0 || workspace.syncState.value.status != SyncStatus.SYNCED) delay(300)
                    }
                    result.put("webPatientDownloadedThroughSync",true).put("sameIdsAndLimaDate",true)
                        .put("scheduleEditedInUi",true).put("schedule", "00:01,23:58")
                    networkDown.set(true);withContext(Dispatchers.Main) { workspace.syncNow() }
                    ui.waitUntil(20000) { workspace.syncState.value.status == SyncStatus.ERROR }
                    // Badge is visible even while the editor/list is open.
                    ui.onNodeWithText("Error de sincronización",substring=true).assertExists()
                    assertTrue((patients() as AppResult.Success).data.isNotEmpty())
                    networkDown.set(false);withContext(Dispatchers.Main) { workspace.syncNow() }
                    ui.waitUntil(20000) { workspace.syncState.value.status == SyncStatus.SYNCED }
                    result.put("syncConnectionErrorAndRecovery",true)
                    ui.onNodeWithContentDescription("Volver").performClick()
                    ui.onNodeWithText("Inicio",useUnmergedTree=true).performClick()
                    click("Generar resumen con IA");waitText("Reintentar resumen")
                    result.put("aiConnectionErrorVisible",true)
                    aiDown.set(false)
                    click("Reintentar resumen")
                    ui.waitUntil(120000) { answers.isNotEmpty() }
                    val summary = answers.last()
                    assertTrue(summary.provider.startsWith("gemini-"))
                    reveal(summary.text);ui.onNodeWithText(summary.text).assertIsDisplayed();screenshot("summary")
                    val snapshot = snapshots.last()
                    assertEquals(patient.id,snapshot.patientId);assertEquals(1,snapshot.activeTreatments)
                    assertTrue(snapshot.due > 0);assertEquals(0,snapshot.taken);assertEquals(snapshot.due,snapshot.pending)
                    result.put("realProvider",summary.provider).put("summaryFingerprint",summary.fingerprint)
                        .put("dueFromSyncedRoom",snapshot.due).put("taken",snapshot.taken).put("pending",snapshot.pending)
                    val doses = (ready.session.doses.observeAll().first { it is AppResult.Success } as AppResult.Success).data
                    val due = doses.first { it.patientId==patient.id && it.estado==DoseStatus.PENDING && !it.fechaHoraProgramada.isAfter(clock.instant()) }
                    assertTrue(withContext(Dispatchers.IO) { ready.session.doses.recordManual(due.id,clock.instant()) } is AppResult.Success)
                    ui.waitUntil(120000) { answers.size==2 }
                    assertNotEquals(summary.fingerprint,answers.last().fingerprint)
                    assertEquals(1,snapshots.last().taken);assertEquals(snapshot.pending-1,snapshots.last().pending)
                    reveal(answers.last().text);screenshot("summary")
                    result.put("inferences",answers.size).put("updatedTaken",snapshots.last().taken).put("updatedPending",snapshots.last().pending)
                    ui.onNodeWithContentDescription("Cerrar sesión").performClick();waitText("Ingresar")
                    assertFalse(ready.session.isActive)
                    assertTrue(ready.session.patients.update(patient) is AppResult.Failure)
                    click("Usuario")
                    fill("Correo electrónico",fixture.getString("emailB"));fill("Contraseña",fixture.optString("passwordB",fixture.getString("password")));click("Ingresar")
                    ui.waitUntil(30000) { (auth.session.value as? AuthSession.Verified)?.user?.uid == fixture.getString("uidB") &&
                        (workspace.state.value as? AccountWorkspaceState.Ready)?.session?.uid == fixture.getString("uidB") }
                    val other = (workspace.state.value as AccountWorkspaceState.Ready).session
                    ui.waitUntil(30000) { workspace.syncState.value.status == SyncStatus.SYNCED }
                    assertTrue((other.patients.observeAll().first { it is AppResult.Success } as AppResult.Success).data.isEmpty())
                    assertTrue(ui.onAllNodesWithText(patient.nombre).fetchSemanticsNodes().isEmpty())
                    result.put("secondAccountEmpty",true).put("oldSessionWriteDenied",true)
                }
                File(context.cacheDir,"joint-$phase-result.json").writeText(result.toString(2))
            } catch (error: Throwable) {
                File(context.cacheDir,"joint-failure.txt").writeText(
                    "STEP=$currentStep\n" +
                    error.stackTraceToString() + "\n" +
                    workspace.syncState.value + "\n" +
                    ui.onRoot(useUnmergedTree=true).printToString()
                )
                throw error
            } finally {
                withContext(Dispatchers.Main) { workspace.revoke();store.clear();lifecycle.onActivityStopped(ui.activity) }
                auth.signOut();scope.cancel();firestore.terminate();app.delete()
            }
        }
    }
}
