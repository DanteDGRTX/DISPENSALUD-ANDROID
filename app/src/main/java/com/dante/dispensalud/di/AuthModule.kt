package com.dante.dispensalud.di

import com.dante.dispensalud.data.auth.AuthClient
import com.dante.dispensalud.data.auth.ElderPatientLocalStore
import com.dante.dispensalud.data.auth.FirebaseAuthClient
import com.dante.dispensalud.data.auth.FirebaseAuthRepository
import com.dante.dispensalud.data.auth.LocalElderPatientStore
import com.dante.dispensalud.data.auth.LocalProfilePreferences
import com.dante.dispensalud.domain.auth.ProfilePreferences
import com.dante.dispensalud.domain.auth.AuthRepository
import com.google.firebase.auth.FirebaseAuth
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AuthScope

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthModule {
    @Binds @Singleton abstract fun repository(implementation: FirebaseAuthRepository): AuthRepository
    @Binds @Singleton abstract fun client(implementation: FirebaseAuthClient): AuthClient
    @Binds @Singleton abstract fun profiles(implementation: LocalProfilePreferences): ProfilePreferences
    @Binds @Singleton abstract fun elderPatientStore(implementation: LocalElderPatientStore): ElderPatientLocalStore

    companion object {
        @Provides @Singleton fun firebaseAuth(): FirebaseAuth = FirebaseAuth.getInstance().apply { setLanguageCode("es") }
        @Provides @Singleton @AuthScope fun authScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}
