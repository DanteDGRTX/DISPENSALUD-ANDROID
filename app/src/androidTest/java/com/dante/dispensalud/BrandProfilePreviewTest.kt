package com.dante.dispensalud

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.auth.AuthUser
import com.dante.dispensalud.ui.screens.AuthScreen
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.AuthOperationState
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Vista previa de perfil en Android: estado de UI local, sin autenticar ni crear una cuenta. */
@RunWith(AndroidJUnit4::class)
class BrandProfilePreviewTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private fun capture(name: String) {
        ui.waitForIdle()
        val file = File(ui.activity.filesDir, "brand-validation/$name.png").apply { parentFile?.mkdirs() }
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.waitForIdle(350, 3_000)
        val bitmap = requireNotNull(automation.takeScreenshot())
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun profile_branding_remains_scrollable() {
        ui.setContent {
            DispensaludTheme {
                AuthScreen(AuthSession.Verified(AuthUser("local-ui-preview", "Cuenta de prueba", "local@example.test", true)),
                    AuthOperationState(), { _, _ -> }, { _, _, _, _ -> }, {}, {}, {}, {}, {}, {})
            }
        }
        ui.onNodeWithContentDescription("TECSUP, Pasión por la Tecnología").assertIsDisplayed()
        ui.onNodeWithText("Cerrar sesión").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Acerca de Dispensalud").performScrollTo().performClick()
        ui.onAllNodesWithContentDescription("TECSUP, Pasión por la Tecnología").onLast().performScrollTo().assertIsDisplayed()
        capture("account-about")
        ui.onNodeWithContentDescription("Volver").performClick()
        ui.onNodeWithText("Tu cuenta").assertExists()
        ui.onNodeWithContentDescription("TECSUP, Pasión por la Tecnología").performScrollTo().assertIsDisplayed()
        capture("account-profile")
    }
}
