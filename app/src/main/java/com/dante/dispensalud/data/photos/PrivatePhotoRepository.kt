package com.dante.dispensalud.data.photos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.dante.dispensalud.BuildConfig
import com.dante.dispensalud.di.AuthScope
import com.dante.dispensalud.domain.auth.AuthRepository
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.ui.components.decodeSampled
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import okhttp3.OkHttpClient
import org.json.JSONObject

data class PhotoSnapshot(val metadata: SharedPhoto, val bytes: ByteArray?)

@Singleton
class PrivatePhotoRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val sessions: AuthRepository,
    private val auth: FirebaseAuth,
    http: OkHttpClient,
    @param:AuthScope scope: CoroutineScope,
    private val transport: PhotoHttp,
) : PrivatePhotoSource {
    override val uid=sessions.session.map { (it as? AuthSession.Verified)?.user?.uid }.distinctUntilChanged()
        .stateIn(scope,SharingStarted.Eagerly,(sessions.session.value as? AuthSession.Verified)?.user?.uid)
    private val preferences=context.getSharedPreferences("private_photo_references_v1",Context.MODE_PRIVATE)
    private val mutex=Mutex()
    private var owner: String?=null
    private var loadedAt=0L
    private var metadata=mapOf<String,SharedPhoto>()
    init {scope.launch {uid.drop(1).collect { transport.cancelAll();mutex.withLock {owner=null;loadedAt=0;metadata=emptyMap()} }}}
    private fun account(): String = (sessions.session.value as? AuthSession.Verified)?.user?.uid ?: throw PhotoFailure("Inicia sesión con correo verificado.")
    private fun check(expected: String) {if(account()!=expected||auth.currentUser?.uid!=expected)throw PhotoFailure("La cuenta cambió. Vuelve a abrir esta pantalla.")}
    private suspend fun request(expected: String,path: String,method: String="GET",data: ByteArray?=null,etag: String?=null,mutation: String?=null): ByteArray {
        check(expected);val user=auth.currentUser ?: throw PhotoFailure("Inicia sesión.")
        for(attempt in 0..1){
            val token=user.getIdToken(attempt==1).await();check(expected)
            if(token.claims["sub"]!=expected||token.claims["email_verified"]!=true)throw PhotoFailure("Verifica tu correo y actualiza la sesión.")
            try {val result=transport.request(requireNotNull(token.token),path,method,data,etag,mutation);check(expected);return result}
            catch(error: PhotoFailure){if(error.status!=401||attempt==1)throw error}
        }
        throw PhotoFailure("Actualiza tu sesión.")
    }
    private fun path(subject: String): String {require(subject=="profile"||subject.matches(Regex("patient:[A-Za-z0-9][A-Za-z0-9_-]{0,127}")));return if(subject=="profile")"profile/" else "patients/${subject.removePrefix("patient:")}/"}
    private fun hash(value: String)=MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun key(uid: String,subject: String)=hash(uid)+"_"+hash(subject)
    private fun file(uid: String,id: String): File {require(id.matches(Regex("[a-f0-9]{32}")));val directory=File(context.cacheDir,"private-photos/"+hash(uid));directory.mkdirs();return File(directory,"$id.jpg")}
    private fun persist(uid: String,photo: SharedPhoto){if(!preferences.edit().putString(key(uid,photo.subject),photo.json().toString()).commit())throw PhotoFailure("No se pudo conservar la referencia en la caché privada.")}
    private fun cached(uid: String,subject: String)=preferences.getString(key(uid,subject),null)?.let {runCatching {SharedPhoto.parse(JSONObject(it))}.getOrNull()}
    override suspend fun load(subject: String,force: Boolean): PhotoSnapshot = withContext(Dispatchers.IO) {
        val uid=account();path(subject)
        var photo: SharedPhoto
        try {
            photo=mutex.withLock {
                if(owner!=uid||force||System.currentTimeMillis()-loadedAt>15000){
                    val array=JSONObject(String(request(uid,""),Charsets.UTF_8)).getJSONArray("photos")
                    val fresh=(0 until array.length()).map {SharedPhoto.parse(array.getJSONObject(it))}.associateBy {it.subject}
                    check(uid);metadata=fresh;owner=uid;loadedAt=System.currentTimeMillis()
                    fresh.values.forEach {photo->cached(uid,photo.subject)?.photoId?.takeIf {it!=photo.photoId}?.let {file(uid,it).delete()};persist(uid,photo)}
                }
                metadata[subject]?:SharedPhoto.empty(subject)
            }
        }catch(error: CancellationException){throw error}
        catch(error: Exception){check(uid);if(error is PhotoFailure&&error.status!=0)throw error;photo=cached(uid,subject)?:throw PhotoFailure("No se pudo conectar. Reintenta para actualizar la foto.")}
        check(uid)
        var bytes: ByteArray?=null
        if(photo.photoId!=null){
            val target=file(uid,photo.photoId)
            bytes=if(target.exists())target.readBytes() else request(uid,"files/${photo.photoId}/").also {content->check(uid);val temporary=File(target.parentFile,target.name+".tmp");temporary.writeBytes(content);if(!temporary.renameTo(target)){temporary.delete();throw PhotoFailure("No se pudo guardar la caché privada.")}}
            target.setLastModified(System.currentTimeMillis())
            val files=target.parentFile?.listFiles()?.filter {it.extension=="jpg"}?.sortedByDescending {it.lastModified()}.orEmpty()
            var total=0L;files.forEach {total+=it.length();if(total>8*1024*1024)it.delete()}
        }
        check(uid);PhotoSnapshot(photo,bytes)
    }
    override suspend fun upload(subject: String,uri: String,etag: String,mutation: String): SharedPhoto = withContext(Dispatchers.IO) {
        val uid=account();val image=prepareUpload(context,Uri.parse(uri));check(uid)
        val maxAttempts = if (subject.startsWith("patient:")) 3 else 1
        var lastError: PhotoFailure? = null
        for (attempt in 0 until maxAttempts) {
            try {
                val result=SharedPhoto.parse(JSONObject(String(request(uid,path(subject),"PUT",image,etag,mutation),Charsets.UTF_8)))
                changed(uid,subject,result);return@withContext result
            } catch (error: PhotoFailure) {
                lastError = error
                if (error.status != 404 || attempt == maxAttempts - 1) throw error
                delay(900)
                check(uid)
            }
        }
        throw lastError ?: PhotoFailure("No se pudo subir la foto.")
    }
    override suspend fun delete(subject: String,etag: String): SharedPhoto = withContext(Dispatchers.IO) {
        val uid=account();val result=SharedPhoto.parse(JSONObject(String(request(uid,path(subject),"DELETE",etag=etag),Charsets.UTF_8)));changed(uid,subject,result);result
    }
    private suspend fun changed(uid: String,subject: String,photo: SharedPhoto){
        require(photo.subject==subject);check(uid)
        cached(uid,subject)?.photoId?.takeIf {it!=photo.photoId}?.let {file(uid,it).delete()}
        persist(uid,photo);mutex.withLock {metadata=metadata+(subject to photo);owner=uid;loadedAt=0}
    }
}

internal fun prepareUpload(context: Context,uri: Uri): ByteArray {
    if(uri.scheme !in setOf("content","file","android.resource"))throw PhotoFailure("Elige un archivo local; no se suben URLs.")
    val original=decodeSampled(context,uri,512) ?: throw PhotoFailure("No se pudo abrir la imagen local.")
    val orientation=runCatching {context.contentResolver.openInputStream(uri)?.use {ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL)}}.getOrNull()
    val matrix=Matrix().apply {when(orientation){
        ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f,1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f,-1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {postRotate(90f);postScale(-1f,1f)}
        ExifInterface.ORIENTATION_TRANSVERSE -> {postRotate(270f);postScale(-1f,1f)}
    }}
    val image=Bitmap.createBitmap(original,0,0,original.width,original.height,matrix,true)
    try {for(quality in listOf(82,70,55)){val output=ByteArrayOutputStream();image.compress(Bitmap.CompressFormat.JPEG,quality,output);if(output.size()<=131072)return output.toByteArray()}}
    finally {if(image!==original)image.recycle();original.recycle()}
    throw PhotoFailure("No se pudo comprimir la imagen local.")
}
