package com.dante.dispensalud

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dante.dispensalud.data.photos.*
import com.dante.dispensalud.domain.auth.*
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.tasks.await
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Only local emulators and synthetic pixels. Never changes the default FirebaseApp. */
@RunWith(AndroidJUnit4::class)
class PrivatePhotoCrossClientTest {
    private class Sessions(user: AuthUser): AuthRepository {
        override val session=MutableStateFlow<AuthSession>(AuthSession.Verified(user))
        override suspend fun register(name:String,email:String,password:String)=AuthResult.Success()
        override suspend fun signIn(email:String,password:String)=AuthResult.Success()
        override suspend fun resendVerification()=AuthResult.Success()
        override suspend fun refreshSession()=AuthResult.Success()
        override suspend fun resetPassword(email:String)=AuthResult.Success()
        override suspend fun signOut(): AuthResult {session.value=AuthSession.SignedOut;return AuthResult.Success()}
    }
    @Test fun actualAndroidAndWebShareBothPhotoSubjects()=runBlocking {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val state=File(context.cacheDir,"photos-cross-state.json");val ack=File(context.cacheDir,"photos-cross-ack.json");state.delete();ack.delete()
        val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        val options=FirebaseOptions.Builder().setProjectId("demo-dispensalud-web").setApiKey("demo-key").setApplicationId("1:123456789:android:abcdef123456").build()
        val app=FirebaseApp.initializeApp(context,options,"photos-instrumented-"+UUID.randomUUID())
        val otherApp=FirebaseApp.initializeApp(context,options,"photos-other-"+UUID.randomUUID())
        val auth=FirebaseAuth.getInstance(app);auth.useEmulator("127.0.0.1",9098)
        val otherAuth=FirebaseAuth.getInstance(otherApp);otherAuth.useEmulator("127.0.0.1",9098)
        val password="Fictitious-photos-2026"
        suspend fun verified(target:FirebaseAuth,email:String):com.google.firebase.auth.FirebaseUser {
            val user=requireNotNull(target.createUserWithEmailAndPassword(email,password).await().user)
            user.sendEmailVerification().await()
            val inbox=withContext(Dispatchers.IO){client.newCall(Request.Builder().url("http://127.0.0.1:9098/emulator/v1/projects/demo-dispensalud-web/oobCodes").build()).execute().use {JSONObject(requireNotNull(it.body).string()).getJSONArray("oobCodes")}}
            val code=(0 until inbox.length()).map {inbox.getJSONObject(it)}.last {it.getString("email")==email}.getString("oobCode")
            target.applyActionCode(code).await();user.reload().await();user.getIdToken(true).await();return user
        }
        try{
            val email="photos-android-${UUID.randomUUID()}@example.test"
            val user=verified(auth,email)
            user.updateProfile(UserProfileChangeRequest.Builder().setDisplayName("FICTICIO · Fotos Android").build()).await()
            val patient=UUID.randomUUID().toString()
            val db=FirebaseFirestore.getInstance(app);db.useEmulator("127.0.0.1",8089)
            db.collection("users").document(user.uid).collection("patients").document(patient).set(mapOf(
                "ownerUid" to user.uid,"id" to patient,"schemaVersion" to 1,"revision" to 1,"mutationId" to UUID.randomUUID().toString(),"deleted" to false,"updatedAt" to FieldValue.serverTimestamp(),
                "body" to mapOf("nombre" to "FICTICIO · Foto Android","edad" to 60,"foto" to null,"notas" to "","contactoEmergencia" to "Contacto ficticio")
            )).await()
            val sessions=Sessions(AuthUser(user.uid,"FICTICIO",email,true))
            val transport=PhotoHttp("http://127.0.0.1:8004",client,true)
            val repository=PrivatePhotoRepository(context,sessions,auth,client,scope,transport)
            val local=File(context.cacheDir,"legacy-photo-fiction.png")
            local.outputStream().use {stream->Bitmap.createBitmap(120,90,Bitmap.Config.ARGB_8888).apply {eraseColor(Color.rgb(25,100,180))}.compress(Bitmap.CompressFormat.PNG,100,stream)}
            val uri=Uri.fromFile(local).toString()
            val a=repository.upload("patient:$patient",uri,"none",UUID.randomUUID().toString())
            val profile=repository.upload("profile",uri,"none",UUID.randomUUID().toString())
            assertTrue(local.exists());assertNotNull(repository.load("patient:$patient",true).bytes)
            state.writeText(JSONObject().put("phase","android-uploaded").put("email",email).put("patientId",patient).put("photoId",a.photoId).put("profileId",profile.photoId).toString())
            withTimeout(90000){while(!ack.exists())delay(250)}
            val web=JSONObject(ack.readText())
            val patientWeb=repository.load("patient:$patient",true);val profileWeb=repository.load("profile",true)
            assertEquals(web.getString("photoId"),patientWeb.metadata.photoId)
            assertEquals(web.getString("profileId"),profileWeb.metadata.photoId)
            assertNotEquals(a.photoId,patientWeb.metadata.photoId)
            val pixels=BitmapFactory.decodeByteArray(requireNotNull(patientWeb.bytes),0,patientWeb.bytes.size)
            assertTrue(Color.red(pixels.getPixel(10,10))>Color.blue(pixels.getPixel(10,10)))
            val reopened=PrivatePhotoRepository(context,sessions,auth,client,scope,PhotoHttp("http://127.0.0.1:8004",client,true))
            assertEquals(patientWeb.metadata.photoId,reopened.load("patient:$patient",true).metadata.photoId)
            val other=verified(otherAuth,"photos-other-${UUID.randomUUID()}@example.test")
            val otherToken=requireNotNull(other.getIdToken(true).await().token)
            try{transport.request(otherToken,"files/${patientWeb.metadata.photoId}/");fail("different UID")}
            catch(error:PhotoFailure){assertEquals(404,error.status)}
            val otherSessions=Sessions(AuthUser(other.uid,"FICTICIO B",requireNotNull(other.email),true))
            val isolated=PrivatePhotoRepository(context,otherSessions,otherAuth,client,scope,PhotoHttp("http://127.0.0.1:8004",client,true))
            assertNull(isolated.load("patient:$patient",true).bytes)
            assertEquals("deleted",repository.delete("patient:$patient",patientWeb.metadata.etag).state)
            assertEquals("deleted",repository.delete("profile",profileWeb.metadata.etag).state)
            assertTrue(local.exists())
            val persistent=repository.upload("profile",uri,repository.load("profile",true).metadata.etag,UUID.randomUUID().toString())
            assertNotNull(repository.load("profile",true).bytes)
            sessions.session.value=AuthSession.SignedOut
            try{repository.load("patient:$patient");fail("closed account")}
            catch(_:PhotoFailure){}
            state.writeText(JSONObject().put("phase","complete").put("email",email).put("persistentPhotoId",persistent.photoId).put("bidirectionalPatient",true).put("bidirectionalProfile",true).put("localPreserved",local.exists()).put("cacheIsolated",true).put("reopened",true).toString())
        }finally{scope.cancel();app.delete();otherApp.delete()}
    }

