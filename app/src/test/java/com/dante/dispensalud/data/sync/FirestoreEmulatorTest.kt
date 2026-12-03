package com.dante.dispensalud.data.sync

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.local.StoredDoseStatus
import com.dante.dispensalud.data.mapper.*
import com.dante.dispensalud.domain.auth.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.sync.*
import com.dante.dispensalud.viewmodel.Fixtures
import java.time.Clock
import com.dante.dispensalud.viewmodel.MutableClock
import com.dante.dispensalud.data.repository.RoomDoseRepository
import com.dante.dispensalud.data.repository.RoomTreatmentRepository
import com.dante.dispensalud.domain.AppResult
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Integración real con Emulator Suite, nunca con el proyecto de producción. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class FirestoreEmulatorTest {
    @Test fun twoDevicesAndOwners() = runBlocking {
        val host=System.getenv("FIRESTORE_EMULATOR_HOST")
        assumeTrue("Ejecutar dentro de firebase emulators:exec", host?.startsWith("127.0.0.1:")==true)
        val endpoint="http://$host/".toHttpUrl()
        require(endpoint.host=="127.0.0.1")
        val project="demo-dispensalud-sync"
        val context=ApplicationProvider.getApplicationContext<Application>()
        val databases=(1..2).map { Room.inMemoryDatabaseBuilder(context,AppDatabase::class.java).build() }
        val uid="jvm-${UUID.randomUUID()}"
        val client=OkHttpClient.Builder().retryOnConnectionFailure(false).build()
        val clock=MutableClock(Fixtures.at(11,30))
        fun tokensFor(tokenUid: String) = object : SyncTokens {
            override fun checkActive() = Unit
            override suspend fun token(forceRefresh: Boolean): String {
                val now = System.currentTimeMillis() / 1000
                fun part(json: JSONObject) = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toString().toByteArray(Charsets.UTF_8))
                val claims = JSONObject().put("sub", tokenUid).put("user_id", tokenUid).put("aud", project)
                    .put("iss", "https://securetoken.google.com/$project").put("iat", now).put("auth_time", now).put("exp", now + 3600)
                    .put("email_verified", true).put("firebase", JSONObject().put("sign_in_provider", "custom"))
                return part(JSONObject().put("alg", "none").put("typ", "JWT")) + "." + part(claims) + "."
            }
        }
        fun remote(pathUid:String,tokenUid:String=pathUid)=FirestoreRestTransport(pathUid,project,tokensFor(tokenUid),client,endpoint)
        fun elderRemote(pathUid:String,tokenUid:String=pathUid)=FirestoreElderPatientRemote(pathUid,project,tokensFor(tokenUid),client,endpoint)
        val controllers=databases.map { database ->
            AccountSyncController(uid,SyncJournal(database,uid,clock=clock,policy=DoseGenerationPolicy()),remote(uid),{ true },MutableStateFlow(false),null,clock)
        }
        try {
            val a=databases[0]; val b=databases[1]
            a.patientDao().insert(Fixtures.patient.toEntity()); a.treatmentDao().insert(Fixtures.treatment.toEntity())
            a.doseDao().insert(Fixtures.dose(8).toEntity())
            a.alertDao().insert(AppAlert("alert-1",Fixtures.patient.id,AlertType.STOCK_BAJO,"Prueba local",Fixtures.at(8)).toEntity())
            b.patientDao().insert(Fixtures.patient.toEntity()); b.treatmentDao().insert(Fixtures.treatment.toEntity())
            for(local in databases) local.withTransaction { SyncJournal(local,uid,clock=clock,policy=DoseGenerationPolicy()).reconcileDoses() }
            val generatedA=a.doseDao().snapshot().filter { it.origin == "GENERATED" }.map { it.id }.toSet()
            assertEquals(generatedA,b.doseDao().snapshot().map { it.id }.toSet())
            controllers[0].synchronizeOnce(); assertEquals(SyncStatus.SYNCED,controllers[0].state.value.status)
            controllers[1].synchronizeOnce(); assertEquals(SyncStatus.SYNCED,controllers[1].state.value.status)
            assertEquals(Fixtures.patient,b.patientDao().find(Fixtures.patient.id)?.toDomain())
            assertEquals(36,b.doseDao().snapshot().size)
            assertTrue(b.syncDao().pending().isEmpty())
            clock.current=Fixtures.at(12,5)
            val due=a.doseDao().snapshot().single { it.origin == "GENERATED" && it.fechaHoraProgramada==Fixtures.at(12) }
            a.withTransaction {
                assertTrue(RoomDoseRepository(a,Fixtures.zone,clock).recordManual(due.id,Fixtures.at(12,1)) is AppResult.Success)
                SyncJournal(a,uid).enqueue(SyncCollection.DOSES,due.id)
            }
            controllers[0].synchronizeOnce();controllers[1].synchronizeOnce()
            assertEquals(DoseRecordSource.MANUAL,b.doseDao().find(due.id)?.toDomain()?.recordSource)
            assertEquals(StoredDoseStatus.LATE,b.doseDao().find(due.id)?.estado)
            b.withTransaction {
                assertTrue(RoomDoseRepository(b,Fixtures.zone,clock).recordManual("dose-8",null,true) is AppResult.Success)
                SyncJournal(b,uid).enqueue(SyncCollection.DOSES,"dose-8")
            }
            controllers[1].synchronizeOnce();controllers[0].synchronizeOnce()
            assertEquals(StoredDoseStatus.MISSED,a.doseDao().find("dose-8")?.estado)
            suspend fun schedule(database:AppDatabase,hour:Int)=database.withTransaction {
                RoomTreatmentRepository(database).update(Fixtures.treatment.copy(horarios=listOf(java.time.LocalTime.of(hour,0))))
                SyncJournal(database,uid).enqueue(SyncCollection.TREATMENTS,Fixtures.treatment.id)
            }
            schedule(a,18);controllers[0].synchronizeOnce();schedule(b,19);controllers[1].synchronizeOnce()
            assertEquals(SyncError.CONFLICT,controllers[1].state.value.error)
            assertTrue(controllers[1].resolve(SyncCollection.TREATMENTS,Fixtures.treatment.id,ConflictResolution.KEEP_LOCAL) is AppResult.Success)
            controllers[1].synchronizeOnce();controllers[0].synchronizeOnce();controllers[1].synchronizeOnce()
            assertEquals(SyncStatus.SYNCED,controllers[1].state.value.status)
            assertEquals(2L,a.treatmentDao().find(Fixtures.treatment.id)?.scheduleRevision)
            a.withTransaction {
                RoomTreatmentRepository(a).update(Fixtures.treatment.copy(activo=false))
                SyncJournal(a,uid).enqueue(SyncCollection.TREATMENTS,Fixtures.treatment.id)
            }
            controllers[0].synchronizeOnce();controllers[1].synchronizeOnce()
            assertEquals(SyncStatus.SYNCED,controllers[1].state.value.status)
            assertEquals(2,b.doseDao().observeAll(null,null,null,null).first().size)
            assertTrue(remote("other-$uid").list(SyncCollection.PATIENTS).isEmpty())
            val denied=runCatching { remote(uid,"other-$uid").list(SyncCollection.PATIENTS) }.exceptionOrNull()
            assertEquals(SyncError.PERMISSION,(denied as SyncProblem).reason)
            suspend fun edit(database:AppDatabase,name:String)=database.withTransaction {
                database.patientDao().update(Fixtures.patient.copy(nombre=name).toEntity()); SyncJournal(database,uid).enqueue(SyncCollection.PATIENTS,Fixtures.patient.id)
            }
            edit(a,"Equipo uno"); controllers[0].synchronizeOnce(); edit(b,"Equipo dos"); controllers[1].synchronizeOnce()
            assertEquals(SyncError.CONFLICT,controllers[1].state.value.error)
            controllers[1].resolve(SyncCollection.PATIENTS,Fixtures.patient.id,ConflictResolution.KEEP_LOCAL)
            controllers[1].synchronizeOnce(); controllers[0].synchronizeOnce()
            assertEquals("Equipo dos",a.patientDao().find(Fixtures.patient.id)?.nombre)
            // Contrato real de reglas para users/{uid}/settings/elderPatient entre dos cuentas:
            val otherUid = "other-$uid"
            val foreignPatient = Fixtures.patient.copy(id = "foreign-patient-1", nombre = "Paciente Ajeno")
            remote(otherUid).put(
                SyncRecord(
                    collection = SyncCollection.PATIENTS.path,
                    id = foreignPatient.id,
                    payload = SyncCodec.patient(foreignPatient),
                    deleted = false,
                    mutationId = UUID.randomUUID().toString(),
                    baseVersion = 0L,
                    updateTime = null,
                    dirty = true,
                ),
            )
            assertNull(elderRemote(uid).get())
            assertEquals(Fixtures.patient.id, elderRemote(uid).set(Fixtures.patient.id).patientId)
            assertEquals(Fixtures.patient.id, elderRemote(uid).get()?.patientId)
            assertNull(elderRemote(uid).set(null).patientId)
            assertNull(elderRemote(uid).get()?.patientId)
            // No se puede asignar una ficha de otra cuenta ni leer/escribir la configuración de otro UID:
            val foreignAssignDenied = runCatching { elderRemote(uid).set(foreignPatient.id) }.exceptionOrNull()
            assertEquals(SyncError.PERMISSION, (foreignAssignDenied as SyncProblem).reason)
            val crossReadDenied = runCatching { elderRemote(uid, otherUid).get() }.exceptionOrNull()
            assertEquals(SyncError.PERMISSION, (crossReadDenied as SyncProblem).reason)
            val crossWriteDenied = runCatching { elderRemote(uid, otherUid).set(null) }.exceptionOrNull()
            assertEquals(SyncError.PERMISSION, (crossWriteDenied as SyncProblem).reason)

            controllers[0].delete(SyncCollection.PATIENTS,Fixtures.patient.id); controllers[0].synchronizeOnce(); controllers[1].synchronizeOnce()
            assertEquals(SyncStatus.SYNCED,controllers[1].state.value.status)
            assertTrue(b.patientDao().observeAll().first().isEmpty()); assertTrue(b.doseDao().observeAll(null,null,null,null).first().isEmpty())
            assertTrue(remote(uid).list(SyncCollection.PATIENTS).single().deleted)
            // Tras baja lógica, las reglas rechazan asignar la ficha eliminada, pero permiten limpiar a null:
            val deletedAssignDenied = runCatching { elderRemote(uid).set(Fixtures.patient.id) }.exceptionOrNull()
            assertEquals(SyncError.PERMISSION, (deletedAssignDenied as SyncProblem).reason)
            assertNull(elderRemote(uid).set(null).patientId)
        } finally {
            controllers.forEach { it.stop() }; controllers.forEach { it.awaitStopped() }; databases.forEach { it.close() }
            client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown()
        }
    }
}
