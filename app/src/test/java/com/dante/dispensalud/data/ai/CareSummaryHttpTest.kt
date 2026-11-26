package com.dante.dispensalud.data.ai

import android.app.Application
import com.dante.dispensalud.data.account.LocalTestAuth
import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.model.*
import java.time.LocalDate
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

@RunWith(RobolectricTestRunner::class) @Config(sdk=[35],application=Application::class)
class CareSummaryHttpTest {
    private val server=MockWebServer()
    private val auth=LocalTestAuth()
    private val snapshot=CareSnapshot("patient-one",LocalDate.of(2026,11,25),1,3,1,1,1,0)
    private val refreshes=mutableListOf<Boolean>()
    private lateinit var repo:RemoteCareSummaryRepository
    @Before fun setup() {
        server.start();auth.verify("account-one")
        repo=RemoteCareSummaryRepository(auth,PrescriptionTokenProvider { _,force -> refreshes += force; "test-token" },
            CareSummaryHttp(server.url("/").toString(),OkHttpClient(),true))
    }
    @After fun cleanup() { server.shutdown() }
    private fun success(hash:String=snapshot.fingerprint)=MockResponse().setHeader("Content-Type","application/json").setBody(
        JSONObject().put("schemaVersion",1).put("status","ready").put("summary","Texto exclusivo de prueba")
            .put("provider","test-double").put("fingerprint",hash).put("generatedAt","2026-11-25T12:00:00Z").toString())
    @Test fun onlyAggregateCountsAndIdentifiersReachTheBackendAndTokenStaysInHeader() = runBlocking {
        server.enqueue(success());assertTrue(repo.summarize(snapshot) is AppResult.Success)
        val request=server.takeRequest();assertEquals("/api/ai/v1/care-summary/",request.path)
        assertEquals("Bearer test-token",request.getHeader("Authorization"))
        val body=JSONObject(request.body.readUtf8());assertEquals("patient-one",body.getString("patientId"))
        assertEquals(setOf("date","activeTreatments","due","taken","missed","pending","unreadAlerts"),body.getJSONObject("snapshot").keys().asSequence().toSet())
    }
    @Test fun unauthorizedResponseRefreshesExactlyOnce() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"));server.enqueue(success())
        assertTrue(repo.summarize(snapshot) is AppResult.Success);assertEquals(listOf(false,true),refreshes)
    }
    @Test fun aLateResponseAfterAccountChangeIsRejected() = runBlocking {
        server.enqueue(success().setBodyDelay(250,TimeUnit.MILLISECONDS))
        val operation=async { repo.summarize(snapshot) }
        withContext(Dispatchers.IO) { server.takeRequest() };auth.verify("account-other")
        assertEquals(ErrorCode.ACCESS_DENIED,(operation.await() as AppResult.Failure).error.code)
    }
    @Test fun signedOutSessionCannotSendAnything() = runBlocking {
        auth.signOut();assertTrue(repo.summarize(snapshot) is AppResult.Failure);assertEquals(0,server.requestCount)
    }
    @Test fun foreignOriginIsRejectedBeforeNetworking() {
        assertThrows(IllegalArgumentException::class.java) { CareSummaryHttp("https://foreign.invalid",OkHttpClient()) }
    }
    @Test fun redirectIsNotFollowedAndDoesNotBecomeAResult() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location","https://foreign.invalid"))
        assertTrue(repo.summarize(snapshot) is AppResult.Failure);assertEquals(1,server.requestCount)
    }
    @Test fun mismatchedSnapshotIsRejected() = runBlocking {
        server.enqueue(success("f".repeat(64)));assertTrue(repo.summarize(snapshot) is AppResult.Failure)
    }
}
