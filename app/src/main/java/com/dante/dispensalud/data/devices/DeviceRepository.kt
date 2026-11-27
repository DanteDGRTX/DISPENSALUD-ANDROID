package com.dante.dispensalud.data.devices

import com.google.firebase.auth.FirebaseAuth
import javax.inject.Inject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import com.dante.dispensalud.domain.auth.AuthRepository
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.data.ai.PrescriptionTokenProvider
import com.dante.dispensalud.data.ai.FirebasePrescriptionTokenProvider
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.io.IOException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response

class DeviceFailure(message: String, val status: Int = 0) : IllegalStateException(message)
fun interface DeviceGateway {
    suspend fun request(path: String, method: String, body: JSONObject?): JSONObject
}

class DeviceHttp(baseUrl: String, http: OkHttpClient, allowLocal: Boolean = false) {
    private val base = baseUrl.trimEnd('/')
    private val client = http.newBuilder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).cache(null)
        .callTimeout(30,java.util.concurrent.TimeUnit.SECONDS).build()
    init {
        require(base == "https://www.dispensalud.site" || base == "https://app.dispensalud.site" ||
            (allowLocal && base.matches(Regex("http://(?:127\\.0\\.0\\.1|10\\.0\\.2\\.2|localhost):[0-9]+"))))
    }
    fun request(path: String, token: String, method: String = "GET", body: JSONObject? = null): JSONObject {
        require(path.matches(Regex("(?:[a-f0-9]{24}/(?:schedule/|credential/|invitations/|remove-member/|control/|commands/)?)?|accept/")))
        require(method in setOf("GET", "POST", "PUT"))
        val builder = Request.Builder().url("$base/api/devices/v1/$path")
            .header("Authorization", "Bearer $token").header("Cache-Control", "no-store")
        builder.method(method, if (method == "GET") null else
            (body ?: JSONObject()).toString().toRequestBody("application/json".toMediaType()))
        return parse(client.newCall(builder.build()).execute())
    }
    suspend fun requestCancellable(path: String, token: String, method: String, body: JSONObject?): JSONObject {
        require(path.matches(Regex("(?:[a-f0-9]{24}/(?:schedule/|credential/|invitations/|remove-member/|control/|commands/)?)?|accept/")))
        require(method in setOf("GET","POST","PUT"))
        val request = Request.Builder().url("$base/api/devices/v1/$path")
            .header("Authorization","Bearer $token").header("Cache-Control","no-store")
            .method(method,if(method == "GET") null else (body ?: JSONObject()).toString().toRequestBody("application/json".toMediaType())).build()
        val call = client.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call,e: IOException) {
                    if(continuation.isActive) continuation.resumeWithException(DeviceFailure("No se pudo conectar con el pastillero. Reintenta."))
                }
                override fun onResponse(call: Call,response: Response) {
                    try { val result = parse(response); if(continuation.isActive) continuation.resume(result) }
                    catch(error: Exception) { if(continuation.isActive) continuation.resumeWithException(error) }
                }
            })
        }
    }
    private fun parse(response: Response): JSONObject = response.use {
            val source = requireNotNull(response.body).source()
            check(!source.request(262145)) { "Respuesta del pastillero demasiado grande." }
            val result = runCatching { JSONObject(source.readUtf8()) }.getOrElse {
                error("El servicio del pastillero aún no está disponible. Reintenta más tarde.")
            }
            if (!response.isSuccessful) throw DeviceFailure(result.optString("error", "No se pudo conectar con el pastillero."),response.code)
            result
    }
}

class DeviceRepository(private val auth: AuthRepository, private val tokens: PrescriptionTokenProvider, private val http: DeviceHttp) : DeviceGateway {
    @Inject constructor(auth: AuthRepository,firebase: FirebaseAuth,http: DeviceHttp) : this(auth,FirebasePrescriptionTokenProvider(firebase),http)
    override suspend fun request(path: String, method: String, body: JSONObject?): JSONObject {
        val uid = (auth.session.value as? AuthSession.Verified)?.user?.uid ?: throw DeviceFailure("Inicia sesión con una cuenta verificada.",401)
        fun ensureAccount() { if((auth.session.value as? AuthSession.Verified)?.user?.uid != uid) throw DeviceFailure("La cuenta cambió.",403) }
        for(attempt in 0..1) {
            val token = tokens.getIdToken(uid,attempt == 1)
            ensureAccount()
            try {
                val result = http.requestCancellable(path,token,method,body)
                ensureAccount()
                return result
            } catch(failure: DeviceFailure) { if(failure.status != 401 || attempt == 1) throw failure }
        }
        throw DeviceFailure("Renueva tu sesión.",401)
    }
}
