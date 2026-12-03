package com.dante.dispensalud.data.repository

import androidx.room.withTransaction
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.mapper.*
import com.dante.dispensalud.data.remote.RemoteDataSource
import com.dante.dispensalud.data.sync.SyncRecord
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.repository.*
import com.dante.dispensalud.domain.sync.SyncCollection
import java.time.ZoneId
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

@Singleton
class RoomPatientRepository @Inject constructor(private val db: AppDatabase) : PatientRepository {
    override fun observeAll() = db.patientDao().observeAll().map { rows -> rows.map { it.toDomain() } }.asResult()
    override suspend fun create(patient: Patient) = repositoryResult {
        val snapshot = patient.toEntity().toDomain()
        db.withTransaction {
            require(db.syncDao().find(SyncCollection.PATIENTS.path, snapshot.id)?.deleted != true) { "Una baja no puede resucitarse" }
            db.patientDao().insert(snapshot.toEntity())
        }
    }
    override suspend fun update(patient: Patient) = repositoryResult {
        val snapshot = patient.toEntity().toDomain()
        db.withTransaction {
            require(db.syncDao().find(SyncCollection.PATIENTS.path, snapshot.id)?.deleted != true) { "El paciente ya fue dado de baja" }
            if (db.patientDao().update(snapshot.toEntity()) == 0) missing()
        }
    }
    override suspend fun delete(patientId: String) = repositoryResult {
        DataConventions.validateId(patientId)
        db.withTransaction {
            db.patientDao().find(patientId) ?: missing()
            val dao = db.syncDao()
            if (dao.find(SyncCollection.PATIENTS.path, patientId)?.deleted == true) return@withTransaction
            suspend fun markLocalDeleted(kind: SyncCollection, id: String) {
                val old = dao.find(kind.path, id)
                if (old?.deleted == true) return
                dao.put(
                    SyncRecord(
                        collection = kind.path,
                        id = id,
                        payload = old?.payload ?: "{}",
                        deleted = true,
                        mutationId = UUID.randomUUID().toString(),
                        baseVersion = old?.baseVersion ?: 0L,
                        updateTime = old?.updateTime,
                        dirty = false,
                        conflictPayload = null,
                        conflictDeleted = false,
                    ),
                )
            }
            val treatmentIds = db.treatmentDao().snapshot().filter { it.patientId == patientId }.map { it.id }
            db.doseDao().snapshot().filter { it.patientId == patientId || it.treatmentId in treatmentIds }.forEach {
                markLocalDeleted(SyncCollection.DOSES, it.id)
            }
            db.alertDao().snapshot().filter { it.patientId == patientId }.forEach {
                markLocalDeleted(SyncCollection.ALERTS, it.id)
            }
            treatmentIds.forEach { markLocalDeleted(SyncCollection.TREATMENTS, it) }
            markLocalDeleted(SyncCollection.PATIENTS, patientId)
        }
        Unit
    }
}

@Singleton
class RoomTreatmentRepository @Inject constructor(private val db: AppDatabase) : TreatmentRepository {
    override fun observeAll(patientId: String?) = flow {
        patientId?.let(DataConventions::validateId)
        emitAll(db.treatmentDao().observeAll(patientId).map { rows -> rows.map { it.toDomain() } })
    }.asResult()

    override suspend fun create(treatment: Treatment) = repositoryResult {
        val snapshot = treatment.toEntity().toDomain()
        db.withTransaction {
            require(db.syncDao().find(SyncCollection.PATIENTS.path, snapshot.patientId)?.deleted != true) { "El paciente ya fue dado de baja" }
            require(db.syncDao().find(SyncCollection.TREATMENTS.path, snapshot.id)?.deleted != true) { "Una baja no puede resucitarse" }
            db.treatmentDao().insert(snapshot.toEntity())
        }
    }

