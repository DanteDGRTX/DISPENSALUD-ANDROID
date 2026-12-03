package com.dante.dispensalud.data.sync

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.account.AccountDataSession
import com.dante.dispensalud.data.account.LocalTestAuth
import com.dante.dispensalud.data.auth.InMemoryElderPatientLocalStore
import com.dante.dispensalud.data.auth.LocalElderPatientStore
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.local.StoredDoseStatus
import com.dante.dispensalud.data.mapper.toEntity
import com.dante.dispensalud.data.remote.RemoteDataSource
import com.dante.dispensalud.data.repository.RoomAlertRepository
import com.dante.dispensalud.data.repository.RoomDeviceRepository
import com.dante.dispensalud.data.repository.RoomDoseRepository
import com.dante.dispensalud.data.repository.RoomPatientRepository
import com.dante.dispensalud.data.repository.RoomTreatmentRepository
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.model.AlertType
import com.dante.dispensalud.domain.model.AppAlert
import com.dante.dispensalud.domain.model.DeviceStatus
import com.dante.dispensalud.domain.model.DoseGenerationPolicy
import com.dante.dispensalud.domain.model.DoseRecordSource
import com.dante.dispensalud.domain.model.DoseStatus
import com.dante.dispensalud.domain.model.Patient
import com.dante.dispensalud.domain.repository.ElderPatientSelectionState
import com.dante.dispensalud.domain.sync.SyncCollection
import com.dante.dispensalud.domain.sync.SyncError
import com.dante.dispensalud.domain.sync.SyncStatus
import com.dante.dispensalud.viewmodel.Fixtures
import com.dante.dispensalud.viewmodel.MutableClock
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ElderPatientSettingAndDeletionTest {
    private val context: Application get() = ApplicationProvider.getApplicationContext()

    private class MemoryFirestoreTransport : FirestoreTransport {
        val docs = linkedMapOf<Pair<SyncCollection, String>, CloudDocument>()
        val events = mutableListOf<String>()
        var failNetwork = false
        private var tick = 0L

        override suspend fun list(collection: SyncCollection): List<CloudDocument> {
            if (failNetwork) throw IOException("Sin conexión de prueba")
            return docs.filterKeys { it.first == collection }.values.toList()
        }

        override suspend fun put(record: SyncRecord): CloudDocument {
            if (failNetwork) throw IOException("Sin conexión de prueba")
            val kind = SyncCollection.entries.first { it.path == record.collection }
            val existing = docs[kind to record.id]
            if (existing != null && existing.updateTime != record.updateTime) {
                throw SyncProblem(SyncError.CONFLICT)
            }
            if (existing == null && record.updateTime != null) {
                throw SyncProblem(SyncError.CONFLICT)
            }
            val next = CloudDocument(
                collection = kind,
                id = record.id,
                payload = record.payload,
                deleted = record.deleted,
                version = record.baseVersion + 1,
                mutationId = record.mutationId,
                updateTime = "2026-12-03T00:00:${"%02d".format(++tick)}Z",
            )
            docs[kind to record.id] = next
            events += "put:${kind.path}/${record.id}:deleted=${record.deleted}"
            return next
        }
    }

    private class FakeElderRemote(private val events: MutableList<String>) : ElderPatientRemoteSource {
        var current: RemoteElderPatientSetting? = null
        var nextError: Throwable? = null
        var failGet = false
        var failSet: Throwable? = null
        var onSet: (suspend (String?) -> Unit)? = null
        val setHistory = mutableListOf<String?>()
        private var tick = 0

        override suspend fun get(): RemoteElderPatientSetting? {
            if (failGet) throw IOException("Fallo temporal en get")
            nextError?.let { throw it }
            events += "elder:get"
            return current
        }

        override suspend fun set(patientId: String?): RemoteElderPatientSetting {
            failSet?.let { throw it }
            nextError?.let { throw it }
            onSet?.invoke(patientId)
            setHistory += patientId
            events += "elder:set:${patientId ?: "null"}"
            val updated = RemoteElderPatientSetting(patientId, "2026-12-03T01:00:${"%02d".format(++tick)}Z")
            current = updated
            return updated
        }
    }

    @Test
    fun localStoreDurabilityAndUidIsolation() {
        val prefs = context.getSharedPreferences(LocalElderPatientStore.FILE_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val storeA = LocalElderPatientStore(context)
        assertNull(storeA.read("uid-a").patientId)
        assertFalse(storeA.read("uid-a").dirty)

        storeA.write("uid-a", "patient-alpha", dirty = true)
        storeA.write("uid-b", "patient-beta", dirty = false)

        // Sobrevive recreación del store y aísla estrictamente por UID con clave hash:
        val storeB = LocalElderPatientStore(context)
        assertEquals("patient-alpha", storeB.read("uid-a").patientId)
        assertTrue(storeB.read("uid-a").dirty)
        assertEquals("patient-beta", storeB.read("uid-b").patientId)
        assertFalse(storeB.read("uid-b").dirty)
        assertFalse(prefs.all.keys.any { it.contains("uid-a") || it.contains("uid-b") })

        // Limpiar a null:
        storeB.write("uid-a", null, dirty = false)
        assertNull(storeB.read("uid-a").patientId)
        assertFalse(storeB.read("uid-a").dirty)
        assertEquals("patient-beta", storeB.read("uid-b").patientId)

        // Rechaza identificadores demo-* e inválidos:
        assertTrue(runCatching { storeB.write("uid-a", "demo-patient-1", dirty = true) }.isFailure)
        assertTrue(runCatching { storeB.write("uid-a", " ", dirty = true) }.isFailure)
    }

    @Test
    fun remoteRestContractAndCancellation() = runBlocking {
        val server = MockWebServer()
        server.start()
        val client = OkHttpClient.Builder().retryOnConnectionFailure(false).build()
        var sessionActive = true
        val tokens = object : SyncTokens {
            override fun checkActive() {
                if (!sessionActive) throw SyncProblem(SyncError.AUTHENTICATION)
            }
            override suspend fun token(forceRefresh: Boolean): String = if (forceRefresh) "tok-refresh" else "tok-1"
        }
        val remote = FirestoreElderPatientRemote("uid-1", "demo-proj", tokens, client, server.url("/"))
        val expectedName = "projects/demo-proj/databases/(default)/documents/users/uid-1/settings/elderPatient"

        try {
            // 1. set("patient-1") envía commit con schemaVersion=1, ownerUid, patientId y REQUEST_TIME:
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"writeResults":[{"updateTime":"2026-12-03T10:00:00Z"}]}"""))
            val saved = remote.set("patient-1")
            assertEquals("patient-1", saved.patientId)
            assertEquals("2026-12-03T10:00:00Z", saved.updateTime)
            val setReq = server.takeRequest()
            assertEquals("POST", setReq.method)
            assertEquals("/v1/projects/demo-proj/databases/(default)/documents:commit", setReq.path)
            assertEquals("Bearer tok-1", setReq.getHeader("Authorization"))
            val writeJson = JSONObject(setReq.body.readUtf8()).getJSONArray("writes").getJSONObject(0)
            val update = writeJson.getJSONObject("update")
            assertEquals(expectedName, update.getString("name"))
            val fields = update.getJSONObject("fields")
            assertEquals(setOf("schemaVersion", "ownerUid", "patientId"), fields.keys().asSequence().toSet())
            assertEquals("1", fields.getJSONObject("schemaVersion").getString("integerValue"))
            assertEquals("uid-1", fields.getJSONObject("ownerUid").getString("stringValue"))
            assertEquals("patient-1", fields.getJSONObject("patientId").getString("stringValue"))
            val transform = writeJson.getJSONArray("updateTransforms").getJSONObject(0)
            assertEquals("updatedAt", transform.getString("fieldPath"))
            assertEquals("REQUEST_TIME", transform.getString("setToServerValue"))

            // 2. set(null) envía nullValue:
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"writeResults":[{"updateTime":"2026-12-03T10:01:00Z"}]}"""))
            assertNull(remote.set(null).patientId)
            val clearFields = JSONObject(server.takeRequest().body.readUtf8())
                .getJSONArray("writes").getJSONObject(0).getJSONObject("update").getJSONObject("fields")
            assertTrue(clearFields.getJSONObject("patientId").has("nullValue"))

            // 3. get() decodifica documento válido, 404 -> null, 403 -> PERMISSION:
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "name": "$expectedName",
                      "updateTime": "2026-12-03T10:02:00Z",
                      "fields": {
                        "schemaVersion": {"integerValue": "1"},
                        "ownerUid": {"stringValue": "uid-1"},
                        "patientId": {"stringValue": "patient-2"},
                        "updatedAt": {"timestampValue": "2026-12-03T10:02:00Z"}
                      }
                    }
                    """.trimIndent(),
                ),
            )
            val fetched = requireNotNull(remote.get())
            assertEquals("patient-2", fetched.patientId)
            assertEquals("/v1/projects/demo-proj/databases/(default)/documents/users/uid-1/settings/elderPatient", server.takeRequest().path)

            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":{"code":404}}"""))
            assertNull(remote.get())
            server.takeRequest()

            server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":{"code":403}}"""))
            val permError = runCatching { remote.set("patient-1") }.exceptionOrNull()
            assertEquals(SyncError.PERMISSION, (permError as SyncProblem).reason)
            server.takeRequest()

            // 4. Rechaza ownerUid ajeno o campo extra no permitido:
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "name": "$expectedName",
                      "updateTime": "2026-12-03T10:03:00Z",
                      "fields": {
                        "schemaVersion": {"integerValue": "1"},
                        "ownerUid": {"stringValue": "uid-other"},
                        "patientId": {"stringValue": "patient-2"},
                        "updatedAt": {"timestampValue": "2026-12-03T10:03:00Z"}
                      }
                    }
                    """.trimIndent(),
                ),
            )
            assertTrue(runCatching { remote.get() }.isFailure)
            server.takeRequest()

            // 5. Sesión revocada bloquea llamada sin tocar red:
            sessionActive = false
            val authErr = runCatching { remote.get() }.exceptionOrNull()
            assertEquals(SyncError.AUTHENTICATION, (authErr as SyncProblem).reason)
            assertEquals(0, server.requestCount - 6)
        } finally {
            server.shutdown()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun offlineSelectSyncOrderAndUndeployedRulesFallback() = runBlocking {
        val uid = "uid-sync-${UUID.randomUUID().toString().take(8)}"
        val auth = LocalTestAuth().apply { verify(uid) }
        val clock = MutableClock(Fixtures.at(11, 30))
        val localStore = InMemoryElderPatientLocalStore()
        val transport = MemoryFirestoreTransport()
        val elderRemote = FakeElderRemote(transport.events)
        val foreground = MutableStateFlow(false)

        val db1 = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        fun openOn(db: AppDatabase) = AccountDataSession(
            uid = uid,
            database = db,
            authSession = auth.session,
            patients = RoomPatientRepository(db),
            treatments = RoomTreatmentRepository(db),
            doses = RoomDoseRepository(db, Fixtures.zone, clock),
            devices = RoomDeviceRepository(db, RemoteDataSource { AppResult.Failure(AppError(ErrorCode.REMOTE, "n/a")) }),
            alerts = RoomAlertRepository(db),
            observerDispatcher = Dispatchers.Unconfined,
            clock = clock,
            zone = Fixtures.zone,
            dosePolicy = DoseGenerationPolicy(),
            elderPatientStore = localStore,
            elderPatientRemote = elderRemote,
            syncControllerFactory = { journal, allowed, afterSync, extraPending ->
                AccountSyncController(uid, journal, transport, allowed, foreground, null, clock, afterSync = afterSync, extraPendingCount = extraPending)
            },
        )

        val session1 = openOn(db1)
        try {
            val pA = Patient(id = "pa-1", nombre = "Ana Offline", edad = 75, contactoEmergencia = "Hija 999111222")
            val pB = Patient(id = "pb-2", nombre = "Bruno Segundo", edad = 79, contactoEmergencia = "Hijo 999222333")
            assertTrue(session1.patients.create(pA) is AppResult.Success)
            assertTrue(session1.patients.create(pB) is AppResult.Success)

            // Rechaza ficha inexistente o demo-*:
            assertTrue(session1.elderPatient.selectPatient("no-existe") is AppResult.Failure)
            assertTrue(session1.elderPatient.selectPatient("demo-1") is AppResult.Failure)

            // 1. Selección offline: persiste local con dirty=true, no se pierde al sincronizar sin red:
            transport.failNetwork = true
            assertTrue(session1.elderPatient.selectPatient(pA.id) is AppResult.Success)
            assertEquals(ElderPatientSelectionState.Ready(pA.id), session1.elderPatient.observeSelection().value)
            assertTrue(localStore.read(uid).dirty)

            val controller = session1.sync as AccountSyncController
            controller.synchronizeOnce()
            assertEquals(SyncStatus.ERROR, controller.state.value.status)
            assertEquals(pA.id, localStore.read(uid).patientId)
            assertTrue(localStore.read(uid).dirty)

            // 2. Reconexión: sube primero patients/pa-1 y DESPUÉS settings/elderPatient:
            transport.failNetwork = false
            transport.events.clear()
            controller.synchronizeOnce()
            assertEquals(SyncStatus.SYNCED, controller.state.value.status)
            val patientPushIndex = transport.events.indexOf("put:patients/${pA.id}:deleted=false")
            val elderSetIndex = transport.events.indexOf("elder:set:${pA.id}")
            assertTrue("Debe subir patients antes que settings/elderPatient: ${transport.events}", patientPushIndex in 0 until elderSetIndex)
            assertEquals(pA.id, elderRemote.current?.patientId)
            assertFalse(localStore.read(uid).dirty)

            // 3. Al cambiar la selección local queda inmediatamente en PENDING (nunca SYNCED con dirty=true):
            val pC = Patient(id = "pc-3", nombre = "Clara Clínica", edad = 68, contactoEmergencia = "Tel 999333444")
            assertTrue(session1.elderPatient.selectPatient(pB.id) is AppResult.Success)
            assertEquals(SyncStatus.PENDING, controller.state.value.status)
            assertEquals(1, controller.state.value.pendingCount)

            // 4. Si settings/elderPatient falla con 403 (PERMISSION):
            //    - Las operaciones clínicas nuevas (pC) SÍ se suben y confirman sin bloquearse;
            //    - El estado global reporta ERROR/PERMISSION con pendingCount=1 (NUNCA SYNCED mientras dirty=true).
            assertTrue(session1.patients.create(pC) is AppResult.Success)
            elderRemote.nextError = SyncProblem(SyncError.PERMISSION)
            controller.synchronizeOnce()
            assertNotNull("La operación clínica pC debió completarse en remoto sin bloquearse", transport.docs[SyncCollection.PATIENTS to pC.id])
            assertTrue("Las filas clínicas de Room ya deben estar confirmadas", db1.syncDao().pending().isEmpty())
            assertEquals(SyncStatus.ERROR, controller.state.value.status)
            assertEquals(SyncError.PERMISSION, controller.state.value.error)
            assertEquals(1, controller.state.value.pendingCount)
            assertEquals(pB.id, localStore.read(uid).patientId)
            assertTrue(localStore.read(uid).dirty)

            // 5. Si falla por red (IOException): reporta ERROR/CONNECTION con pendingCount=1 y conserva dirty=true:
            elderRemote.nextError = IOException("Sin red en settings/elderPatient")
            controller.synchronizeOnce()
            assertEquals(SyncStatus.ERROR, controller.state.value.status)
            assertEquals(SyncError.CONNECTION, controller.state.value.error)
            assertEquals(1, controller.state.value.pendingCount)
            assertTrue(localStore.read(uid).dirty)

            // 6. Al recuperarse (reglas desplegadas / red restaurada): sube pB, limpia dirty=false y pasa a SYNCED (pendingCount=0):
            elderRemote.nextError = null
            controller.synchronizeOnce()
            assertEquals(SyncStatus.SYNCED, controller.state.value.status)
            assertNull(controller.state.value.error)
            assertEquals(0, controller.state.value.pendingCount)
            assertEquals(pB.id, elderRemote.current?.patientId)
            assertFalse(localStore.read(uid).dirty)

            // 7. Si el remoto apunta a una ficha inexistente y falla la limpieza remota (set(null)),
            //    invalida la UI local de inmediato pero reporta ERROR/CONNECTION con pendingCount=1 hasta recuperarse:
            elderRemote.current = RemoteElderPatientSetting("paciente-inexistente", "2026-12-03T02:00:00Z")
            elderRemote.failSet = IOException("Fallo temporal al limpiar remoto")
            controller.synchronizeOnce()
            assertEquals(ElderPatientSelectionState.Ready(null), session1.elderPatient.observeSelection().value)
            assertTrue(localStore.read(uid).dirty)
            assertEquals(SyncStatus.ERROR, controller.state.value.status)
            assertEquals(SyncError.CONNECTION, controller.state.value.error)
            assertEquals(1, controller.state.value.pendingCount)

            elderRemote.failSet = null
            controller.synchronizeOnce()
            assertEquals(SyncStatus.SYNCED, controller.state.value.status)
            assertNull(controller.state.value.error)
            assertEquals(0, controller.state.value.pendingCount)
            assertNull(elderRemote.current?.patientId)
            assertFalse(localStore.read(uid).dirty)

            // 8. Revocación de sesión enmascara selección a Loading y detiene/limpia SyncState inmediatamente:
            assertTrue(session1.elderPatient.selectPatient(pA.id) is AppResult.Success)
            assertEquals(SyncStatus.PENDING, controller.state.value.status)
            session1.revoke()
            assertEquals(ElderPatientSelectionState.Loading, session1.elderPatient.observeSelection().value)
            assertEquals(SyncStatus.INACTIVE, controller.state.value.status)
            assertEquals(0, controller.state.value.pendingCount)
            // Y la caché local durable conserva la selección para la próxima apertura del mismo UID:
            assertEquals(pA.id, localStore.read(uid).patientId)
        } finally {
            session1.close()
        }
    }

    @Test
    fun concurrentSelectionChangeRemainsPendingUntilSynced() = runBlocking {
        val uid = "uid-conc-${UUID.randomUUID().toString().take(8)}"
        val auth = LocalTestAuth().apply { verify(uid) }
        val clock = MutableClock(Fixtures.at(11, 30))
        val localStore = InMemoryElderPatientLocalStore()
        val transport = MemoryFirestoreTransport()
        val elderRemote = FakeElderRemote(transport.events)
        val foreground = MutableStateFlow(false)
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val session = AccountDataSession(
            uid = uid,
            database = db,
            authSession = auth.session,
            patients = RoomPatientRepository(db),
            treatments = RoomTreatmentRepository(db),
            doses = RoomDoseRepository(db, Fixtures.zone, clock),
            devices = RoomDeviceRepository(db, RemoteDataSource { AppResult.Failure(AppError(ErrorCode.REMOTE, "n/a")) }),
            alerts = RoomAlertRepository(db),
            observerDispatcher = Dispatchers.Unconfined,
            clock = clock,
            zone = Fixtures.zone,
            dosePolicy = DoseGenerationPolicy(),
            elderPatientStore = localStore,
            elderPatientRemote = elderRemote,
            syncControllerFactory = { journal, allowed, afterSync, extraPending ->
                AccountSyncController(uid, journal, transport, allowed, foreground, null, clock, afterSync = afterSync, extraPendingCount = extraPending)
            },
        )
        val controller = session.sync as AccountSyncController
        try {
            val pA = Patient(id = "pa-conc", nombre = "Ana Uno", edad = 72, contactoEmergencia = "Tel 999111000")
            val pB = Patient(id = "pb-conc", nombre = "Bruno Dos", edad = 74, contactoEmergencia = "Tel 999222000")
            assertTrue(session.patients.create(pA) is AppResult.Success)
            assertTrue(session.patients.create(pB) is AppResult.Success)
            assertTrue(session.elderPatient.selectPatient(pA.id) is AppResult.Success)

            // Simular un cambio local más reciente (a pB) mientras remote.set(pA) está en vuelo:
            elderRemote.onSet = {
                localStore.write(uid, pB.id, dirty = true)
            }
            controller.synchronizeOnce()
            assertEquals(pB.id, localStore.read(uid).patientId)
            assertTrue(localStore.read(uid).dirty)
            assertEquals(SyncStatus.PENDING, controller.state.value.status)
            assertEquals(1, controller.state.value.pendingCount)

            // Siguiente sincronización sube pB y alcanza SYNCED con pendingCount=0:
            elderRemote.onSet = null
            controller.synchronizeOnce()
            assertEquals(pB.id, elderRemote.current?.patientId)
            assertFalse(localStore.read(uid).dirty)
            assertEquals(SyncStatus.SYNCED, controller.state.value.status)
            assertEquals(0, controller.state.value.pendingCount)
        } finally {
            session.close()
        }
    }

    @Test
    fun logicalDeleteCascadeNoResurrectionAndGuards() = runBlocking {
        val uid = "uid-del-${UUID.randomUUID().toString().take(8)}"
        val auth = LocalTestAuth().apply { verify(uid) }
        val clock = MutableClock(Fixtures.at(11, 30))
        val localStore = InMemoryElderPatientLocalStore()
        val transport = MemoryFirestoreTransport()
        val elderRemote = FakeElderRemote(transport.events)
        val foreground = MutableStateFlow(false)
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val session = AccountDataSession(
            uid = uid,
            database = db,
            authSession = auth.session,
            patients = RoomPatientRepository(db),
            treatments = RoomTreatmentRepository(db),
            doses = RoomDoseRepository(db, Fixtures.zone, clock),
            devices = RoomDeviceRepository(db, RemoteDataSource { AppResult.Failure(AppError(ErrorCode.REMOTE, "n/a")) }),
            alerts = RoomAlertRepository(db),
            observerDispatcher = Dispatchers.Unconfined,
            clock = clock,
            zone = Fixtures.zone,
            dosePolicy = DoseGenerationPolicy(),
            elderPatientStore = localStore,
            elderPatientRemote = elderRemote,
            syncControllerFactory = { journal, allowed, afterSync, extraPending ->
                AccountSyncController(uid, journal, transport, allowed, foreground, null, clock, afterSync = afterSync, extraPendingCount = extraPending)
            },
        )
        val controller = session.sync as AccountSyncController

        try {
            val pA = Patient(id = "pa-del", nombre = "Ana Baja", edad = 77, contactoEmergencia = "Tel 999000111")
            val pB = Patient(id = "pb-keep", nombre = "Bruno Activo", edad = 70, contactoEmergencia = "Tel 999000222")
            val tA = Fixtures.treatment.copy(id = "ta-del", patientId = pA.id, compartimento = 1)
            val alA = AppAlert("al-del", pA.id, AlertType.STOCK_BAJO, "Stock bajo Ana", Fixtures.at(11))
            val alB = AppAlert("al-keep", pB.id, AlertType.STOCK_BAJO, "Stock bajo Bruno", Fixtures.at(11))

            assertTrue(session.patients.create(pA) is AppResult.Success)
            assertTrue(session.patients.create(pB) is AppResult.Success)
            assertTrue(session.treatments.create(tA) is AppResult.Success)
            assertTrue(session.alerts.create(alA) is AppResult.Success)
            assertTrue(session.alerts.create(alB) is AppResult.Success)
            assertTrue(session.elderPatient.selectPatient(pA.id) is AppResult.Success)

            // Avanzar el reloj a 12:10 para que la dosis de las 12:00 sea elegible para confirmación manual:
            clock.current = Fixtures.at(12, 10)
            val dosesBefore = (session.doses.observeAll().first() as AppResult.Success).data
            val dueDose = dosesBefore.first { it.patientId == pA.id && !it.fechaHoraProgramada.isAfter(clock.instant()) }
            val pendingDose = dosesBefore.first { it.patientId == pA.id && it.fechaHoraProgramada.isAfter(clock.instant()) }
            assertTrue(session.doses.recordManual(dueDose.id, Fixtures.at(12, 0)) is AppResult.Success)

            controller.synchronizeOnce()
            assertEquals(SyncStatus.SYNCED, controller.state.value.status)
            assertEquals(pA.id, elderRemote.current?.patientId)

            // Ejecutar baja lógica de pA:
            assertTrue(session.patients.delete(pA.id) is AppResult.Success)

            // 1. Selección de Usuario se invalida automáticamente a null:
            assertEquals(ElderPatientSelectionState.Ready(null), session.elderPatient.observeSelection().value)

            // 2. Listas activas ocultan pA, tratamientos, dosis y alertas; pB y sus datos siguen intactos:
            assertEquals(listOf(pB), (session.patients.observeAll().first() as AppResult.Success).data)
            assertTrue((session.treatments.observeAll(pA.id).first() as AppResult.Success).data.isEmpty())
            assertTrue((session.doses.observeAll().first() as AppResult.Success).data.none { it.patientId == pA.id })
            assertEquals(listOf(alB), (session.alerts.observeAll().first() as AppResult.Success).data)

            // 3. Filas históricas NO se borraron físicamente en Room:
            assertNotNull(db.patientDao().find(pA.id))
            assertNotNull(db.treatmentDao().find(tA.id))
            val savedHistoricalDose = requireNotNull(db.doseDao().find(dueDose.id))
            assertEquals(StoredDoseStatus.TAKEN, savedHistoricalDose.estado)
            assertEquals("MANUAL", savedHistoricalDose.recordSource)

            // 4. Sincronizar propaga baja lógica y limpia settings/elderPatient en remoto a null:
            controller.synchronizeOnce()
            assertEquals(SyncStatus.SYNCED, controller.state.value.status)
            assertNull(elderRemote.current?.patientId)
            assertTrue(transport.docs[SyncCollection.PATIENTS to pA.id]?.deleted == true)
            assertTrue(transport.docs[SyncCollection.TREATMENTS to tA.id]?.deleted == true)
            assertTrue(transport.docs[SyncCollection.DOSES to dueDose.id]?.deleted == true)
            assertTrue(transport.docs[SyncCollection.ALERTS to alA.id]?.deleted == true)

            // 5. Reconciliar dosis NO vuelve a generar dosis nuevas para pA:
            val countBeforeReconcile = db.doseDao().snapshot().size
            db.withTransaction { SyncJournal(db, uid, clock = clock, policy = DoseGenerationPolicy()).reconcileDoses() }
            assertEquals(countBeforeReconcile, db.doseDao().snapshot().size)
            assertTrue((session.doses.observeAll().first() as AppResult.Success).data.none { it.patientId == pA.id })

            // 6. Guardas de mutación en repositorio bloquean editar/asignar/confirmar sobre pA eliminado:
            assertTrue(session.elderPatient.selectPatient(pA.id) is AppResult.Failure)
            assertTrue(session.patients.update(pA.copy(nombre = "Intento Resucitar")) is AppResult.Failure)
            assertTrue(session.treatments.create(tA.copy(id = "ta-new")) is AppResult.Failure)
            assertTrue(session.treatments.update(tA.copy(dosis = "100 mg")) is AppResult.Failure)
            assertTrue(session.doses.recordManual(pendingDose.id, Fixtures.at(12, 5)) is AppResult.Failure)
            assertTrue(session.alerts.create(AppAlert("al-new", pA.id, AlertType.BATERIA_BAJA, "Nueva", Fixtures.at(12))) is AppResult.Failure)
            assertTrue(session.alerts.markRead(alA.id) is AppResult.Failure)
            assertTrue(
                session.devices.save(
                    DeviceStatus("dev-del", pA.id, 80, true, mapOf(1 to 5), Fixtures.at(12)),
                ) is AppResult.Failure,
            )

            // 7. No resurrección al sincronizar un resultado remoto confirmado o una alerta nueva para pA eliminado:
            val remoteConfirmedPending = pendingDose.copy(
                estado = DoseStatus.TAKEN,
                fechaHoraReal = pendingDose.fechaHoraProgramada,
                recordSource = DoseRecordSource.MANUAL,
                recordedAt = pendingDose.fechaHoraProgramada,
            )
            val journal = SyncJournal(db, uid, clock = clock, policy = DoseGenerationPolicy())
            // Simular estado sucio local con baja lógica en pendingDose y llega confirmación remota:
            val syncPending = requireNotNull(db.syncDao().find(SyncCollection.DOSES.path, pendingDose.id))
            db.syncDao().put(syncPending.copy(dirty = true))
            db.withTransaction {
                journal.accept(
                    CloudDocument(
                        collection = SyncCollection.DOSES,
                        id = pendingDose.id,
                        payload = SyncCodec.dose(remoteConfirmedPending),
                        deleted = false,
                        version = syncPending.baseVersion + 1,
                        mutationId = "other-device-confirm",
                        updateTime = "2026-12-03T05:00:00Z",
                    ),
                )
            }
            assertTrue("No debe resucitar dosis de paciente eliminado", db.syncDao().find(SyncCollection.DOSES.path, pendingDose.id)?.deleted == true)
            assertEquals(StoredDoseStatus.TAKEN, db.doseDao().find(pendingDose.id)?.estado)
            assertTrue((session.doses.observeAll().first() as AppResult.Success).data.none { it.patientId == pA.id })

            // Llega alerta nueva creada offline en otro teléfono para paciente ya eliminado:
            val lateAlert = AppAlert("al-late", pA.id, AlertType.DOSIS_OMITIDA, "Alerta tardía", Fixtures.at(12, 5))
            db.withTransaction {
                journal.accept(
                    CloudDocument(
                        collection = SyncCollection.ALERTS,
                        id = lateAlert.id,
                        payload = SyncCodec.alert(lateAlert),
                        deleted = false,
                        version = 1L,
                        mutationId = "other-device-alert",
                        updateTime = "2026-12-03T05:01:00Z",
                    ),
                )
            }
            assertTrue("Hijo tardío de paciente eliminado debe quedar marcado como baja lógica", db.syncDao().find(SyncCollection.ALERTS.path, lateAlert.id)?.deleted == true)
            assertEquals(listOf(alB), (session.alerts.observeAll().first() as AppResult.Success).data)
        } finally {
            session.close()
        }
    }

    @Test
    fun demoModeLogicalDeletePreservesHistoryAndBlocksMutations() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val clock = MutableClock(Fixtures.at(12, 10))
        val patients = RoomPatientRepository(db)
        val treatments = RoomTreatmentRepository(db)
        val doses = RoomDoseRepository(db, Fixtures.zone, clock)
        val alerts = RoomAlertRepository(db)

        try {
            val demo1 = Patient(id = "demo-patient-1", nombre = "Paciente Demo Uno", edad = 74, contactoEmergencia = "Demo 1")
            val demo2 = Patient(id = "demo-patient-2", nombre = "Paciente Demo Dos", edad = 80, contactoEmergencia = "Demo 2")
            val demoTreatment = Fixtures.treatment.copy(id = "demo-treatment-1", patientId = demo1.id, compartimento = 1)
            val demoDose = Fixtures.dose(12).copy(id = "demo-dose-1", patientId = demo1.id, treatmentId = demoTreatment.id)
            val demoAlert = AppAlert("demo-alert-1", demo1.id, AlertType.STOCK_BAJO, "Aviso demo", Fixtures.at(11))

            assertTrue(patients.create(demo1) is AppResult.Success)
            assertTrue(patients.create(demo2) is AppResult.Success)
            assertTrue(treatments.create(demoTreatment) is AppResult.Success)
            assertTrue(doses.create(demoDose) is AppResult.Success)
            assertTrue(alerts.create(demoAlert) is AppResult.Success)

            assertTrue(patients.delete(demo1.id) is AppResult.Success)

            assertEquals(listOf(demo2), (patients.observeAll().first() as AppResult.Success).data)
            assertTrue((treatments.observeAll(demo1.id).first() as AppResult.Success).data.isEmpty())
            assertTrue((doses.observeAll().first() as AppResult.Success).data.isEmpty())
            assertTrue((alerts.observeAll().first() as AppResult.Success).data.isEmpty())

            // Filas físicas intactas en Room:
            assertNotNull(db.patientDao().find(demo1.id))
            assertNotNull(db.treatmentDao().find(demoTreatment.id))
            assertNotNull(db.doseDao().find(demoDose.id))
            assertNotNull(db.alertDao().find(demoAlert.id))

            // Bloqueo de mutaciones posteriores en modo demo:
            assertTrue(patients.update(demo1.copy(nombre = "Editado")) is AppResult.Failure)
            assertTrue(doses.recordManual(demoDose.id, Fixtures.at(12, 0)) is AppResult.Failure)
            assertTrue(alerts.markRead(demoAlert.id) is AppResult.Failure)
        } finally {
            db.close()
        }
    }

    @Test
    fun firestoreRulesContractAudit() {
        val candidates = listOf(File("firestore.rules"), File("../firestore.rules"))
        val rulesFile = candidates.firstOrNull { it.exists() }
        assertNotNull("firestore.rules debe existir en la raíz del proyecto", rulesFile)
        val text = rulesFile!!.readText()
        assertTrue(text.contains("function elderPatientSetting(uid, d)"))
        assertTrue(text.contains("d.keys().hasAll(['schemaVersion','ownerUid','patientId','updatedAt'])"))
        assertTrue(text.contains("d.keys().hasOnly(['schemaVersion','ownerUid','patientId','updatedAt'])"))
        assertTrue(text.contains("d.schemaVersion is int && d.schemaVersion == 1"))
        assertTrue(text.contains("d.ownerUid == uid"))
        assertTrue(text.contains("d.patientId == null || parent(uid, 'patients', d.patientId, false)"))
        assertTrue(text.contains("d.updatedAt is timestamp && d.updatedAt == request.time"))
        assertTrue(text.contains("match /users/{uid}/settings/elderPatient"))
        assertTrue(text.contains("allow read: if owner(uid);"))
        assertTrue(text.contains("allow create, update: if owner(uid) && elderPatientSetting(uid, request.resource.data);"))
        assertTrue(text.contains("allow delete: if false;"))
        // Contrato existente de colecciones y preferences/presentation permanece intacto:
        assertTrue(text.contains("match /users/{uid}/{kind}/{id}"))
        assertTrue(text.contains("kind in ['patients','treatments','doseEvents','alerts','preferences']"))
        assertTrue(text.contains("id == 'presentation'"))
    }
}
