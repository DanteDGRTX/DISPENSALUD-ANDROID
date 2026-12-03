package com.dante.dispensalud.viewmodel

import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.model.PrescriptionExtractionDraft
import com.dante.dispensalud.domain.model.Treatment
import com.dante.dispensalud.domain.repository.PrescriptionAssistantRepository
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TreatmentViewModelAiTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private class FakePrescriptionAssistant : PrescriptionAssistantRepository {
        var nextResult: AppResult<PrescriptionExtractionDraft> = AppResult.Failure(
            AppError(ErrorCode.REMOTE, "Intermediario IA no configurado"),
        )
        var pending: CompletableDeferred<AppResult<PrescriptionExtractionDraft>>? = null
        var calls = 0

        override suspend fun extractFromImage(
            patientId: String,
            imageUri: String,
        ): AppResult<PrescriptionExtractionDraft> {
            calls++
            val deferred = pending
            return if (deferred != null) deferred.await() else nextResult
        }
    }

    @Test
    fun `extraccion prepara borrador revisable sin guardar tratamiento automaticamente`() = runTest {
        val treatments = FakeTreatments()
        val assistant = FakePrescriptionAssistant().apply {
            nextResult = AppResult.Success(
                PrescriptionExtractionDraft(
                    medicamento = "Amoxicilina 500 mg",
                    dosis = "1 cápsula cada 8 horas",
                    horarios = listOf(LocalTime.of(8, 0), LocalTime.of(16, 0), LocalTime.of(22, 0)),
                    fechaInicio = LocalDate.of(2026, 11, 22),
                ),
            )
        }
        val vm = TreatmentViewModel(treatments, assistant)

        vm.extractPrescription("patient-1", "content://local/receta-1.jpg")
        advanceUntilIdle()

        val state = vm.prescriptionState.value
        assertTrue(state is PrescriptionUiState.Ready)
        val ready = state as PrescriptionUiState.Ready
        assertFalse(ready.incomplete)
        assertFalse(ready.reviewConfirmed)
        assertEquals("Amoxicilina 500 mg", ready.draft.medicamento)
        // La extracción nunca escribe en el repositorio de tratamientos por sí sola.
        assertTrue(treatments.created.isEmpty())

        vm.confirmPrescriptionReview(true)
        assertTrue((vm.prescriptionState.value as PrescriptionUiState.Ready).reviewConfirmed)
    }

    @Test
    fun `extraccion en curso se puede cancelar y luego reintentar o pasar a manual`() = runTest {
        val treatments = FakeTreatments()
        val deferred = CompletableDeferred<AppResult<PrescriptionExtractionDraft>>()
        val assistant = FakePrescriptionAssistant().apply { pending = deferred }
        val vm = TreatmentViewModel(treatments, assistant)

        vm.extractPrescription("patient-1", "content://local/receta-2.jpg")
        testScheduler.runCurrent()
        assertEquals(1, assistant.calls)
        assertEquals(PrescriptionUiState.Loading("content://local/receta-2.jpg"), vm.prescriptionState.value)

        vm.cancelPrescriptionExtraction()
        advanceUntilIdle()
        assertEquals(PrescriptionUiState.Cancelled("content://local/receta-2.jpg"), vm.prescriptionState.value)

        // Al reintentar con respuesta parcial pasa a Ready(incomplete = true):
        assistant.pending = null
        assistant.nextResult = AppResult.Success(
            PrescriptionExtractionDraft(
                medicamento = "Paracetamol 500 mg",
                dosis = null,
                horarios = emptyList(),
                camposFaltantes = listOf("dosis", "horarios"),
            ),
        )
        vm.retryPrescriptionExtraction("patient-1")
        advanceUntilIdle()

        val state = vm.prescriptionState.value as PrescriptionUiState.Ready
        assertTrue(state.incomplete)
        assertEquals(2, assistant.calls)

        vm.dismissPrescriptionAssistant()
        assertEquals(PrescriptionUiState.Idle, vm.prescriptionState.value)
    }
}
