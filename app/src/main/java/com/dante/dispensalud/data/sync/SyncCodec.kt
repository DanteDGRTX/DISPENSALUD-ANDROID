package com.dante.dispensalud.data.sync

import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.mapper.*
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.sync.*
import java.time.*
import org.json.JSONArray
import org.json.JSONObject

internal class SyncProblem(val reason: SyncError) : Exception("Sincronización: $reason")
internal data class CloudDocument(val collection: SyncCollection, val id: String, val payload: String,
    val deleted: Boolean, val version: Long, val mutationId: String, val updateTime: String)

/** Formato remoto v1. Las URI de fotos pertenecen al teléfono y nunca se exportan. */
internal object SyncCodec {
    fun patient(p: Patient) = JSONObject().put("nombre", p.nombre).put("edad", p.edad)
        .put("foto", JSONObject.NULL).put("notas", p.notas).put("contactoEmergencia", p.contactoEmergencia).toString()
    fun treatment(t: Treatment) = JSONObject().put("patientId", t.patientId).put("medicamento", t.medicamento)
        .put("dosis", t.dosis).put("horarios", JSONArray(t.horarios.map { it.toString() }))
        .put("compartimento", t.compartimento).put("fechaInicio", t.fechaInicio.toEpochDay())
        .put("fechaFin", t.fechaFin?.toEpochDay() ?: JSONObject.NULL).put("activo", t.activo)
        .apply { if (t.scheduleRevision != 0L) put("scheduleRevision",t.scheduleRevision) }.toString()
    fun dose(d: DoseEvent) = JSONObject().put("patientId", d.patientId).put("treatmentId", d.treatmentId)
        .put("fechaHoraProgramada", d.fechaHoraProgramada.toEpochMilli())
        .put("fechaHoraReal", d.fechaHoraReal?.toEpochMilli() ?: JSONObject.NULL).put("estado", d.estado.name)
        .apply { if(d.origin != DoseOrigin.LEGACY || d.recordSource != null) {
            put("origin",d.origin.name); put("planKey",d.planKey)
            put("recordSource",d.recordSource?.name ?: JSONObject.NULL); put("recordedAt",d.recordedAt?.toEpochMilli() ?: JSONObject.NULL)
        }; if(d.retiredByPlanKey != null) put("retiredByPlanKey",d.retiredByPlanKey) }.toString()
    fun alert(a: AppAlert) = JSONObject().put("patientId", a.patientId).put("tipo", a.tipo.name)
        .put("mensaje", a.mensaje).put("fecha", a.fecha.toEpochMilli()).put("leida", a.leida).toString()
    fun profile(p: PresentationProfile) = JSONObject().put("profile", p.label).toString()
    fun profileValue(payload: String): PresentationProfile = PresentationProfile.fromStored(JSONObject(payload).text("profile"))
        ?: throw SyncProblem(SyncError.INVALID_DATA)

    fun canonical(kind: SyncCollection, id: String, payload: String): String {
        validate(kind, id, payload)
        val b = JSONObject(payload)
        return when (kind) {
            SyncCollection.PATIENTS -> patient(toPatient(id,b))
            SyncCollection.TREATMENTS -> treatment(toTreatment(id,b))
            SyncCollection.DOSES -> dose(toDose(id,b))
            SyncCollection.ALERTS -> alert(toAlert(id,b))
            SyncCollection.PROFILE -> profile(profileValue(payload))
        }
    }
    fun value(kind: SyncCollection, id: String, payload: String): SyncValue {
        validate(kind,id,payload)
        val b=JSONObject(payload)
        return when(kind) {
            SyncCollection.PATIENTS -> SyncValue.PatientValue(toPatient(id,b))
            SyncCollection.TREATMENTS -> SyncValue.TreatmentValue(toTreatment(id,b))
            SyncCollection.DOSES -> SyncValue.DoseValue(toDose(id,b))
            SyncCollection.ALERTS -> SyncValue.AlertValue(toAlert(id,b))
            SyncCollection.PROFILE -> SyncValue.ProfileValue(profileValue(payload))
        }
    }

    fun validate(kind: SyncCollection, id: String, payload: String) {
        validId(id)
        val b = JSONObject(payload)
        val expected = when (kind) {
            SyncCollection.PATIENTS -> setOf("nombre", "edad", "foto", "notas", "contactoEmergencia")
            SyncCollection.TREATMENTS -> setOf("patientId", "medicamento", "dosis", "horarios", "compartimento", "fechaInicio", "fechaFin", "activo")
            SyncCollection.DOSES -> setOf("patientId", "treatmentId", "fechaHoraProgramada", "fechaHoraReal", "estado")
            SyncCollection.ALERTS -> setOf("patientId", "tipo", "mensaje", "fecha", "leida")
            SyncCollection.PROFILE -> setOf("profile")
        }
        val optional = when(kind) {
            SyncCollection.TREATMENTS -> setOf("scheduleRevision")
            SyncCollection.DOSES -> setOf("origin","planKey","recordSource","recordedAt")
            else -> emptySet()
        }
        val keys = b.keys().asSequence().toSet()
        val allowed = expected + optional + if(kind == SyncCollection.DOSES) setOf("retiredByPlanKey") else emptySet()
        require(keys.containsAll(expected) && allowed.containsAll(keys))
        if(b.has("retiredByPlanKey")) require(b.has("origin"))
        if(kind == SyncCollection.DOSES) require(keys.intersect(optional).isEmpty() || keys.containsAll(optional))
        when (kind) {
            SyncCollection.PATIENTS -> { require(b.isNull("foto")); toPatient(id, b) }
            SyncCollection.TREATMENTS -> { validId(b.text("patientId")); toTreatment(id, b) }
            SyncCollection.DOSES -> { validId(b.text("patientId")); validId(b.text("treatmentId")); toDose(id, b) }
            SyncCollection.ALERTS -> { validId(b.text("patientId")); toAlert(id, b) }
            SyncCollection.PROFILE -> { require(id == "presentation"); profileValue(payload) }
        }
    }

