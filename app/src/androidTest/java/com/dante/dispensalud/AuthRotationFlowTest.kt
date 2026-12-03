package com.dante.dispensalud

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

/** Real Activity/Hilt recreation with a local unsent draft; no account creation. */
class AuthRotationFlowTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    @Test fun recreationPreservesLoginDraftAndBackNavigation() {
        fun waitText(text:String)=ui.waitUntil(15000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        waitText("Iniciar sesión")
        ui.onNodeWithText("Correo electrónico").performTextReplacement("rotation-fixture@example.test")
        ui.activityRule.scenario.recreate();waitText("Iniciar sesión")
        ui.onNodeWithText("Correo electrónico").assertTextContains("rotation-fixture@example.test")
        ui.onNodeWithText("¿No tienes cuenta? Crear cuenta").performScrollTo().performClick()
        waitText("Registrarme")
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitText("Iniciar sesión")
    }
}
