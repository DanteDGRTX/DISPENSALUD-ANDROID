package com.dante.dispensalud.ui.components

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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dante.dispensalud.viewmodel.PrivatePhotoViewModel
import com.dante.dispensalud.viewmodel.PrivatePhotoState
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow

@EntryPoint @InstallIn(SingletonComponent::class)
interface PhotoAccess { fun photoViewModelFactory():PrivatePhotoViewModel.Factory }

val LocalPrivatePhotoModelFactory=staticCompositionLocalOf<androidx.lifecycle.ViewModelProvider.Factory?> { null }

@Composable
private fun photoModel(subject:String):PrivatePhotoViewModel? {
    val context=LocalContext.current
    val factory=LocalPrivatePhotoModelFactory.current ?: remember(context) { runCatching {
        EntryPointAccessors.fromApplication(context.applicationContext,PhotoAccess::class.java).photoViewModelFactory()
    }.getOrNull() }
    val model=if(factory==null)null else viewModel<PrivatePhotoViewModel>(key="private-photo:$subject",factory=factory)
    LaunchedEffect(model,subject) { model?.open(subject) }
    return model
}

@Composable
private fun photoState(model:PrivatePhotoViewModel?):PrivatePhotoState {
    val fallback=remember { MutableStateFlow(PrivatePhotoState()) }
    return (model?.state ?: fallback).collectAsStateWithLifecycle().value
}

@Composable
fun rememberPrivatePhoto(subject:String,local:String?):ImageBitmap? {
    val model=photoModel(subject);val state=photoState(model);val context=LocalContext.current
    var bitmap by remember(state.uid,subject) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(state.uid,state.bytes,state.metadata.state,subject,local) {
        bitmap=withContext(Dispatchers.IO) {
            val bytes=state.bytes
            when {
                bytes!=null -> BitmapFactory.decodeByteArray(bytes,0,bytes.size)
                state.metadata.state=="empty" -> local?.let { decodeSampled(context,Uri.parse(it),256) }
                else -> null
            }
        }?.asImageBitmap()
    }
    return bitmap
}

@Composable
internal fun rememberPrivatePhotoViewModel(subject: String): Pair<PrivatePhotoViewModel?, PrivatePhotoState> {
    val model = photoModel(subject)
    val state = photoState(model)
    return model to state
}

/**
 * Aviso para pacientes existentes que tienen una foto guardada solo localmente en el teléfono
 * pero cuya referencia remota en /api/photos/v1/patients/{patientId}/ sigue vacía.
 * No sube fotos antiguas silenciosamente: ofrece la acción explícita "Compartir foto con la web"
 * y muestra éxito solo tras el ACK del servidor.
 */
@Composable
fun LocalOnlyPatientPhotoWebBanner(
    patientId: String,
    localPhoto: String?,
) {
    if (localPhoto.isNullOrBlank()) return
    val subject = "patient:$patientId"
    val model = photoModel(subject) ?: return
    val state = photoState(model)
    if (state.uid == null) return
    var mutation by rememberSaveable(state.uid, subject, localPhoto) { mutableStateOf(UUID.randomUUID().toString()) }
    val confirmed = state.confirmedMutation == mutation && state.metadata.state == "ready"
    val failed = state.failedMutation == mutation
    // Show when remote photo is empty/not shared yet, or while uploading/confirming/retrying this local photo
    if (state.metadata.state != "empty" && !confirmed && !failed && !state.busy) return

    DsCard {
        Text("Foto del paciente para la web", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        when {
            confirmed -> {
                Text(
                    "Foto compartida con la web y confirmada.",
                    color = com.dante.dispensalud.ui.theme.DispensaludColors.Success,
                )
            }
            failed -> {
                Text(
                    "La foto local se conserva en este teléfono, pero no se pudo compartir con la web: ${state.message}",
                    color = com.dante.dispensalud.ui.theme.DispensaludColors.Error,
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { model.upload(localPhoto, mutation) },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Reintentar compartir foto con la web")
                }
            }
            else -> {
                Text(
                    "Esta foto está guardada solo en este teléfono y aún no aparece en la web.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { model.upload(localPhoto, mutation) },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.busy) "Compartiendo con la web…" else "Compartir foto con la web")
                }
            }
        }
        if (state.busy) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

/** Selection stays local; only ViewModel actions can upload or delete. */
@Composable
fun PrivatePhotoControls(subject:String,name:String,localPhoto:String?=null,allowPick:Boolean=true) {
    val model=photoModel(subject);val state=photoState(model);val context=LocalContext.current
    var selected by rememberSaveable(state.uid,subject,localPhoto) { mutableStateOf(localPhoto) }
    var mutation by rememberSaveable(state.uid,subject,localPhoto) { mutableStateOf(UUID.randomUUID().toString()) }
    var selectionMessage by rememberSaveable(state.uid,subject) { mutableStateOf("") }
    val confirmed = state.confirmedMutation == mutation && state.metadata.state == "ready"
    val failed = state.failedMutation == mutation
    LaunchedEffect(state.confirmedMutation) { if(state.confirmedMutation==mutation) { selected=null;selectionMessage="" } }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null)try {
            context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
            selected=uri.toString();mutation=UUID.randomUUID().toString();selectionMessage="Previsualización local. Pulsa Compartir foto con la web para subirla."
        }catch(_:SecurityException) { selectionMessage="No se pudo conservar acceso. Selecciona otra imagen." }
    }
    Column(verticalArrangement=Arrangement.spacedBy(10.dp),modifier=Modifier.fillMaxWidth()) {
        Text("Foto compartida",style=MaterialTheme.typography.titleMedium)
        key(state.uid,subject,state.metadata.etag,selected) { PatientAvatar(name,selected,subject=if(selected==null)subject else null,size=72.dp) }
        if(allowPick)OutlinedButton(onClick={picker.launch(arrayOf("image/*"))},enabled=!state.busy&&state.uid!=null) { Text("Seleccionar foto local") }
        if(localPhoto!=null && state.metadata.state=="empty") {
            Text("Esta foto local aún no está compartida con la web. Pulsa Compartir foto con la web para subirla.",style=MaterialTheme.typography.bodySmall)
        } else if(localPhoto!=null) {
            Text("La foto local anterior se conserva. Solo se comparte al pulsar el botón de subida.",style=MaterialTheme.typography.bodySmall)
        }
        Button(enabled=!state.busy&&selected!=null&&state.uid!=null,onClick={
            selectionMessage="";selected?.let { model?.upload(it,mutation) }
        }) {
            Text(
                when {
                    state.busy -> "Enviando…"
                    failed -> "Reintentar compartir foto con la web"
                    localPhoto != null && state.metadata.state == "empty" -> "Compartir foto con la web"
                    else -> "Subir foto local / reintentar"
                },
            )
        }
        if (confirmed) {
            Text("Foto compartida con la web y confirmada.", color = com.dante.dispensalud.ui.theme.DispensaludColors.Success, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(enabled=!state.busy&&state.metadata.photoId!=null&&!state.blocked,onClick={
            selectionMessage="";mutation=UUID.randomUUID().toString();model?.delete(mutation)
        }) { Text("Eliminar foto compartida") }
        TextButton(enabled=!state.busy&&state.uid!=null,onClick={selectionMessage="";model?.refresh()}) { Text("Actualizar referencia") }
        if(state.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(selectionMessage.ifEmpty { state.message },style=MaterialTheme.typography.bodySmall)
    }
}
