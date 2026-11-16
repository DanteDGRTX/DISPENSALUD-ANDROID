package com.dante.dispensalud.di

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object SyncModule {
    @Provides @Singleton fun firestore(): FirebaseFirestore = FirebaseFirestore.getInstance().apply {
        // Room es la única caché durable. Ninguna escritura/listener usa la cola compartida del SDK.
        firestoreSettings = FirebaseFirestoreSettings.Builder()
            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
    }
    @Provides @Singleton fun syncHttp(): OkHttpClient = OkHttpClient.Builder()
        .callTimeout(25, TimeUnit.SECONDS).connectTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
        .authenticator(okhttp3.Authenticator.NONE).build()
}
