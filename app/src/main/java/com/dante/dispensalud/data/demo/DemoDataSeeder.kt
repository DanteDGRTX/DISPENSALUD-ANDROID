package com.dante.dispensalud.data.demo

import androidx.room.withTransaction
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.local.SeedMarkerEntity
import com.dante.dispensalud.data.mapper.toEntity
import com.dante.dispensalud.data.repository.repositoryResult
import com.dante.dispensalud.domain.model.*
import java.time.Clock
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DemoDataSeeder @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /** true: insertó el escenario; false: ya estaba inicializado. */
    suspend fun seed() = repositoryResult {
        db.withTransaction {
            if (db.seedMarkerDao().exists(MARKER)) return@withTransaction false
            val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
            val localNow = now.atZone(zone)
            // Nunca se insertan tres tomas futuras como si ya hubieran ocurrido.
            val day = if (localNow.toLocalTime() < LocalTime.of(11, 0)) {
                localNow.toLocalDate().minusDays(1)
            } else localNow.toLocalDate()
            val times = listOf(8, 10, 11, 12, 20).map { LocalTime.of(it, 0) }
            val patient = Patient(
                id = PATIENT_ID, nombre = "Juan Pérez", edad = 75,
                notas = "Paciente ficticio del prototipo académico.",
                contactoEmergencia = "Contacto de demostración",
            )
            val treatment = Treatment(
                id = TREATMENT_ID, patientId = patient.id,
                medicamento = "Medicamento de demostración", dosis = "1 unidad (dato ficticio)",
                horarios = times, compartimento = 1, fechaInicio = day.minusDays(1),
            )
            db.patientDao().insert(patient.toEntity())
            db.treatmentDao().insert(treatment.toEntity())
            times.forEachIndexed { index, time ->
                val scheduled = day.atTime(time).atZone(zone).toInstant()
                db.doseDao().insert(DoseEvent(
                    id = "demo-dose-$index", treatmentId = treatment.id, patientId = patient.id,
                    fechaHoraProgramada = scheduled,
                    fechaHoraReal = if (index < 3) scheduled else null,
                    estado = if (index < 3) DoseStatus.TAKEN else DoseStatus.PENDING,
                ).toEntity())
            }
            db.deviceDao().save(DeviceStatus(
                id = "demo-device", patientId = patient.id, bateria = 85, conectado = true,
                pastillasRestantes = mapOf(1 to 20, 2 to 2), ultimaSincronizacion = now,
            ).toEntity())
            db.alertDao().insert(AppAlert(
                id = "demo-alert-stock", patientId = patient.id, tipo = AlertType.STOCK_BAJO,
                mensaje = "Ejemplo: quedan 2 pastillas en el compartimento 2.", fecha = now,
            ).toEntity())
            db.alertDao().insert(AppAlert(
                id = "demo-alert-missed", patientId = patient.id, tipo = AlertType.DOSIS_OMITIDA,
                mensaje = "Ejemplo histórico de dosis omitida del día anterior al escenario.",
                fecha = day.minusDays(1).atTime(20, 0).atZone(zone).toInstant(),
            ).toEntity())
            db.seedMarkerDao().insert(SeedMarkerEntity(MARKER, now))
            true
        }
    }

    companion object {
        const val PATIENT_ID = "demo-patient-juan"
        const val TREATMENT_ID = "demo-treatment"
        const val MARKER = "demo-v1"
    }
}
