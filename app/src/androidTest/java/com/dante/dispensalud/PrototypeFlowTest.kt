package com.dante.dispensalud

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.room.Room
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.mapper.toEntity
import com.dante.dispensalud.domain.model.AppAlert
import com.dante.dispensalud.domain.model.AlertType
import java.io.File
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Prueba la UI con Activity, Hilt y Room reales, sin reemplazar repositorios. */
@RunWith(AndroidJUnit4::class)
class PrototypeFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun waitText(text: String) {
        try { ui.waitUntil(15_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() } }
        catch(error:Throwable) {
            File(ui.activity.cacheDir,"prototype-failure.txt").writeText(ui.onRoot().printToString())
            screenshot("prototype-failure")
            throw error
        }
    }

    private fun reveal(text: String) {
        // An edited TextField is already visible before its asynchronous save
        // finishes. Wait for the persisted row before recreating/navigating.
        val target = hasText(text) and !hasSetTextAction()
        ui.waitUntil(15_000) {
            try {
                if (ui.onAllNodes(target).fetchSemanticsNodes().isEmpty()) {
                    ui.onNode(hasScrollToNodeAction()).performScrollToNode(target)
                }
                ui.onNode(target).performScrollTo()
                true
            } catch (_: AssertionError) { false }
        }
    }
    private fun click(text: String) { reveal(text); ui.onNodeWithText(text).performClick() }
    private fun fill(label: String, value: String) { ui.onNodeWithText(label).performScrollTo().performTextReplacement(value) }

    private fun screenshot(name: String) {
        val directory = File(ui.activity.filesDir, "ui-validation").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun demo_patient_treatment_edit_history_alerts_and_reopen() {
        waitText("Modo demostración")
        click("Modo demostración")
        waitText("Entrar en modo demostración")
        ui.onNodeWithText("Entrar en modo demostración").performClick()
        waitText("Tu panel de cuidado")
        screenshot("home")
        ui.onNodeWithText("Pacientes", useUnmergedTree = true).performClick()
        waitText("Agregar paciente")
        click("Agregar paciente")
        click("Guardar paciente")
        waitText("Ingresa una edad entre 0 y 130")
        val suffix = System.currentTimeMillis().toString().takeLast(7)
        val patient = "Paciente prueba $suffix"
        fill("Nombre completo *", patient)
        fill("Edad *", "64")
        fill("Contacto de emergencia *", "Contacto ficticio 900000000")
        click("Guardar paciente")
        waitText("Buscar por nombre")
        fill("Buscar por nombre", patient)
        waitText(patient)
        ui.onNode(hasText(patient) and !hasSetTextAction()).performScrollTo().performClick()
        waitText("Agregar tratamiento")
        click("Agregar tratamiento")
        val medicine = "Medicamento de prueba $suffix"
        fill("Medicamento *", medicine)
        fill("Dosis indicada *", "Dato académico")
        fill("Horarios *", "08:00, 20:00")
        fill("Casilla física *", "2")
        click("Guardar tratamiento")
        waitText("Tratamientos")
        click("Editar tratamiento")
        val edited = "Tratamiento editado $suffix"
        fill("Medicamento *", edited)
        click("Guardar tratamiento")
        reveal(edited)
        ui.onNode(hasText(edited) and !hasSetTextAction()).performScrollTo().assertIsDisplayed()
        screenshot("treatments")
        ui.activityRule.scenario.recreate()
        reveal(edited)
        ui.onNode(hasText(edited) and !hasSetTextAction()).performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Volver").performClick()
        waitText("Buscar por nombre")
        ui.onNodeWithText("Historial", useUnmergedTree = true).performClick()
        waitText("Eventos registrados · horario de Lima")
        click("Mostrar")
        fill("Desde (AAAA-MM-DD)", "2026-02-30")
        click("Aplicar filtros")
        waitText("Desde: usa una fecha válida con formato AAAA-MM-DD")
        ui.onAllNodesWithText("Limpiar filtros")[0].performScrollTo().performClick()
        click("Mostrar")
        fill("Desde (AAAA-MM-DD)", "2099-01-01")
        click("Aplicar filtros")
        waitText("Sin eventos para mostrar")
        // Both the filter card and the empty-state action can reset the filter.
        ui.onAllNodesWithText("Limpiar filtros")[0].performScrollTo().performClick()
        waitText("Adherencia registrada")
        ui.onNodeWithText("Adherencia registrada").performScrollTo()
        screenshot("history")
        // Fixture nueva para repetir la prueba sin borrar datos ni depender de alertas ya leídas.
        runBlocking(Dispatchers.IO) {
            val db = Room.databaseBuilder(ui.activity.applicationContext, AppDatabase::class.java, "dispensalud.db").build()
            try {
                val id = db.patientDao().observeAll().first().single { it.nombre == patient }.id
                db.alertDao().insert(AppAlert(patientId = id, tipo = AlertType.STOCK_BAJO,
                    mensaje = "Aviso académico de prueba $suffix", fecha = Instant.ofEpochMilli(System.currentTimeMillis())).toEntity())
            } finally { db.close() }
        }
        ui.onNodeWithText("Alertas", useUnmergedTree = true).performClick()
        waitText("Centro de alertas")
        ui.waitUntil(15_000) { ui.onAllNodesWithText("Marcar como leída").fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodesWithText("Marcar como leída")[0].performScrollTo().performClick()
        waitText("Leída")
        screenshot("alerts")
        ui.onNodeWithText("Leídas").performClick()
        waitText("Leída")
        ui.onNodeWithText("Inicio", useUnmergedTree = true).performClick()
        waitText("Tu panel de cuidado")
    }
}
