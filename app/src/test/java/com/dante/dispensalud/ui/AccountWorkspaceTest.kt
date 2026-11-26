package com.dante.dispensalud.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.account.*
import com.dante.dispensalud.domain.auth.AuthUser
import com.dante.dispensalud.domain.model.Patient
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.*
import java.io.File
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dos identidades locales de prueba, Room real y navegación real; no usa Firebase. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccountWorkspaceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val auth = LocalTestAuth()
    private val uidA = "test-ui-A-${UUID.randomUUID()}"
    private val uidB = "test-ui-B-${UUID.randomUUID()}"
    private val user = mutableStateOf<AuthUser>(auth.user(uidA))
    private val state = mutableStateOf<AccountWorkspaceState>(AccountWorkspaceState.Loading)
    private val sessions = mutableListOf<AccountDataSession>()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val clock = Clock.fixed(Fixtures.at(11, 30), Fixtures.zone)

    private fun open(uid: String): AccountDataSession {
        ui.runOnUiThread { auth.verify(uid); user.value = auth.user(uid); state.value = AccountWorkspaceState.Loading }
        ui.waitForIdle()
        return runBlocking(Dispatchers.IO) { AccountDataSessionFactory(context, auth, Fixtures.zone).open(uid) }.also { sessions += it }
    }
    private fun show(data: AccountDataSession) {
        ui.runOnUiThread { state.value = AccountWorkspaceState.Ready(data, AccountViewModelFactory(data, clock, Fixtures.zone)) }
        ui.waitForIdle()
    }
    private fun content() {
        ui.setContent {
            DispensaludTheme {
                AccountWorkspace(user.value, state.value, {}, false, onSignOut = {}, accountContent = { Text("Perfil local") })
            }
        }
    }
    private fun waitText(text: String) {
        ui.waitUntil(15_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun add(name: String, data: AccountDataSession) = runBlocking(Dispatchers.IO) {
        data.patients.create(Patient(id = "same-id", nombre = name, edad = 60, contactoEmergencia = "Contacto ficticio"))
    }
    @After fun cleanup() = runBlocking {
        ui.runOnUiThread { (state.value as? AccountWorkspaceState.Ready)?.viewModelStore?.clear() }
        sessions.forEach { it.close() }
        for (uid in listOf(uidA, uidB)) context.deleteDatabase(accountDatabaseName(uid))
    }

    @Test fun retainsSessionStore() {
        val a=open(uidA)
        val ready=AccountWorkspaceState.Ready(a,AccountViewModelFactory(a,clock,Fixtures.zone))
        val mounted=mutableStateOf(true)
        var cleared=false
        val markerFactory=object:androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T:androidx.lifecycle.ViewModel> create(modelClass:Class<T>):T =
                object:androidx.lifecycle.ViewModel() { override fun onCleared() { cleared=true } } as T
        }
        ui.setContent {
            if(mounted.value) DispensaludTheme {
                AccountWorkspace(user.value,ready,{},false,{},accountContent={
                    androidx.lifecycle.viewmodel.compose.viewModel<androidx.lifecycle.ViewModel>(factory=markerFactory)
                    Text("Perfil retenido")
                })
            }
        }
        waitText("MI CUENTA");ui.onNodeWithContentDescription("Mi cuenta").performClick();waitText("Perfil retenido")
        ui.runOnUiThread { mounted.value=false };ui.waitForIdle()
        assertFalse("Activity composition disposal must not clear the account's ViewModels",cleared)
        ui.runOnUiThread { mounted.value=true };ui.waitForIdle()
        assertFalse(cleared)
        ui.runOnUiThread { ready.viewModelStore.clear() };assertTrue(cleared)
    }

    @Test fun freshAccount() {
        val a = open(uidA)
        content(); show(a)
        waitText("Empieza por un paciente")
        ui.onNodeWithText("Juan Pérez").assertDoesNotExist()
        ui.onNodeWithText("MODO DEMOSTRACIÓN").assertDoesNotExist()
        ui.onNodeWithText("MI CUENTA").assertIsDisplayed()
        ui.onNodeWithText("Sincronizar demostración").assertDoesNotExist()
        val target = File("build/account-validation/account-home.png").apply { parentFile?.mkdirs() }
        lateinit var bitmap: android.graphics.Bitmap
        ui.runOnUiThread {
            val root = ui.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0)
            bitmap = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bitmap))
        }
        target.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        ui.onNodeWithText("Pacientes", useUnmergedTree = true).performClick()
        waitText("Aún no hay pacientes")
        ui.onNodeWithText("Historial", useUnmergedTree = true).performClick()
        waitText("Eventos registrados · horario de Lima")
        ui.onNodeWithText("Alertas", useUnmergedTree = true).performClick()
        waitText("Centro de alertas")
        ui.onNodeWithContentDescription("Mi cuenta").performClick()
        waitText("Perfil local")
    }

    @Test fun switchAccount() {
        val a = open(uidA)
        add("Paciente exclusivo A", a)
        content(); show(a)
        waitText("Paciente exclusivo A")
        ui.onNodeWithText("Pacientes", useUnmergedTree = true).performClick()
        waitText("Agregar paciente")
        ui.onNodeWithText("Agregar paciente").performClick()
        waitText("Nombre completo *")
        ui.onNodeWithText("Nombre completo *").performScrollTo().performTextInput("Borrador privado A")
        val b = open(uidB)
        add("Paciente exclusivo B", b)
        show(b)
        waitText("Paciente exclusivo B")
        ui.onNodeWithText("Paciente exclusivo A").assertDoesNotExist()
        ui.onNodeWithText("Borrador privado A").assertDoesNotExist()
        ui.onNodeWithContentDescription("Volver").assertDoesNotExist()
        ui.onNodeWithText("Nombre completo *").assertDoesNotExist()
        val aAgain = open(uidA)
        show(aAgain)
        waitText("Paciente exclusivo A")
        ui.onNodeWithText("Paciente exclusivo B").assertDoesNotExist()
        ui.onNodeWithText("Pacientes", useUnmergedTree = true).performClick()
        waitText("Agregar paciente")
        ui.onNodeWithText("Agregar paciente").performClick()
        waitText("Nombre completo *")
        ui.onNodeWithText("Nombre completo *").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    @Test fun rejectStaleState() {
        val a = open(uidA)
        add("Dato que no debe aparecer", a)
        content(); show(a)
        waitText("Dato que no debe aparecer")
        ui.runOnUiThread { user.value = auth.user(uidB) }
        ui.onNodeWithText("Dato que no debe aparecer").assertDoesNotExist()
        ui.onNodeWithText("MI CUENTA").assertDoesNotExist()
    }

    @Test fun editPatientThroughNavigationPreservesTreatment() {
        val a=open(uidA);add("Paciente para editar",a)
        runBlocking(Dispatchers.IO) {
            a.treatments.create(Fixtures.treatment.copy(patientId="same-id",activo=false))
        }
        content();show(a)
        ui.onNodeWithText("Pacientes",useUnmergedTree=true).performClick();waitText("Paciente para editar")
        ui.onNodeWithText("Paciente para editar").performClick();waitText("Editar paciente")
        ui.onNodeWithText("Editar paciente").performScrollTo().performClick();waitText("Nombre completo *")
        ui.onNodeWithText("Nombre completo *").performScrollTo().performTextClearance()
        ui.onNodeWithText("Nombre completo *").performTextInput("Paciente editado")
        ui.onNodeWithText("Guardar paciente").performScrollTo().performClick()
        waitText("Paciente editado")
        runBlocking(Dispatchers.IO) {
            assertEquals("Paciente editado",(a.patients.observeAll().first() as com.dante.dispensalud.domain.AppResult.Success).data.single().nombre)
            assertEquals("same-id",(a.treatments.observeAll().first() as com.dante.dispensalud.domain.AppResult.Success).data.single().patientId)
        }
    }

}
