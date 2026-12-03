package com.dante.dispensalud.domain.model

import com.dante.dispensalud.domain.AppResult
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate

/** Only aggregate counts leave the device; no names, images, drugs or contacts. */
data class CareSnapshot(
    val patientId: String, val date: LocalDate, val activeTreatments: Int,
    val due: Int, val taken: Int, val missed: Int, val pending: Int, val unreadAlerts: Int,
) {
    val fingerprint: String get() = MessageDigest.getInstance("SHA-256")
        .digest(listOf(patientId,date,activeTreatments,due,taken,missed,pending,unreadAlerts).joinToString("|").toByteArray())
        .joinToString("") { "%02x".format(it.toInt() and 255) }
}

data class CareSummary(val text: String, val provider: String, val generatedAt: Instant, val fingerprint: String)

fun interface CareSummaryRepository {
    suspend fun summarize(snapshot: CareSnapshot): AppResult<CareSummary?>
}

object UnavailableCareSummaryRepository : CareSummaryRepository {
    override suspend fun summarize(snapshot: CareSnapshot): AppResult<CareSummary?> = AppResult.Failure(
        com.dante.dispensalud.domain.AppError(com.dante.dispensalud.domain.ErrorCode.REMOTE,
            "El resumen con IA no está configurado. El registro manual sigue disponible."))
}
