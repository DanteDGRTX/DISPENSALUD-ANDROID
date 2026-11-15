package com.dante.dispensalud.data.auth

import com.dante.dispensalud.domain.auth.AuthResult
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.auth.AuthUser
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Simula el transporte; estas pruebas no llaman a Firebase ni crean cuentas reales. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class FirebaseAuthRepositoryTest {
    private val user = AuthUser("uid-local-test", "Prueba local", "local@example.test", false)

    @Test fun `sin usuario restaurado queda sin sesion`() = runTest {
        val repo = FirebaseAuthRepository(TestAuthClient(), backgroundScope)
        assertEquals(AuthSession.SignedOut, repo.session.value)
    }

    @Test fun `restauracion consulta servidor antes de permitir cuenta verificada`() = runTest {
        val client = TestAuthClient(user.copy(emailVerified = true))
        client.reloadAction = { client.currentUser = user }
        val repo = FirebaseAuthRepository(client, backgroundScope)
        assertEquals(AuthSession.Restoring, repo.session.value)
        runCurrent()
        assertTrue(repo.session.value is AuthSession.PendingVerification)
        assertEquals(1, client.reloads)
    }

    @Test fun `restauracion sin red no usa verificacion almacenada como acceso`() = runTest {
        val client = TestAuthClient(user.copy(emailVerified = true))
        client.reloadAction = { throw FirebaseNetworkException("detalle privado") }
        val repo = FirebaseAuthRepository(client, backgroundScope)
        runCurrent()
        assertTrue(repo.session.value is AuthSession.Unavailable)
        assertFalse((repo.session.value as AuthSession.Unavailable).message.contains("detalle privado"))
    }

    @Test fun `registro guarda nombre y envia verificacion sin conceder acceso`() = runTest {
        val client = TestAuthClient()
        val repo = FirebaseAuthRepository(client, backgroundScope)
        val result = repo.register("Nombre de prueba", user.email, "clave-local")
        runCurrent()
        assertTrue(result is AuthResult.Success)
        assertEquals(1, client.created)
        assertEquals(1, client.sent)
        assertEquals("Nombre de prueba", (repo.session.value as AuthSession.PendingVerification).user.name)
    }

    @Test fun `fallo de envio conserva cuenta creada y permite reenviar sin duplicarla`() = runTest {
        val client = TestAuthClient()
        client.sendAction = { throw FirebaseNetworkException("sin red") }
        val repo = FirebaseAuthRepository(client, backgroundScope)
        val result = repo.register(user.name, user.email, "clave-local") as AuthResult.Failure
        runCurrent()
        assertTrue(result.message.contains("La cuenta se creó"))
        assertTrue(repo.session.value is AuthSession.PendingVerification)
        client.sendAction = {}
        assertTrue(repo.resendVerification() is AuthResult.Success)
        assertEquals(1, client.created)
        assertEquals(2, client.sent)
    }

    @Test fun `verificacion cambia solo al recargar y refrescar token`() = runTest {
        val client = TestAuthClient(user)
        val repo = FirebaseAuthRepository(client, backgroundScope)
        runCurrent()
        assertTrue(repo.session.value is AuthSession.PendingVerification)
        client.reloadAction = { client.currentUser = user.copy(emailVerified = true) }
        assertTrue(repo.refreshSession() is AuthResult.Success)
        assertTrue(repo.session.value is AuthSession.Verified)
        assertEquals(2, client.reloads)
        repo.resendVerification()
        assertEquals(0, client.sent)
    }

    @Test fun `iniciar sesion sin verificar conserva puerta de verificacion`() = runTest {
        val client = TestAuthClient()
        val repo = FirebaseAuthRepository(client, backgroundScope)
        repo.signIn(user.email, "clave-local")
        assertTrue(repo.session.value is AuthSession.PendingVerification)
    }

    @Test fun `credenciales invalidas no generan sesion ficticia`() = runTest {
        val client = TestAuthClient()
        client.signInAction = { throw FirebaseAuthException("ERROR_INVALID_CREDENTIAL", "detalle privado") }
        val repo = FirebaseAuthRepository(client, backgroundScope)
        assertTrue(repo.signIn(user.email, "incorrecta") is AuthResult.Failure)
        assertEquals(AuthSession.SignedOut, repo.session.value)
    }

    @Test fun `usuario revocado durante recarga cierra sesion`() = runTest {
        val client = TestAuthClient(user)
        val repo = FirebaseAuthRepository(client, backgroundScope)
        runCurrent()
        client.reloadAction = { throw FirebaseAuthException("ERROR_USER_DISABLED", "detalle privado") }
        assertTrue(repo.refreshSession() is AuthResult.Failure)
        assertNull(client.currentUser)
        assertEquals(AuthSession.SignedOut, repo.session.value)
    }

    @Test fun `recuperacion no revela si existe un correo`() = runTest {
        val client = TestAuthClient()
        val repo = FirebaseAuthRepository(client, backgroundScope)
        val found = repo.resetPassword(user.email)
        client.resetAction = { throw FirebaseAuthException("ERROR_USER_NOT_FOUND", "detalle privado") }
        assertEquals(found, repo.resetPassword(user.email))
    }

    @Test fun `si el SDK cierra la sesion al recargar no queda una cuenta bloqueada`() = runTest {
        val client = TestAuthClient(user)
        val repo = FirebaseAuthRepository(client, backgroundScope)
        runCurrent()
        client.reloadAction = {
            client.signOut()
            throw FirebaseAuthException("ERROR_USER_DISABLED", "detalle privado")
        }
        assertTrue(repo.refreshSession() is AuthResult.Failure)
        assertEquals(AuthSession.SignedOut, repo.session.value)
    }

    @Test fun `cerrar sesion funciona sin conexion y quita el acceso`() = runTest {
        val client = TestAuthClient(user.copy(emailVerified = true))
        val repo = FirebaseAuthRepository(client, backgroundScope)
        runCurrent()
        client.reloadAction = { throw FirebaseNetworkException("sin red") }
        repo.signOut()
        assertEquals(AuthSession.SignedOut, repo.session.value)
        assertNull(client.currentUser)
    }

    @Test fun `timeout al restaurar ofrece reintento sin verificar cuenta`() = runTest {
        val client = TestAuthClient(user.copy(emailVerified = true))
        val repo = FirebaseAuthRepository(client, backgroundScope)
        runCurrent()
        client.reloadAction = { delay(30_000) }
        assertTrue(repo.refreshSession() is AuthResult.Failure)
        assertTrue(repo.session.value is AuthSession.Unavailable)
    }

    @Test fun `cancelacion se propaga sin traducirse a error de negocio`() = runTest {
        val client = TestAuthClient()
        client.signInAction = { throw CancellationException("cancelación de prueba") }
        val repo = FirebaseAuthRepository(client, backgroundScope)
        try {
            repo.signIn(user.email, "clave-local")
            fail("Debe propagar cancelación")
        } catch (_: CancellationException) { }
    }

    @Test fun `errores de red cuota y configuracion tienen mensajes controlados`() {
        assertTrue(authErrorMessage(FirebaseNetworkException("privado")).contains("Internet"))
        assertTrue(authErrorMessage(FirebaseTooManyRequestsException("privado")).contains("Espera"))
        assertTrue(authErrorMessage(FirebaseAuthException("ERROR_OPERATION_NOT_ALLOWED", "privado")).contains("configuración"))
        assertFalse(authErrorMessage(IllegalStateException("privado")).contains("privado"))
    }
}

private class TestAuthClient(override var currentUser: AuthUser? = null) : AuthClient {
    var created = 0
    var sent = 0
    var reloads = 0
    var reloadAction: suspend () -> Unit = {}
    var sendAction: suspend () -> Unit = {}
    var signInAction: suspend () -> Unit = {}
    var resetAction: suspend () -> Unit = {}
    private var listener: () -> Unit = {}
    override fun observeAuthChanges(onChange: () -> Unit) { listener = onChange; listener() }
    override suspend fun createAccount(email: String, password: String) {
        created++
        currentUser = AuthUser("uid-local-test", "", email, false)
        listener()
    }
    override suspend fun updateName(name: String) { currentUser = currentUser!!.copy(name = name) }
    override suspend fun signIn(email: String, password: String) { signInAction(); currentUser = AuthUser("uid-local-test", "", email, false); listener() }
    override suspend fun reloadAndRefreshToken() { reloads++; reloadAction() }
    override suspend fun sendVerification() { sent++; sendAction() }
    override suspend fun resetPassword(email: String) { resetAction() }
    override fun signOut() { currentUser = null; listener() }
}
