package com.dante.dispensalud.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

object DataConventions {
    const val COMPARTMENT_COUNT = 28
    const val PHYSICAL_COMPARTMENT_COUNT = 4
    val zone: ZoneId = ZoneId.of("America/Lima")
    fun newId(): String = UUID.randomUUID().toString()
    fun validateId(id: String) {
        require(id.matches(Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,127}"))) { "Identificador inválido" }
    }
    fun validateInstant(value: Instant) {
        require(value >= Instant.parse("0001-01-01T00:00:00Z") && value < Instant.parse("+10000-01-01T00:00:00Z")) {
            "Instante fuera del rango de años 1..9999"
        }
        require(value.nano % 1_000_000 == 0) { "La precisión máxima es de milisegundos" }
    }
    fun validateDate(value: LocalDate) {
        require(value.year in 1..9999) { "Fecha fuera del rango de años 1..9999" }
    }
}

data class Patient(
    val id: String = DataConventions.newId(),
    val nombre: String,
    val edad: Int,
    val foto: String? = null,
    val notas: String = "",
    val contactoEmergencia: String,
) {
    init {
        DataConventions.validateId(id)
        require(nombre.isNotBlank() && nombre.length <= 120) { "Nombre requerido, máximo 120 caracteres" }
        require(edad in 0..130) { "La edad debe estar entre 0 y 130" }
        require(foto == null || (foto.isNotBlank() && foto.length <= 2048)) { "Referencia de foto inválida" }
        require(notas.length <= 4000) { "Notas demasiado extensas" }
        require(contactoEmergencia.isNotBlank() && contactoEmergencia.length <= 200) { "Contacto de emergencia requerido" }
    }
}

data class Treatment(
    val id: String = DataConventions.newId(),
    val patientId: String,
    val medicamento: String,
    val dosis: String,
    val horarios: List<LocalTime>,
    val compartimento: Int,
    val fechaInicio: LocalDate,
    val fechaFin: LocalDate? = null,
    val activo: Boolean = true,
    val scheduleRevision: Long = 0,
) {
    init {
        DataConventions.validateId(id)
        DataConventions.validateId(patientId)
        require(scheduleRevision in 0..999999999)
        DataConventions.validateDate(fechaInicio)
        fechaFin?.let(DataConventions::validateDate)
        require(medicamento.isNotBlank() && medicamento.length <= 200) { "Medicamento requerido" }
        require(dosis.isNotBlank() && dosis.length <= 200) { "Dosis requerida" }
        require(horarios.isNotEmpty() && horarios.size <= 24) { "Indique entre 1 y 24 horarios" }
        require(horarios.distinct().size == horarios.size) { "Los horarios no pueden repetirse" }
        require(horarios.all { it.second == 0 && it.nano == 0 }) { "Los horarios usan precisión de minutos" }
        require(compartimento in 1..DataConventions.COMPARTMENT_COUNT) { "Compartimento fuera de rango" }
        require(fechaFin == null || !fechaFin.isBefore(fechaInicio)) { "La fecha final precede al inicio" }
    }
}

enum class DoseStatus { PENDING, TAKEN, LATE, MISSED }
enum class DoseOrigin { LEGACY, GENERATED, MANUAL }
enum class DoseRecordSource { MANUAL }

data class DoseEvent(
    val id: String = DataConventions.newId(),
    val treatmentId: String,
    val patientId: String,
    val fechaHoraProgramada: Instant,
    val fechaHoraReal: Instant? = null,
    val estado: DoseStatus = DoseStatus.PENDING,
    val origin: DoseOrigin = DoseOrigin.LEGACY,
    val planKey: String = "",
    val recordSource: DoseRecordSource? = null,
    val recordedAt: Instant? = null,
    val retiredByPlanKey: String? = null,
) {
    init {
        DataConventions.validateId(id)
        DataConventions.validateId(treatmentId)
        DataConventions.validateId(patientId)
        DataConventions.validateInstant(fechaHoraProgramada)
        fechaHoraReal?.let(DataConventions::validateInstant)
        recordedAt?.let(DataConventions::validateInstant)
        require(retiredByPlanKey == null || (origin == DoseOrigin.GENERATED && estado == DoseStatus.PENDING && retiredByPlanKey.matches(Regex("[a-f0-9]{64}"))))
        require((recordSource != null) == (recordedAt != null))
        require(recordedAt == null || !fechaHoraProgramada.isAfter(recordedAt))
        require(recordSource == null || (estado != DoseStatus.PENDING && (fechaHoraReal == null || !fechaHoraReal.isAfter(requireNotNull(recordedAt)))))
        require(if (origin == DoseOrigin.GENERATED) planKey.matches(Regex("[a-f0-9]{64}")) else planKey.isEmpty())
        require(origin != DoseOrigin.GENERATED || id == DoseScheduleIdentity.eventId(treatmentId, fechaHoraProgramada, planKey))
        require((estado == DoseStatus.TAKEN || estado == DoseStatus.LATE) == (fechaHoraReal != null)) {
            "Solo las dosis tomadas o tardías deben tener una hora real"
        }
        require(estado != DoseStatus.LATE || fechaHoraReal!!.isAfter(fechaHoraProgramada)) {
            "Una dosis tardía debe registrarse después de su horario"
        }
    }
}

data class DeviceStatus(
    val id: String = DataConventions.newId(),
    val patientId: String,
    val bateria: Int,
    val conectado: Boolean,
    val pastillasRestantes: Map<Int, Int>,
    val ultimaSincronizacion: Instant,
) {
    init {
        DataConventions.validateId(id)
        DataConventions.validateId(patientId)
        DataConventions.validateInstant(ultimaSincronizacion)
        require(bateria in 0..100) { "La batería debe estar entre 0 y 100" }
        require(pastillasRestantes.all { (slot, count) -> slot in 1..DataConventions.COMPARTMENT_COUNT && count >= 0 }) {
            "Compartimento o stock inválido"
        }
    }
}

enum class AlertType { DOSIS_OMITIDA, STOCK_BAJO, BATERIA_BAJA, DESCONECTADO }

data class AppAlert(
    val id: String = DataConventions.newId(),
    val patientId: String,
    val tipo: AlertType,
    val mensaje: String,
    val fecha: Instant,
    val leida: Boolean = false,
) {
    init {
        DataConventions.validateId(id)
        DataConventions.validateId(patientId)
        DataConventions.validateInstant(fecha)
        require(mensaje.isNotBlank() && mensaje.length <= 2000) { "Mensaje requerido" }
    }
}
