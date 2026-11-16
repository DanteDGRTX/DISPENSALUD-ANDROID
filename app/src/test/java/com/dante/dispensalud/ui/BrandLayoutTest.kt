package com.dante.dispensalud.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.auth.AuthUser
import com.dante.dispensalud.ui.screens.AuthScreen
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.AuthOperationState
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pantalla de 320 dp y fuente 2x: imágenes completas y acciones alcanzables por scroll. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w320dp-h568dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrandLayoutTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun show(session: AuthSession, scale: Float = 1f) {
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                DispensaludTheme {
                    AuthScreen(session, AuthOperationState(), { _, _ -> }, { _, _, _, _ -> }, {}, {}, {}, {}, {}, {})
                }
            }
        }
    }

    private fun capture(name: String) {
        lateinit var bitmap: Bitmap
        ui.runOnUiThread {
            val root = ui.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0)
            bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bitmap))
        }
        val file = File("build/brand-validation/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun compactLogin() {
        show(AuthSession.SignedOut)
        ui.onNodeWithContentDescription("PillBox Pro blanco con carrusel azul, imagen de referencia").assertIsDisplayed()
        ui.onNodeWithContentDescription("TECSUP, Pasión por la Tecnología").assertIsDisplayed()
        capture("login-320")
        ui.onNodeWithText("Correo electrónico").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Contraseña").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Ingresar").performScrollTo().assertIsDisplayed()
    }

    @Test fun largeFontProfile() {
        show(AuthSession.Verified(AuthUser("test-local", "Cuenta de prueba", "local@example.test", true)), 2f)
        val partner = ui.onNodeWithContentDescription("TECSUP, Pasión por la Tecnología").performScrollTo()
        partner.assertIsDisplayed()
        val bounds = partner.fetchSemanticsNode().boundsInRoot
        val root = ui.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("El logo debe caber horizontalmente", bounds.left >= 0 && bounds.right <= root.right)
        capture("profile-font-2")
        ui.onNodeWithText("Cerrar sesión").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Acerca de Dispensalud").performScrollTo().performClick()
        ui.onAllNodesWithContentDescription("TECSUP, Pasión por la Tecnología").onLast().performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Volver").performClick()
        ui.onNodeWithText("Tu cuenta").assertExists()
    }
}
