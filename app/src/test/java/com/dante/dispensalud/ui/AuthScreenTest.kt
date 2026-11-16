package com.dante.dispensalud.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.auth.AuthUser
import com.dante.dispensalud.ui.screens.AuthScreen
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.AuthOperationState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** UI local y estados inyectados. No realiza solicitudes contra Firebase. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w360dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AuthScreenTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val session = mutableStateOf<AuthSession>(AuthSession.SignedOut)
    private val operation = mutableStateOf(AuthOperationState())
    private var demoRequests = 0
    private var signInRequests = 0
    private var refreshRequests = 0
    private var resendRequests = 0
    private var signOutRequests = 0
    private val user = AuthUser("uid-local-test", "Nombre de prueba", "local@example.test", false)

    private fun content() = @androidx.compose.runtime.Composable {
        DispensaludTheme {
            AuthScreen(session.value, operation.value,
                onSignIn = { _, _ -> signInRequests++ }, onRegister = { _, _, _, _ -> }, onResetPassword = {},
                onResendVerification = { resendRequests++ }, onRefresh = { refreshRequests++ },
                onSignOut = { signOutRequests++ }, onClearMessage = {}, onDemo = { demoRequests++ })
        }
    }

    @Test fun `rol no inicia sesion y demostracion requiere accion explicita`() {
        ui.setContent(content())
        ui.onNodeWithText("Usuario").performScrollTo().performClick()
        ui.onNodeWithText("Familiar").assertDoesNotExist()
        ui.onNodeWithText("Enfermera").assertDoesNotExist()
        assertEquals(0, signInRequests)
        assertEquals(0, demoRequests)
        ui.onNodeWithText("Modo demostración").performScrollTo().performClick()
        assertEquals(1, demoRequests)
        assertEquals(AuthSession.SignedOut, session.value)
    }

    @Test fun `restauracion de formulario conserva correo pero descarta contrasenas`() {
        val restoration = StateRestorationTester(ui)
        restoration.setContent(content())
        ui.onNodeWithText("¿No tienes cuenta? Crear cuenta").performScrollTo().performClick()
        ui.onNodeWithText("Nombre completo").performScrollTo().performTextInput("Nombre")
        ui.onNodeWithText("Correo electrónico").performScrollTo().performTextInput(user.email)
        ui.onNodeWithText("Contraseña").performScrollTo().performTextInput("clave-local")
        ui.onNodeWithText("Confirmar contraseña").performScrollTo().performTextInput("clave-local")
        restoration.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("Correo electrónico").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(user.email)))
        ui.onNodeWithText("Contraseña").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        ui.onNodeWithText("Confirmar contraseña").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    @Test fun `cuenta pendiente permite recargar reenviar y salir sin mostrar pacientes`() {
        session.value = AuthSession.PendingVerification(user)
        ui.setContent(content())
        ui.onNodeWithText("Verifica tu correo").assertIsDisplayed()
        ui.onNodeWithText("Modo demostración").assertDoesNotExist()
        ui.onNodeWithText("Tu panel de cuidado").assertDoesNotExist()
        val previous = refreshRequests
        ui.onNodeWithText("Ya verifiqué mi correo").performScrollTo().performClick()
        assertEquals(previous + 1, refreshRequests)
        ui.onNodeWithText("Reenviar verificación").performScrollTo().performClick()
        assertEquals(1, resendRequests)
        ui.onNodeWithText("Cerrar sesión y usar otra cuenta").performScrollTo().performClick()
        assertEquals(1, signOutRequests)
    }

    @Test fun `perfil verificado muestra cuenta sin datos de demostracion`() {
        session.value = AuthSession.Verified(user.copy(emailVerified = true))
        ui.setContent(content())
        ui.onNodeWithText("Tu cuenta").assertIsDisplayed()
        ui.onNodeWithText(user.email).assertIsDisplayed()
        ui.onNodeWithText("Pacientes").assertDoesNotExist()
        ui.onNodeWithText("Modo demostración").assertDoesNotExist()
        ui.onNodeWithText("Cerrar sesión").performScrollTo().performClick()
        assertEquals(1, signOutRequests)
    }

    @Test fun `carga deshabilita reenvio y evita multiples solicitudes`() {
        session.value = AuthSession.PendingVerification(user)
        operation.value = AuthOperationState(loading = true)
        ui.setContent(content())
        ui.onNodeWithText("Ya verifiqué mi correo").assertIsNotEnabled()
        ui.onNodeWithText("Reenviar verificación").assertIsNotEnabled()
        ui.onNodeWithText("Cerrar sesión y usar otra cuenta").assertIsNotEnabled()
    }
}
