package com.dante.dispensalud.data.sync

import android.app.Application
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.local.AppDatabase
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class SyncMigrationTest {
    @Test fun migrateV1WithoutLoss() = runBlocking { migrateWithoutLoss(1) }
    @Test fun migrateV2WithPendingAndConflict() = runBlocking { migrateWithoutLoss(2) }
    @Test fun migrateV3DropsUniqueDoseIndexPreservingRemoteCollisionAndLocalDuplicateProtection() = runBlocking {
        migrateWithoutLoss(3)
    }
    private suspend fun migrateWithoutLoss(version: Int) {
        val context=ApplicationProvider.getApplicationContext<Application>()
        val name="m-${UUID.randomUUID()}.db"
        val source=File("schemas/com.dante.dispensalud.data.local.AppDatabase/$version.json").takeIf { it.exists() }
            ?: File("app/schemas/com.dante.dispensalud.data.local.AppDatabase/$version.json")
        val schema=JSONObject(source.readText()).getJSONObject("database")
        val helper=FrameworkSQLiteOpenHelperFactory().create(SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
            .callback(object:SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db:SupportSQLiteDatabase) {
                    val entities=schema.getJSONArray("entities")
                    for(i in 0 until entities.length()) {
                        val entity=entities.getJSONObject(i); val table=entity.getString("tableName")
                        db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",table))
                        val indices=entity.optJSONArray("indices") ?: org.json.JSONArray()
                        for(j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",table))
                    }
                    val setup=schema.getJSONArray("setupQueries")
                    for(i in 0 until setup.length()) db.execSQL(setup.getString(i))
                }
                override fun onUpgrade(db:SupportSQLiteDatabase,oldVersion:Int,newVersion:Int)=error("Solo crea la versión $version")
            }).build())
        try {
            helper.writableDatabase.apply {
                execSQL("INSERT INTO patients VALUES ('p1','Existente',70,NULL,'Notas','Contacto')")
                if (version >= 3) {
                    execSQL("INSERT INTO treatments VALUES ('t1','p1','Medicamento','Dosis','08:00',1,20000,NULL,0,0)")
                    execSQL("INSERT INTO dose_events VALUES ('d1','t1','p1',1760000000000,NULL,'PENDING','LEGACY','',NULL,NULL,NULL)")
                } else {
                    execSQL("INSERT INTO treatments VALUES ('t1','p1','Medicamento','Dosis','08:00',1,20000,NULL,0)")
                    execSQL("INSERT INTO dose_events VALUES ('d1','t1','p1',1760000000000,NULL,'PENDING')")
                }
                execSQL("INSERT INTO seed_markers VALUES ('conservar-marca',1760000000000)")
            }
            if(version >= 2) {
                val payload=SyncCodec.patient(com.dante.dispensalud.domain.model.Patient("p1","Existente",70,null,"Notas","Contacto"))
                helper.writableDatabase.execSQL("INSERT INTO sync_records VALUES (?,?,?,?,?,?,?,?,?,?)",arrayOf<Any>("patients","p1",payload,0,"existing-mutation",2,"server-v2",1,payload,0))
            }
            helper.close()
            val migrated=Room.databaseBuilder(context,AppDatabase::class.java,name).addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4).build()
            try {
                assertEquals("Existente",migrated.patientDao().find("p1")?.nombre)
                assertFalse(requireNotNull(migrated.treatmentDao().find("t1")).activo)
                assertEquals(1,migrated.doseDao().snapshot().size)
                assertTrue(migrated.seedMarkerDao().exists("conservar-marca"))
                if(version == 1) assertTrue(migrated.syncDao().all().isEmpty())
                else {
                    val saved=requireNotNull(migrated.syncDao().find("patients","p1"))
                    assertTrue(saved.dirty);assertEquals("existing-mutation",saved.mutationId)
                    assertNotNull(saved.conflictPayload);assertEquals(2L,saved.baseVersion)
                }
                val journal=SyncJournal(migrated,"A"); journal.bootstrap(); val first=migrated.syncDao().all()
                journal.bootstrap(); assertEquals(first,migrated.syncDao().all()); assertEquals(3,first.size)
                assertEquals(4,migrated.openHelper.readableDatabase.version)
                assertEquals("LEGACY",migrated.doseDao().find("d1")?.origin)
                assertEquals(0L,migrated.treatmentDao().find("t1")?.scheduleRevision)

                // Verifica que dos documentos remotos históricos con diferente ID y misma clave [treatmentId, fechaHoraProgramada, planKey]
                // se aplican sin lanzar SQLiteConstraintException, mientras una inserción local duplicada sigue bloqueada:
                val remoteDupPayload = SyncCodec.dose(
                    com.dante.dispensalud.domain.model.DoseEvent(
                        id = "76403db3-823e-4ce8-b142-7cbd68463f81",
                        treatmentId = "t1",
                        patientId = "p1",
                        fechaHoraProgramada = java.time.Instant.ofEpochMilli(1760000000000L),
                    ),
                )
                journal.accept(CloudDocument(com.dante.dispensalud.domain.sync.SyncCollection.DOSES, "76403db3-823e-4ce8-b142-7cbd68463f81", remoteDupPayload, false, 1L, "m-rem-1", "2026-11-27T00:00:00Z"))
                journal.accept(CloudDocument(com.dante.dispensalud.domain.sync.SyncCollection.DOSES, "b42a9b4e-63e7-4cd8-8e9e-c6cb35c1841f", remoteDupPayload, false, 1L, "m-rem-2", "2026-11-27T00:00:01Z"))
                assertNotNull(migrated.doseDao().find("76403db3-823e-4ce8-b142-7cbd68463f81"))
                assertNotNull(migrated.doseDao().find("b42a9b4e-63e7-4cd8-8e9e-c6cb35c1841f"))

                try {
                    migrated.doseDao().insert(requireNotNull(migrated.doseDao().find("d1")).copy(id = "local-dup-blocked"))
                    fail("Inserción local duplicada debe ser rechazada por la protección transaccional")
                } catch (_: android.database.sqlite.SQLiteConstraintException) { }
            } finally { migrated.close() }
        } finally { helper.close(); context.deleteDatabase(name) }
    }
}
