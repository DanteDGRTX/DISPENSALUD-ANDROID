package com.dante.dispensalud.data.photos

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class) @Config(sdk=[35])
class PhotoHttpTest {
    private fun client()=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
    @Test fun `bearer stays in header and redirects are not followed`()=runBlocking {
        val server=MockWebServer();server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location","https://invalid.example/"))
            try {PhotoHttp(server.url("/").toString(),client(),true).request("fixture-only","profile/");fail("redirect")}
            catch(error: PhotoFailure){assertEquals(302,error.status)}
            val request=server.takeRequest();assertEquals("Bearer fixture-only",request.getHeader("Authorization"));assertEquals("/api/photos/v1/profile/",request.path);assertNull(request.getHeader("Cookie"));assertEquals(1,server.requestCount)
        }finally{server.shutdown()}
    }
    @Test fun `raw upload is JPEG bytes not a local URI`()=runBlocking {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val source=File.createTempFile("fixture-photo-",".png",context.cacheDir)
        source.outputStream().use {Bitmap.createBitmap(32,24,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,it)}
        val bytes=prepareUpload(context,Uri.fromFile(source));assertTrue(source.exists());assertEquals(255,bytes[0].toInt() and 255);assertEquals(216,bytes[1].toInt() and 255)
        val server=MockWebServer();server.start()
        try {server.enqueue(MockResponse().setBody("{}"));PhotoHttp(server.url("/").toString(),client(),true).request("fixture","profile/","PUT",bytes,"none","fixture-mutation");val request=server.takeRequest();assertArrayEquals(bytes,request.body.readByteArray());assertEquals("image/jpeg",request.getHeader("Content-Type"));assertEquals("none",request.getHeader("If-Match"))}finally{server.shutdown();source.delete()}
    }
    @Test fun `references reject URLs and shared subject remains separate`() {
        val id="a".repeat(32)
        val json=JSONObject().put("subject","profile").put("state","ready").put("photoId",id).put("etag",id).put("reference","private-photo:v1:$id")
        assertEquals("profile",SharedPhoto.parse(json).subject)
        for(ref in listOf("content://local","file:///local","blob:local","data:image/png;base64,x","https://invalid.example/photo")){
            try{SharedPhoto.parse(json.put("reference",ref));fail(ref)}catch(_:IllegalArgumentException){}
        }
    }
    @Test fun `untrusted origin and path rejected before network`() {
        try{PhotoHttp("https://invalid.example",client());fail()}catch(_:IllegalArgumentException){}
        runBlocking {try{PhotoHttp("https://www.dispensalud.site",client()).request("fixture","https://invalid.example");fail()}catch(_:IllegalArgumentException){}}
    }
    @Test fun `network failure returns retry message`()=runBlocking {
        val server=MockWebServer();server.start();val base=server.url("/").toString();server.shutdown()
        try{PhotoHttp(base,client(),true).request("fixture","profile/");fail()}catch(error:PhotoFailure){assertTrue(error.detail.contains("Reintenta",true)||error.detail.contains("reintenta"));assertEquals(0,error.status)}
    }
}
