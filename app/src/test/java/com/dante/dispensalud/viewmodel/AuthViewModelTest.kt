package com.dante.dispensalud.viewmodel

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.dante.dispensalud.domain.auth.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val store = ViewModelStore()
    private val repository = TestAuthRepository()
    private val profiles = TestProfiles()
    private fun vm() = ViewModelProvider(store, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = AuthViewModel(repository, profiles) as T
    })[AuthViewModel::class.java]
    @After fun clear() { store.clear() }

    @Test fun `valida nombre correo longitud y confirmacion antes de Firebase`() = runTest {
        val vm = vm()
        listOf(
            listOf("", "local@example.test", "123456", "123456"),
            listOf("Nombre", "invalido", "123456", "123456"),
            listOf("Nombre", "local@example.test", "12345", "12345"),
            listOf("Nombre", "local@example.test", "123456", "123457"),
        ).forEach { (name, email, password, confirmation) ->
            vm.register(name, email, password, confirmation)
            assertNotNull(vm.operation.value.error)
        }
        runCurrent()
        assertEquals(0, repository.calls)
    }

    @Test fun `normaliza correo y nombre sin alterar contrasena ni guardarla en estados`() = runTest {
        val vm = vm()
        vm.register(" Nombre ", " local@example.test ", " clave ", " clave ")
        assertTrue(vm.operation.value.loading)
        runCurrent()
        assertEquals(listOf("Nombre", "local@example.test", " clave "), repository.arguments)
        assertFalse(vm.operation.value.toString().contains("clave"))
        assertFalse(vm.operation.value.loading)
    }

    @Test fun `ignora dobles toques hasta finalizar`() = runTest {
        val wait = CompletableDeferred<AuthResult>()
        repository.waitFor = wait
        val vm = vm()
        vm.signIn("local@example.test", "clave-local")
        vm.signIn("local@example.test", "clave-local")
        runCurrent()
        assertEquals(1, repository.calls)
        assertTrue(vm.operation.value.loading)
        wait.complete(AuthResult.Failure("Sin conexión"))
        runCurrent()
        assertEquals("Sin conexión", vm.operation.value.error)
        assertFalse(vm.operation.value.loading)
    }

    @Test fun `el acceso depende del repositorio y nunca de un rol de UI`() = runTest {
        val vm = vm()
        vm.signIn("local@example.test", "clave-local")
        runCurrent()
        assertEquals(AuthSession.SignedOut, vm.session.value)
        val user = AuthUser("uid-local-test", "Nombre", "local@example.test", false)
        repository.session.value = AuthSession.PendingVerification(user)
        assertTrue(vm.session.value is AuthSession.PendingVerification)
        repository.session.value = AuthSession.Verified(user.copy(emailVerified = true))
        assertTrue(vm.session.value is AuthSession.Verified)
        vm.signOut()
        runCurrent()
        assertEquals(AuthSession.SignedOut, vm.session.value)
    }

    @Test fun `recuperacion valida email y muestra respuesta sin salir del formulario`() = runTest {
        val vm = vm()
        vm.resetPassword("sin correo")
        assertNotNull(vm.operation.value.error)
        assertEquals(0, repository.calls)
        vm.resetPassword(" local@example.test ")
        runCurrent()
        assertEquals(listOf("local@example.test"), repository.arguments)
        assertEquals("Solicitud enviada", vm.operation.value.message)
        assertEquals(AuthSession.SignedOut, vm.session.value)
        vm.clearMessage()
        assertNull(vm.operation.value.message)
    }

    @Test fun profileIsLocalAndIsolated() = runTest {
        profiles.values["uid-A"] = PresentationProfile.CUIDADOR
        val vm = vm(); runCurrent()
        repository.session.value = AuthSession.Verified(AuthUser("uid-A", "A", "a@example.test", true))
        runCurrent()
        assertEquals(PresentationProfile.CUIDADOR, vm.profile.value.profile)
        vm.selectProfile(PresentationProfile.USUARIO)
        assertEquals(PresentationProfile.USUARIO, profiles.values["uid-A"])
        repository.session.value = AuthSession.Verified(AuthUser("uid-B", "B", "b@example.test", true))
        runCurrent()
        assertEquals("uid-B", vm.profile.value.uid)
        assertNull(vm.profile.value.profile)
        assertEquals(0, repository.calls)
        vm.signOut(); runCurrent()
        assertNull(vm.profile.value.uid)
        assertEquals(PresentationProfile.USUARIO, profiles.values["uid-A"])
    }

    @Test fun draftBindsOnlyAfterAuthentication() = runTest {
        val vm = vm(); runCurrent()
        vm.selectProfile(PresentationProfile.CUIDADOR)
        assertTrue(profiles.values.isEmpty())
        repository.session.value = AuthSession.PendingVerification(AuthUser("uid-real", "", "local@example.test", false))
        runCurrent()
        assertEquals(PresentationProfile.CUIDADOR, profiles.values["uid-real"])
        assertEquals(AuthSession.PendingVerification(AuthUser("uid-real", "", "local@example.test", false)), vm.session.value)
    }
}

private class TestProfiles : ProfilePreferences {
    val values = mutableMapOf<String, PresentationProfile>()
    override fun read(uid: String) = values[uid]
    override fun save(uid: String, profile: PresentationProfile) { values[uid] = profile }
}

private class TestAuthRepository : AuthRepository {
    override val session = MutableStateFlow<AuthSession>(AuthSession.SignedOut)
    var calls = 0
    var arguments = emptyList<String>()
    var waitFor: CompletableDeferred<AuthResult>? = null
    private suspend fun result(vararg values: String): AuthResult {
        calls++; arguments = values.toList()
        return waitFor?.await() ?: AuthResult.Success("Solicitud enviada")
    }
    override suspend fun register(name: String, email: String, password: String) = result(name, email, password)
    override suspend fun signIn(email: String, password: String) = result(email, password)
    override suspend fun resetPassword(email: String) = result(email)
    override suspend fun resendVerification() = result()
    override suspend fun refreshSession() = result()
    override suspend fun signOut(): AuthResult { session.value = AuthSession.SignedOut; return result() }
}
