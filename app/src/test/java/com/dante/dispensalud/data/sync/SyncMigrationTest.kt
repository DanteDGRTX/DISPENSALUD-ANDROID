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
    @Test fun migrateWithoutLoss() = runBlocking {
        val context=ApplicationProvider.getApplicationContext<Application>()
        val name="m-${UUID.randomUUID()}.db"
        val source=File("schemas/com.dante.dispensalud.data.local.AppDatabase/1.json").takeIf { it.exists() }
            ?: File("app/schemas/com.dante.dispensalud.data.local.AppDatabase/1.json")
        val schema=JSONObject(source.readText()).getJSONObject("database")
        val helper=FrameworkSQLiteOpenHelperFactory().create(SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
            .callback(object:SupportSQLiteOpenHelper.Callback(1) {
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
                override fun onUpgrade(db:SupportSQLiteDatabase,oldVersion:Int,newVersion:Int)=error("Solo crea la versión 1")
            }).build())
        try {
            helper.writableDatabase.apply {
                execSQL("INSERT INTO patients VALUES ('p1','Existente',70,NULL,'Notas','Contacto')")
                execSQL("INSERT INTO treatments VALUES ('t1','p1','Medicamento','Dosis','08:00',1,20000,NULL,0)")
                execSQL("INSERT INTO dose_events VALUES ('d1','t1','p1',1760000000000,NULL,'PENDING')")
                execSQL("INSERT INTO seed_markers VALUES ('conservar-marca',1760000000000)")
            }
            helper.close()
            val migrated=Room.databaseBuilder(context,AppDatabase::class.java,name).addMigrations(AppDatabase.MIGRATION_1_2).build()
            try {
                assertEquals("Existente",migrated.patientDao().find("p1")?.nombre)
                assertFalse(requireNotNull(migrated.treatmentDao().find("t1")).activo)
                assertEquals(1,migrated.doseDao().snapshot().size)
                assertTrue(migrated.seedMarkerDao().exists("conservar-marca"))
                assertTrue(migrated.syncDao().all().isEmpty())
                val journal=SyncJournal(migrated,"A"); journal.bootstrap(); val first=migrated.syncDao().all()
                journal.bootstrap(); assertEquals(first,migrated.syncDao().all()); assertEquals(3,first.size)
                assertEquals(2,migrated.openHelper.readableDatabase.version)
            } finally { migrated.close() }
        } finally { helper.close(); context.deleteDatabase(name) }
    }
}
