package com.dante.dispensalud.viewmodel

import androidx.lifecycle.*
import com.dante.dispensalud.data.photos.*
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class PrivatePhotoState(
    val uid:String?=null,val metadata:SharedPhoto=SharedPhoto.empty("profile"),val bytes:ByteArray?=null,
    val busy:Boolean=false,val blocked:Boolean=true,val message:String="Cargando referencia compartida…",
    val confirmedMutation:String?=null,
    val failedMutation:String?=null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class PrivatePhotoViewModel(private val repository:PrivatePhotoSource):ViewModel() {
    private val mutable=MutableStateFlow(PrivatePhotoState())
    val state=mutable.asStateFlow()
    private val target=MutableStateFlow<String?>(null)
    private var owner:String?=null
    private var operation:Job?=null
    init {
        viewModelScope.launch {
            repository.uid.collect { uid ->
                if(owner!=null && uid!=owner) { operation?.cancel();mutable.value=PrivatePhotoState(message="La sesión cambió. Vuelve a abrir esta pantalla.") }
            }
        }
        viewModelScope.launch {
            combine(repository.uid,target,mutable.subscriptionCount.map { it>0 }.distinctUntilChanged()) { uid,subject,active -> Triple(uid,subject,active) }
                .collectLatest { (uid,subject,active) ->
                    if(!active || subject==null)return@collectLatest
                    if(uid==null || owner!=null && owner!=uid) {
                        mutable.value=PrivatePhotoState(message="Las fotos compartidas requieren una cuenta verificada.");return@collectLatest
                    }
                    owner=uid
                    if(mutable.value.uid!=uid || mutable.value.metadata.subject!=subject)
                        mutable.value=PrivatePhotoState(uid=uid,metadata=SharedPhoto.empty(subject))
                    while(isActive) { if(operation?.isActive!=true && !mutable.value.busy)read(uid,subject,false);delay(15000) }
                }
        }
    }
    fun open(subject:String) {
        if (target.value != subject) {
            val currentUid = repository.uid.value
            if (currentUid != null && (owner == null || owner == currentUid)) {
                owner = currentUid
                mutable.update {
                    if (it.uid == currentUid && it.metadata.subject == subject) it
                    else PrivatePhotoState(uid = currentUid, metadata = SharedPhoto.empty(subject), blocked = false)
                }
            }
            target.value = subject
        }
    }
    private fun current(uid:String,subject:String)=repository.uid.value==uid && target.value==subject && owner==uid
    private suspend fun read(uid:String,subject:String,force:Boolean) {
        if(!current(uid,subject))return
        mutable.update { it.copy(busy=true) }
        try {
            val result=repository.load(subject,force)
            if(current(uid,subject))mutable.update { it.copy(uid=uid,metadata=result.metadata,bytes=result.bytes,blocked=false,
                message=if(force)"Referencia actualizada. La selección local se conserva."
                    else if(it.message.startsWith("Cargando"))"Referencia compartida disponible." else it.message) }
        } catch(cancelled:CancellationException) { throw cancelled }
        catch(error:Exception) { if(current(uid,subject))mutable.update { it.copy(blocked=true,bytes=null,message=(error as? PhotoFailure)?.detail?:"No se pudo conectar. Reintenta.") } }
        finally { if(current(uid,subject))mutable.update { it.copy(busy=false) } }
    }
    private fun act(mutationId:String?=null,block:suspend (String,String)->Unit) {
        if(operation?.isActive==true)return
        val uid=repository.uid.value ?: return
        val subject=target.value ?: return
        if(owner==null)owner=uid
        if(!current(uid,subject))return
        mutable.update { it.copy(busy=true,failedMutation=null) }
        operation=viewModelScope.launch {
            try { block(uid,subject) }
            catch(cancelled:CancellationException) { throw cancelled }
            catch(error:Exception) { if(current(uid,subject))mutable.update { it.copy(blocked=it.blocked || (error as? PhotoFailure)?.status==409,
                failedMutation=mutationId,
                message=(error as? PhotoFailure)?.detail?:"No se pudo completar. La selección se conserva para reintentar.") } }
            finally { if(current(uid,subject))mutable.update { it.copy(busy=false) } }
        }
    }
    fun refresh()=act { uid,subject -> read(uid,subject,true) }
    fun upload(uri:String,mutation:String)=act(mutationId=mutation) { uid,subject ->
        val result=repository.upload(subject,uri,mutable.value.metadata.etag,mutation)
        if(current(uid,subject))mutable.update { it.copy(metadata=result,bytes=null,blocked=false,confirmedMutation=mutation,failedMutation=null,message="Foto compartida con la web y confirmada.") }
        try { val preview=repository.load(subject);if(current(uid,subject))mutable.update { it.copy(bytes=preview.bytes) } }
        catch(cancelled:CancellationException) { throw cancelled }
        catch(_:Exception) { /* A preview failure does not undo the confirmed upload. */ }
    }
    fun delete(mutation:String)=act(mutationId=mutation) { uid,subject ->
        val result=repository.delete(subject,mutable.value.metadata.etag)
        if(current(uid,subject))mutable.update { it.copy(metadata=result,bytes=null,confirmedMutation=mutation,failedMutation=null,message="Foto compartida eliminada. La copia local se conserva.") }
    }
    class Factory @Inject constructor(private val repository:PrivatePhotoRepository):ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T {
            require(modelClass==PrivatePhotoViewModel::class.java)
            return PrivatePhotoViewModel(repository) as T
        }
    }
}