    @Test fun afterPackageUpdateRetainsPhotoAndLegacy()=runBlocking {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val state=File(context.cacheDir,"photos-cross-state.json")
        val previous=JSONObject(state.readText())
        val options=FirebaseOptions.Builder().setProjectId("demo-dispensalud-web").setApiKey("demo-key").setApplicationId("1:123456789:android:abcdef123456").build()
        val app=FirebaseApp.initializeApp(context,options,"photos-restart-"+UUID.randomUUID())
        val auth=FirebaseAuth.getInstance(app);auth.useEmulator("127.0.0.1",9098)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        try {
            val user=requireNotNull(auth.signInWithEmailAndPassword(previous.getString("email"),"Fictitious-photos-2026").await().user)
            user.reload().await();user.getIdToken(true).await()
            val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
            val sessions=Sessions(AuthUser(user.uid,"FICTICIO",previous.getString("email"),true))
            // No photo server connection: require persisted metadata AND bytes after install -r.
            val offline=PrivatePhotoRepository(context,sessions,auth,client,scope,PhotoHttp("http://127.0.0.1:1",client,true))
            val photo=offline.load("profile",true)
            assertEquals(previous.getString("persistentPhotoId"),photo.metadata.photoId)
            assertNotNull(photo.bytes)
            assertTrue(File(context.cacheDir,"legacy-photo-fiction.png").exists())
            previous.put("applicationRestartAndUpdatePreservedPhoto",true).put("offlinePrivateCacheAfterUpdate",true)
            state.writeText(previous.toString())
        }finally{scope.cancel();app.delete()}
    }
}
