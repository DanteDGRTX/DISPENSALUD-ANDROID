package com.dante.dispensalud.di

import com.dante.dispensalud.BuildConfig
import com.dante.dispensalud.data.ai.PrescriptionAiHttp
import com.dante.dispensalud.data.photos.PhotoHttp
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Module @InstallIn(SingletonComponent::class)
object PhotoModule {
    @Provides @Singleton fun careSummary(http: OkHttpClient): com.dante.dispensalud.data.ai.CareSummaryHttp =
        com.dante.dispensalud.data.ai.CareSummaryHttp(BuildConfig.PHOTO_API_BASE_URL,http,BuildConfig.DEBUG)
    @Provides @Singleton fun deviceHttp(http: OkHttpClient): com.dante.dispensalud.data.devices.DeviceHttp =
        com.dante.dispensalud.data.devices.DeviceHttp(BuildConfig.PHOTO_API_BASE_URL, http, BuildConfig.DEBUG)
    @Provides @Singleton fun photos(http: OkHttpClient): PhotoHttp = PhotoHttp(BuildConfig.PHOTO_API_BASE_URL,http,BuildConfig.DEBUG)
    @Provides @Singleton fun prescriptionAi(http: OkHttpClient): PrescriptionAiHttp =
        PrescriptionAiHttp(BuildConfig.PHOTO_API_BASE_URL, http, BuildConfig.DEBUG)
}
