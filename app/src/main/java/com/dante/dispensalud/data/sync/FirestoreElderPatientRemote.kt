package com.dante.dispensalud.data.sync

import com.dante.dispensalud.domain.sync.SyncError
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

internal data class RemoteElderPatientSetting(
    val patientId: String?,
    val updateTime: String,
)

internal interface ElderPatientRemoteSource {
    suspend fun get(): RemoteElderPatientSetting?
    suspend fun set(patientId: String?): RemoteElderPatientSetting
}

/**
 * Fuente REST dedicada al documento separado `users/{uid}/settings/elderPatient` (schemaVersion=1).
 * No altera el SyncCodec v1 ni usa la caché compartida del SDK de Firestore; fija el token del UID
 * y cancela las llamadas al revocar la sesión.
 */
internal class FirestoreElderPatientRemote(
    private val uid: String,
    private val projectId: String,
    private val tokens: SyncTokens,
    private val client: OkHttpClient,
    private val origin: HttpUrl = HttpUrl.Builder().scheme("https").host("firestore.googleapis.com").build(),
) : ElderPatientRemoteSource {
    private val root = "projects/$projectId/databases/(default)/documents"
    private val docPath = "$root/users/$uid/settings/elderPatient"

    private fun documentUrl(): HttpUrl = origin.newBuilder()
        .addPathSegment("v1")
        .addPathSegment("projects").addPathSegment(projectId)
        .addPathSegment("databases").addPathSegment("(default)")
        .addPathSegment("documents")
        .addPathSegment("users").addPathSegment(uid)
        .addPathSegment("settings").addPathSegment("elderPatient")
        .build()

    private fun commitUrl(): HttpUrl = origin.newBuilder()
        .addPathSegment("v1")
        .addPathSegment("projects").addPathSegment(projectId)
        .addPathSegment("databases").addPathSegment("(default)")
        .addPathSegment("documents:commit")
        .build()

    override suspend fun get(): RemoteElderPatientSetting? {
        val doc = request(documentUrl(), body = null, allowNotFound = true) ?: return null
        return decode(doc)
    }

    override suspend fun set(patientId: String?): RemoteElderPatientSetting {
        if (patientId != null) SyncCodec.validId(patientId)
        val fields = JSONObject()
            .put("schemaVersion", JSONObject().put("integerValue", "1"))
            .put("ownerUid", JSONObject().put("stringValue", uid))
            .put(
                "patientId",
                if (patientId == null) JSONObject().put("nullValue", JSONObject.NULL)
                else JSONObject().put("stringValue", patientId),
            )
        val write = JSONObject()
            .put("update", JSONObject().put("name", docPath).put("fields", fields))
            .put(
                "updateTransforms",
                JSONArray().put(
                    JSONObject()
                        .put("fieldPath", "updatedAt")
                        .put("setToServerValue", "REQUEST_TIME"),
                ),
            )
        val response = requireNotNull(request(commitUrl(), body = JSONObject().put("writes", JSONArray().put(write)), allowNotFound = false))
        val updateTime = response.getJSONArray("writeResults").getJSONObject(0).getString("updateTime")
        return RemoteElderPatientSetting(patientId = patientId, updateTime = updateTime)
    }

    private fun decode(doc: JSONObject): RemoteElderPatientSetting {
        val name = doc.getString("name")
        require(name == docPath) { "Ruta inesperada de configuración" }
        val encoded = doc.getJSONObject("fields")
        val keys = encoded.keys().asSequence().toSet()
        require(keys == setOf("schemaVersion", "ownerUid", "patientId", "updatedAt")) {
            "Campos inesperados en settings/elderPatient"
        }
        val schemaVersion = encoded.getJSONObject("schemaVersion").getString("integerValue").toLong()
        require(schemaVersion == 1L) { "schemaVersion no soportado" }
        val ownerUid = encoded.getJSONObject("ownerUid").getString("stringValue")
        require(ownerUid == uid) { "ownerUid no coincide con la sesión" }
        val updatedAtObj = encoded.getJSONObject("updatedAt")
        require(updatedAtObj.has("timestampValue") && updatedAtObj.getString("timestampValue").isNotBlank()) {
            "updatedAt inválido"
        }
        val patientField = encoded.getJSONObject("patientId")
        val patientId = when {
            patientField.has("nullValue") -> null
            patientField.has("stringValue") -> patientField.getString("stringValue").also(SyncCodec::validId)
            else -> throw SyncProblem(SyncError.INVALID_DATA)
        }
        return RemoteElderPatientSetting(patientId = patientId, updateTime = doc.getString("updateTime"))
    }

    private suspend fun request(url: HttpUrl, body: JSONObject?, allowNotFound: Boolean): JSONObject? {
        for (attempt in 0..1) {
            val token = tokens.token(attempt == 1)
            tokens.checkActive()
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .apply {
                    if (body != null) {
                        post(body.toString().toRequestBody("application/json".toMediaType()))
                    }
                }
                .build()
            val response = client.newCall(req).awaitResponse()
            response.use {
                tokens.checkActive()
                if (it.code == 401 && attempt == 0) return@use
                if (allowNotFound && it.code == 404) return null
                when (it.code) {
                    401 -> throw SyncProblem(SyncError.AUTHENTICATION)
                    403 -> throw SyncProblem(SyncError.PERMISSION)
                    409, 412 -> throw SyncProblem(SyncError.CONFLICT)
                    in 200..299 -> return JSONObject(it.body?.string() ?: "{}")
                    429 -> throw SyncProblem(SyncError.QUOTA)
                    in 500..599 -> throw SyncProblem(SyncError.CONNECTION)
                    else -> throw SyncProblem(SyncError.INVALID_DATA)
                }
            }
        }
        throw SyncProblem(SyncError.AUTHENTICATION)
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) continuation.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                if (continuation.isCancelled) response.close()
                else continuation.resume(response) { _, value, _ -> value.close() }
            }
        })
    }
}
