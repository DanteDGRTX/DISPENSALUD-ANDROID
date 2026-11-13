package com.dante.dispensalud.data.repository

import androidx.room.withTransaction
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.mapper.*
import com.dante.dispensalud.data.remote.RemoteDataSource
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.repository.*
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

@Singleton
class RoomPatientRepository @Inject constructor(private val db: AppDatabase) : PatientRepository {
    override fun observeAll() = db.patientDao().observeAll().map { rows -> rows.map { it.toDomain() } }.asResult()
    override suspend fun create(patient: Patient) = repositoryResult {
        db.patientDao().insert(patient.toEntity().toDomain().toEntity())
    }
    override suspend fun update(patient: Patient) = repositoryResult {
        if (db.patientDao().update(patient.toEntity().toDomain().toEntity()) == 0) missing()
    }
}

@Singleton
class RoomTreatmentRepository @Inject constructor(private val db: AppDatabase) : TreatmentRepository {
    override fun observeAll(patientId: String?) = flow {
        patientId?.let(DataConventions::validateId)
        emitAll(db.treatmentDao().observeAll(patientId).map { rows -> rows.map { it.toDomain() } })
    }.asResult()

    override suspend fun create(treatment: Treatment) = repositoryResult {
        db.treatmentDao().insert(treatment.toEntity().toDomain().toEntity())
    }

    override suspend fun update(treatment: Treatment) = repositoryResult {
        val snapshot = treatment.toEntity().toDomain()
        db.withTransaction {
            val existing = db.treatmentDao().find(snapshot.id) ?: missing()
            require(existing.patientId == snapshot.patientId) { "No se puede cambiar el paciente de un tratamiento" }
            db.treatmentDao().update(snapshot.toEntity())
            Unit
        }
    }
}

@Singleton
class RoomDoseRepository @Inject constructor(
    private val db: AppDatabase,
    private val zone: ZoneId,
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
                existing.fechaHoraProgramada == snapshot.fechaHoraProgramada) {
                "Solo se pueden editar el estado y la hora real de una dosis"
            }
            db.doseDao().update(snapshot.toEntity())
            Unit
        }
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
        db.alertDao().insert(alert.toEntity().toDomain().toEntity())
    }

    override suspend fun markRead(id: String) = repositoryResult {
        DataConventions.validateId(id)
        if (db.alertDao().markRead(id) == 0) missing()
    }
}
