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
        desde?.let(DataConventions::validateDate)
        hasta?.let(DataConventions::validateDate)
        require(desde == null || hasta == null || !hasta.isBefore(desde)) { "Rango de fechas inválido" }
    }
}
