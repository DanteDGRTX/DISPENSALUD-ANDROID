package com.dante.dispensalud.data.ai

import com.dante.dispensalud.domain.model.*
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class CareSummaryHttp(base: String, http: OkHttpClient, allowLocal: Boolean = false) {
    private val origin = base.toHttpUrl()
    private val client = http.newBuilder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).cache(null)
        .readTimeout(40, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS).build()
    init {
        require(origin.encodedPath == "/" && origin.query == null && origin.username.isEmpty() && origin.password.isEmpty())
        require(origin.scheme == "https" && origin.host in setOf("www.dispensalud.site","app.dispensalud.site") ||
            allowLocal && origin.scheme == "http" && origin.host in setOf("127.0.0.1","10.0.2.2","localhost"))
    }
    suspend fun summarize(token: String, snapshot: CareSnapshot): CareSummary? {
        val data = JSONObject().put("date",snapshot.date.toString()).put("activeTreatments",snapshot.activeTreatments)
            .put("due",snapshot.due).put("taken",snapshot.taken).put("missed",snapshot.missed)
            .put("pending",snapshot.pending).put("unreadAlerts",snapshot.unreadAlerts)
        val body = JSONObject().put("patientId",snapshot.patientId).put("requestId",UUID.randomUUID().toString())
            .put("fingerprint",snapshot.fingerprint).put("snapshot",data)
        val request = Request.Builder().url(origin.newBuilder().encodedPath("/api/ai/v1/care-summary/").build())
            .header("Authorization","Bearer $token").header("Cache-Control","no-store").header("Accept","application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        val call = client.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(PrescriptionAiFailure("No se pudo conectar con el resumen IA. Reintenta; las demás funciones siguen disponibles."))
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use { r ->
                            val source = r.body?.source() ?: throw IOException()
                            if (source.request(8193)) throw IOException()
                            val raw = source.readUtf8()
                            if (!r.isSuccessful) throw PrescriptionAiFailure(runCatching { JSONObject(raw).getJSONObject("error").getString("message") }
                                .getOrNull()?.takeIf { it.isNotBlank() && it.length <= 500 } ?: when(r.code) {
                                401,403 -> "Actualiza tu sesión para consultar el resumen."
                                429 -> "Se alcanzó el límite de consultas de IA. Reintenta más tarde."
                                else -> "El resumen IA no está disponible (${r.code}). Las demás funciones siguen disponibles."
                            },r.code)
                            if (r.header("Content-Type")?.substringBefore(';') != "application/json") throw IOException()
                            val json = JSONObject(raw)
                            require(json.getInt("schemaVersion") == 1 && json.getString("fingerprint") == snapshot.fingerprint)
                            if (json.getString("status") == "insufficient") null else {
                                require(json.getString("status") == "ready")
                                val text = json.getString("summary"); val provider = json.getString("provider")
                                require(text.isNotBlank() && text.length <= 600 && provider.isNotBlank() && provider.length <= 120)
                                CareSummary(text,provider,java.time.OffsetDateTime.parse(json.getString("generatedAt")).toInstant(),snapshot.fingerprint)
                            }
                        }
                        if (continuation.isActive) continuation.resume(result)
                    } catch (error: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(error as? PrescriptionAiFailure
                            ?: PrescriptionAiFailure("La respuesta del resumen IA no es válida. Puedes reintentar."))
                    }
                }
            })
        }
    }
}