    override suspend fun update(treatment: Treatment) = repositoryResult {
        val snapshot = treatment.toEntity().toDomain()
        db.withTransaction {
            val existing = db.treatmentDao().find(snapshot.id) ?: missing()
            require(existing.patientId == snapshot.patientId) { "No se puede cambiar el paciente de un tratamiento" }
            require(db.syncDao().find(SyncCollection.PATIENTS.path, snapshot.patientId)?.deleted != true &&
                db.syncDao().find(SyncCollection.TREATMENTS.path, snapshot.id)?.deleted != true) { "El registro ya fue dado de baja" }
            val old = existing.toDomain()
            val revision = if (DoseScheduleIdentity.sameSchedule(old,snapshot)) old.scheduleRevision else old.scheduleRevision + 1
            db.treatmentDao().update(snapshot.copy(scheduleRevision = revision).toEntity())
            Unit
        }
    }
}

@Singleton
class RoomDoseRepository @Inject constructor(
    private val db: AppDatabase,
    private val zone: ZoneId,
    private val clock: Clock = Clock.systemUTC(),
) : DoseRepository {
    override fun observeAll(filter: HistoryFilter) = db.doseDao().observeAll(
        patientId = filter.patientId,
        fromMillis = filter.desde?.atStartOfDay(zone)?.toInstant()?.toEpochMilli(),
        untilMillis = filter.hasta?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli(),
        status = filter.estado?.name,
    ).map { rows -> rows.map { it.toDomain() } }.asResult()

    override suspend fun create(dose: DoseEvent) = repositoryResult {
        val snapshot = dose.toEntity().toDomain()
        db.withTransaction {
            val treatment = db.treatmentDao().find(snapshot.treatmentId)?.toDomain() ?: missing()
            require(treatment.patientId == snapshot.patientId) { "El tratamiento pertenece a otro paciente" }
            require(db.syncDao().find(SyncCollection.DOSES.path, snapshot.id)?.deleted != true &&
                db.syncDao().find(SyncCollection.PATIENTS.path, snapshot.patientId)?.deleted != true &&
                db.syncDao().find(SyncCollection.TREATMENTS.path, snapshot.treatmentId)?.deleted != true) { "El paciente o tratamiento ya fue dado de baja" }
            val dateTime = snapshot.fechaHoraProgramada.atZone(zone)
            require(!dateTime.toLocalDate().isBefore(treatment.fechaInicio) &&
                (treatment.fechaFin == null || !dateTime.toLocalDate().isAfter(treatment.fechaFin))) {
                "Dosis fuera de las fechas del tratamiento"
            }
            require(dateTime.toLocalTime() in treatment.horarios) { "Dosis fuera de los horarios del tratamiento" }
            db.doseDao().insert(snapshot.toEntity())
        }
    }

    override suspend fun update(dose: DoseEvent) = repositoryResult {
        val snapshot = dose.toEntity().toDomain()
        db.withTransaction {
            val existing = db.doseDao().find(snapshot.id) ?: missing()
            require(existing.patientId == snapshot.patientId && existing.treatmentId == snapshot.treatmentId &&
                existing.fechaHoraProgramada == snapshot.fechaHoraProgramada && existing.origin == snapshot.origin.name && existing.planKey == snapshot.planKey) {
                "Solo se pueden editar el estado y la hora real de una dosis"
            }
            require(db.syncDao().find(SyncCollection.DOSES.path, snapshot.id)?.deleted != true &&
                db.syncDao().find(SyncCollection.PATIENTS.path, snapshot.patientId)?.deleted != true &&
                db.syncDao().find(SyncCollection.TREATMENTS.path, snapshot.treatmentId)?.deleted != true) {
                "El registro ya fue dado de baja"
            }
            db.doseDao().update(snapshot.toEntity())
            Unit
        }
    }
    override suspend fun recordManual(id: String, takenAt: java.time.Instant?, omitted: Boolean) = repositoryResult {
        db.withTransaction {
            val old = db.doseDao().find(id)?.toDomain() ?: missing()
            val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
            require(old.estado == DoseStatus.PENDING) { "Esta dosis ya tiene un registro; vuelve a consultar" }
            require(!old.fechaHoraProgramada.isAfter(now)) { "No se puede confirmar una dosis futura" }
            require(db.syncDao().find("doseEvents",id)?.deleted != true && db.syncDao().find("patients",old.patientId)?.deleted != true &&
                db.syncDao().find("treatments",old.treatmentId)?.deleted != true) { "El registro ya fue dado de baja" }
            require(if(omitted) takenAt == null else takenAt != null && !takenAt.isAfter(now)) { "La hora real debe existir y no puede estar en el futuro" }
            require(db.doseDao().snapshot().none { it.id != id && it.treatmentId == old.treatmentId &&
                it.fechaHoraProgramada == old.fechaHoraProgramada && it.estado != com.dante.dispensalud.data.local.StoredDoseStatus.PENDING &&
                db.syncDao().find("doseEvents",it.id)?.deleted != true }) { "Ya existe un resultado para esta ocurrencia" }
            val status = if(omitted) DoseStatus.MISSED else if(requireNotNull(takenAt).isAfter(old.fechaHoraProgramada)) DoseStatus.LATE else DoseStatus.TAKEN
            db.doseDao().update(old.copy(estado=status,fechaHoraReal=takenAt,recordSource=DoseRecordSource.MANUAL,recordedAt=now).toEntity())
        }
        Unit
    }
}

