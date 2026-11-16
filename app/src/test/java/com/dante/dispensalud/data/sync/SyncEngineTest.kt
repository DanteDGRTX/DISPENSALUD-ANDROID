package com.dante.dispensalud.data.sync

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.demo.DemoDataSeeder
import com.dante.dispensalud.data.local.*
import com.dante.dispensalud.data.mapper.*
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.auth.*
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.sync.*
import com.dante.dispensalud.viewmodel.Fixtures
import java.io.IOException
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SyncEngineTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val files = mutableListOf<String>()
    private val databases = mutableListOf<AppDatabase>()
    private val controllers = mutableListOf<AccountSyncController>()
    private val foreground = MutableStateFlow(false)
    private val cloud = MemoryCloud()
    private val clock = Clock.fixed(Fixtures.at(11), Fixtures.zone)
    private fun db(file: String = "s-${UUID.randomUUID()}.db"): AppDatabase = Room.databaseBuilder(context,AppDatabase::class.java,file)
        .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3).build().also { databases += it; files += file }
    private fun engine(db: AppDatabase, profiles: ProfilePreferences? = null, allowed: () -> Boolean = { true }): AccountSyncController =
        AccountSyncController("A",SyncJournal(db,"A",profiles),cloud,allowed,foreground,profiles,clock).also { controllers += it }
    private suspend fun edit(db: AppDatabase, name: String) = db.withTransaction {
        db.patientDao().update(Fixtures.patient.copy(nombre=name).toEntity())
        SyncJournal(db,"A").enqueue(SyncCollection.PATIENTS,Fixtures.patient.id)
    }
    private suspend fun seed(db: AppDatabase) {
        db.patientDao().insert(Fixtures.patient.toEntity())
        db.treatmentDao().insert(Fixtures.treatment.toEntity())
        db.doseDao().insert(Fixtures.dose(8).toEntity())
        db.alertDao().insert(AppAlertEntity("alert-1",Fixtures.patient.id,StoredAlertType.STOCK_BAJO,"Prueba",Fixtures.at(8),false))
    }
    @After fun clean() = runBlocking {
        controllers.forEach { it.stop() }; controllers.forEach { it.awaitStopped() }
        databases.forEach { it.close() }; files.distinct().forEach { context.deleteDatabase(it) }
    }

    @Test fun importRestart() = runBlocking {
        val file="r-${UUID.randomUUID()}.db"; val first=db(file); seed(first)
        val sync=engine(first, MemoryProfiles(PresentationProfile.USUARIO)); sync.synchronizeOnce()
        assertEquals(SyncStatus.SYNCED,sync.state.value.status); assertEquals(5,cloud.writes)
        sync.stop(); sync.awaitStopped(); first.close()
        val reopened=db(file); val restored=engine(reopened,MemoryProfiles(PresentationProfile.USUARIO)); restored.synchronizeOnce()
        assertEquals(5,cloud.writes); assertEquals(5,reopened.syncDao().all().size)
        assertEquals(1,reopened.doseDao().snapshot().size)
    }
    @Test fun adoptExisting() = runBlocking {
        val a=db(); a.patientDao().insert(Fixtures.patient.toEntity()); engine(a).synchronizeOnce()
        val legacy=db(); legacy.patientDao().insert(Fixtures.patient.toEntity()); val sync=engine(legacy)
        sync.synchronizeOnce(); assertEquals(SyncStatus.SYNCED,sync.state.value.status)
        assertEquals(1,cloud.writes); assertTrue(legacy.syncDao().pending().isEmpty())
    }
    @Test fun foregroundOnly() = runBlocking {
        val a=db(); a.patientDao().insert(Fixtures.patient.toEntity()); val sync=engine(a)
        delay(150); assertEquals(0,cloud.lists)
        foreground.value=true
        withTimeout(5_000) { sync.state.first { it.status==SyncStatus.SYNCED } }
        assertEquals(1,cloud.writes)
        foreground.value=false
        withTimeout(5_000) { sync.state.first { it.status==SyncStatus.INACTIVE } }
        edit(a,"En pausa"); sync.requestSync(); delay(150); assertEquals(1,cloud.writes)
        foreground.value=true
        withTimeout(5_000) { sync.state.first { it.status==SyncStatus.SYNCED && cloud.writes==2 } }
        Unit
    }
    @Test fun cancelOnStop() = runBlocking {
        val local=db(); local.patientDao().insert(Fixtures.patient.toEntity())
        val entered=CompletableDeferred<Unit>(); var cancelled=false
        val blocking=object:FirestoreTransport {
            override suspend fun list(collection:SyncCollection):List<CloudDocument> {
                entered.complete(Unit)
                try { awaitCancellation() } finally { cancelled=true }
            }
            override suspend fun put(record:SyncRecord):CloudDocument=error("No debe enviar")
        }
        val sync=AccountSyncController("A",SyncJournal(local,"A"),blocking,{true},MutableStateFlow(true),null,clock)
        controllers += sync
        withTimeout(5_000) { entered.await(); sync.stop(); sync.awaitStopped() }
        assertTrue(cancelled); assertEquals(1,local.syncDao().pending().size)
        assertEquals(SyncStatus.INACTIVE,sync.state.value.status)
    }
    @Test fun offlineQueue() = runBlocking {
        val file="q-${UUID.randomUUID()}.db"; val first=db(file); seed(first)
        cloud.offline=true; val sync=engine(first); sync.synchronizeOnce()
        assertEquals(SyncError.CONNECTION,sync.state.value.error); assertEquals(4,first.syncDao().pending().size)
        sync.stop(); sync.awaitStopped(); first.close()
        cloud.offline=false; val reopened=db(file); engine(reopened).synchronizeOnce()
        assertEquals(4,cloud.writes); assertTrue(reopened.syncDao().pending().isEmpty())
    }
    @Test fun lostAcknowledgment() = runBlocking {
        val local=db(); local.patientDao().insert(Fixtures.patient.toEntity()); val sync=engine(local)
        cloud.loseAcknowledgment=true; sync.synchronizeOnce()
        assertEquals(SyncError.CONNECTION,sync.state.value.error); assertEquals(1,cloud.writes)
        sync.synchronizeOnce(); assertEquals(1,cloud.writes)
        assertEquals(SyncStatus.SYNCED,sync.state.value.status); assertTrue(local.syncDao().pending().isEmpty())
    }
    @Test fun editDuringUpload() = runBlocking {
        val local=db(); local.patientDao().insert(Fixtures.patient.toEntity()); val sync=engine(local)
        cloud.afterPut={ edit(local,"Edición posterior") }; sync.synchronizeOnce()
        assertEquals(1,local.syncDao().pending().size)
        assertEquals("Edición posterior",local.patientDao().find(Fixtures.patient.id)?.nombre)
        sync.synchronizeOnce(); assertTrue(local.syncDao().pending().isEmpty()); assertEquals(2,cloud.writes)
    }
    @Test fun conflictKeepLocal() = runBlocking {
        val a=db(); a.patientDao().insert(Fixtures.patient.toEntity()); val one=engine(a); one.synchronizeOnce()
        val b=db(); val two=engine(b); two.synchronizeOnce()
        edit(a,"Remoto"); one.synchronizeOnce(); edit(b,"Local"); two.synchronizeOnce()
        assertEquals(SyncError.CONFLICT,two.state.value.error); assertEquals("Local",b.patientDao().find(Fixtures.patient.id)?.nombre)
        assertEquals(1,(two.conflicts() as AppResult.Success).data.size)
        assertTrue(two.resolve(SyncCollection.PATIENTS,Fixtures.patient.id,ConflictResolution.KEEP_LOCAL) is AppResult.Success)
        two.synchronizeOnce(); one.synchronizeOnce()
        assertEquals("Local",a.patientDao().find(Fixtures.patient.id)?.nombre)
        assertEquals(SyncStatus.SYNCED,two.state.value.status)
    }
    @Test fun conflictUseRemote() = runBlocking {
        val a=db(); a.patientDao().insert(Fixtures.patient.toEntity()); val one=engine(a); one.synchronizeOnce()
        val b=db(); val two=engine(b); two.synchronizeOnce()
        edit(a,"Remoto"); one.synchronizeOnce(); edit(b,"Local"); two.synchronizeOnce()
        two.resolve(SyncCollection.PATIENTS,Fixtures.patient.id,ConflictResolution.USE_REMOTE); two.synchronizeOnce()
        assertEquals("Remoto",b.patientDao().find(Fixtures.patient.id)?.nombre); assertEquals(2,cloud.writes)
    }
    @Test fun tombstones() = runBlocking {
        val a=db(); seed(a); val one=engine(a); one.synchronizeOnce()
        val b=db(); val two=engine(b); two.synchronizeOnce(); edit(b,"Sin conexión")
        assertTrue(one.delete(SyncCollection.PATIENTS,Fixtures.patient.id) is AppResult.Success)
        one.synchronizeOnce(); two.synchronizeOnce()
        assertTrue(b.patientDao().observeAll().first().isEmpty()); assertTrue(b.doseDao().observeAll(null,null,null,null).first().isEmpty())
        assertEquals(4,cloud.documents.values.count { it.deleted })
        assertTrue(two.resolve(SyncCollection.PATIENTS,Fixtures.patient.id,ConflictResolution.KEEP_LOCAL) is AppResult.Failure)
        two.resolve(SyncCollection.PATIENTS,Fixtures.patient.id,ConflictResolution.USE_REMOTE)
        val count=cloud.writes; two.synchronizeOnce(); one.synchronizeOnce(); assertEquals(count,cloud.writes)
        assertEquals(1,b.doseDao().snapshot().size) // Se retienen físicamente para integridad/historial.
    }
    @Test fun deactivateAndProfile() = runBlocking {
        val a=db(); seed(a); val prefsA=MemoryProfiles(PresentationProfile.USUARIO); val one=engine(a,prefsA); one.synchronizeOnce()
        val b=db(); val prefsB=MemoryProfiles(); val two=engine(b,prefsB); two.synchronizeOnce()
        assertEquals(PresentationProfile.USUARIO,prefsB.read("A"))
        a.withTransaction { a.treatmentDao().update(Fixtures.treatment.copy(activo=false).toEntity()); SyncJournal(a,"A").enqueue(SyncCollection.TREATMENTS,Fixtures.treatment.id) }
        one.synchronizeOnce(); two.synchronizeOnce()
        assertFalse(requireNotNull(b.treatmentDao().find(Fixtures.treatment.id)).activo)
        assertEquals(1,b.doseDao().observeAll(null,null,null,null).first().size)
        prefsB.save("A",PresentationProfile.CUIDADOR); two.synchronizeOnce(); one.synchronizeOnce()
        assertEquals(PresentationProfile.CUIDADOR,prefsA.read("A"))
    }
    @Test fun neverUploadDemo() = runBlocking {
        val demo=db(); DemoDataSeeder(demo,clock,Fixtures.zone).seed(); val sync=engine(demo); sync.synchronizeOnce()
        assertEquals(SyncError.INVALID_DATA,sync.state.value.error); assertEquals(0,cloud.lists); assertEquals(0,cloud.writes)
    }
    @Test fun revokedSession() = runBlocking {
        val local=db(); local.patientDao().insert(Fixtures.patient.toEntity()); var active=true; val sync=engine(local) { active }
        cloud.afterPut={ active=false }; sync.synchronizeOnce()
        assertEquals(SyncError.AUTHENTICATION,sync.state.value.error)
        assertEquals(1,local.syncDao().pending().size)
        val lists=cloud.lists; sync.synchronizeOnce(); assertEquals(lists,cloud.lists)
    }
}

