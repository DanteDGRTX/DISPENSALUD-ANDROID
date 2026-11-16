package com.dante.dispensalud.data.account

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.demo.DemoDataSeeder
import com.dante.dispensalud.data.local.AppDatabase
import com.dante.dispensalud.data.repository.*
import com.dante.dispensalud.data.remote.RemoteDataSource
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.model.Patient
import com.dante.dispensalud.domain.repository.PatientRepository
import com.dante.dispensalud.viewmodel.Fixtures
import com.dante.dispensalud.viewmodel.MainDispatcherRule
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AccountDataSessionTest {
    @get:Rule val main = MainDispatcherRule(UnconfinedTestDispatcher())
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val auth = LocalTestAuth()
    private val factory get() = AccountDataSessionFactory(context, auth, Fixtures.zone)
    private val suffix = UUID.randomUUID().toString()
    private val uidA = "test-local-A-$suffix"
    private val uidB = "test-local-B-$suffix"
    private val sessions = mutableListOf<AccountDataSession>()
    private val databases = mutableSetOf<String>()

    private suspend fun open(uid: String): AccountDataSession {
        auth.verify(uid)
        databases += accountDatabaseName(uid)
        return withContext(Dispatchers.IO) { factory.open(uid) }.also { sessions += it }
    }
    private fun <T> AppResult<T>.data(): T = (this as AppResult.Success).data
    private fun denied(result: AppResult<*>) = assertEquals(ErrorCode.ACCESS_DENIED, (result as AppResult.Failure).error.code)

    @After fun cleanup() = runBlocking {
        sessions.forEach { it.close() }
        databases.forEach { context.deleteDatabase(it) }
    }

    @Test fun databaseName() {
        assertEquals(accountDatabaseName("uid/a"), accountDatabaseName("uid/a"))
        assertNotEquals(accountDatabaseName("uid/a"), accountDatabaseName("uid_a"))
        assertNotEquals(accountDatabaseName("Cuenta"), accountDatabaseName("cuenta"))
        assertTrue(accountDatabaseName("../uid@example.test").matches(Regex("account-[a-f0-9]{64}\\.db")))
        assertNotEquals("dispensalud.db", accountDatabaseName("demo"))
    }

    @Test fun rejectUnauthorized() = runTest {
        for (state in listOf(AuthSession.SignedOut, AuthSession.Restoring,
            AuthSession.PendingVerification(auth.user(uidA).copy(emailVerified = false)),
            AuthSession.Verified(auth.user(uidB)))) {
            auth.session.value = state
            try { withContext(Dispatchers.IO) { factory.open(uidA) }; fail("Debe rechazar el acceso") }
            catch (_: IllegalStateException) { }
        }
        assertFalse(context.getDatabasePath(accountDatabaseName(uidA)).exists())
    }

    @Test fun partitionAllEntities() = runTest {
        val a = open(uidA)
        assertTrue(a.patients.observeAll().first().data().isEmpty())
        assertEquals(AppResult.Success(Unit), a.patients.create(Fixtures.patient))
        assertEquals(AppResult.Success(Unit), a.treatments.create(Fixtures.treatment))
        assertEquals(AppResult.Success(Unit), a.doses.create(Fixtures.dose(12)))
        assertEquals(AppResult.Success(Unit), a.devices.save(Fixtures.device))
        assertEquals(AppResult.Success(Unit), a.alerts.create(FixturesAlert.value))
        val b = open(uidB)
        assertTrue(b.patients.observeAll().first().data().isEmpty())
        assertTrue(b.treatments.observeAll().first().data().isEmpty())
        assertTrue(b.doses.observeAll().first().data().isEmpty())
        assertNull(b.devices.observe(Fixtures.patient.id).first().data())
        assertTrue(b.alerts.observeAll().first().data().isEmpty())
        assertEquals(AppResult.Success(Unit), b.patients.create(Fixtures.patient.copy(nombre = "Cuenta B")))
        assertEquals("Cuenta B", b.patients.observeAll().first().data().single().nombre)
        val again = open(uidA)
        assertEquals(Fixtures.patient, again.patients.observeAll().first().data().single())
        assertEquals(Fixtures.treatment, again.treatments.observeAll().first().data().single())
        assertEquals(1, again.doses.observeAll().first().data().size)
        assertEquals(Fixtures.device, again.devices.observe(Fixtures.patient.id).first().data())
        assertEquals(FixturesAlert.value, again.alerts.observeAll().first().data().single())
    }

    @Test fun revokeAllOperations() = runTest {
        val a = open(uidA)
        auth.signOut()
        denied(a.patients.observeAll().first())
        denied(a.patients.create(Fixtures.patient))
        denied(a.patients.update(Fixtures.patient))
        denied(a.treatments.create(Fixtures.treatment))
        denied(a.treatments.update(Fixtures.treatment))
        denied(a.doses.create(Fixtures.dose(12)))
        denied(a.doses.update(Fixtures.dose(12)))
        denied(a.doses.recordManual(Fixtures.dose(12).id,Fixtures.at(12)))
        denied(a.doses.recordManual(Fixtures.dose(12).id,null,true))
        denied(a.devices.save(Fixtures.device))
        denied(a.devices.refresh(Fixtures.patient.id))
        denied(a.alerts.create(FixturesAlert.value))
        denied(a.alerts.markRead(FixturesAlert.value.id))
        denied(a.treatments.observeAll().first())
        denied(a.doses.observeAll().first())
        denied(a.devices.observe(Fixtures.patient.id).first())
        denied(a.alerts.observeAll().first())
    }

    @Test fun oldSessionStaysLocked() = runTest {
        val old = open(uidA)
        old.patients.create(Fixtures.patient)
        auth.signOut()
        val fresh = open(uidA)
        assertNotEquals(old.instanceId, fresh.instanceId)
        assertFalse(old.isActive)
        denied(old.patients.update(Fixtures.patient.copy(nombre = "No guardar")))
        assertEquals(Fixtures.patient, fresh.patients.observeAll().first().data().single())
    }

    @Test fun withdrawObservedData() = runTest {
        val a = open(uidA)
        a.patients.create(Fixtures.patient)
        val latest = MutableStateFlow<AppResult<List<Patient>>?>(null)
        val read = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { a.patients.observeAll().collect { latest.value = it } }
        withContext(Dispatchers.IO) { withTimeout(10_000) { latest.filterNotNull().first { it is AppResult.Success && it.data.isNotEmpty() } } }
        auth.verify(uidB)
        runCurrent()
        denied(requireNotNull(latest.value))
        read.cancel()
    }

    @Test fun rollbackOnSwitch() = runTest {
        auth.verify(uidA)
        val name = accountDatabaseName(uidA)
        databases += name
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name).build()
        val entered = CompletableDeferred<Unit>()
        val continueWrite = CompletableDeferred<Unit>()
        val realPatients = RoomPatientRepository(db)
        val delayed = object : PatientRepository by realPatients {
            override suspend fun create(patient: Patient): AppResult<Unit> {
                val result = realPatients.create(patient)
                entered.complete(Unit)
                continueWrite.await()
                return result
            }
        }
        val session = AccountDataSession(uidA, db, auth.session, delayed, RoomTreatmentRepository(db),
            RoomDoseRepository(db, Fixtures.zone), RoomDeviceRepository(db, RemoteDataSource { AppResult.Success(it) }), RoomAlertRepository(db))
        sessions += session
        val writing = async { session.patients.create(Fixtures.patient) }
        writing.invokeOnCompletion { if (it != null) entered.completeExceptionally(it) }
        withContext(Dispatchers.IO) { withTimeout(10_000) { entered.await() } }
        auth.verify(uidB)
        continueWrite.complete(Unit)
        denied(writing.await())
        assertTrue(db.patientDao().observeAll().first().isEmpty())
    }

    @Test fun preserveOnReopen() = runTest {
        val a = open(uidA)
        a.patients.create(Fixtures.patient)
        a.close()
        denied(a.patients.observeAll().first())
        val reopened = open(uidA)
        assertEquals(Fixtures.patient, reopened.patients.observeAll().first().data().single())
    }

    @Test fun preserveDemo() = runTest {
        val name = "demo-source-$suffix.db"
        databases += name
        val demo = Room.databaseBuilder(context, AppDatabase::class.java, name).build()
        try {
            DemoDataSeeder(demo, Clock.fixed(Fixtures.at(11, 30), Fixtures.zone), Fixtures.zone).seed()
            val before = demo.patientDao().observeAll().first()
            val a = open(uidA)
            assertTrue(a.patients.observeAll().first().data().isEmpty())
            a.patients.create(Fixtures.patient.copy(nombre = "Cuenta local"))
            assertEquals(before, demo.patientDao().observeAll().first())
            assertEquals(5, demo.doseDao().observeAll(null, null, null, null).first().size)
        } finally { demo.close() }
    }

    @Test fun noFakeHardware() = runTest {
        val a = open(uidA)
        a.patients.create(Fixtures.patient)
        a.devices.save(Fixtures.device)
        val result = a.devices.refresh(Fixtures.patient.id) as AppResult.Failure
        assertEquals(ErrorCode.REMOTE, result.error.code)
        assertEquals(Fixtures.device, a.devices.observe(Fixtures.patient.id).first().data())
    }
}

private object FixturesAlert {
    val value = com.dante.dispensalud.domain.model.AppAlert("alert-1", Fixtures.patient.id,
        com.dante.dispensalud.domain.model.AlertType.STOCK_BAJO, "Aviso de prueba local", Fixtures.at(11))
}
