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
            val aiDown = AtomicBoolean(phase == "sync")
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
            try {
                ui.setContent { DispensaludTheme {
                    val session by authVM.session.collectAsStateWithLifecycle()
                    val operation by authVM.operation.collectAsStateWithLifecycle()
                    val state by workspace.state.collectAsStateWithLifecycle()
                    val current = session
                    if (current is AuthSession.Verified) {
                        if (phase == "photos") CompositionLocalProvider(
                            com.dante.dispensalud.ui.components.LocalPrivatePhotoModelFactory provides photoFactory
                        ) { com.dante.dispensalud.ui.components.PrivatePhotoControls("patient:${fixture.getString("patientId")}",
                            "Paciente ficticio",android.net.Uri.fromFile(localPhoto).toString(),allowPick=false) }
                        else if (phase == "device") DeviceScreen(device)
                        else AccountWorkspace(current.user,state,workspace::retry,operation.loading,authVM::signOut,
                            accountContent={},syncContent={ AccountSyncPanel(workspace) })
                    } else AuthScreen(session,operation,authVM::signIn,authVM::register,authVM::resetPassword,
                        authVM::resendVerification,authVM::refreshSession,authVM::signOut,authVM::clearMessage,{},
                        selectedProfile=PresentationProfile.USUARIO,onProfileSelected=authVM::selectProfile)
                } }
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
                File(context.cacheDir,"joint-failure.txt").writeText(error.toString()+"\n"+workspace.syncState.value+"\n"+
                    ui.onRoot(useUnmergedTree=true).printToString())
                throw error
            } finally {
                withContext(Dispatchers.Main) { workspace.revoke();store.clear();lifecycle.onActivityStopped(ui.activity) }
                auth.signOut();scope.cancel();firestore.terminate();app.delete()
            }
        }
    }
}
