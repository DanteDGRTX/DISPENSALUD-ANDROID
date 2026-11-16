package com.dante.dispensalud.data.photos

import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class PhotoFailure(val detail: String, val status: Int = 0) : Exception("private-photo-error")

data class SharedPhoto(val subject: String, val state: String, val photoId: String?, val reference: String?, val etag: String) {
    fun json() = JSONObject().put("subject", subject).put("state", state).put("photoId", photoId ?: JSONObject.NULL)
        .put("reference", reference ?: JSONObject.NULL).put("etag", etag)
    companion object {
        fun empty(subject: String) = SharedPhoto(subject, "empty", null, null, "none")
        fun parse(value: JSONObject): SharedPhoto {
            val subject=value.getString("subject"); val state=value.getString("state")
            val id=if(value.isNull("photoId")) null else value.getString("photoId")
            val reference=if(value.isNull("reference")) null else value.getString("reference")
            val etag=value.getString("etag")
            require(subject == "profile" || subject.matches(Regex("patient:[A-Za-z0-9][A-Za-z0-9_-]{0,127}")))
            require(state in setOf("ready","empty","deleted"))
            require(etag == "none" || etag.matches(Regex("[a-f0-9]{32}")))
            require(if(state=="ready") id?.matches(Regex("[a-f0-9]{32}"))==true && reference=="private-photo:v1:$id" else id==null&&reference==null)
            return SharedPhoto(subject,state,id,reference,etag)
        }
    }
}

/** Only fixed-origin paths; no redirects, tokens in URLs, disk HTTP cache or logging. */
class PhotoHttp(base: String, private val client: OkHttpClient, allowLocal: Boolean = false) {
    private val origin=base.toHttpUrl()
    private val calls=java.util.Collections.synchronizedSet(mutableSetOf<Call>())
    init {
        require(origin.encodedPath == "/" && origin.query == null && origin.username.isEmpty() && origin.password.isEmpty())
        require(origin.scheme=="https" && origin.host in setOf("www.dispensalud.site","app.dispensalud.site") || allowLocal&&origin.scheme=="http"&&origin.host in setOf("127.0.0.1","10.0.2.2","localhost"))
        require(!client.followRedirects && !client.followSslRedirects && client.cache==null)
    }
    fun cancelAll() { synchronized(calls) { calls.forEach { it.cancel() } } }
    suspend fun request(token: String, path: String, method: String="GET", bytes: ByteArray?=null, etag: String?=null, mutation: String?=null): ByteArray {
        require(path.matches(Regex("(?:|profile/|patients/[A-Za-z0-9_-]{1,128}/|files/[a-f0-9]{32}/)")))
        require(token.isNotBlank() && !token.contains('\n'))
        val builder=Request.Builder().url(origin.newBuilder().encodedPath("/api/photos/v1/$path").build())
            .header("Authorization","Bearer $token").header("Cache-Control","no-store")
        if(etag!=null)builder.header("If-Match",etag)
        if(mutation!=null)builder.header("Idempotency-Key",mutation)
        builder.method(method,if(method=="PUT") requireNotNull(bytes).toRequestBody("image/jpeg".toMediaType()) else null)
        val call=client.newCall(builder.build());calls.add(call)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object: Callback {
                override fun onFailure(call: Call,e: IOException) {calls.remove(call);if(continuation.isActive)continuation.resumeWithException(PhotoFailure("No se pudo conectar. Conserva la selección y reintenta."))}
                override fun onResponse(call: Call,response: Response) {
                    try {
                        val data=response.use { result ->
                            val output=ByteArrayOutputStream()
                            result.body?.byteStream()?.use { input ->
                                val buffer=ByteArray(4096)
                                while(true){val count=input.read(buffer);if(count<0)break;output.write(buffer,0,count);if(output.size()>131072)throw PhotoFailure("Respuesta de imagen demasiado grande.")}
                            }
                            val content=output.toByteArray()
                            if(!result.isSuccessful){val message=runCatching { JSONObject(String(content,Charsets.UTF_8)).getJSONObject("error").getString("message") }.getOrDefault("No se pudo completar la operación. Reintenta.");throw PhotoFailure(message,result.code)}
                            if(path.startsWith("files/")&&result.header("Content-Type")?.substringBefore(';')!="image/jpeg")throw PhotoFailure("Imagen remota inválida.")
                            content
                        }
                        if(continuation.isActive)continuation.resume(data)
                    }catch(error: Exception){if(continuation.isActive)continuation.resumeWithException(if(error is PhotoFailure)error else PhotoFailure("No se pudo leer la foto. Reintenta."))}
                    finally { calls.remove(call) }
                }
            })
        }
    }
}
