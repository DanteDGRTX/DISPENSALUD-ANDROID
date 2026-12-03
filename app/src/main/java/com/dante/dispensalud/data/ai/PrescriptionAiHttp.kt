package com.dante.dispensalud.data.ai

import com.dante.dispensalud.domain.model.DataConventions
import com.dante.dispensalud.domain.model.PrescriptionExtractionDraft
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.util.Collections
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

class PrescriptionAiFailure(
    val detail: String,
    val status: Int = 0,
) : Exception("prescription-ai-error")

object PrescriptionAiCodec {
    private val timeRegex = Regex("(?:[01]\\d|2[0-3]):[0-5]\\d")

    fun parseResponse(rawJson: String): PrescriptionExtractionDraft {
        val root = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            throw PrescriptionAiFailure("Respuesta inválida del intermediario de IA.")
        }
        val schemaVersion = root.optInt("schemaVersion", -1)
        if (schemaVersion != 1) {
            throw PrescriptionAiFailure("Versión de contrato de IA no compatible.")
        }
        val status = root.optString("status", "")
        if (status !in setOf("complete", "partial")) {
            throw PrescriptionAiFailure("Estado de extracción de receta inválido.")
        }
        val draftObj = root.optJSONObject("draft")
            ?: throw PrescriptionAiFailure("La respuesta del servicio no incluye un borrador de receta.")

        val medicamento = draftObj.optNullableTrimmed("medicamento", maxLength = 200)
        val dosis = draftObj.optNullableTrimmed("dosis", maxLength = 200)
        val horarios = parseTimes(draftObj.optJSONArray("horarios"))
        val fechaInicio = draftObj.optNullableTrimmed("fechaInicio", maxLength = 32)?.let {
            try {
                LocalDate.parse(it).also(DataConventions::validateDate)
            } catch (_: Exception) {
                throw PrescriptionAiFailure("Fecha de inicio extraída inválida.")
            }
        }
        val fechaFin = draftObj.optNullableTrimmed("fechaFin", maxLength = 32)?.let {
            try {
                LocalDate.parse(it).also(DataConventions::validateDate)
            } catch (_: Exception) {
                throw PrescriptionAiFailure("Fecha final extraída inválida.")
            }
        }
        if (fechaInicio != null && fechaFin != null && fechaFin.isBefore(fechaInicio)) {
            throw PrescriptionAiFailure("El rango de fechas extraído de la receta es inválido.")
        }

        val missingFields = parseStringList(root.optJSONArray("missingFields"), maxItems = 10, maxItemLength = 80)
        val warnings = parseStringList(root.optJSONArray("warnings"), maxItems = 10, maxItemLength = 300)
        val provider = root.optNullableTrimmed("provider", maxLength = 120)

        val draft = try {
            PrescriptionExtractionDraft(
                medicamento = medicamento,
                dosis = dosis,
                horarios = horarios,
                fechaInicio = fechaInicio,
                fechaFin = fechaFin,
                camposFaltantes = missingFields,
                advertencias = warnings,
                providerModel = provider,
            )
        } catch (invalid: IllegalArgumentException) {
            throw PrescriptionAiFailure(invalid.message ?: "Borrador extraído inválido.")
        }

        if (!draft.hasAnyField) {
            throw PrescriptionAiFailure(
                "No se detectaron datos legibles de medicamento, dosis u horarios. Reintenta con otra imagen o completa el registro manualmente.",
            )
        }
        return draft
    }

    private fun JSONObject.optNullableTrimmed(key: String, maxLength: Int): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "").trim()
        if (value.isEmpty()) return null
        if (value.length > maxLength) {
            throw PrescriptionAiFailure("El campo '$key' excede la longitud permitida.")
        }
        return value
    }

    private fun parseTimes(array: JSONArray?): List<LocalTime> {
        if (array == null || array.length() == 0) return emptyList()
        if (array.length() > 24) {
            throw PrescriptionAiFailure("La respuesta contiene más de 24 horarios.")
        }
        val parsed = mutableListOf<LocalTime>()
        for (i in 0 until array.length()) {
            val raw = array.optString(i, "").trim()
            if (!timeRegex.matches(raw)) {
                throw PrescriptionAiFailure("Horario extraído inválido: '$raw'. Se esperaba HH:mm.")
            }
            parsed += LocalTime.parse(raw)
        }
        val distinctSorted = parsed.distinct().sorted()
        if (distinctSorted.size != parsed.size) {
            throw PrescriptionAiFailure("La respuesta del servicio contiene horarios duplicados.")
        }
        return distinctSorted
    }

    private fun parseStringList(array: JSONArray?, maxItems: Int, maxItemLength: Int): List<String> {
        if (array == null || array.length() == 0) return emptyList()
        if (array.length() > maxItems) {
            throw PrescriptionAiFailure("La respuesta excede el número máximo de elementos.")
        }
        val list = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val item = array.optString(i, "").trim()
            if (item.isNotEmpty()) {
                if (item.length > maxItemLength) {
                    throw PrescriptionAiFailure("Elemento de respuesta demasiado extenso.")
                }
                if (item !in list) list += item
            }
        }
        return list
    }
}

