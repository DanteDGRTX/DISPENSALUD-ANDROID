package com.dante.dispensalud.ui.util

import com.dante.dispensalud.domain.model.Patient
import com.dante.dispensalud.domain.model.Treatment
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeParseException

fun parseFormDate(value: String, label: String): LocalDate = try {
    LocalDate.parse(value.trim()).also { require(it.year in 1..9999) { "$label: año fuera de rango" } }
} catch (_: DateTimeParseException) {
    throw IllegalArgumentException("$label: usa una fecha válida con formato AAAA-MM-DD")
}

fun validatePatientForm(
    name: String,
    age: String,
    contact: String,
    photo: String?,
    notes: String,
    original: Patient? = null,
): Patient {
    val parsedAge = age.trim().toIntOrNull() ?: throw IllegalArgumentException("Ingresa una edad entre 0 y 130")
    val normalizedPhoto = photo?.trim()?.takeIf { it.isNotEmpty() }
    return if (original == null) {
        Patient(
            nombre = name.trim(),
            edad = parsedAge,
            contactoEmergencia = contact.trim(),
            foto = normalizedPhoto,
            notas = notes.trim(),
        )
    } else {
        original.copy(
            nombre = name.trim(),
            edad = parsedAge,
            contactoEmergencia = contact.trim(),
            foto = normalizedPhoto,
            notas = notes.trim(),
        )
    }
}

fun validateTreatmentForm(patientId: String, original: Treatment?, medicine: String, dose: String, times: String,
    compartment: String, start: String, end: String, active: Boolean): Treatment {
    require(compartment.trim().toIntOrNull() in 1..4) { "El dispensador tiene cuatro casillas: ingresa un número del 1 al 4" }

    val slots = times.split(',').map { time ->
        require(time.trim().matches(Regex("(?:[01]\\d|2[0-3]):[0-5]\\d"))) { "Horarios: usa HH:mm separados por comas, por ejemplo 08:00, 20:00" }
        LocalTime.parse(time.trim())
    }.sorted()
    val slot = compartment.trim().toIntOrNull() ?: throw IllegalArgumentException("Indica una casilla del 1 al 4")
    val from = parseFormDate(start, "Fecha de inicio")
    val until = end.takeIf { it.isNotBlank() }?.let { parseFormDate(it, "Fecha final") }
    return if (original == null) Treatment(patientId = patientId, medicamento = medicine.trim(), dosis = dose.trim(), horarios = slots,
        compartimento = slot, fechaInicio = from, fechaFin = until, activo = active)
    else original.copy(medicamento = medicine.trim(), dosis = dose.trim(), horarios = slots, compartimento = slot,
        fechaInicio = from, fechaFin = until, activo = active)
}
