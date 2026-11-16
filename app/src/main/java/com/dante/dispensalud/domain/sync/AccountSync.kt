package com.dante.dispensalud.domain.sync

import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.domain.auth.PresentationProfile
import kotlinx.coroutines.flow.StateFlow

enum class SyncCollection(val path: String) {
    PATIENTS("patients"), TREATMENTS("treatments"), DOSES("doseEvents"), ALERTS("alerts"), PROFILE("preferences")
}
enum class SyncStatus { INACTIVE, PENDING, SYNCING, SYNCED, ERROR }
enum class SyncError { CONNECTION, AUTHENTICATION, PERMISSION, QUOTA, CONFLICT, INVALID_DATA, STORAGE }
enum class ConflictResolution { KEEP_LOCAL, USE_REMOTE, RECOVER_MANUAL }
data class SyncState(
    val status: SyncStatus = SyncStatus.INACTIVE,
    val pendingCount: Int = 0,
    val conflictCount: Int = 0,
    val error: SyncError? = null,
    val lastSuccessMillis: Long? = null,
)
sealed interface SyncValue {
    data class PatientValue(val value: Patient) : SyncValue
    data class TreatmentValue(val value: Treatment) : SyncValue
    data class DoseValue(val value: DoseEvent) : SyncValue
    data class AlertValue(val value: AppAlert) : SyncValue
    data class ProfileValue(val value: PresentationProfile) : SyncValue
}
data class SyncConflict(val collection: SyncCollection, val id: String, val remotelyDeleted: Boolean,
    val local: SyncValue, val remote: SyncValue)

/** Estado exclusivo de la sesión; no contiene datos de pacientes ni autoriza acceso. */
interface AccountSync {
    val state: StateFlow<SyncState>
    fun requestSync()
    suspend fun conflicts(): AppResult<List<SyncConflict>>
    suspend fun resolve(collection: SyncCollection, id: String, resolution: ConflictResolution): AppResult<Unit>
    /** Baja lógica persistente. Pacientes y tratamientos incluyen sus descendientes. */
    suspend fun delete(collection: SyncCollection, id: String): AppResult<Unit>
}
