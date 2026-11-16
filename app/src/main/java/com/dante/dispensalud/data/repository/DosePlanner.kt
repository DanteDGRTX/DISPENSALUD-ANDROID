package com.dante.dispensalud.data.repository

import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.mapper.*
import com.dante.dispensalud.domain.model.*
import java.time.Clock
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Se ejecuta dentro de la transacción del llamador. Nunca inventa resultados ni pasado. */
internal class DosePlanner(
    private val db: AppDatabase,
    private val clock: Clock,
    private val zone: ZoneId,
    private val policy: DoseGenerationPolicy,
    private val changed: suspend (String, Boolean) -> Unit,
) {
    suspend fun reconcile() {
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        val end = now.atZone(zone).plusDays(policy.days.toLong()).toInstant()
        val records = db.syncDao().all().associateBy { it.collection to it.id }
        val retired = records.values.filter { it.deleted }.map { it.collection to it.id }.toMutableSet()
        fun deleted(kind: String, id: String) = kind to id in retired
        val rows = db.doseDao().snapshot().map { it.toDomain() }.toMutableList()
        for (t in db.treatmentDao().snapshot().map { it.toDomain() }) {
            if (deleted("patients",t.patientId) || deleted("treatments",t.id) ||
                records["treatments" to t.id]?.conflictPayload != null) continue
            val key = DoseScheduleIdentity.planKey(t)
            fun inSchedule(d: DoseEvent): Boolean {
                val at=d.fechaHoraProgramada.atZone(zone)
                return t.activo && at.toLocalTime() in t.horarios && at.toLocalDate() >= t.fechaInicio &&
                    (t.fechaFin == null || at.toLocalDate() <= t.fechaFin)
            }
            // Los horarios que siguen siendo válidos mantienen su ID aunque cambie otra hora del plan.
            for (d in rows.filter { it.treatmentId == t.id && it.origin == DoseOrigin.GENERATED &&
                    it.estado == DoseStatus.PENDING && it.fechaHoraProgramada >= now &&
                    !inSchedule(it) && !deleted("doseEvents",it.id) }) {
                changed(d.id, true)
                retired += "doseEvents" to d.id
            }
            if (!t.activo) continue
            // Dos versiones de agenda recibidas pueden coincidir en un horario: converge a un solo pendiente.
            val occurrences=rows.filter { it.treatmentId == t.id && it.fechaHoraProgramada >= now && !deleted("doseEvents",it.id) }.groupBy { it.fechaHoraProgramada }
            for(group in occurrences.values) {
                val pending=group.filter { it.origin == DoseOrigin.GENERATED && it.estado == DoseStatus.PENDING }.sortedBy { it.id }
                val losers=if(group.any { it.origin != DoseOrigin.GENERATED || it.estado != DoseStatus.PENDING }) pending else pending.drop(1)
                for(d in losers) { changed(d.id,true);retired += "doseEvents" to d.id }
            }
            var date = maxOf(t.fechaInicio, now.atZone(zone).toLocalDate())
            val last = minOf(t.fechaFin ?: end.atZone(zone).toLocalDate(), end.atZone(zone).toLocalDate())
            while (date <= last) {
                for (time in t.horarios.sorted()) {
                    val scheduled = date.atTime(time).atZone(zone).toInstant()
                    if (scheduled < now || scheduled >= end) continue
                    val id = DoseScheduleIdentity.eventId(t.id, scheduled, key)
                    if (rows.any { it.id == id } || records.containsKey("doseEvents" to id)) continue
                    // Una baja explícita en esta agenda no reaparece al extender el horizonte.
                    if(rows.any { it.treatmentId == t.id && it.fechaHoraProgramada == scheduled && deleted("doseEvents",it.id) &&
                            (it.origin != DoseOrigin.GENERATED || it.retiredByPlanKey == null || it.retiredByPlanKey == key) }) continue
                    if (rows.any { it.treatmentId == t.id && it.fechaHoraProgramada == scheduled &&
                            !deleted("doseEvents",it.id) }) continue
                    val dose = DoseEvent(id,t.id,t.patientId,scheduled,origin=DoseOrigin.GENERATED,planKey=key)
                    db.doseDao().insert(dose.toEntity())
                    rows += dose
                    changed(id, false)
                }
                date = date.plusDays(1)
            }
        }
    }
}
