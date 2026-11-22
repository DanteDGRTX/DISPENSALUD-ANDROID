package com.dante.dispensalud

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.model.PrescriptionExtractionDraft
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.screens.PrescriptionAssistantSection
import com.dante.dispensalud.ui.theme.DispensaludTheme
import com.dante.dispensalud.viewmodel.PrescriptionUiState
import com.dante.dispensalud.viewmodel.UiState
import java.io.File
import java.time.LocalTime
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class UiStateComponentsTest {
    @get:Rule val ui = createComposeRule()

    @Test fun loading_empty_error_retry_and_success_are_visible() {
        var state by mutableStateOf<UiState<String>>(UiState.Loading)
        var retries = 0
        ui.setContent {
            DispensaludTheme {
                UiStateContent(state, onRetry = { retries++; state = UiState.Success("Datos recuperados") },
                    empty = { EmptyState("Sin registros", "Agrega un registro para empezar.") }) { Text(it) }
            }
        }
        ui.onNodeWithContentDescription("Cargando datos").assertExists()
        ui.runOnIdle { state = UiState.Empty }
        ui.onNodeWithText("Sin registros").assertIsDisplayed()
        ui.runOnIdle { state = UiState.Error(AppError(ErrorCode.STORAGE, "Error de prueba")) }
        ui.onNodeWithText("Reintentar").performClick()
        ui.onNodeWithText("Datos recuperados").assertIsDisplayed()
        ui.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun fast_operation_delivers_result_even_if_loading_was_not_drawn() {
        val state = MutableStateFlow<UiState<Unit>>(UiState.Empty)
        var submitted by mutableStateOf(false)
        var completions = 0
        ui.setContent { OperationEffect(state, submitted, onSuccess = { completions++; submitted = false }) }
        ui.runOnIdle {
            state.value = UiState.Loading
            state.value = UiState.Success(Unit)
            submitted = true
        }
        ui.waitForIdle()
        ui.runOnIdle { assertEquals(1, completions) }
        ui.runOnIdle { state.value = UiState.Success(Unit) }
        ui.waitForIdle()
        ui.runOnIdle { assertEquals(1, completions) }
    }

    @Test fun rememberUriBitmap_loads_local_image_and_falls_back_when_uri_changes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File.createTempFile("compose-avatar-", ".png", context.cacheDir)
        try {
            val source = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
            file.outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }
            source.recycle()
            var uri by mutableStateOf<String?>(Uri.fromFile(file).toString())
            ui.setContent {
                val image = rememberUriBitmap(uri, 256)
                Text(if (image == null) "Iniciales" else "Imagen ${image.width} × ${image.height}")
            }
            ui.waitUntil(10_000) { ui.onAllNodesWithText("Imagen 256 × 128").fetchSemanticsNodes().isNotEmpty() }
            ui.runOnIdle { uri = "file:///missing-avatar.png" }
            ui.onNodeWithText("Iniciales").assertIsDisplayed()
        } finally { file.delete() }
    }

    @Test fun sync_visual_states_render_syncing_pending_and_error_with_retry() {
        var state by mutableStateOf<SyncVisualState>(SyncVisualState.Syncing)
        var retries = 0
        ui.setContent {
            DispensaludTheme {
                SyncStatusBanner(state, onRetry = { retries++ })
            }
        }
        ui.onNodeWithText("Sincronizando").assertIsDisplayed()
        ui.runOnIdle { state = SyncVisualState.PendingChanges(2) }
        ui.onNodeWithText("Cambios pendientes").assertIsDisplayed()
        ui.runOnIdle { state = SyncVisualState.SyncError("Error de red local") }
        ui.onNodeWithText("Error de sincronización").assertIsDisplayed()
        ui.onNodeWithText("Error de red local").assertIsDisplayed()
        ui.onNodeWithText("Reintentar").performClick()
        ui.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun prescription_assistant_section_renders_loading_cancel_partial_and_review() {
        var state by mutableStateOf<PrescriptionUiState>(PrescriptionUiState.Idle)
        var cancelled = 0
        var retried = 0
        var confirmed = false
        var manual = 0
        ui.setContent {
            DispensaludTheme {
                PrescriptionAssistantSection(
                    state = state,
                    busy = false,
                    onPickImage = {},
                    onCancel = { cancelled++ },
                    onRetry = { retried++ },
                    onConfirmReview = { confirmed = it },
                    onManualFallback = { manual++ },
                )
            }
        }
        ui.onNodeWithText("Extraer borrador de receta (IA)").assertIsDisplayed()
        ui.runOnIdle { state = PrescriptionUiState.Loading("content://local/receta.jpg") }
        ui.onNodeWithText("Cancelar extracción").performClick()
        ui.runOnIdle {
            assertEquals(1, cancelled)
            state = PrescriptionUiState.Ready(
                imageUri = "content://local/receta.jpg",
                draft = PrescriptionExtractionDraft(
                    medicamento = "Losartán 50 mg",
                    dosis = null,
                    horarios = listOf(LocalTime.of(8, 0)),
                    camposFaltantes = listOf("dosis"),
                ),
                incomplete = true,
                reviewConfirmed = false,
            )
        }
        ui.onNodeWithText("Borrador parcial de receta").assertIsDisplayed()
        ui.onNodeWithText("Reintentar extracción").performClick()
        ui.onNodeWithText("Continuar con registro manual").performClick()
        ui.runOnIdle {
            assertEquals(1, retried)
            assertEquals(1, manual)
        }
    }
}
