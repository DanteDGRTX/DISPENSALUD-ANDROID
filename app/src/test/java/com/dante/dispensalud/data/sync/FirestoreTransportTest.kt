package com.dante.dispensalud.data.sync

import com.dante.dispensalud.domain.sync.*
import com.dante.dispensalud.viewmodel.Fixtures
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class FirestoreTransportTest {
    private val server=MockWebServer()
    private val client=OkHttpClient.Builder().retryOnConnectionFailure(false).build()
    @Before fun start() { server.start() }
    @After fun stop() { server.shutdown(); client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown() }
    private fun remote(tokens: SyncTokens, uid: String="A") = FirestoreRestTransport(uid,"demo-dispensalud-sync",tokens,client,server.url("/"))

    @Test fun pinnedAccount() = runBlocking {
        val a=TestTokens("A"); val b=TestTokens("B")
        server.enqueue(MockResponse().setBody("{}").setHeadersDelay(250,TimeUnit.MILLISECONDS))
        supervisorScope {
            val operation=async(Dispatchers.IO) { runCatching { remote(a).list(SyncCollection.PATIENTS) } }
            val first=withContext(Dispatchers.IO) { requireNotNull(server.takeRequest(3,TimeUnit.SECONDS)) }
            assertEquals("Bearer token-A",first.getHeader("Authorization")); assertTrue(requireNotNull(first.path).contains("/users/A/"))
            a.active=false
            val error=operation.await().exceptionOrNull()
            assertEquals(SyncError.AUTHENTICATION,(error as SyncProblem).reason)
        }
        server.enqueue(MockResponse().setBody("{}")); remote(b,"B").list(SyncCollection.PATIENTS)
        val second=server.takeRequest(); assertEquals("Bearer token-B",second.getHeader("Authorization")); assertTrue(requireNotNull(second.path).contains("/users/B/"))
    }
    @Test fun revokedBeforeSend() = runBlocking {
        val tokens=TestTokens("A"); tokens.revokeOnToken=true
        val error=runCatching { remote(tokens).list(SyncCollection.PATIENTS) }.exceptionOrNull()
        assertEquals(SyncError.AUTHENTICATION,(error as SyncProblem).reason); assertEquals(0,server.requestCount)
    }
    @Test fun conditionalCommit() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"writeResults":[{"updateTime":"2026-11-16T00:00:00Z"}]}"""))
        val row=SyncRecord("patients",Fixtures.patient.id,SyncCodec.patient(Fixtures.patient),false,"mutation-1")
        remote(TestTokens("A")).put(row)
        val request=server.takeRequest(); assertTrue(requireNotNull(request.path).endsWith("documents:commit"))
        val write=JSONObject(request.body.readUtf8()).getJSONArray("writes").getJSONObject(0)
        assertFalse(write.getJSONObject("currentDocument").getBoolean("exists"))
        assertEquals("REQUEST_TIME",write.getJSONArray("updateTransforms").getJSONObject(0).getString("setToServerValue"))
        assertEquals("A",write.getJSONObject("update").getJSONObject("fields").getJSONObject("ownerUid").getString("stringValue"))
        server.enqueue(MockResponse().setBody("""{"writeResults":[{"updateTime":"2026-11-16T00:01:00Z"}]}"""))
        remote(TestTokens("A")).put(row.copy(baseVersion=1,updateTime="2026-11-16T00:00:00Z",mutationId="mutation-2"))
        val next=JSONObject(server.takeRequest().body.readUtf8()).getJSONArray("writes").getJSONObject(0)
        assertEquals("2026-11-16T00:00:00Z",next.getJSONObject("currentDocument").getString("updateTime"))
    }
    @Test fun authorizationAndConflict() = runBlocking {
        for ((code,reason) in listOf(403 to SyncError.PERMISSION,412 to SyncError.CONFLICT,429 to SyncError.QUOTA)) {
            server.enqueue(MockResponse().setResponseCode(code).setBody("{}"))
            val error=runCatching { remote(TestTokens("A")).list(SyncCollection.PATIENTS) }.exceptionOrNull()
            assertEquals(reason,(error as SyncProblem).reason); server.takeRequest()
        }
        val tokens=TestTokens("A")
        server.enqueue(MockResponse().setResponseCode(401)); server.enqueue(MockResponse().setBody("{}"))
        remote(tokens).list(SyncCollection.PATIENTS); assertEquals(listOf(false,true),tokens.refreshes)
    }
    @Test fun cancellation() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val request=launch(Dispatchers.IO) { remote(TestTokens("A")).list(SyncCollection.PATIENTS) }
        withContext(Dispatchers.IO) { assertNotNull(server.takeRequest(3,TimeUnit.SECONDS)) }
        withTimeout(3_000) { request.cancelAndJoin() }
    }
}
private class TestTokens(private val uid: String) : SyncTokens {
    @Volatile var active=true
    var revokeOnToken=false
    val refreshes=mutableListOf<Boolean>()
    override fun checkActive() { if(!active) throw SyncProblem(SyncError.AUTHENTICATION) }
    override suspend fun token(forceRefresh: Boolean): String {
        refreshes += forceRefresh; if(revokeOnToken) active=false
        return "token-$uid"
    }
}
