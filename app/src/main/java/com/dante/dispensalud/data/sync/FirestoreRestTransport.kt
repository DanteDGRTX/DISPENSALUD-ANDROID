package com.dante.dispensalud.data.sync

import com.dante.dispensalud.domain.sync.*
import com.google.firebase.auth.FirebaseAuth
import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal interface SyncTokens {
    fun checkActive()
    suspend fun token(forceRefresh: Boolean = false): String
}

/** Captura FirebaseUser A. Nunca obtiene un token a través del currentUser B. */
internal class FirebaseSyncTokens(private val auth: FirebaseAuth, private val uid: String, private val allowed: () -> Boolean) : SyncTokens {
    private val user = auth.currentUser?.takeIf { it.uid == uid }
    override fun checkActive() {
        if (!allowed() || user == null || auth.currentUser?.uid != uid || !user.isEmailVerified) throw SyncProblem(SyncError.AUTHENTICATION)
    }
    override suspend fun token(forceRefresh: Boolean): String {
        checkActive()
        val result = requireNotNull(user).getIdToken(forceRefresh).await()
        checkActive()
        // Defensa adicional ante un cambio de sesión durante el refresh del SDK.
        if ((result.claims["sub"] ?: result.claims["user_id"]) != uid || result.claims["email_verified"] != true) throw SyncProblem(SyncError.AUTHENTICATION)
        return result.token ?: throw SyncProblem(SyncError.AUTHENTICATION)
    }
}

internal interface FirestoreTransport {
    suspend fun list(collection: SyncCollection): List<CloudDocument>
    suspend fun put(record: SyncRecord): CloudDocument
}