@Singleton
class RoomDeviceRepository @Inject constructor(
    private val db: AppDatabase,
    private val remote: RemoteDataSource,
) : DeviceRepository {
    override fun observe(patientId: String) = flow {
        DataConventions.validateId(patientId)
        emitAll(db.deviceDao().observe(patientId).map { it?.toDomain() })
    }.asResult()

    override suspend fun save(device: DeviceStatus) = repositoryResult {
        val snapshot = device.toEntity().toDomain()
        db.withTransaction { saveValidated(snapshot) }
    }

    private suspend fun saveValidated(device: DeviceStatus) {
        require(db.syncDao().find(SyncCollection.PATIENTS.path, device.patientId)?.deleted != true) { "El paciente ya fue dado de baja" }
        val existing = db.deviceDao().findForPatient(device.patientId)
        val sameId = db.deviceDao().find(device.id)
        require(sameId == null || sameId.patientId == device.patientId) { "El dispositivo pertenece a otro paciente" }
        require(existing == null || existing.id == device.id) { "El paciente ya tiene otro dispositivo" }
        require(existing == null || !device.ultimaSincronizacion.isBefore(existing.ultimaSincronizacion)) {
            "El estado remoto es anterior al estado guardado"
        }
        db.deviceDao().save(device.toEntity())
    }

    override suspend fun refresh(patientId: String): AppResult<Unit> = repositoryResult {
        DataConventions.validateId(patientId)
        val current = db.deviceDao().findForPatient(patientId)?.toDomain() ?: missing()
        when (val result = remote.fetchDeviceStatus(current)) {
            is AppResult.Failure -> throw RepositoryException(result.error)
            is AppResult.Success -> {
                val updated = result.data.toEntity().toDomain()
                require(updated.id == current.id && updated.patientId == patientId) { "Identidad remota inválida" }
                db.withTransaction { saveValidated(updated) }
            }
        }
    }
}

@Singleton
class RoomAlertRepository @Inject constructor(private val db: AppDatabase) : AlertRepository {
    override fun observeAll(patientId: String?) = flow {
        patientId?.let(DataConventions::validateId)
        emitAll(db.alertDao().observeAll(patientId).map { rows -> rows.map { it.toDomain() } })
    }.asResult()

    override suspend fun create(alert: AppAlert) = repositoryResult {
        val snapshot = alert.toEntity().toDomain()
        db.withTransaction {
            require(db.syncDao().find(SyncCollection.ALERTS.path, snapshot.id)?.deleted != true &&
                db.syncDao().find(SyncCollection.PATIENTS.path, snapshot.patientId)?.deleted != true) { "El paciente ya fue dado de baja" }
            db.alertDao().insert(snapshot.toEntity())
        }
    }

    override suspend fun markRead(id: String) = repositoryResult {
        DataConventions.validateId(id)
        db.withTransaction {
            val existing = db.alertDao().find(id) ?: missing()
            require(db.syncDao().find(SyncCollection.ALERTS.path, id)?.deleted != true &&
                db.syncDao().find(SyncCollection.PATIENTS.path, existing.patientId)?.deleted != true) { "La alerta ya fue dada de baja" }
            if (db.alertDao().markRead(id) == 0) missing()
        }
    }
}
