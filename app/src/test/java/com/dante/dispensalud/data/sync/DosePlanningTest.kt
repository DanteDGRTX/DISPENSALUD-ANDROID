package com.dante.dispensalud.data.sync

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.local.*
import com.dante.dispensalud.data.mapper.*
import com.dante.dispensalud.data.repository.*
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.sync.*
import com.dante.dispensalud.viewmodel.Fixtures
import com.dante.dispensalud.viewmodel.MutableClock
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class DosePlanningTest {
    private val databases=mutableListOf<AppDatabase>()
    private val clock=MutableClock(Fixtures.at(11,30))
    private val zone=Fixtures.zone
    private val treatment=Fixtures.treatment.copy(horarios=listOf(LocalTime.of(8,0),LocalTime.of(12,0)),fechaInicio=Fixtures.day)
    private fun db()=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(),AppDatabase::class.java).build().also { databases+=it }
    private fun journal(db:AppDatabase,days:Int=7)=SyncJournal(db,"A",clock=clock,zone=zone,policy=DoseGenerationPolicy(days))
    private suspend fun seed(db:AppDatabase,t:Treatment=treatment) {
        db.patientDao().insert(Fixtures.patient.toEntity()); db.treatmentDao().insert(t.toEntity())
    }
    private suspend fun generate(db:AppDatabase,days:Int=7)=db.withTransaction { journal(db,days).reconcileDoses() }
    private suspend fun visible(db:AppDatabase)=db.doseDao().observeAll(null,null,null,null).first().map { it.toDomain() }
    private suspend fun edit(db:AppDatabase,t:Treatment) = db.withTransaction {
        assertTrue(RoomTreatmentRepository(db).update(t) is AppResult.Success)
        journal(db).enqueue(SyncCollection.TREATMENTS,t.id); journal(db).reconcileDoses()
    }
    @After fun close() { databases.forEach { it.close() } }

    @Test fun rollingHorizonIsStableAndNeverBackfills()=runBlocking {
        val a=db(); seed(a); generate(a)
        val first=visible(a); assertEquals(14,first.size); assertTrue(first.all { it.fechaHoraProgramada >= clock.instant() && it.estado==DoseStatus.PENDING })
        val mutations=a.syncDao().all(); generate(a); assertEquals(first,visible(a)); assertEquals(mutations,a.syncDao().all())
        clock.current=Fixtures.at(11,30,date=Fixtures.day.plusDays(1)); generate(a)
        assertEquals(16,visible(a).size); assertFalse(visible(a).any { it.fechaHoraProgramada==Fixtures.at(8) })
        assertTrue(first.all { original -> visible(a).contains(original) })
    }
    @Test fun independentInstallationsGenerateSameIdentitiesRegardlessOfTimeOrder()=runBlocking {
        val a=db();val b=db();seed(a);seed(b,treatment.copy(horarios=treatment.horarios.reversed()))
        coroutineScope { listOf(a,b).map { async(Dispatchers.IO) { generate(it) } }.awaitAll() }
        assertEquals(visible(a).map { it.id }.toSet(),visible(b).map { it.id }.toSet())
        val j=journal(b); for(row in a.syncDao().all()) b.withTransaction {
            j.accept(CloudDocument(SyncCollection.DOSES,row.id,row.payload,false,1,row.mutationId,"v1"))
        }
        assertEquals(14,visible(b).size); assertTrue(b.syncDao().pending().isEmpty())
    }
    @Test fun datesAndConfigurableHorizonUseLima()=runBlocking {
        val a=db();seed(a,treatment.copy(fechaInicio=Fixtures.day.plusDays(1),fechaFin=Fixtures.day.plusDays(2)));generate(a,2)
        assertEquals(3,visible(a).size)
        assertTrue(visible(a).all { it.fechaHoraProgramada.atZone(zone).toLocalDate() in Fixtures.day.plusDays(1)..Fixtures.day.plusDays(2) })
        val b=db();seed(b,treatment.copy(activo=false));generate(b);assertTrue(visible(b).isEmpty())
        val c=db();seed(c,treatment.copy(fechaInicio=Fixtures.day.minusDays(2),fechaFin=Fixtures.day.minusDays(1)));generate(c);assertTrue(visible(c).isEmpty())
    }
    @Test fun editAndDeactivateOnlyCancelFutureGeneratedPending()=runBlocking {
        val a=db();seed(a);generate(a)
        val original=visible(a).first();clock.current=Fixtures.at(12,5)
        assertTrue(RoomDoseRepository(a,zone,clock).recordManual(original.id,Fixtures.at(12,1)) is AppResult.Success)
        val manual=visible(a).first { it.id==original.id }
        edit(a,treatment.copy(horarios=listOf(LocalTime.of(20,0))))
        assertEquals(manual,visible(a).first { it.id==original.id })
        assertEquals(1L,a.treatmentDao().find(treatment.id)?.scheduleRevision)
        assertTrue(a.syncDao().all().any { it.deleted });assertEquals(8,visible(a).size)
        val changed=when(val result=RoomTreatmentRepository(a).observeAll().first()) { is AppResult.Success -> result.data.single(); else -> error("repo") }
        edit(a,changed.copy(activo=false));assertEquals(listOf(manual),visible(a))
        generate(a);assertEquals(listOf(manual),visible(a))
        assertEquals(2L,a.treatmentDao().find(treatment.id)?.scheduleRevision)
        edit(a,changed.copy(activo=true));assertTrue(visible(a).size>1)
        assertEquals(3L,a.treatmentDao().find(treatment.id)?.scheduleRevision)
    }
    @Test fun medicationOnlyEditPreservesIdsAndRevision()=runBlocking {
        val a=db();seed(a);generate(a);val ids=visible(a).map { it.id }
        edit(a,treatment.copy(medicamento="Etiqueta corregida",dosis="Otra etiqueta"))
        assertEquals(ids,visible(a).map { it.id });assertEquals(0L,a.treatmentDao().find(treatment.id)?.scheduleRevision)
    }
    @Test fun unchangedHoursKeepTheirIdentityAndExplicitRemovalSurvivesNewPlan()=runBlocking {
        val a=db();seed(a);generate(a)
        val noon=visible(a).filter { it.fechaHoraProgramada.atZone(zone).toLocalTime()==LocalTime.NOON }
        edit(a,treatment.copy(horarios=listOf(LocalTime.NOON,LocalTime.of(20,0))))
        assertEquals(noon,visible(a).filter { it.fechaHoraProgramada.atZone(zone).toLocalTime()==LocalTime.NOON })
        val removed=noon.first();a.withTransaction { journal(a).enqueue(SyncCollection.DOSES,removed.id,true) };generate(a)
        assertFalse(visible(a).any { it.fechaHoraProgramada==removed.fechaHoraProgramada })
        assertNotNull(a.doseDao().find(removed.id)?.retiredByPlanKey)
    }
    @Test fun editedDateBoundsKeepUnchangedOccurrencesAndPastHistory()=runBlocking {
        val a=db();seed(a);a.doseDao().insert(Fixtures.dose(8,DoseStatus.TAKEN).toEntity());generate(a)
        val tomorrow=Fixtures.day.plusDays(1)
        val unchanged=visible(a).filter { it.fechaHoraProgramada.atZone(zone).toLocalDate()==tomorrow }
        edit(a,treatment.copy(fechaInicio=tomorrow,fechaFin=tomorrow))
        assertEquals(3,visible(a).size);assertTrue(visible(a).containsAll(unchanged))
        assertEquals(DoseStatus.TAKEN,visible(a).first().estado)
        generate(a);assertEquals(3,visible(a).size)
    }
    @Test fun generatedOfflineQueueSurvivesRestartAndAcknowledgesWithoutDuplicates()=runBlocking {
        val context=ApplicationProvider.getApplicationContext<Application>()
        val file="dose-offline-${java.util.UUID.randomUUID()}.db"
        val cloud=MemoryCloud().apply { offline=true }
        fun open()=Room.databaseBuilder(context,AppDatabase::class.java,file).build()
        val a=open();seed(a)
        val one=AccountSyncController("A",journal(a),cloud,{true},MutableStateFlow(false),null,clock)
        try {
            one.synchronizeOnce();assertEquals(SyncError.CONNECTION,one.state.value.error)
            assertEquals(14,visible(a).size);assertEquals(16,a.syncDao().pending().size)
        } finally { one.stop();one.awaitStopped();a.close() }
        val b=open();cloud.offline=false
        val two=AccountSyncController("A",journal(b),cloud,{true},MutableStateFlow(false),null,clock)
        try {
            two.synchronizeOnce();assertEquals(SyncStatus.SYNCED,two.state.value.status)
            assertEquals(14,visible(b).size);assertEquals(16,cloud.writes)
            two.synchronizeOnce();assertEquals(16,cloud.writes);assertTrue(b.syncDao().pending().isEmpty())
        } finally { two.stop();two.awaitStopped();b.close();context.deleteDatabase(file) }
    }
    @Test fun legacyAndExplicitTombstonesNeverReappear()=runBlocking {
        val a=db();seed(a)
        a.doseDao().insert(Fixtures.dose(12).toEntity());generate(a)
        assertEquals(1,visible(a).count { it.fechaHoraProgramada==Fixtures.at(12) })
        val generated=visible(a).first { it.origin==DoseOrigin.GENERATED }
        a.withTransaction { journal(a).enqueue(SyncCollection.DOSES,generated.id,true) };generate(a)
        assertFalse(visible(a).any { it.id==generated.id });assertEquals(14,a.doseDao().snapshot().size)
    }
    @Test fun manualRequiresDueTimeAndExplicitOutcome()=runBlocking {
        val a=db();seed(a);generate(a);val dose=visible(a).first();val repo=RoomDoseRepository(a,zone,clock)
        assertTrue(repo.recordManual(dose.id,clock.instant()) is AppResult.Failure)
        clock.current=Fixtures.at(12,5)
        assertTrue(repo.recordManual(dose.id,Fixtures.at(12,6)) is AppResult.Failure)
        assertTrue(repo.recordManual(dose.id,null) is AppResult.Failure)
        assertTrue(repo.recordManual(dose.id,Fixtures.at(12)) is AppResult.Success)
        val taken=requireNotNull(a.doseDao().find(dose.id)).toDomain()
        assertEquals(DoseStatus.TAKEN,taken.estado);assertEquals(DoseRecordSource.MANUAL,taken.recordSource);assertEquals(clock.instant(),taken.recordedAt)
        assertEquals(taken, (SyncCodec.value(SyncCollection.DOSES,taken.id,SyncCodec.dose(taken)) as SyncValue.DoseValue).value)
        assertTrue(repo.recordManual(dose.id,null,true) is AppResult.Failure)
        clock.current=Fixtures.at(13,date=Fixtures.day.plusDays(1))
        val due=visible(a).filter { it.estado==DoseStatus.PENDING && it.fechaHoraProgramada<=clock.instant() }
        assertTrue(repo.recordManual(due[0].id,due[0].fechaHoraProgramada.plusSeconds(60)) is AppResult.Success)
        assertEquals(StoredDoseStatus.LATE,a.doseDao().find(due[0].id)?.estado)
        assertTrue(repo.recordManual(due[1].id,null,true) is AppResult.Success)
        assertEquals(StoredDoseStatus.MISSED,a.doseDao().find(due[1].id)?.estado)
        assertTrue(visible(a).any { it.estado==DoseStatus.PENDING })
    }
    @Test fun remoteOutcomeBeatsPendingCancellationWithoutErasingResult()=runBlocking {
        val a=db();seed(a);generate(a);val dose=visible(a).first()
        a.withTransaction { journal(a).enqueue(SyncCollection.DOSES,dose.id,true) }
        val confirmed=dose.copy(estado=DoseStatus.LATE,fechaHoraReal=dose.fechaHoraProgramada.plusSeconds(60),recordSource=DoseRecordSource.MANUAL,recordedAt=dose.fechaHoraProgramada.plusSeconds(60))
        a.withTransaction { journal(a).accept(CloudDocument(SyncCollection.DOSES,dose.id,SyncCodec.dose(confirmed),false,2,"remote","v2")) }
        assertEquals(confirmed,visible(a).first { it.id==dose.id });assertNull(a.syncDao().find("doseEvents",dose.id)?.conflictPayload)
    }
    @Test fun canceledRemotePreservesLocalManualForExplicitRecovery()=runBlocking {
        val a=db();seed(a);generate(a);val dose=visible(a).first();val j=journal(a)
        clock.current=Fixtures.at(12,5)
        a.withTransaction {
            RoomDoseRepository(a,zone,clock).recordManual(dose.id,Fixtures.at(12,1));j.enqueue(SyncCollection.DOSES,dose.id)
            j.accept(CloudDocument(SyncCollection.DOSES,dose.id,SyncCodec.dose(dose),true,2,"remote-delete","v2"))
        }
        assertEquals(DoseStatus.LATE,(j.conflicts().single().local as SyncValue.DoseValue).value.estado)
        j.resolve(SyncCollection.DOSES,dose.id,ConflictResolution.RECOVER_MANUAL)
        val recovered=visible(a).single { it.origin==DoseOrigin.MANUAL }
        assertEquals(Fixtures.at(12,1),recovered.fechaHoraReal);assertEquals(DoseStatus.LATE,recovered.estado)
        assertTrue(a.syncDao().find("doseEvents",dose.id)?.deleted==true);assertTrue(j.conflicts().isEmpty())
    }
    @Test fun legacyCodecAndPatientEditsKeepRelationships()=runBlocking {
        val a=db();seed(a);val old=Fixtures.dose(8)
        assertFalse(SyncCodec.dose(old).contains("origin"));assertFalse(SyncCodec.treatment(treatment).contains("scheduleRevision"))
        assertEquals(old,(SyncCodec.value(SyncCollection.DOSES,old.id,SyncCodec.dose(old)) as SyncValue.DoseValue).value)
        assertTrue(RoomPatientRepository(a).update(Fixtures.patient.copy(nombre="Nombre editado",notas="Notas editadas")) is AppResult.Success)
        assertEquals(Fixtures.patient.id,a.treatmentDao().find(treatment.id)?.patientId)
        assertEquals("Nombre editado",a.patientDao().find(Fixtures.patient.id)?.nombre)
    }
}
