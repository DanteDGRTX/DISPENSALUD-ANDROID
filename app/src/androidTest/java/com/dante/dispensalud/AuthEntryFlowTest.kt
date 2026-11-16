package com.dante.dispensalud

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Activity y Hilt reales; solo validaciones locales, sin enviar credenciales a Firebase. */
@RunWith(AndroidJUnit4::class)
class AuthEntryFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun waitText(text: String) {
        ui.waitUntil(15_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun click(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun fill(label: String, value: String) = ui.onNodeWithText(label).performScrollTo().performTextReplacement(value)
    private fun screenshot(name: String) {
        val directory = File(ui.activity.filesDir, "ui-validation").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun acceso_registro_recuperacion_y_demo_sin_crear_cuentas() {
        waitText("Iniciar sesión")
        screenshot("firebase-login")
        click("Usuario")
        click("Ingresar")
        waitText("Ingresa un correo electrónico válido.")
        click("¿No tienes cuenta? Crear cuenta")
        screenshot("firebase-register")
        fill("Nombre completo", "Prueba local sin registro")
        fill("Correo electrónico", "local@example.test")
        fill("Contraseña", "clave-local")
        fill("Confirmar contraseña", "no-coincide")
        click("Registrarme")
        waitText("Las contraseñas no coinciden.")
        ui.onNodeWithText("Verifica tu correo").assertDoesNotExist()
        click("Volver a iniciar sesión")
        click("¿Olvidaste tu contraseña?")
        fill("Correo electrónico", "correo-invalido")
        click("Enviar enlace")
        waitText("Ingresa un correo electrónico válido.")
        screenshot("firebase-reset-validation")
        click("Volver a iniciar sesión")
        click("Modo demostración")
        waitText("Entrar en modo demostración")
        click("Volver a iniciar sesión")
        waitText("Iniciar sesión")
    }
}
