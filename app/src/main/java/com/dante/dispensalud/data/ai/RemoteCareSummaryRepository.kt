package com.dante.dispensalud.data.ai

import com.dante.dispensalud.domain.*
import com.dante.dispensalud.domain.auth.*
import com.dante.dispensalud.domain.model.*
import com.google.firebase.auth.FirebaseAuth
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

@Singleton
class RemoteCareSummaryRepository(
    private val auth: AuthRepository, private val tokens: PrescriptionTokenProvider, private val http: CareSummaryHttp,
) : CareSummaryRepository {
    @Inject constructor(auth: AuthRepository, firebase: FirebaseAuth, http: CareSummaryHttp) :
        this(auth, FirebasePrescriptionTokenProvider(firebase), http)
    override suspend fun summarize(snapshot: CareSnapshot): AppResult<CareSummary?> {
        val expected = (auth.session.value as? AuthSession.Verified)?.user?.uid
            ?: return AppResult.Failure(AppError(ErrorCode.ACCESS_DENIED,"Inicia sesión con una cuenta verificada."))
        fun checkSession() {
            if ((auth.session.value as? AuthSession.Verified)?.user?.uid != expected)
                throw PrescriptionAiFailure("La sesión cambió. Abre de nuevo el paciente.",403)
        }
        return try {
            for (attempt in 0..1) {
                checkSession()
                val token = tokens.getIdToken(expected,attempt == 1)
                checkSession()
                try {
                    val value = http.summarize(token,snapshot)
                    checkSession()
                    return AppResult.Success(value)
                } catch (failure: PrescriptionAiFailure) {
                    if (failure.status != 401 || attempt == 1) throw failure
                }
            }
            AppResult.Failure(AppError(ErrorCode.ACCESS_DENIED,"Renueva tu sesión."))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: PrescriptionAiFailure) {
            AppResult.Failure(AppError(if (failure.status in listOf(401,403)) ErrorCode.ACCESS_DENIED else ErrorCode.REMOTE,failure.detail))
        } catch (_: Exception) { AppResult.Failure(AppError(ErrorCode.REMOTE,"No se pudo generar el resumen. Puedes reintentar.")) }
    }
}
