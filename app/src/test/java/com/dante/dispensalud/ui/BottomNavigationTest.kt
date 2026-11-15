package com.dante.dispensalud.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.dante.dispensalud.ui.theme.DispensaludTheme
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Barra inferior real con las rutas reales y pantallas de reemplazo (sin Room ni ViewModels):
 * selección por destino, navegación atrás, áreas táctiles y curva visible en ambos extremos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BottomNavigationTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Before fun setUp() {
        ui.setContent {
            DispensaludTheme {
                val nav = rememberNavController()
                val entry by nav.currentBackStackEntryAsState()
                Scaffold(bottomBar = {
                    if (isMainDestination(entry?.destination)) {
                        DispensaludBottomBar(entry?.destination, nav::navigateToMainTab, Modifier.testTag(BAR))
                    }
                }) { padding ->
                    NavHost(nav, startDestination = HOME_ROUTE, modifier = Modifier.padding(padding)) {
                        mainDestinations.forEach { destination ->
                            composable(destination.route) {
                                Column {
                                    Text("Pantalla ${destination.route}")
                                    if (destination.route == "patients") {
                                        Button(onClick = { nav.navigate("patient/demo") }) { Text("Abrir detalle") }
                                    }
                                }
                            }
                        }
                        composable("patient/{patientId}") { Text("Detalle de paciente") }
                    }
                }
            }
        }
    }

    private fun tab(title: String) = ui.onNodeWithText(title)
    private fun back() {
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }
    private fun assertOnlySelected(title: String) {
        mainDestinations.forEach { if (it.title == title) tab(it.title).assertIsSelected() else tab(it.title).assertIsNotSelected() }
    }

    @Test fun `cada pestana navega a su ruta y queda seleccionada segun el destino`() {
        assertOnlySelected("Inicio")
        mainDestinations.reversed().forEach { destination ->
            tab(destination.title).performClick()
            ui.onNodeWithText("Pantalla ${destination.route}").assertIsDisplayed()
            assertOnlySelected(destination.title)
        }
    }

    @Test fun `atras vuelve a Inicio y desde un detalle regresa a la pestana con su seleccion`() {
        tab("Pacientes").performClick()
        tab("Historial").performClick()
        tab("Alertas").performClick()
        back()
        ui.onNodeWithText("Pantalla home").assertIsDisplayed()
        assertOnlySelected("Inicio")

        tab("Pacientes").performClick()
        ui.onNodeWithText("Abrir detalle").performClick()
        ui.onNodeWithText("Detalle de paciente").assertIsDisplayed()
        ui.onNodeWithTag(BAR).assertDoesNotExist()
        back()
        ui.onNodeWithText("Pantalla patients").assertIsDisplayed()
        assertOnlySelected("Pacientes")
    }

    @Test fun `las pestanas tienen area tactil minima y etiqueta accesible`() {
        mainDestinations.forEach { tab(it.title).assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp) }
    }

    @Test fun `la curva cian rodea la pestana activa sin recortarse en ambos extremos`() {
        verifyCurveAround("Inicio", "curve-first")
        tab("Alertas").performClick()
        verifyCurveAround("Alertas", "curve-last")
    }

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test fun `la curva tampoco se recorta en pantallas estrechas`() {
        verifyCurveAround("Inicio", "curve-first-narrow")
        tab("Alertas").performClick()
        verifyCurveAround("Alertas", "curve-last-narrow")
    }

    private fun verifyCurveAround(title: String, name: String) {
        ui.waitForIdle()
        val bar = ui.onNodeWithTag(BAR)
        val barBounds = bar.fetchSemanticsNode().boundsInRoot
        val tabBounds = tab(title).fetchSemanticsNode().boundsInRoot
        val bitmap = renderBar(barBounds)
        save(bitmap, name)

        // Píxeles cian intensos del trazo (descarta etiquetas: solo la franja superior de la curva).
        val stripe = (bitmap.height * 0.3f).toInt()
        var minX = Int.MAX_VALUE; var maxX = Int.MIN_VALUE; var minY = Int.MAX_VALUE
        for (y in 0 until stripe) for (x in 0 until bitmap.width) {
            val p = bitmap.getPixel(x, y)
            if (AndroidColor.blue(p) > 170 && AndroidColor.green(p) > 140 && AndroidColor.red(p) < 140) {
                minX = minOf(minX, x); maxX = maxOf(maxX, x); minY = minOf(minY, y)
            }
        }
        assertTrue("$title: no se dibujó la curva cian", minX <= maxX)
        assertTrue("$title: la curva toca el borde superior ($minY)", minY > 0)
        assertTrue("$title: la curva se recorta a la izquierda ($minX)", minX > 0)
        assertTrue("$title: la curva se recorta a la derecha ($maxX)", maxX < bitmap.width - 1)
        val curveCenter = (minX + maxX) / 2f + barBounds.left
        val tabCenter = tabBounds.center.x
        assertTrue("$title: curva en $curveCenter, pestaña en $tabCenter",
            kotlin.math.abs(curveCenter - tabCenter) < tabBounds.width * 0.15f)
        assertTrue("$title: el icono activo debe quedar bajo la curva", (maxX - minX) > tabBounds.width * 0.4f)
    }

    /** Dibuja la vista Compose real en un Bitmap y recorta la zona de la barra. */
    private fun renderBar(bounds: androidx.compose.ui.geometry.Rect): Bitmap {
        lateinit var full: Bitmap
        ui.runOnUiThread {
            val root = ui.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0)
            full = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(full))
        }
        val left = bounds.left.toInt().coerceAtLeast(0)
        val top = bounds.top.toInt().coerceAtLeast(0)
        val width = minOf(bounds.width.toInt(), full.width - left)
        val height = minOf(bounds.height.toInt(), full.height - top)
        return Bitmap.createBitmap(full, left, top, width, height)
    }

    private fun save(bitmap: Bitmap, name: String) {
        val dir = File("build/reports/curved-navigation").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object { const val BAR = "bottomBar" }
}
