package com.dante.dispensalud.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.dante.dispensalud.di.AuthScope
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.domain.auth.AuthRepository
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.model.DataConventions
import com.dante.dispensalud.domain.model.PrescriptionExtractionDraft
import com.dante.dispensalud.domain.repository.PrescriptionAssistantRepository
import com.dante.dispensalud.ui.components.decodeSampled
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

fun interface PrescriptionTokenProvider {
    suspend fun getIdToken(expectedUid: String, forceRefresh: Boolean): String
}

/**
 * Repositorio de extracción de borradores de receta médica a través del intermediario autenticado.
 * Exige una sesión Firebase verificada; nunca devuelve respuestas fijas de demostración
 * ni expone llaves privadas de proveedores de IA en el cliente Android.
 */
@Singleton
class RemotePrescriptionAssistantRepository(
    private val context: Context,
    private val sessions: AuthRepository,
    private val transport: PrescriptionAiHttp,
    private val tokenProvider: PrescriptionTokenProvider,
    scope: CoroutineScope? = null,
) : PrescriptionAssistantRepository {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        sessions: AuthRepository,
        auth: FirebaseAuth,
        @AuthScope scope: CoroutineScope,
        transport: PrescriptionAiHttp,
    ) : this(
        context = context,
        sessions = sessions,
        transport = transport,
        tokenProvider = FirebasePrescriptionTokenProvider(auth),
        scope = scope,
    )

    init {
        scope?.launch {
            sessions.session
                .map { (it as? AuthSession.Verified)?.user?.uid }
                .distinctUntilChanged()
                .drop(1)
                .collect { transport.cancelAll() }
        }
    }

    override suspend fun extractFromImage(
        patientId: String,
        imageUri: String,
    ): AppResult<PrescriptionExtractionDraft> = withContext(Dispatchers.IO) {
        try {
            DataConventions.validateId(patientId)
            require(imageUri.isNotBlank()) { "Selecciona una imagen de receta válida." }
            val expectedUid = verifiedUid()
                ?: return@withContext AppResult.Failure(
                    AppError(
                        ErrorCode.ACCESS_DENIED,
                        "La extracción de recetas con IA requiere una cuenta verificada. Puedes registrar el tratamiento manualmente.",
                    ),
                )
            val jpegBytes = preparePrescriptionImage(context, Uri.parse(imageUri))
            ensureSameAccount(expectedUid)
            val requestId = UUID.randomUUID().toString()
            for (attempt in 0..1) {
                val token = tokenProvider.getIdToken(expectedUid, forceRefresh = attempt == 1)
                ensureSameAccount(expectedUid)
                try {
                    val draft = transport.extractPrescription(token, patientId, jpegBytes, requestId)
                    ensureSameAccount(expectedUid)
                    return@withContext AppResult.Success(draft)
                } catch (failure: PrescriptionAiFailure) {
                    if (failure.status != 401 || attempt == 1) throw failure
                }
            }
            AppResult.Failure(AppError(ErrorCode.ACCESS_DENIED, "Actualiza tu sesión para volver a intentar."))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: PrescriptionAiFailure) {
            val code = when (failure.status) {
                401, 403 -> ErrorCode.ACCESS_DENIED
                400, 422 -> ErrorCode.VALIDATION
                else -> ErrorCode.REMOTE
            }
            AppResult.Failure(AppError(code, failure.detail))
        } catch (invalid: IllegalArgumentException) {
            AppResult.Failure(AppError(ErrorCode.VALIDATION, invalid.message ?: "Imagen de receta inválida."))
        } catch (_: Exception) {
            AppResult.Failure(
                AppError(
                    ErrorCode.REMOTE,
                    "No se pudo completar la extracción de la receta. Puedes reintentar o registrar manualmente.",
                ),
            )
        }
    }

    private fun verifiedUid(): String? = (sessions.session.value as? AuthSession.Verified)?.user?.uid

    private fun ensureSameAccount(expectedUid: String) {
        if (verifiedUid() != expectedUid) {
            transport.cancelAll()
            throw PrescriptionAiFailure("La sesión cambió. Vuelve a abrir el paciente en tu cuenta.", 403)
        }
    }
}

internal class FirebasePrescriptionTokenProvider(
    private val auth: FirebaseAuth,
) : PrescriptionTokenProvider {
    override suspend fun getIdToken(expectedUid: String, forceRefresh: Boolean): String {
        val user = auth.currentUser ?: throw PrescriptionAiFailure("Inicia sesión con tu cuenta verificada.", 401)
        if (user.uid != expectedUid) {
            throw PrescriptionAiFailure("La cuenta activa cambió.", 403)
        }
        val result = user.getIdToken(forceRefresh).await()
        if (result.claims["sub"] != expectedUid || result.claims["email_verified"] != true) {
            throw PrescriptionAiFailure("Verifica tu correo y actualiza la sesión.", 403)
        }
        return result.token ?: throw PrescriptionAiFailure("No se pudo obtener el token de sesión.", 401)
    }
}

internal fun preparePrescriptionImage(context: Context, uri: Uri): ByteArray {
    if (uri.scheme !in setOf("content", "file", "android.resource")) {
        throw PrescriptionAiFailure("Selecciona una imagen local de la receta; no se admiten enlaces externos.", 400)
    }
    val original = decodeSampled(context, uri, 1280)
        ?: throw PrescriptionAiFailure("No se pudo abrir la imagen de la receta seleccionada.", 400)
    val orientation = runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
    }.getOrNull()
    val matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                postRotate(90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                postRotate(270f)
                postScale(-1f, 1f)
            }
        }
    }
    val transformed = Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
    try {
        for (quality in listOf(85, 72, 58, 45)) {
            val output = ByteArrayOutputStream()
            transformed.compress(Bitmap.CompressFormat.JPEG, quality, output)
            if (output.size() <= PrescriptionAiHttp.MAX_UPLOAD_BYTES) {
                return output.toByteArray()
            }
        }
    } finally {
        if (transformed !== original) transformed.recycle()
        original.recycle()
    }
    throw PrescriptionAiFailure("La imagen de la receta es demasiado pesada para enviarse.", 413)
}
