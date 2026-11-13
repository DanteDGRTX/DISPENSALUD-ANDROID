package com.dante.dispensalud.domain.model

import java.time.LocalDate

data class HistoryFilter(
    val patientId: String? = null,
    val desde: LocalDate? = null,
    val hasta: LocalDate? = null,
    val estado: DoseStatus? = null,
) {
    init {
        patientId?.let(DataConventions::validateId)
        require(desde == null || hasta == null || !hasta.isBefore(desde)) { "Rango de fechas inválido" }
        require(hasta != LocalDate.MAX) { "Fecha final fuera de rango" }
    }
}