/** Sin cola ni caché del SDK. Cada solicitud fija su Authorization y se cancela con su sesión. */
internal class FirestoreRestTransport(
    private val uid: String,
    private val projectId: String,
    private val tokens: SyncTokens,
    private val client: OkHttpClient,
    private val origin: HttpUrl = HttpUrl.Builder().scheme("https").host("firestore.googleapis.com").build(),
) : FirestoreTransport {
    private val root = "projects/$projectId/databases/(default)/documents"
    private fun url(kind: SyncCollection? = null): HttpUrl = origin.newBuilder().addPathSegment("v1")
        .addPathSegment("projects").addPathSegment(projectId).addPathSegment("databases").addPathSegment("(default)")
        .addPathSegment(if (kind == null) "documents:commit" else "documents")
        .apply { if (kind != null) addPathSegment("users").addPathSegment(uid).addPathSegment(kind.path) }.build()

    override suspend fun list(collection: SyncCollection): List<CloudDocument> {
        val result = mutableListOf<CloudDocument>()
        var page = ""
        do {
            val endpoint = url(collection).newBuilder().addQueryParameter("pageSize", "100")
                .apply { if (page.isNotEmpty()) addQueryParameter("pageToken", page) }.build()
            val response = request(endpoint)
            val docs = response.optJSONArray("documents") ?: JSONArray()
            for (index in 0 until docs.length()) result += decode(collection, docs.getJSONObject(index))
            page = response.optString("nextPageToken", "")
        } while (page.isNotEmpty())
        return result
    }

    override suspend fun put(record: SyncRecord): CloudDocument {
        val kind = SyncCollection.entries.first { it.path == record.collection }
        SyncCodec.validate(kind, record.id, record.payload)
        val body = JSONObject().put("ownerUid", uid).put("id", record.id).put("schemaVersion", 1)
            .put("revision", record.baseVersion + 1).put("mutationId", record.mutationId).put("deleted", record.deleted)
            .put("body", JSONObject(record.payload))
        val fields = JSONObject()
        body.keys().forEach { fields.put(it, encodeValue(body.get(it))) }
        val precondition = if (record.updateTime == null) JSONObject().put("exists", false) else JSONObject().put("updateTime", record.updateTime)
        val write = JSONObject().put("update", JSONObject().put("name", "$root/users/$uid/${kind.path}/${record.id}").put("fields", fields))
            .put("currentDocument", precondition)
            .put("updateTransforms", JSONArray().put(JSONObject().put("fieldPath", "updatedAt").put("setToServerValue", "REQUEST_TIME")))
        val response = request(url(), JSONObject().put("writes", JSONArray().put(write)))
        val updateTime = response.getJSONArray("writeResults").getJSONObject(0).getString("updateTime")
        return CloudDocument(kind, record.id, record.payload, record.deleted, record.baseVersion + 1, record.mutationId, updateTime)
    }

    private fun decode(kind: SyncCollection, doc: JSONObject): CloudDocument {
        val prefix = "$root/users/$uid/${kind.path}/"
        val name = doc.getString("name"); require(name.startsWith(prefix))
        val id = name.removePrefix(prefix); SyncCodec.validId(id)
        val encoded = doc.getJSONObject("fields"); val b = JSONObject()
        encoded.keys().forEach { b.put(it, decodeValue(encoded.getJSONObject(it))) }
        require(b.keys().asSequence().toSet() == setOf("ownerUid", "id", "schemaVersion", "revision", "mutationId", "deleted", "body", "updatedAt"))
        require(b.get("ownerUid") == uid && b.get("id") == id && b.get("schemaVersion") == 1L)
        val revision = b.get("revision"); require(revision is Long && revision in 1..999999999)
        val mutation = b.get("mutationId"); require(mutation is String && mutation.length in 1..128)
        val deleted = b.get("deleted"); require(deleted is Boolean)
        val payload = SyncCodec.canonical(kind, id, b.getJSONObject("body").toString())
        return CloudDocument(kind, id, payload, deleted, revision, mutation, doc.getString("updateTime"))
    }

    private suspend fun request(url: HttpUrl, body: JSONObject? = null): JSONObject {
        for (attempt in 0..1) {
            val token = tokens.token(attempt == 1)
            tokens.checkActive()
            val request = Request.Builder().url(url).header("Authorization", "Bearer $token")
                .apply { if (body != null) post(body.toString().toRequestBody("application/json".toMediaType())) }.build()
            val response = client.newCall(request).awaitResponse()
            response.use {
                tokens.checkActive()
                if (it.code == 401 && attempt == 0) return@use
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
            override fun onFailure(call: Call, e: IOException) { if (!continuation.isCancelled) continuation.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                if (continuation.isCancelled) response.close() else continuation.resume(response) { _, value, _ -> value.close() }
            }
        })
    }

    private fun encodeValue(v: Any?): JSONObject = when (v) {
        null, JSONObject.NULL -> JSONObject().put("nullValue", JSONObject.NULL)
        is String -> JSONObject().put("stringValue", v)
        is Boolean -> JSONObject().put("booleanValue", v)
        is Number -> JSONObject().put("integerValue", v.toLong().toString())
        is JSONObject -> JSONObject().put("mapValue", JSONObject().put("fields", JSONObject().also { fields -> v.keys().forEach { fields.put(it, encodeValue(v.get(it))) } }))
        is JSONArray -> JSONObject().put("arrayValue", JSONObject().put("values", JSONArray().also { values -> for (i in 0 until v.length()) values.put(encodeValue(v.get(i))) }))
        else -> throw SyncProblem(SyncError.INVALID_DATA)
    }
    private fun decodeValue(v: JSONObject): Any = when {
        v.has("nullValue") -> JSONObject.NULL
        v.has("stringValue") -> v.getString("stringValue")
        v.has("timestampValue") -> v.getString("timestampValue")
        v.has("booleanValue") -> v.get("booleanValue").also { require(it is Boolean) }
        v.has("integerValue") -> v.getString("integerValue").toLong()
        v.has("mapValue") -> JSONObject().also { map -> val fields = v.getJSONObject("mapValue").optJSONObject("fields") ?: JSONObject(); fields.keys().forEach { map.put(it, decodeValue(fields.getJSONObject(it))) } }
        v.has("arrayValue") -> JSONArray().also { list -> val values = v.getJSONObject("arrayValue").optJSONArray("values") ?: JSONArray(); for (i in 0 until values.length()) list.put(decodeValue(values.getJSONObject(i))) }
        else -> throw SyncProblem(SyncError.INVALID_DATA)
    }
}
