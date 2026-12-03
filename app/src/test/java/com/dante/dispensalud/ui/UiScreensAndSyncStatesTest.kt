package com.dante.dispensalud.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.model.AlertType
import com.dante.dispensalud.domain.model.AppAlert
import com.dante.dispensalud.domain.model.PrescriptionExtractionDraft
import com.dante.dispensalud.domain.model.Treatment
import com.dante.dispensalud.domain.repository.PrescriptionAssistantRepository
import com.dante.dispensalud.ui.components.PendingChangesBadge
import com.dante.dispensalud.ui.components.SyncErrorBadge
import com.dante.dispensalud.ui.components.SyncStatusBanner
import com.dante.dispensalud.ui.components.SyncVisualState
import com.dante.dispensalud.ui.components.SyncingBadge
import com.dante.dispensalud.ui.screens.AlertsScreen
import com.dante.dispensalud.ui.screens.PatientFormScreen
import com.dante.dispensalud.ui.screens.PatientsScreen
import com.dante.dispensalud.ui.screens.TreatmentEditorScreen
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.AlertsViewModel
import com.dante.dispensalud.viewmodel.FakeAlerts
import com.dante.dispensalud.viewmodel.FakePatients
import com.dante.dispensalud.viewmodel.FakeTreatments
import com.dante.dispensalud.viewmodel.Fixtures
import com.dante.dispensalud.viewmodel.PatientsViewModel
import com.dante.dispensalud.viewmodel.TreatmentViewModel
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiScreensAndSyncStatesTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun `componentes de sincronizacion muestran estados y permiten reintentar`() {
        var bannerState by mutableStateOf<SyncVisualState>(SyncVisualState.Syncing)
        var retries = 0
        ui.setContent {
            DispensaludTheme {
                Column {
                    SyncingBadge()
                    PendingChangesBadge(pendingCount = 3)
                    SyncErrorBadge()
                    SyncStatusBanner(bannerState, onRetry = { retries++ })
                }
            }
        }
        ui.onNodeWithText("Cambios pendientes (3)").assertIsDisplayed()
        ui.onNodeWithText("Actualizando los datos de tu cuenta…").assertIsDisplayed()

        ui.runOnIdle { bannerState = SyncVisualState.PendingChanges() }
        ui.onNodeWithText("Guardado en este teléfono. Se sincronizará cuando haya conexión.").assertIsDisplayed()

        ui.runOnIdle { bannerState = SyncVisualState.SyncError("Sin conexión con el servidor") }
        ui.onNodeWithText("Sin conexión con el servidor").assertIsDisplayed()
        ui.onNodeWithText("Reintentar").performClick()
        assertEquals(1, retries)
    }

    @Test fun `formulario con cambios sin guardar pide confirmacion al pulsar atras`() {
        val patientsVm = PatientsViewModel(FakePatients())
        var exited = 0
        ui.setContent {
            DispensaludTheme {
                PatientFormScreen(patientsVm, onSaved = { exited++ })
            }
        }
        ui.onNodeWithText("Nombre completo *").performScrollTo().performTextInput("Borrador de paciente")
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
        assertEquals(0, exited)
        ui.onNodeWithText("¿Descartar cambios?").assertIsDisplayed()
        ui.onNodeWithText("Seguir editando").performClick()
        assertEquals(0, exited)

        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
        ui.onNodeWithText("Descartar").performClick()
        assertEquals(1, exited)
    }

    @Test fun `busqueda de pacientes permite limpiar filtro y recuperar listado`() {
        val patientsVm = PatientsViewModel(FakePatients())
        ui.setContent {
            DispensaludTheme {
                PatientsScreen(patientsVm, onAdd = {}, onPatient = {})
            }
        }
        ui.onNodeWithText("Juan Pérez").assertIsDisplayed()
        ui.onNodeWithText("Buscar por nombre").performTextInput("Inexistente")
        ui.onNodeWithText("Sin coincidencias").assertIsDisplayed()
        ui.onNodeWithContentDescription("Limpiar búsqueda").performClick()
        ui.onNodeWithText("Juan Pérez").assertIsDisplayed()
    }

    @Test fun `alertas filtran por tipo y lectura con opcion de mostrar todas`() {
        val fakeAlerts = FakeAlerts().apply {
            source.result.value = com.dante.dispensalud.domain.AppResult.Success(
                listOf(
                    AppAlert("alert-1", Fixtures.patient.id, AlertType.STOCK_BAJO, "Quedan pocas unidades", Fixtures.at(11), leida = false),
                    AppAlert("alert-2", Fixtures.patient.id, AlertType.BATERIA_BAJA, "Batería al 15%", Fixtures.at(10), leida = true),
                ),
            )
        }
        val alertsVm = AlertsViewModel(fakeAlerts)
        val patientsVm = PatientsViewModel(FakePatients())
        ui.setContent {
            DispensaludTheme {
                AlertsScreen(alertsVm, patientsVm)
            }
        }
        ui.onNodeWithText("Quedan pocas unidades").assertIsDisplayed()
        ui.onNodeWithText("Batería al 15%").assertIsDisplayed()
        ui.onNodeWithText("Conexión").performScrollTo().performClick()
        ui.onNodeWithText("Sin alertas en esta vista").assertIsDisplayed()
        ui.onNodeWithText("Mostrar todas").performClick()
        ui.onNodeWithText("Quedan pocas unidades").assertIsDisplayed()
    }

    @Test fun `borrador IA en tratamiento exige confirmacion humana y conserva borrador ante error o paso a manual`() {
        var nextResult: AppResult<PrescriptionExtractionDraft> = AppResult.Failure(
            AppError(ErrorCode.REMOTE, "Intermediario de recetas sin conexión"),
        )
        val assistant = PrescriptionAssistantRepository { _, _ -> nextResult }
        val treatmentsRepo = FakeTreatments()
        val vm = TreatmentViewModel(treatmentsRepo, assistant)
        var savedCallbackCount = 0
        ui.setContent {
            DispensaludTheme {
                TreatmentEditorScreen("patient-1", null, vm, onSaved = { savedCallbackCount++ })
            }
        }
        // El usuario escribe un compartimento antes de usar el asistente:
        ui.onNodeWithText("Casilla física *").performScrollTo().performTextInput("4")

        // 1. Falla la primera extracción: muestra error y conserva el compartimento escrito.
        ui.runOnIdle { vm.extractPrescription("patient-1", "content://local/receta.jpg") }
        ui.waitForIdle()
        ui.onNodeWithText("Intermediario de recetas sin conexión").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Reintentar extracción").performScrollTo().assertIsDisplayed()

        // 2. Al reintentar devuelve un borrador extraído:
        nextResult = AppResult.Success(
            PrescriptionExtractionDraft(
                medicamento = "Losartán 50 mg",
                dosis = "1 comprimido",
                horarios = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
                advertencias = listOf("Verificar concentración en receta original."),
            ),
        )
        ui.onNodeWithText("Reintentar extracción").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Borrador extraído con IA").performScrollTo().assertIsDisplayed()

        // 3. Intentar guardar sin confirmar la revisión humana es bloqueado:
        ui.onNodeWithText("Guardar tratamiento").performScrollTo().performClick()
        ui.waitForIdle()
        assertEquals(0, treatmentsRepo.created.size)
        ui.onNodeWithText(
            "Confirma que revisaste medicamento, dosis y horarios del borrador extraído, o pulsa Continuar con registro manual.",
        ).performScrollTo().assertIsDisplayed()

        // 4. Al confirmar la revisión y guardar, se crea el tratamiento revisado:
        ui.runOnIdle { vm.confirmPrescriptionReview(true) }
        ui.waitForIdle()
        ui.onNodeWithText("Guardar tratamiento").performScrollTo().performClick()
        ui.waitForIdle()
        assertEquals(1, treatmentsRepo.created.size)
        assertEquals("Losartán 50 mg", treatmentsRepo.created.single().medicamento)
        assertEquals(4, treatmentsRepo.created.single().compartimento)
        assertEquals(1, savedCallbackCount)
    }
}