/**
 * Transporte HTTP hacia el intermediario autenticado de extracción de recetas.
 * No incluye secretos del proveedor IA en el cliente, no sigue redirecciones,
 * no almacena tokens en URLs ni usa caché HTTP en disco.
 */
class PrescriptionAiHttp(
    base: String,
    private val client: OkHttpClient,
    allowLocal: Boolean = false,
) {
    private val origin = base.toHttpUrl()
    private val calls = Collections.synchronizedSet(mutableSetOf<Call>())

    init {
        require(
            origin.encodedPath == "/" &&
                origin.query == null &&
                origin.username.isEmpty() &&
                origin.password.isEmpty(),
        ) { "Origen de API IA inválido" }
        require(
            (origin.scheme == "https" && origin.host in setOf("www.dispensalud.site", "app.dispensalud.site")) ||
                (allowLocal && origin.scheme == "http" && origin.host in setOf("127.0.0.1", "10.0.2.2", "localhost")),
        ) { "Host de intermediario IA no autorizado" }
        require(!client.followRedirects && !client.followSslRedirects && client.cache == null) {
            "El cliente HTTP no debe permitir redirecciones ni caché en disco"
        }
    }

    fun cancelAll() {
        synchronized(calls) {
            calls.forEach { it.cancel() }
        }
    }

    suspend fun extractPrescription(
        token: String,
        patientId: String,
        jpegBytes: ByteArray,
        requestId: String,
    ): PrescriptionExtractionDraft {
        DataConventions.validateId(patientId)
        require(token.isNotBlank() && !token.contains('\n') && !token.contains('\r')) { "Token inválido" }
        require(requestId.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "Identificador de solicitud inválido" }
        require(jpegBytes.isNotEmpty() && jpegBytes.size <= MAX_UPLOAD_BYTES) {
            "Imagen de receta fuera del límite de tamaño permitido"
        }

        val url = origin.newBuilder().encodedPath(EXTRACT_PATH).build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Cache-Control", "no-store")
            .header("Accept", "application/json")
            .header("X-Dispensalud-Patient-Id", patientId)
            .header("X-Dispensalud-Request-Id", requestId)
            .post(jpegBytes.toRequestBody("image/jpeg".toMediaType()))
            .build()

        val call = client.newCall(request)
        calls.add(call)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    calls.remove(call)
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            PrescriptionAiFailure(
                                "No se pudo conectar con el servicio de recetas. Reintenta o continúa con el registro manual.",
                            ),
                        )
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val draft = response.use { res ->
                            val output = ByteArrayOutputStream()
                            res.body?.byteStream()?.use { input ->
                                val buffer = ByteArray(4096)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                    if (output.size() > MAX_RESPONSE_BYTES) {
                                        throw PrescriptionAiFailure("Respuesta del servicio de IA demasiado extensa.")
                                    }
                                }
                            }
                            val bodyText = String(output.toByteArray(), Charsets.UTF_8)
                            if (!res.isSuccessful) {
                                val serverMessage = runCatching {
                                    JSONObject(bodyText).getJSONObject("error").getString("message").trim()
                                }.getOrNull()?.takeIf { it.isNotEmpty() }
                                val message = serverMessage ?: defaultHttpErrorMessage(res.code)
                                throw PrescriptionAiFailure(message, res.code)
                            }
                            val contentType = res.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
                            if (contentType != "application/json") {
                                throw PrescriptionAiFailure("Formato de respuesta inválido del intermediario de IA.")
                            }
                            PrescriptionAiCodec.parseResponse(bodyText)
                        }
                        if (continuation.isActive) continuation.resume(draft)
                    } catch (error: Exception) {
                        if (continuation.isActive) {
                            val mapped = error as? PrescriptionAiFailure
                                ?: PrescriptionAiFailure("No se pudo procesar la receta. Puedes reintentar o registrar manualmente.")
                            continuation.resumeWithException(mapped)
                        }
                    } finally {
                        calls.remove(call)
                    }
                }
            })
        }
    }

    private fun defaultHttpErrorMessage(code: Int): String = when (code) {
        401 -> "Tu sesión expiró. Actualiza la sesión e inténtalo de nuevo."
        403 -> "No tienes permiso para analizar recetas en esta cuenta."
        404, 501, 503 -> "El intermediario de IA para recetas no está activo en el servidor. Completa el tratamiento manualmente."
        413 -> "La imagen de la receta es demasiado grande."
        429 -> "Límite de consultas de IA alcanzado. Espera unos segundos o registra manualmente."
        else -> "El servicio de extracción de recetas devolvió un error ($code). Puedes reintentar o registrar manualmente."
    }

    companion object {
        const val EXTRACT_PATH = "/api/ai/v1/prescriptions/extract/"
        const val MAX_UPLOAD_BYTES = 512 * 1024
        const val MAX_RESPONSE_BYTES = 64 * 1024
    }
}