    fun validId(id: String) { DataConventions.validateId(id); require(!id.startsWith("demo-", ignoreCase = true)) }
    private fun JSONObject.text(k: String) = get(k).let { require(it is String); it }
    private fun JSONObject.number(k: String): Long = get(k).let { require(it is Int || it is Long); (it as Number).toLong() }
    private fun JSONObject.flag(k: String) = get(k).let { require(it is Boolean); it }
    private fun toPatient(id: String, b: JSONObject) = Patient(id, b.text("nombre"), b.number("edad").toIntExact(),
        null, b.text("notas"), b.text("contactoEmergencia"))
    private fun toTreatment(id: String, b: JSONObject): Treatment {
        val times = b.getJSONArray("horarios")
        return Treatment(id, b.text("patientId"), b.text("medicamento"), b.text("dosis"),
            (0 until times.length()).map { index ->
                val value = times.get(index); require(value is String && value.matches(Regex("([01][0-9]|2[0-3]):[0-5][0-9]")))
                LocalTime.parse(value)
            }, b.number("compartimento").toIntExact(), LocalDate.ofEpochDay(b.number("fechaInicio")),
            if (b.isNull("fechaFin")) null else LocalDate.ofEpochDay(b.number("fechaFin")), b.flag("activo"),
            if(b.has("scheduleRevision")) b.number("scheduleRevision") else 0)
    }
    private fun toDose(id: String, b: JSONObject) = DoseEvent(id, b.text("treatmentId"), b.text("patientId"),
        Instant.ofEpochMilli(b.number("fechaHoraProgramada")), if (b.isNull("fechaHoraReal")) null else Instant.ofEpochMilli(b.number("fechaHoraReal")),
        DoseStatus.valueOf(b.text("estado")), if(b.has("origin")) DoseOrigin.valueOf(b.text("origin")) else DoseOrigin.LEGACY,
        if(b.has("planKey")) b.text("planKey") else "",
        if(!b.has("recordSource") || b.isNull("recordSource")) null else DoseRecordSource.valueOf(b.text("recordSource")),
        if(!b.has("recordedAt") || b.isNull("recordedAt")) null else Instant.ofEpochMilli(b.number("recordedAt")),
        if(b.has("retiredByPlanKey")) b.text("retiredByPlanKey") else null)
    private fun toAlert(id: String, b: JSONObject) = AppAlert(id, b.text("patientId"), AlertType.valueOf(b.text("tipo")),
        b.text("mensaje"), Instant.ofEpochMilli(b.number("fecha")), b.flag("leida"))
    private fun Long.toIntExact(): Int { require(this in Int.MIN_VALUE..Int.MAX_VALUE); return toInt() }

    suspend fun snapshot(db: AppDatabase, kind: SyncCollection, id: String): String = when (kind) {
        SyncCollection.PATIENTS -> patient(requireNotNull(db.patientDao().find(id)).toDomain())
        SyncCollection.TREATMENTS -> treatment(requireNotNull(db.treatmentDao().find(id)).toDomain())
        SyncCollection.DOSES -> dose(requireNotNull(db.doseDao().find(id)).toDomain())
        SyncCollection.ALERTS -> alert(requireNotNull(db.alertDao().find(id)).toDomain())
        SyncCollection.PROFILE -> error("El perfil usa su puente de preferencias")
    }
    suspend fun apply(db: AppDatabase, kind: SyncCollection, id: String, payload: String) {
        validate(kind, id, payload)
        val b = JSONObject(payload)
        when (kind) {
            SyncCollection.PATIENTS -> {
                val old = db.patientDao().find(id)
                val p = toPatient(id, b).copy(foto = old?.foto).toEntity()
                if (old == null) db.patientDao().insert(p) else db.patientDao().update(p)
            }
            SyncCollection.TREATMENTS -> {
                val old = db.treatmentDao().find(id); val t = toTreatment(id, b).toEntity()
                require(old == null || old.patientId == t.patientId)
                if (old == null) db.treatmentDao().insert(t) else db.treatmentDao().update(t)
            }
            SyncCollection.DOSES -> {
                val old = db.doseDao().find(id); val d = toDose(id, b).toEntity()
                require(db.treatmentDao().find(d.treatmentId)?.patientId == d.patientId)
                require(old == null || (old.patientId == d.patientId && old.treatmentId == d.treatmentId && old.fechaHoraProgramada == d.fechaHoraProgramada))
                if (old == null) db.doseDao().insertRemote(d) else db.doseDao().update(d)
            }
            SyncCollection.ALERTS -> {
                val old = db.alertDao().find(id); val a = toAlert(id, b).toEntity()
                require(old == null || old.patientId == a.patientId)
                if (old == null) db.alertDao().insert(a) else db.alertDao().update(a)
            }
            SyncCollection.PROFILE -> Unit
        }
    }
}
