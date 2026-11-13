package com.dante.dispensalud.data

import android.app.Application
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.demo.DemoDataSeeder
import com.dante.dispensalud.data.local.*
import com.dante.dispensalud.data.mapper.*
import com.dante.dispensalud.data.remote.RemoteDataSource
import com.dante.dispensalud.data.repository.*
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.viewmodel.Fixtures
import java.time.Clock
import java.time.ZoneOffset
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RoomDataTest {
    private lateinit var db: AppDatabase
    private val clock = Clock.fixed(Fixtures.at(11, 30), ZoneOffset.UTC)
    private fun seeder(testClock: Clock = clock) = DemoDataSeeder(db, testClock, Fixtures.zone)

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
    }
    @After fun close() { db.close() }
    private suspend fun allDoses() = db.doseDao().observeAll(null, null, null, null).first()

    @Test fun `seeder inserta cinco dosis tres tomadas y no sobrescribe ediciones al repetir`() = runBlocking {
        assertEquals(AppResult.Success(true), seeder().seed())
        val patient = db.patientDao().find(DemoDataSeeder.PATIENT_ID)!!
        assertEquals("Juan Pérez", patient.nombre)
        db.patientDao().update(patient.copy(notas = "Edición que debe conservarse"))
        assertEquals(AppResult.Success(false), seeder().seed())
        assertEquals(1, db.patientDao().observeAll().first().size)
        assertEquals("Edición que debe conservarse", db.patientDao().find(patient.id)?.notas)
        val doses = allDoses()
        assertEquals(5, doses.size)
        assertEquals(3, doses.count { it.estado == StoredDoseStatus.TAKEN })
        assertEquals(Fixtures.at(12), doses.first { it.estado == StoredDoseStatus.PENDING }.fechaHoraProgramada)
        assertEquals(85, db.deviceDao().findForPatient(patient.id)?.bateria)
        assertEquals(true, db.deviceDao().findForPatient(patient.id)?.conectado)
        assertEquals(2, db.alertDao().observeAll(patient.id).first().size)
    }

    @Test fun `seeder concurrente confirma una sola inicializacion`() = runBlocking {
        val results = List(6) { async(Dispatchers.IO) { seeder().seed() } }.awaitAll()
        assertEquals(1, results.count { it == AppResult.Success(true) })
        assertEquals(5, results.count { it == AppResult.Success(false) })
        assertEquals(5, allDoses().size)
    }

    @Test fun `conflicto durante sembrado revierte tambien paciente y marca`() = runBlocking {
        db.patientDao().insert(Fixtures.patient.toEntity())
        db.treatmentDao().insert(Fixtures.treatment.copy(id = DemoDataSeeder.TREATMENT_ID).toEntity())
        val result = seeder().seed()
        assertTrue(result is AppResult.Failure)
        assertEquals(ErrorCode.CONFLICT, (result as AppResult.Failure).error.code)
        assertNull(db.patientDao().find(DemoDataSeeder.PATIENT_ID))
        assertFalse(db.seedMarkerDao().exists(DemoDataSeeder.MARKER))
        assertTrue(allDoses().isEmpty())
        assertTrue(db.alertDao().observeAll(null).first().isEmpty())
        assertEquals(Fixtures.patient.id, db.patientDao().observeAll().first().single().id)
    }

    @Test fun `antes de las once se usa dia anterior sin registrar tomas futuras`() = runBlocking {
        val early = Clock.fixed(Fixtures.at(7), ZoneOffset.UTC)
        assertEquals(AppResult.Success(true), seeder(early).seed())
        val doses = allDoses()
        assertEquals(5, doses.size)
        assertTrue(doses.all { it.fechaHoraProgramada.atZone(Fixtures.zone).toLocalDate() == Fixtures.day.minusDays(1) })
        assertTrue(doses.filter { it.fechaHoraReal != null }.all { !it.fechaHoraReal!!.isAfter(early.instant()) })
    }

    @Test fun `clave compuesta rechaza dosis para paciente ajeno al tratamiento`() = runBlocking {
        db.patientDao().insert(Fixtures.patient.toEntity())
        db.patientDao().insert(Fixtures.patient.copy(id = "other-patient").toEntity())
        db.treatmentDao().insert(Fixtures.treatment.toEntity())
        try {
            db.doseDao().insert(Fixtures.dose(12).copy(patientId = "other-patient").toEntity())
            fail("La clave foránea debe rechazar al paciente ajeno")
        } catch (_: SQLiteConstraintException) { }
        assertTrue(allDoses().isEmpty())
    }

    @Test fun `horario duplicado falla sin reemplazar dosis previa`() = runBlocking {
        db.patientDao().insert(Fixtures.patient.toEntity())
        db.treatmentDao().insert(Fixtures.treatment.toEntity())
        val dose = Fixtures.dose(12)
        db.doseDao().insert(dose.toEntity())
        try {
            db.doseDao().insert(dose.copy(id = "duplicate").toEntity())
            fail("Se esperaba conflicto por tratamiento y horario")
        } catch (_: SQLiteConstraintException) { }
        assertEquals(dose.id, allDoses().single().id)
    }

    @Test fun `consulta de historial aplica limites locales inclusivos y estado en SQL`() = runBlocking {
        db.patientDao().insert(Fixtures.patient.toEntity())
        db.treatmentDao().insert(Fixtures.treatment.toEntity())
        val start = Fixtures.at(0)
        val end = Fixtures.at(23, 59)
        val next = Fixtures.at(0, date = Fixtures.day.plusDays(1))
        listOf(start, end, next).forEachIndexed { i, time ->
            db.doseDao().insert(DoseEvent("boundary-$i", Fixtures.treatment.id, Fixtures.patient.id, time).toEntity())
        }
        val repo = RoomDoseRepository(db, Fixtures.zone)
        val result = repo.observeAll(HistoryFilter(Fixtures.patient.id, Fixtures.day, Fixtures.day, DoseStatus.PENDING)).first()
        assertEquals(listOf(start, end), (result as AppResult.Success).data.map { it.fechaHoraProgramada })
        val empty = repo.observeAll(HistoryFilter(estado = DoseStatus.MISSED)).first()
        assertTrue((empty as AppResult.Success).data.isEmpty())
    }

    @Test fun `actualizar paciente ausente devuelve NOT_FOUND sin crear fila`() = runBlocking {
        val result = RoomPatientRepository(db).update(Fixtures.patient)
        assertEquals(ErrorCode.NOT_FOUND, (result as AppResult.Failure).error.code)
        assertTrue(db.patientDao().observeAll().first().isEmpty())
    }

    @Test fun `fallo remoto conserva ultimo estado local`() = runBlocking {
        db.patientDao().insert(Fixtures.patient.toEntity())
        db.deviceDao().save(Fixtures.device.toEntity())
        val failure = AppResult.Failure(AppError(ErrorCode.REMOTE, "Sin servicio de prueba"))
        val repo = RoomDeviceRepository(db, object : RemoteDataSource {
            override suspend fun fetchDeviceStatus(current: DeviceStatus): AppResult<DeviceStatus> = failure
        })
        assertEquals(failure, repo.refresh(Fixtures.patient.id))
        assertEquals(Fixtures.device, db.deviceDao().findForPatient(Fixtures.patient.id)?.toDomain())
    }

    @Test fun `dispositivo no se puede mover silenciosamente a otro paciente`() = runBlocking {
        db.patientDao().insert(Fixtures.patient.toEntity())
        db.patientDao().insert(Fixtures.patient.copy(id = "other-patient").toEntity())
        db.deviceDao().save(Fixtures.device.toEntity())
        val remote = object : RemoteDataSource {
            override suspend fun fetchDeviceStatus(current: DeviceStatus) = AppResult.Success(current)
        }
        val result = RoomDeviceRepository(db, remote).save(Fixtures.device.copy(patientId = "other-patient"))
        assertEquals(ErrorCode.VALIDATION, (result as AppResult.Failure).error.code)
        assertEquals(Fixtures.patient.id, db.deviceDao().find(Fixtures.device.id)?.patientId)
    }

    @Test fun `cancelacion remota se propaga sin convertirla en Failure`() = runBlocking {
        db.patientDao().insert(Fixtures.patient.toEntity())
        db.deviceDao().save(Fixtures.device.toEntity())
        val repo = RoomDeviceRepository(db, object : RemoteDataSource {
            override suspend fun fetchDeviceStatus(current: DeviceStatus): AppResult<DeviceStatus> = throw CancellationException("Prueba")
        })
        try {
            repo.refresh(Fixtures.patient.id)
            fail("Se esperaba cancelación")
        } catch (_: CancellationException) { }
        assertEquals(Fixtures.device, db.deviceDao().findForPatient(Fixtures.patient.id)?.toDomain())
    }
}
