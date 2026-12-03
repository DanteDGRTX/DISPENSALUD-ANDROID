package com.dante.dispensalud.data.photos
import kotlinx.coroutines.flow.StateFlow

interface PrivatePhotoSource {
    val uid:StateFlow<String?>
    suspend fun load(subject:String,force:Boolean=false):PhotoSnapshot
    suspend fun upload(subject:String,uri:String,etag:String,mutation:String):SharedPhoto
    suspend fun delete(subject:String,etag:String):SharedPhoto
}
