package com.dante.dispensalud.data.sync

import androidx.room.withTransaction
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.domain.auth.ProfilePreferences
import com.dante.dispensalud.domain.sync.*
import java.util.UUID
import org.json.JSONObject

/** La mutación y su cola se confirman en la misma transacción Room de la cuenta. */
internal class SyncJournal(val db: AppDatabase, private val uid: String, private val profiles: ProfilePreferences? = null) {
    private val dao get() = db.syncDao()

    suspend fun bootstrap() = db.withTransaction {
        require(!db.seedMarkerDao().exists("demo-v1")) { "No se sincroniza una base de demostración" }
        val ids = mapOf(
            SyncCollection.PATIENTS to db.patientDao().snapshot().map { it.id },
            SyncCollection.TREATMENTS to db.treatmentDao().snapshot().map { it.id },
            SyncCollection.DOSES to db.doseDao().snapshot().map { it.id },
            SyncCollection.ALERTS to db.alertDao().snapshot().map { it.id })
        ids.values.flatten().forEach(SyncCodec::validId)
        for ((kind, entries) in ids) for (id in entries) if (dao.find(kind.path, id) == null) enqueue(kind, id)
        reconcileProfile()
    }

    suspend fun enqueue(kind: SyncCollection, id: String, deleted: Boolean = false) {
        val old = dao.find(kind.path, id)
        if (deleted && old?.deleted == true) return
        require(deleted || old?.deleted != true) { "Una baja no puede resucitarse" }
        val payload = SyncCodec.snapshot(db, kind, id)
        record(kind, id, payload, deleted)
    }

    private suspend fun record(kind: SyncCollection, id: String, payload: String, deleted: Boolean = false) {
        SyncCodec.validate(kind, id, payload)
        val body = JSONObject(payload)
        if (!deleted && body.has("patientId")) {
            require(dao.find(SyncCollection.PATIENTS.path, body.getString("patientId"))?.deleted != true)
            if (body.has("treatmentId")) require(dao.find(SyncCollection.TREATMENTS.path, body.getString("treatmentId"))?.deleted != true)
        }
        val old = dao.find(kind.path, id)
        dao.put(SyncRecord(kind.path, id, payload, deleted, UUID.randomUUID().toString(), old?.baseVersion ?: 0,
            old?.updateTime, true, if (deleted) null else old?.conflictPayload, if (deleted) false else old?.conflictDeleted ?: false))
    }

    suspend fun reconcileProfile() {
        val profile = profiles?.read(uid) ?: return
        val old = dao.find(SyncCollection.PROFILE.path, "presentation")
        if (old == null || SyncCodec.profileValue(old.payload) != profile) record(SyncCollection.PROFILE, "presentation", SyncCodec.profile(profile))
    }

    suspend fun accept(remote: CloudDocument) {
        SyncCodec.validate(remote.collection, remote.id, remote.payload)
        val old = dao.find(remote.collection.path, remote.id)
        if (old != null && remote.version < old.baseVersion) return
        require(old?.deleted != true || old.dirty || remote.deleted) { "Baja remota incoherente" }
        if (old?.dirty == true) {
            if (old.mutationId == remote.mutationId || (old.deleted && remote.deleted) || (old.payload == remote.payload && old.deleted == remote.deleted)) {
                dao.put(old.copy(baseVersion = remote.version, updateTime = remote.updateTime, mutationId = remote.mutationId, dirty = false,
                    conflictPayload = null, conflictDeleted = false))
            } else if (remote.deleted) {
                // Una baja remota prevalece, pero la edición local se conserva para revisión.
                dao.put(old.copy(deleted = true, dirty = false, baseVersion = remote.version, updateTime = remote.updateTime,
                    conflictPayload = remote.payload, conflictDeleted = true))
            } else if (old.deleted) {
                dao.put(old.copy(baseVersion = remote.version, updateTime = remote.updateTime))
            } else if (remote.version > old.baseVersion) {
                dao.put(old.copy(baseVersion = remote.version, updateTime = remote.updateTime,
                    conflictPayload = remote.payload, conflictDeleted = false))
            }
            return
        }
        if (old?.conflictPayload != null) return
        if (old != null && remote.version == old.baseVersion) return
        SyncCodec.apply(db, remote.collection, remote.id, remote.payload)
        dao.put(SyncRecord(remote.collection.path, remote.id, remote.payload, remote.deleted, remote.mutationId,
            remote.version, remote.updateTime, false))
        if (remote.collection == SyncCollection.PROFILE && !remote.deleted) {
            val expected = old?.let { SyncCodec.profileValue(it.payload) }
            profiles?.compareAndSet(uid, expected, SyncCodec.profileValue(remote.payload))
            reconcileProfile()
        }
    }

    suspend fun acknowledge(sent: SyncRecord, remote: CloudDocument) = db.withTransaction {
        val current = dao.find(sent.collection, sent.id) ?: return@withTransaction
        if (remote.version >= current.baseVersion) dao.put(current.copy(baseVersion = remote.version, updateTime = remote.updateTime,
            dirty = current.mutationId != sent.mutationId))
    }

    suspend fun conflicts(): List<SyncConflict> = dao.all().filter { it.conflictPayload != null }.map {
        val kind=SyncCollection.entries.first { kind -> kind.path == it.collection }
        SyncConflict(kind, it.id, it.conflictDeleted, SyncCodec.value(kind,it.id,it.payload), SyncCodec.value(kind,it.id,requireNotNull(it.conflictPayload)))
    }

    suspend fun resolve(kind: SyncCollection, id: String, resolution: ConflictResolution) = db.withTransaction {
        val row = requireNotNull(dao.find(kind.path, id)); val remote = requireNotNull(row.conflictPayload)
        when (resolution) {
            ConflictResolution.KEEP_LOCAL -> {
                require(!row.conflictDeleted) { "Una baja remota no puede resucitarse" }
                dao.put(row.copy(mutationId = UUID.randomUUID().toString(), dirty = true, conflictPayload = null))
            }
            ConflictResolution.USE_REMOTE -> {
                SyncCodec.apply(db, kind, id, remote)
                dao.put(row.copy(payload = remote, deleted = row.conflictDeleted, dirty = false, conflictPayload = null, conflictDeleted = false))
                if (kind == SyncCollection.PROFILE) profiles?.save(uid, SyncCodec.profileValue(remote))
            }
        }
    }

    suspend fun delete(kind: SyncCollection, id: String) = db.withTransaction {
        require(kind != SyncCollection.PROFILE) { "El perfil se modifica mediante su preferencia" }
        val patient = id.takeIf { kind == SyncCollection.PATIENTS }
        val treatmentIds = if (patient != null) db.treatmentDao().snapshot().filter { it.patientId == patient }.map { it.id }
            else if (kind == SyncCollection.TREATMENTS) listOf(id) else emptyList()
        db.doseDao().snapshot().filter { it.patientId == patient || it.treatmentId in treatmentIds }.forEach { enqueue(SyncCollection.DOSES, it.id, true) }
        if (patient != null) {
            db.alertDao().snapshot().filter { it.patientId == patient }.forEach { enqueue(SyncCollection.ALERTS, it.id, true) }
            treatmentIds.forEach { enqueue(SyncCollection.TREATMENTS, it, true) }
        }
        enqueue(kind, id, true)
    }
}
