package com.dante.dispensalud

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.ui.screens.AuthScreen
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.AuthOperationState
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** UI local: no credenciales, cuentas nuevas ni peticiones de autenticación. */
@RunWith(AndroidJUnit4::class)
class PresentationProfilesTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun capture(name: String) {
        ui.waitForIdle()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.waitForIdle(350, 3_000)
        val bitmap = requireNotNull(automation.takeScreenshot())
        val file = File(ui.activity.filesDir, "brand-validation/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun twoProfilesSingleSelectionAndKeyboardScrolling() {
        val selected = mutableStateOf<PresentationProfile?>(null)
        var signIns = 0
        ui.setContent {
            DispensaludTheme {
                AuthScreen(AuthSession.SignedOut, AuthOperationState(), { _, _ -> signIns++ }, { _, _, _, _ -> },
                    {}, {}, {}, {}, {}, {}, onProfileSelected = { selected.value = it })
            }
        }
        ui.onNodeWithText("Acerca de Dispensalud").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Volver").performClick()
        ui.onNodeWithText("Iniciar sesión").performScrollTo()
        capture("profiles-unselected")
        ui.onNodeWithText("Familiar").assertDoesNotExist()
        ui.onNodeWithText("Enfermera").assertDoesNotExist()
        ui.onNodeWithText("PillBox Pro · Imagen de referencia").assertDoesNotExist()
        val role = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        ui.onAllNodes(role).assertCountEquals(2)
        val user = ui.onNodeWithText("Usuario")
        val caregiver = ui.onNodeWithText("Cuidador")
        user.performScrollTo().performClick().assertIsSelected()
        caregiver.assertIsNotSelected()
        caregiver.performScrollTo().performClick().assertIsSelected()
        user.assertIsNotSelected()
        ui.runOnIdle { assertEquals(PresentationProfile.CUIDADOR, selected.value); assertEquals(0, signIns) }
        val userBounds = user.fetchSemanticsNode().boundsInRoot
        val caregiverBounds = caregiver.fetchSemanticsNode().boundsInRoot
        assertEquals(userBounds.width, caregiverBounds.width, 1f)
        capture("profiles-selected")
        ui.onNodeWithText("Correo electrónico").performScrollTo().performClick()
        ui.onNodeWithText("Correo electrónico").performTextInput("local@example.test")
        ui.onNodeWithText("Contraseña").performScrollTo().performClick().assertIsDisplayed()
        ui.onNodeWithText("Ingresar").performScrollTo().assertIsDisplayed()
        capture("login-keyboard")
        ui.runOnIdle { assertEquals(0, signIns) }
        ui.onNodeWithText("¿No tienes cuenta? Crear cuenta").performScrollTo().performClick()
        caregiver.performScrollTo().assertIsSelected()
        user.assertIsNotSelected()
        ui.onNodeWithText("Confirmar contraseña").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Registrarme").performScrollTo().assertIsDisplayed()
    }
}
