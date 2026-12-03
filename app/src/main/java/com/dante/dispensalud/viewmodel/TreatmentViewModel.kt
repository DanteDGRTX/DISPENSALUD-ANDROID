package com.dante.dispensalud.viewmodel

import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.model.DataConventions
import com.dante.dispensalud.domain.model.PrescriptionExtractionDraft
import com.dante.dispensalud.domain.model.Treatment
import com.dante.dispensalud.domain.repository.PrescriptionAssistantRepository
import com.dante.dispensalud.domain.repository.TreatmentRepository
import com.dante.dispensalud.domain.repository.UnavailablePrescriptionAssistantRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

sealed interface PrescriptionUiState {
    data object Idle : PrescriptionUiState
    data class Loading(val imageUri: String) : PrescriptionUiState
    data class Cancelled(val imageUri: String?) : PrescriptionUiState
    data class Ready(
        val imageUri: String,
        val draft: PrescriptionExtractionDraft,
        val incomplete: Boolean,
        val reviewConfirmed: Boolean = false,
        val appliedVersion: Long = 1L,
    ) : PrescriptionUiState
    data class Error(val imageUri: String?, val error: AppError) : PrescriptionUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TreatmentViewModel @Inject constructor(
    private val treatments: TreatmentRepository,
    private val prescriptionAssistant: PrescriptionAssistantRepository,
) : EditingViewModel() {

    constructor(treatments: TreatmentRepository) : this(treatments, UnavailablePrescriptionAssistantRepository)

    private val patient = MutableStateFlow<String?>(null)
    val uiState: StateFlow<UiState<List<Treatment>>> = combine(patient, revision) { id, _ -> id }.flatMapLatest { id ->
        flow {
            id?.let(DataConventions::validateId)
            emitAll(treatments.observeAll(id))
        }.uiStates { it.isEmpty() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    private val _prescriptionState = MutableStateFlow<PrescriptionUiState>(PrescriptionUiState.Idle)
    val prescriptionState: StateFlow<PrescriptionUiState> = _prescriptionState.asStateFlow()
    private var extractionJob: Job? = null
    private var extractionSequence = 0L
    private var lastImageUri: String? = null

    fun selectPatient(patientId: String?) { patient.value = patientId }

    fun createTreatment(patientId: String, medicamento: String, dosis: String, horarios: List<LocalTime>,
        compartimento: Int, fechaInicio: LocalDate, fechaFin: LocalDate? = null, activo: Boolean = true) = perform {
        treatments.create(Treatment(patientId = patientId, medicamento = medicamento.trim(), dosis = dosis.trim(),
            horarios = horarios.toList(), compartimento = compartimento, fechaInicio = fechaInicio, fechaFin = fechaFin, activo = activo))
    }

    fun updateTreatment(treatment: Treatment) = perform { treatments.update(treatment.copy(horarios = treatment.horarios.toList())) }

    fun extractPrescription(patientId: String, imageUri: String) {
        val cleanUri = imageUri.trim()
        if (cleanUri.isEmpty()) {
            _prescriptionState.value = PrescriptionUiState.Error(
                null,
                AppError(ErrorCode.VALIDATION, "Selecciona una imagen de receta para analizar."),
            )
            return
        }
        extractionJob?.cancel()
        lastImageUri = cleanUri
        val version = ++extractionSequence
        _prescriptionState.value = PrescriptionUiState.Loading(cleanUri)
        extractionJob = viewModelScope.launch {
            try {
                DataConventions.validateId(patientId)
                when (val result = prescriptionAssistant.extractFromImage(patientId, cleanUri)) {
                    is AppResult.Success -> {
                        val draft = result.data
                        if (!draft.hasAnyField) {
                            _prescriptionState.value = PrescriptionUiState.Error(
                                cleanUri,
                                AppError(
                                    ErrorCode.VALIDATION,
                                    "No se detectaron campos legibles en la receta. Reintenta o completa el registro manualmente.",
                                ),
                            )
                        } else {
                            _prescriptionState.value = PrescriptionUiState.Ready(
                                imageUri = cleanUri,
                                draft = draft,
                                incomplete = !draft.isComplete,
                                reviewConfirmed = false,
                                appliedVersion = version,
                            )
                        }
                    }
                    is AppResult.Failure -> {
                        _prescriptionState.value = PrescriptionUiState.Error(cleanUri, result.error)
                    }
                }
            } catch (cancelled: CancellationException) {
                if (_prescriptionState.value is PrescriptionUiState.Loading) {
                    _prescriptionState.value = PrescriptionUiState.Cancelled(cleanUri)
                }
                throw cancelled
            } catch (invalid: IllegalArgumentException) {
                _prescriptionState.value = PrescriptionUiState.Error(
                    cleanUri,
                    AppError(ErrorCode.VALIDATION, invalid.message ?: "Datos de solicitud inválidos."),
                )
            } catch (_: Exception) {
                _prescriptionState.value = PrescriptionUiState.Error(
                    cleanUri,
                    AppError(
                        ErrorCode.REMOTE,
                        "No se pudo completar la extracción de la receta. Puedes reintentar o registrar manualmente.",
                    ),
                )
            }
        }
    }

    fun cancelPrescriptionExtraction() {
        val currentUri = when (val state = _prescriptionState.value) {
            is PrescriptionUiState.Loading -> state.imageUri
            else -> lastImageUri
        }
        _prescriptionState.value = PrescriptionUiState.Cancelled(currentUri)
        extractionJob?.cancel()
        extractionJob = null
    }

    fun retryPrescriptionExtraction(patientId: String) {
        val uri = when (val current = _prescriptionState.value) {
            is PrescriptionUiState.Error -> current.imageUri ?: lastImageUri
            is PrescriptionUiState.Cancelled -> current.imageUri ?: lastImageUri
            is PrescriptionUiState.Ready -> current.imageUri
            is PrescriptionUiState.Loading -> current.imageUri
            PrescriptionUiState.Idle -> lastImageUri
        }
        if (uri.isNullOrBlank()) {
            _prescriptionState.value = PrescriptionUiState.Error(
                null,
                AppError(ErrorCode.VALIDATION, "Selecciona primero una imagen de receta para reintentar."),
            )
        } else {
            extractPrescription(patientId, uri)
        }
    }

    fun confirmPrescriptionReview(confirmed: Boolean) {
        val current = _prescriptionState.value
        if (current is PrescriptionUiState.Ready) {
            _prescriptionState.value = current.copy(reviewConfirmed = confirmed)
        }
    }

    fun dismissPrescriptionAssistant() {
        extractionJob?.cancel()
        extractionJob = null
        _prescriptionState.value = PrescriptionUiState.Idle
    }
}
