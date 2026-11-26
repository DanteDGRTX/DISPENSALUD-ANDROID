package com.dante.dispensalud.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dante.dispensalud.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType.Companion.toMediaType
import com.dante.dispensalud.data.devices.DeviceRepository
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class DeviceUiState(
    val devices: JSONArray = JSONArray(), val detail: JSONObject? = null,
    val busy: Boolean = false, val message: String = "", val credential: String = ""
)

@HiltViewModel
class DeviceViewModel @Inject constructor(
    private val auth: com.dante.dispensalud.domain.auth.AuthRepository,
    private val repository: com.dante.dispensalud.data.devices.DeviceGateway
) : ViewModel() {
    private val mutable = MutableStateFlow(DeviceUiState())
    val state = mutable.asStateFlow()
    private var uid = (auth.session.value as? com.dante.dispensalud.domain.auth.AuthSession.Verified)?.user?.uid
    private var activeJob: Job? = null
    init {
        viewModelScope.launch {
            auth.session.collect {
                val current = (it as? com.dante.dispensalud.domain.auth.AuthSession.Verified)?.user?.uid
                if(current != uid) {
                    activeJob?.cancel()
                    uid = current
                    mutable.value = DeviceUiState()
                    if(current != null) refresh()
                }
            }
        }
        refresh()
    }

    private suspend fun request(path: String = "", method: String = "GET", body: JSONObject? = null): JSONObject =
        repository.request(path, method, body)

    private fun operation(block: suspend () -> Unit) {
        if (mutable.value.busy || activeJob?.isActive == true) return
        val expected = uid
        activeJob = viewModelScope.launch {
            mutable.update { it.copy(busy = true, message = "") }
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (uid == expected) mutable.update { it.copy(message = (error as? com.dante.dispensalud.data.devices.DeviceFailure)?.message ?: "No se pudo completar la operación. Reintenta.") }
            } finally { if (uid == expected) mutable.update { it.copy(busy = false) } }
        }
    }
    private suspend fun list() { val result=com.dante.dispensalud.data.devices.DeviceContract.list(request()); mutable.update { it.copy(devices=result) } }
    private suspend fun detail(id: String) {
        require(id.matches(Regex("[a-f0-9]{24}")))
        val result=com.dante.dispensalud.data.devices.DeviceContract.detail(request("$id/"))
        mutable.update { it.copy(detail=result) }
    }
    fun clearCredential() { mutable.update { it.copy(credential="") } }
    fun refresh() = operation { list(); mutable.value.detail?.optString("id")?.let { detail(it) } }
    fun select(id: String) = operation { mutable.update { it.copy(credential="") }; detail(id) }
    fun create(name: String) = operation {
        val result=request(method="POST",body=JSONObject().put("name",name))
        mutable.update { it.copy(credential="ID: "+result.getString("id")+"\nClave: "+result.getString("secret")) }
        // The creation is committed remotely: preserve its one-time secret even if the following GET fails.
        detail(result.getString("id"));list()
    }
    fun accept(token: String) = operation {
        val result=request("accept/","POST",JSONObject().put("invitation",token.trim()))
        detail(result.getString("id"));list()
    }
    fun saveSlots(slots: JSONArray) = operation {
        val current=mutable.value.detail ?: return@operation
        val result=com.dante.dispensalud.data.devices.DeviceContract.detail(request(current.getString("id")+"/","PUT",
            JSONObject().put("revision",current.getLong("revision")).put("slots",slots)))
        mutable.update { it.copy(detail=result,message="Casillas guardadas. El equipo recibirá los cambios al sincronizar.") }
        list()
    }
    fun saveSchedule(treatment: JSONObject, hours: String, active: Boolean) = operation {
        val current=mutable.value.detail ?: return@operation
        val body=JSONObject().put("treatmentId",treatment.getString("id"))
            .put("revision",treatment.getLong("revision"))
            .put("horarios",JSONArray(hours.split(',').map { it.trim() }))
            .put("fechaInicio",treatment.getLong("fechaInicio"))
            .put("fechaFin",treatment.opt("fechaFin") ?: JSONObject.NULL).put("activo",active)
        val result=com.dante.dispensalud.data.devices.DeviceContract.detail(request(current.getString("id")+"/schedule/","POST",body))
        mutable.update { it.copy(detail=result,message="Horarios guardados en Firebase.") }
    }
    fun invite(role: String) = operation {
        val id=mutable.value.detail?.getString("id") ?: return@operation
        val result=request("$id/invitations/","POST",JSONObject().put("role",role))
        mutable.update { it.copy(message="Invitación privada, válida una hora y un solo uso:\n"+result.getString("invitation")) }
    }
    fun rotate() = operation {
        val id=mutable.value.detail?.getString("id") ?: return@operation
        val result=request("$id/credential/","POST")
        mutable.update { it.copy(credential="ID: $id\nNueva clave: "+result.getString("secret"),
            message="La clave anterior quedó revocada. Configura la nueva en el equipo.") }
    }
    fun removeMember(member: String) = operation {
        val id=mutable.value.detail?.getString("id") ?: return@operation
        request("$id/remove-member/","POST",JSONObject().put("memberUid",member))
        detail(id)
    }
}
