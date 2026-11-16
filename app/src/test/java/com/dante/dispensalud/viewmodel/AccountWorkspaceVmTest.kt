package com.dante.dispensalud.viewmodel

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.data.account.*
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.auth.AuthSession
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
class AccountWorkspaceVmTest {
    @get:Rule val main = MainDispatcherRule(UnconfinedTestDispatcher())
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val auth = LocalTestAuth()
    private val store = ViewModelStore()
    private val uidA = "test-vm-A-${UUID.randomUUID()}"
    private val uidB = "test-vm-B-${UUID.randomUUID()}"
    private val opened = mutableListOf<AccountDataSession>()

    private fun vm(): AccountWorkspaceViewModel = ViewModelProvider(store, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AccountWorkspaceViewModel(auth,
            AccountDataSessionFactory(context, auth, Fixtures.zone), Clock.fixed(Fixtures.at(11, 30), Fixtures.zone), Fixtures.zone) as T
    })[AccountWorkspaceViewModel::class.java]

    private suspend fun ready(vm: AccountWorkspaceViewModel, uid: String): AccountDataSession = withContext(Dispatchers.IO) {
        withTimeout(10_000) {
            vm.state.filterIsInstance<AccountWorkspaceState.Ready>().first { it.session.uid == uid }.session.also { opened += it }
        }
    }

    @After fun cleanup() = runBlocking {
        store.clear()
        opened.forEach { it.close() }
        for (uid in listOf(uidA, uidB)) context.deleteDatabase(accountDatabaseName(uid))
    }

    @Test fun switchAndRestore() = runTest {
        val vm = vm()
        auth.verify(uidA)
        val a = ready(vm, uidA)
        a.patients.create(Fixtures.patient)
        auth.verify(uidB)
        val b = ready(vm, uidB)
        assertFalse(a.isActive)
        assertTrue((b.patients.observeAll().first() as AppResult.Success).data.isEmpty())
        auth.verify(uidA)
        val restored = ready(vm, uidA)
        assertFalse(b.isActive)
        assertNotEquals(a.instanceId, restored.instanceId)
        assertEquals(Fixtures.patient, (restored.patients.observeAll().first() as AppResult.Success).data.single())
        auth.signOut()
        runCurrent()
        assertFalse(restored.isActive)
        assertFalse(vm.state.value is AccountWorkspaceState.Ready)
    }

    @Test fun unverifiedNoDatabase() = runTest {
        val vm = vm()
        auth.session.value = AuthSession.PendingVerification(auth.user(uidA).copy(emailVerified = false))
        runCurrent()
        assertFalse(vm.state.value is AccountWorkspaceState.Ready)
        assertFalse(context.getDatabasePath(accountDatabaseName(uidA)).exists())
    }
}
