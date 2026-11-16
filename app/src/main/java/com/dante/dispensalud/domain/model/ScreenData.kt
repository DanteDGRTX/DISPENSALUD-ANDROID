package com.dante.dispensalud.domain.model

data class DashboardData(
    val patient: Patient,
    val proximaDosis: DoseEvent?,
    val dosisDelDia: List<DoseEvent>,
    val dispositivo: DeviceStatus?,
    val alertasRecientes: List<AppAlert>,
    val dosisDebidasDelDia: Int = dosisDelDia.size,
)

data class Adherence(
    val dosisVencidas: Int,
    val dosisTomadas: Int,
    val omitidas: Int,
    val pendientesVencidas: Int,
) {
    val porcentaje: Double? get() =
        if (dosisVencidas == 0) null else dosisTomadas * 100.0 / dosisVencidas
}

data class HistoryData(val dosis: List<DoseEvent>, val adherencia: Adherence)
