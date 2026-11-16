package com.dante.dispensalud.data.mapper

import com.dante.dispensalud.data.local.*
import com.dante.dispensalud.domain.model.*

fun PatientEntity.toDomain() = Patient(id, nombre, edad, foto, notas, contactoEmergencia)
fun Patient.toEntity() = PatientEntity(id, nombre, edad, foto, notas, contactoEmergencia)
fun TreatmentEntity.toDomain() = Treatment(id, patientId, medicamento, dosis, horarios.toList(), compartimento, fechaInicio, fechaFin, activo, scheduleRevision)
fun Treatment.toEntity() = TreatmentEntity(id, patientId, medicamento, dosis, horarios.toList(), compartimento, fechaInicio, fechaFin, activo, scheduleRevision)
fun DoseEventEntity.toDomain() = DoseEvent(id, treatmentId, patientId, fechaHoraProgramada, fechaHoraReal, DoseStatus.valueOf(estado.name),
    DoseOrigin.valueOf(origin),planKey,recordSource?.let(DoseRecordSource::valueOf),recordedAt,retiredByPlanKey)
fun DoseEvent.toEntity() = DoseEventEntity(id, treatmentId, patientId, fechaHoraProgramada, fechaHoraReal, StoredDoseStatus.valueOf(estado.name),origin.name,planKey,recordSource?.name,recordedAt,retiredByPlanKey)
fun DeviceStatusEntity.toDomain() = DeviceStatus(id, patientId, bateria, conectado, pastillasRestantes.toMap(), ultimaSincronizacion)
fun DeviceStatus.toEntity() = DeviceStatusEntity(id, patientId, bateria, conectado, pastillasRestantes.toMap(), ultimaSincronizacion)
fun AppAlertEntity.toDomain() = AppAlert(id, patientId, AlertType.valueOf(tipo.name), mensaje, fecha, leida)
fun AppAlert.toEntity() = AppAlertEntity(id, patientId, StoredAlertType.valueOf(tipo.name), mensaje, fecha, leida)
