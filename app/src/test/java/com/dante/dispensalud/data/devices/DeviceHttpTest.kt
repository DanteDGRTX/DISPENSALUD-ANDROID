package com.dante.dispensalud.data.devices

import android.app.Application
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class DeviceHttpTest {
    private val server=MockWebServer()
    private lateinit var http:DeviceHttp
    @Before fun setup(){server.start();http=DeviceHttp(server.url("/").toString(),OkHttpClient(),true)}
    @After fun close(){server.shutdown()}
    @Test fun bearerStaysInHeadersAndTheBodyIsJson(){
        server.enqueue(MockResponse().setBody("{\"id\":\"test\"}"))
        http.request("","private-test-token","POST",JSONObject().put("name","Casa"))
        val request=server.takeRequest()
        assertEquals("/api/devices/v1/",request.path)
        assertEquals("Bearer private-test-token",request.getHeader("Authorization"))
        assertFalse(request.path!!.contains("private-test-token"))
        assertEquals("Casa",JSONObject(request.body.readUtf8()).getString("name"))
    }
    @Test fun redirectsCannotForwardTheCredential(){
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location","https://example.com/").setBody("{}"))
        assertThrows(IllegalStateException::class.java){http.request("","private-test-token")}
        assertEquals(1,server.requestCount)
    }
    @Test fun missingApiHasAnActionableMessage(){
        server.enqueue(MockResponse().setResponseCode(404).setBody("<html>Not Found</html>"))
        val error=assertThrows(IllegalStateException::class.java){http.request("","private-test-token")}
        assertTrue(error.message!!.contains("disponible"))
    }
    @Test fun serverPermissionErrorIsShown(){
        server.enqueue(MockResponse().setResponseCode(403).setBody("{\"error\":\"No tienes permiso\"}"))
        val error=assertThrows(IllegalStateException::class.java){http.request("","private-test-token")}
        assertEquals("No tienes permiso",error.message)
    }
    @Test fun clientRejectsForeignOriginsAndPaths(){
        assertThrows(IllegalArgumentException::class.java){DeviceHttp("https://example.com",OkHttpClient())}
        assertThrows(IllegalArgumentException::class.java){http.request("../photos/","private-test-token")}
        assertThrows(IllegalArgumentException::class.java){http.request("${"a".repeat(24)}/unknown/","private-test-token")}
        assertEquals(0,server.requestCount)
    }
    @Test fun allowsControlAndCommandsPathsWithBearerHeader() {
        val deviceId = "a".repeat(24)
        server.enqueue(MockResponse().setBody("{\"schema\":2}"))
        server.enqueue(MockResponse().setBody("{\"duplicate\":false}"))
        http.request("$deviceId/control/", "private-test-token", "GET")
        val cmdBody = JSONObject()
            .put("requestId", "b".repeat(32))
            .put("action", "SET_LED")
            .put("slot", 2)
            .put("parameters", JSONObject().put("on", true).put("durationMs", 30000))
            .put("expiresInMs", 45000)
        http.request("$deviceId/commands/", "private-test-token", "POST", cmdBody)

        val getReq = server.takeRequest()
        assertEquals("/api/devices/v1/$deviceId/control/", getReq.path)
        assertEquals("GET", getReq.method)
        assertEquals("Bearer private-test-token", getReq.getHeader("Authorization"))

        val postReq = server.takeRequest()
        assertEquals("/api/devices/v1/$deviceId/commands/", postReq.path)
        assertEquals("POST", postReq.method)
        assertEquals("Bearer private-test-token", postReq.getHeader("Authorization"))
        val sentJson = JSONObject(postReq.body.readUtf8())
        assertEquals("b".repeat(32), sentJson.getString("requestId"))
        assertEquals("SET_LED", sentJson.getString("action"))
        assertEquals(2, sentJson.getInt("slot"))
        assertTrue(sentJson.getJSONObject("parameters").getBoolean("on"))
    }
}
