package com.dante.dispensalud.domain.model

import java.time.LocalDate
import java.time.LocalTime

/**
 * Borrador extraído de una receta aportada por la persona usuaria.
 * No diagnostica, prescribe, modifica tratamientos existentes ni dispensa medicación.
 * Todos los campos deben ser revisados y confirmados explícitamente antes de guardar.
 */
data class PrescriptionExtractionDraft(
    val medicamento: String? = null,
    val dosis: String? = null,
    val horarios: List<LocalTime> = emptyList(),
    val fechaInicio: LocalDate? = null,
    val fechaFin: LocalDate? = null,
    val camposFaltantes: List<String> = emptyList(),
    val advertencias: List<String> = emptyList(),
    val providerModel: String? = null,
) {
    init {
        require(medicamento == null || (medicamento.isNotBlank() && medicamento.length <= 200)) {
            "Medicamento extraído inválido"
        }
        require(dosis == null || (dosis.isNotBlank() && dosis.length <= 200)) {
            "Dosis extraída inválida"
        }
        require(horarios.size <= 24) { "Demasiados horarios extraídos" }
        require(horarios.distinct().size == horarios.size) { "Horarios extraídos duplicados" }
        require(horarios.all { it.second == 0 && it.nano == 0 }) {
            "Los horarios extraídos deben tener precisión de minutos"
        }
        fechaInicio?.let(DataConventions::validateDate)
        fechaFin?.let(DataConventions::validateDate)
        require(fechaInicio == null || fechaFin == null || !fechaFin.isBefore(fechaInicio)) {
            "Rango de fechas extraído inválido"
        }
        require(camposFaltantes.size <= 10 && camposFaltantes.all { it.isNotBlank() && it.length <= 80 }) {
            "Lista de campos faltantes inválida"
        }
        require(advertencias.size <= 10 && advertencias.all { it.isNotBlank() && it.length <= 300 }) {
            "Lista de advertencias inválida"
        }
        require(providerModel == null || (providerModel.isNotBlank() && providerModel.length <= 120)) {
            "Identificador de proveedor inválido"
        }
    }

    val hasAnyField: Boolean
        get() = !medicamento.isNullOrBlank() ||
            !dosis.isNullOrBlank() ||
            horarios.isNotEmpty() ||
            fechaInicio != null ||
            fechaFin != null

    val missingRequiredFields: List<String>
        get() = buildList {
            if (medicamento.isNullOrBlank()) add("medicamento")
            if (dosis.isNullOrBlank()) add("dosis")
            if (horarios.isEmpty()) add("horarios")
            camposFaltantes.forEach { field ->
                if (field !in this) add(field)
            }
        }

    val isComplete: Boolean
        get() = !medicamento.isNullOrBlank() &&
            !dosis.isNullOrBlank() &&
            horarios.isNotEmpty() &&
            camposFaltantes.isEmpty()
}
