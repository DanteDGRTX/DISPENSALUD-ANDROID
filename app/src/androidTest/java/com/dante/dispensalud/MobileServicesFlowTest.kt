package com.dante.dispensalud

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dante.dispensalud.data.account.AccountDataSession
import com.dante.dispensalud.data.ai.*
import com.dante.dispensalud.data.devices.DeviceHttp
import com.dante.dispensalud.data.devices.DeviceRepository
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.remote.RemoteDataSource
import com.dante.dispensalud.data.repository.*
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.auth.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.ui.AccountWorkspace
import com.dante.dispensalud.ui.screens.DeviceScreen
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.*
import com.google.firebase.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import java.io.File
import java.time.*
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import okhttp3.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

/** Named Firebase apps + real local services only. Live inference requires an explicit runner flag. */
class MobileServicesFlowTest {
    @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
    private val context get()=ApplicationProvider.getApplicationContext<android.content.Context>()
    private class Sessions(user:AuthUser):AuthRepository {
        override val session=MutableStateFlow<AuthSession>(AuthSession.Verified(user))
        override suspend fun register(name:String,email:String,password:String)=AuthResult.Success()
        override suspend fun signIn(email:String,password:String)=AuthResult.Success()
        override suspend fun resendVerification()=AuthResult.Success()
        override suspend fun refreshSession()=AuthResult.Success()
        override suspend fun resetPassword(email:String)=AuthResult.Success()
        override suspend fun signOut():AuthResult { session.value=AuthSession.SignedOut;return AuthResult.Success() }
    }
    private suspend fun account():Pair<FirebaseApp,FirebaseAuth> {
        val options=FirebaseOptions.Builder().setProjectId("demo-dispensalud-web").setApiKey("demo-key").setApplicationId("1:123456789:android:abcdef123456").build()
        val app=FirebaseApp.initializeApp(context,options,"mobile-audit-"+UUID.randomUUID())
        val auth=FirebaseAuth.getInstance(app);auth.useEmulator("127.0.0.1",9098)
        val email="mobile-${UUID.randomUUID()}@example.test"
        val user=requireNotNull(auth.createUserWithEmailAndPassword(email,"Fictitious-mobile-2026").await().user)
        user.sendEmailVerification().await()
        val inbox=withContext(Dispatchers.IO) { OkHttpClient().newCall(Request.Builder().url("http://127.0.0.1:9098/emulator/v1/projects/demo-dispensalud-web/oobCodes").build()).execute().use { JSONObject(requireNotNull(it.body).string()).getJSONArray("oobCodes") } }
        val code=(0 until inbox.length()).map { inbox.getJSONObject(it) }.last { it.getString("email")==email }.getString("oobCode")
        auth.applyActionCode(code).await();user.reload().await();user.getIdToken(true).await()
        return app to auth
    }
    @Test fun actualRoomCountsDriveLiveInferenceAndUpdateAfterAManualRecord() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("careSummaryLive")=="true")
        runBlocking {
            val (app,auth)=account();val firebaseUser=requireNotNull(auth.currentUser)
            val user=AuthUser(firebaseUser.uid,"FICTICIO","fixture@example.test",true);val sessions=Sessions(user)
            val remote=RemoteCareSummaryRepository(sessions,FirebasePrescriptionTokenProvider(auth),CareSummaryHttp("http://127.0.0.1:8004",OkHttpClient(),true))
            val firestore=FirebaseFirestore.getInstance(app);firestore.useEmulator("127.0.0.1",8089)
            val patientId="mobile-patient-"+UUID.randomUUID()
            firestore.collection("users").document(user.uid).collection("patients").document(patientId).set(mapOf(
                "ownerUid" to user.uid,"id" to patientId,"schemaVersion" to 1,"revision" to 1,"mutationId" to UUID.randomUUID().toString(),"deleted" to false,"updatedAt" to FieldValue.serverTimestamp(),
                "body" to mapOf("nombre" to "FICTICIO PRIVADO NO ENVIADO AL MODELO","edad" to 50,"foto" to null,"notas" to "","contactoEmergencia" to "Contacto ficticio"))).await()
            val databaseName="mobile-audit-${UUID.randomUUID()}.db"
            val db=Room.databaseBuilder(context,AppDatabase::class.java,databaseName).addMigrations(AppDatabase.MIGRATION_1_2,AppDatabase.MIGRATION_2_3,AppDatabase.MIGRATION_3_4).build()
            var current=LocalDate.now(DataConventions.zone).atTime(12,0).atZone(DataConventions.zone).toInstant()
            val clock=object:Clock() { override fun instant()=current;override fun getZone()=DataConventions.zone;override fun withZone(zone:ZoneId)=this }
            val snapshots=mutableListOf<CareSnapshot>();val answers=mutableListOf<CareSummary>();val failures=mutableListOf<AppError>()
            val assistant=CareSummaryRepository { snapshot ->
                snapshots += snapshot
                remote.summarize(snapshot).also {
                    if(it is AppResult.Success) it.data?.let(answers::add)
                    if(it is AppResult.Failure) { failures+=it.error;File(context.cacheDir,"mobile-summary-error.txt").writeText(it.error.toString()) }
                }
            }
            val session=AccountDataSession(user.uid,db,sessions.session,RoomPatientRepository(db),RoomTreatmentRepository(db),RoomDoseRepository(db,DataConventions.zone,clock),
                RoomDeviceRepository(db,RemoteDataSource { AppResult.Failure(AppError(ErrorCode.REMOTE,"Sin hardware")) }),RoomAlertRepository(db),clock=clock,careSummary=assistant)
            val ready=AccountWorkspaceState.Ready(session,AccountViewModelFactory(session,clock,DataConventions.zone))
            try {
                withContext(Dispatchers.IO) {
                    assertTrue(session.patients.create(Patient(patientId,"FICTICIO PRIVADO NO ENVIADO AL MODELO",50,contactoEmergencia="FICTICIO")) is AppResult.Success)
                    assertTrue(session.treatments.create(Treatment("mobile-treatment",patientId,"ETIQUETA PRIVADA NO ENVIADA","texto privado",
                        listOf(LocalTime.of(11,58),LocalTime.of(11,59)),1,current.atZone(DataConventions.zone).toLocalDate())) is AppResult.Success)
                    assertTrue(session.doses.create(DoseEvent("mobile-dose-a","mobile-treatment",patientId,current.minusSeconds(120))) is AppResult.Success)
                    assertTrue(session.doses.create(DoseEvent("mobile-dose-b","mobile-treatment",patientId,current.minusSeconds(60))) is AppResult.Success)
                }
                ui.setContent { DispensaludTheme { AccountWorkspace(user,ready,{},false,{},accountContent={}) } }
                fun waitText(value:String)=ui.waitUntil(45000) { ui.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }
                waitText("Generar resumen con IA");ui.onNodeWithText("Generar resumen con IA").performScrollTo().performClick()
                ui.waitUntil(45000) { answers.size==1 || failures.isNotEmpty() };assertTrue(failures.toString(),failures.isEmpty());ui.waitForIdle()
                assertTrue(answers.single().provider.startsWith("gemini-"));assertEquals(2,snapshots.single().pending)
                ui.onNodeWithText(answers.single().text).assertExists()
                // The live provider must see the same minimum interval as production users.
                // JVM tests use virtual time; this real inference test deliberately waits.
                delay(61000)
                current=current.plusSeconds(61)
                withContext(Dispatchers.IO) { assertTrue(session.doses.recordManual("mobile-dose-a",current) is AppResult.Success) }
                ui.waitUntil(45000) { answers.size==2 || failures.isNotEmpty() };assertTrue(failures.toString(),failures.isEmpty());ui.waitForIdle()
                assertEquals(1,snapshots.last().taken);assertEquals(1,snapshots.last().pending)
                assertNotEquals(snapshots.first().fingerprint,snapshots.last().fingerprint)
                ui.onNodeWithText(answers.last().text).assertExists()
                File(context.cacheDir,"mobile-live-summary-result.json").writeText(JSONObject()
                    .put("realProvider",true).put("provider",answers.last().provider).put("actualRoom",true)
                    .put("firebaseEmulatorsOnly",true).put("syntheticRecords",true).put("inferences",answers.size)
                    .put("updatedTaken",snapshots.last().taken).put("updatedPending",snapshots.last().pending).toString())
            } finally {
                withContext(Dispatchers.Main) { ready.viewModelStore.clear() }
                session.close();context.deleteDatabase(databaseName);auth.signOut();firestore.terminate().await();app.delete()
            }
        }
    }
    @Test fun deviceCreationUsesActualApiAndForeignAccountIsDenied() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("mobileLocalServices")=="true")
        runBlocking {
            val (app,auth)=account();val user=requireNotNull(auth.currentUser)
            val sessions=Sessions(AuthUser(user.uid,"FICTICIO","fixture@example.test",true))
            val http=DeviceHttp("http://127.0.0.1:8004",OkHttpClient(),true)
            val repository=DeviceRepository(sessions,FirebasePrescriptionTokenProvider(auth),http)
            val vm=withContext(Dispatchers.Main) { DeviceViewModel(sessions,repository) }
            try {
                ui.setContent { DispensaludTheme { DeviceScreen(vm) } }
                ui.waitUntil(20000) { !vm.state.value.busy }
                ui.onNodeWithText("Nombre de nuevo equipo").performTextInput("FICTICIO Android API")
                ui.onNodeWithText("Vincular equipo").performClick()
                ui.waitUntil(20000) { vm.state.value.credential.isNotEmpty() && !vm.state.value.busy }
                val detail=requireNotNull(vm.state.value.detail);assertEquals(4,detail.getJSONArray("slots").length())
                val deviceId=detail.getString("id")
                val firestore=FirebaseFirestore.getInstance(app);firestore.useEmulator("127.0.0.1",8089)
                // Same authorized HTTP contract consumed by the web; no separate Android device database.
                val again=repository.request("$deviceId/","GET",null);assertEquals(deviceId,again.getString("id"))
                val (otherApp,otherAuth)=account()
                try {
                    val other=DeviceRepository(Sessions(AuthUser(requireNotNull(otherAuth.currentUser).uid,"Otro","other@example.test",true)),FirebasePrescriptionTokenProvider(otherAuth),http)
                    try { other.request("$deviceId/","GET",null);fail("Foreign account must be rejected") }
                    catch(error:com.dante.dispensalud.data.devices.DeviceFailure) { assertEquals(403,error.status) }
                } finally { otherAuth.signOut();otherApp.delete() }
                File(context.cacheDir,"mobile-device-result.json").writeText(JSONObject().put("realLocalApi",true).put("fourSlots",true).put("foreignDenied",true).put("physicalHardware",false).toString())
                withContext(Dispatchers.Main) { sessions.signOut() }
                ui.waitUntil(5000) { vm.state.value.detail==null && vm.state.value.credential.isEmpty() }
            } finally { auth.signOut();app.delete() }
        }
    }
    @Test fun photoViewModelConfirmsActualUploadsAndKeepsTheLegacyFile() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("mobileLocalServices")=="true")
        runBlocking {
            val (app,auth)=account();val user=requireNotNull(auth.currentUser)
            val sessions=Sessions(AuthUser(user.uid,"FICTICIO","fixture@example.test",true))
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
            val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
            val repository=com.dante.dispensalud.data.photos.PrivatePhotoRepository(context,sessions,auth,client,scope,
                com.dante.dispensalud.data.photos.PhotoHttp("http://127.0.0.1:8004",client,true))
            val model=withContext(Dispatchers.Main) { PrivatePhotoViewModel(repository) }
            val factory=object:androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST") override fun <T:androidx.lifecycle.ViewModel> create(modelClass:Class<T>)=model as T
            }
            val local=File(context.cacheDir,"mobile-legacy-photo.png")
            local.outputStream().use { stream -> android.graphics.Bitmap.createBitmap(80,80,android.graphics.Bitmap.Config.ARGB_8888)
                .apply { eraseColor(android.graphics.Color.BLUE) }.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream) }
            try {
                ui.setContent { androidx.compose.runtime.CompositionLocalProvider(com.dante.dispensalud.ui.components.LocalPrivatePhotoModelFactory provides factory) {
                    DispensaludTheme { com.dante.dispensalud.ui.components.PrivatePhotoControls("profile","FICTICIO",android.net.Uri.fromFile(local).toString(),allowPick=false) }
                } }
                ui.waitUntil(20000) { model.state.value.uid!=null && !model.state.value.busy && !model.state.value.blocked }
                ui.onNodeWithText("Subir foto local / reintentar").performClick()
                ui.waitUntil(20000) { model.state.value.confirmedMutation!=null && !model.state.value.busy }
                assertNotNull(model.state.value.metadata.photoId);assertTrue(local.exists())
                assertNotNull(repository.load("profile",true).bytes)
                ui.onNodeWithText("Foto compartida y confirmada.").assertExists()
                ui.onNodeWithText("Eliminar foto compartida").performClick()
                ui.waitUntil(20000) { model.state.value.metadata.photoId==null && !model.state.value.busy }
                assertNull(repository.load("profile",true).metadata.photoId);assertTrue(local.exists())
                sessions.signOut();ui.waitUntil(5000) { model.state.value.uid==null && model.state.value.bytes==null }
                File(context.cacheDir,"mobile-photo-result.json").writeText(JSONObject().put("realLocalApi",true)
                    .put("viewModelUiFlow",true).put("uploadDeleteConfirmed",true).put("legacyFileRetained",local.exists()).toString())
            } finally { scope.cancel();auth.signOut();app.delete() }
        }
    }
}
