package com.dante.dispensalud.data.devices

import android.app.Application
import com.dante.dispensalud.data.account.LocalTestAuth
import com.dante.dispensalud.data.ai.PrescriptionTokenProvider
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk=[35],application=Application::class)
class DeviceRepositoryTest {
    private val server=MockWebServer()
    private val auth=LocalTestAuth()
    private val refreshes=mutableListOf<Boolean>()
    private lateinit var repository:DeviceRepository
    @Before fun setup() {
        server.start();auth.verify("account-a")
        repository=DeviceRepository(auth,PrescriptionTokenProvider { _,force -> refreshes+=force;"fictitious-token" },DeviceHttp(server.url("/").toString(),OkHttpClient(),true))
    }
    @After fun close() { server.shutdown() }
    @Test fun refreshesAnExpiredTokenOnceAndUsesTheSameAccount()=runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{\"error\":\"Renueva la sesión\"}"))
        server.enqueue(MockResponse().setBody("{\"devices\":[]}"))
        assertEquals(0,repository.request("","GET",null).getJSONArray("devices").length())
        assertEquals(listOf(false,true),refreshes);assertEquals(2,server.requestCount)
    }
    @Test fun lateResponseCannotCrossAccounts()=runBlocking {
        server.enqueue(MockResponse().setBody("{\"devices\":[]}").setBodyDelay(250,TimeUnit.MILLISECONDS))
        val pending=async { runCatching { repository.request("","GET",null) } }
        withContext(Dispatchers.IO) { server.takeRequest() };auth.verify("account-b")
        assertEquals(403,(pending.await().exceptionOrNull() as DeviceFailure).status)
    }
    @Test fun signingOutPreventsAnyRequest()=runBlocking {
        auth.signOut()
        try { repository.request("","GET",null);fail("Signed-out account must not reach HTTP") }
        catch(error:DeviceFailure) { assertEquals(401,error.status) }
        assertEquals(0,server.requestCount);assertTrue(refreshes.isEmpty())
    }
    @Test fun cancellationStopsAnUnansweredHttpRequest()=runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val pending=launch { repository.request("","GET",null) }
        withContext(Dispatchers.IO) { server.takeRequest() }
        withTimeout(2000) { pending.cancelAndJoin() }
        assertTrue(pending.isCancelled)
    }
}
