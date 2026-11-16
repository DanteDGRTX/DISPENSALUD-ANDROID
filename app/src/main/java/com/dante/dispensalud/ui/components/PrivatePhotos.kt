package com.dante.dispensalud.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dante.dispensalud.data.photos.*
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

@EntryPoint @InstallIn(SingletonComponent::class)
interface PhotoAccess { fun photos(): PrivatePhotoRepository }

@Composable
private fun repository(): PrivatePhotoRepository? {
    val context=LocalContext.current
    return remember(context) {runCatching {EntryPointAccessors.fromApplication(context.applicationContext,PhotoAccess::class.java).photos()}.getOrNull()}
}

@Composable
fun rememberPrivatePhoto(subject: String,local: String?): ImageBitmap? {
    val repository=repository();val context=LocalContext.current
    val uid by (repository?.uid?:remember {MutableStateFlow<String?>(null)}).collectAsState()
    val capturedOwner=remember(subject) {uid}
    var bitmap by remember(uid,subject) {mutableStateOf<ImageBitmap?>(null)}
    LaunchedEffect(uid,subject,local) {
        bitmap=null
        if(uid!=capturedOwner)return@LaunchedEffect
        if(repository==null||uid==null){bitmap=withContext(Dispatchers.IO){local?.let {decodeSampled(context,Uri.parse(it),256)}}?.asImageBitmap();return@LaunchedEffect}
        while(isActive){
            try {
                val snapshot=repository.load(subject)
                bitmap=withContext(Dispatchers.IO){when {
                    snapshot.bytes!=null -> BitmapFactory.decodeByteArray(snapshot.bytes,0,snapshot.bytes.size)
                    snapshot.metadata.state=="empty" -> local?.let {decodeSampled(context,Uri.parse(it),256)}
                    else -> null
                }}?.asImageBitmap()
            }catch(error: CancellationException){throw error}
            catch(_: Exception){bitmap=null}
            delay(15000)
        }
    }
    return bitmap
}

/** Selection is local; only an explicit button uploads. Legacy URI files are never deleted. */
@Composable
fun PrivatePhotoControls(subject: String,name: String,localPhoto: String?=null,allowPick: Boolean=true) {
    val repository=repository();val context=LocalContext.current;val scope=rememberCoroutineScope()
    val uid by (repository?.uid?:remember {MutableStateFlow<String?>(null)}).collectAsState()
    var selected by rememberSaveable(uid,subject,localPhoto) {mutableStateOf(localPhoto)}
    var mutation by rememberSaveable(uid,subject,localPhoto) {mutableStateOf(UUID.randomUUID().toString())}
    var current by remember(uid,subject) {mutableStateOf(SharedPhoto.empty(subject))}
    var busy by remember(uid,subject) {mutableStateOf(false)}
    var blocked by remember(uid,subject) {mutableStateOf(true)}
    var message by remember(uid,subject) {mutableStateOf("Cargando referencia compartida…")}
    suspend fun refresh(){
        if(repository==null||uid==null){message="Las fotos compartidas requieren una cuenta verificada.";return}
        busy=true
        try {current=repository.load(subject,true).metadata;blocked=false;mutation=UUID.randomUUID().toString();message="Referencia actualizada. La selección local se conserva."}
        catch(error: CancellationException){throw error}
        catch(error: Exception){blocked=true;message=(error as? PhotoFailure)?.detail?:"No se pudo conectar. Reintenta."}
        finally{busy=false}
    }
    LaunchedEffect(uid,subject){refresh()}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)try{context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);selected=uri.toString();mutation=UUID.randomUUID().toString();message="Previsualización local. Pulsa Subir para compartir."}catch(_: SecurityException){message="No se pudo conservar acceso. Selecciona otra imagen."}
    }
    Column(verticalArrangement=Arrangement.spacedBy(10.dp),modifier=Modifier.fillMaxWidth()) {
        Text("Foto compartida",style=MaterialTheme.typography.titleMedium)
        key(uid,subject,current.etag,selected){PatientAvatar(name,selected,subject=if(selected==null)subject else null,size=72.dp)}
        if(allowPick)OutlinedButton(onClick={picker.launch(arrayOf("image/*"))},enabled=!busy&&uid!=null){Text("Seleccionar foto local")}
        if(localPhoto!=null)Text("La foto local anterior se conserva. Solo se comparte al pulsar Subir.",style=MaterialTheme.typography.bodySmall)
        Button(enabled=!busy&&!blocked&&selected!=null&&uid!=null,onClick={scope.launch {
            busy=true;message="Enviando foto. Esperando confirmación del servidor…"
            try{current=requireNotNull(repository).upload(subject,requireNotNull(selected),current.etag,mutation);selected=null;message="Foto compartida y confirmada."}
            catch(error: CancellationException){throw error}
            catch(error: Exception){if((error as? PhotoFailure)?.status==409)blocked=true;message=(error as? PhotoFailure)?.detail?:"No se pudo subir. La selección se conserva para reintentar."}
            finally{busy=false}
        }}){Text(if(busy)"Enviando…" else "Subir foto local / reintentar")}
        TextButton(enabled=!busy&&current.photoId!=null&&!blocked,onClick={scope.launch {
            busy=true
            try{current=requireNotNull(repository).delete(subject,current.etag);selected=null;message="Foto compartida eliminada. La copia local se conserva."}
            catch(error: CancellationException){throw error}
            catch(error: Exception){if((error as? PhotoFailure)?.status==409)blocked=true;message=(error as? PhotoFailure)?.detail?:"No se pudo eliminar. Reintenta."}
            finally{busy=false}
        }}){Text("Eliminar foto compartida")}
        TextButton(enabled=!busy&&uid!=null,onClick={scope.launch{refresh()}}){Text("Actualizar referencia")}
        if(busy)LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
        Text(message,style=MaterialTheme.typography.bodySmall)
    }
}