private class MemoryProfiles(var value: PresentationProfile? = null) : ProfilePreferences {
    override fun read(uid: String)=value
    override fun save(uid: String,profile: PresentationProfile) { value=profile }
}
internal class MemoryCloud : FirestoreTransport {
    val documents=mutableMapOf<Pair<SyncCollection,String>,CloudDocument>()
    var writes=0; var lists=0; var offline=false; var loseAcknowledgment=false
    var afterPut: (suspend () -> Unit)?=null
    override suspend fun list(collection: SyncCollection): List<CloudDocument> {
        lists++; if(offline) throw IOException(); return documents.values.filter { it.collection==collection }
    }
    override suspend fun put(record: SyncRecord): CloudDocument {
        if(offline) throw IOException()
        val kind=SyncCollection.entries.first { it.path==record.collection }; val key=kind to record.id
        if(documents[key]?.updateTime != record.updateTime) throw SyncProblem(SyncError.CONFLICT)
        writes++
        val document=CloudDocument(kind,record.id,record.payload,record.deleted,record.baseVersion+1,record.mutationId,"version-$writes")
        documents[key]=document
        afterPut?.also { afterPut=null }?.invoke()
        if(loseAcknowledgment) { loseAcknowledgment=false; throw IOException() }
        return document
    }
}
