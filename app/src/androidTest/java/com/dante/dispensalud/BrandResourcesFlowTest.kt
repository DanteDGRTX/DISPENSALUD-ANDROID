package com.dante.dispensalud

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Recorre recursos locales, sin registrar usuarios ni enviar correos. */
@RunWith(AndroidJUnit4::class)
class BrandResourcesFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun click(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun waitText(text: String) {
        ui.waitUntil(15_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun capture(name: String) {
        ui.waitForIdle()
        val file = File(ui.activity.filesDir, "brand-validation/$name.png").apply { parentFile?.mkdirs() }
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        // Esperar también la transición de ventana de Android, fuera del reloj de Compose.
        automation.waitForIdle(350, 3_000)
        val bitmap = requireNotNull(automation.takeScreenshot())
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun local_branding_and_about() {
        waitText("Iniciar sesión")
        ui.onNodeWithContentDescription("TECSUP, Pasión por la Tecnología").assertIsDisplayed()
        ui.onNodeWithContentDescription("PillBox Pro blanco con carrusel azul, imagen de referencia").assertIsDisplayed()
        capture("login")
        click("Acerca de Dispensalud")
        waitText("El cuidado, a tu alcance.")
        capture("about")
        ui.onNodeWithContentDescription("Volver").performClick()
        click("¿No tienes cuenta? Crear cuenta")
        ui.onNodeWithContentDescription("TECSUP, Pasión por la Tecnología").performScrollTo().assertIsDisplayed()
        capture("register")
        click("Volver a iniciar sesión")
        click("¿Olvidaste tu contraseña?")
        ui.onNodeWithContentDescription("TECSUP, Pasión por la Tecnología").performScrollTo().assertIsDisplayed()
        capture("reset")
        click("Volver a iniciar sesión")
        click("Modo demostración")
        waitText("Entrar en modo demostración")
        capture("welcome-demo")
        click("Entrar en modo demostración")
        waitText("Tu panel de cuidado")
        ui.waitUntil(15_000) {
            try {
                ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Dispensador de demostración"))
                true
            } catch (_: AssertionError) { false }
        }
        ui.onNodeWithContentDescription("PillBox Pro blanco con carrusel azul, imagen de referencia").performScrollTo().assertIsDisplayed()
        capture("device-demo")
        ui.onNodeWithContentDescription("Salir de demostración").performClick()
        waitText("Iniciar sesión")
    }
}
