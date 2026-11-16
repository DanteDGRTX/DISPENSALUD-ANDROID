package com.dante.dispensalud.domain.model

import java.security.MessageDigest
import java.time.Instant

data class DoseGenerationPolicy(val days: Int = 7) { init { require(days in 1..30) } }

object DoseScheduleIdentity {
    fun hash(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    fun planKey(t: Treatment): String = hash(listOf("v1",t.id,t.patientId,t.scheduleRevision,
        t.fechaInicio.toEpochDay(),t.fechaFin?.toEpochDay() ?: "",t.activo,
        t.horarios.sorted().joinToString(",")).joinToString("|"))
    fun eventId(treatmentId: String, at: Instant, planKey: String) = "dose-" + hash("v1|$treatmentId|${at.toEpochMilli()}|$planKey")
    fun sameSchedule(a: Treatment, b: Treatment) = a.patientId == b.patientId && a.horarios.toSet() == b.horarios.toSet() &&
        a.fechaInicio == b.fechaInicio && a.fechaFin == b.fechaFin && a.activo == b.activo
}
