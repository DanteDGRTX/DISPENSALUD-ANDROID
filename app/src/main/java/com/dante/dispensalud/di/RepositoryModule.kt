package com.dante.dispensalud.di

import com.dante.dispensalud.data.ai.RemotePrescriptionAssistantRepository
import com.dante.dispensalud.data.remote.DemoRemoteDataSource
import com.dante.dispensalud.data.remote.RemoteDataSource
import com.dante.dispensalud.data.repository.*
import com.dante.dispensalud.domain.repository.*
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds abstract fun deviceGateway(impl: com.dante.dispensalud.data.devices.DeviceRepository): com.dante.dispensalud.data.devices.DeviceGateway
    @Binds @Singleton abstract fun careSummary(impl: com.dante.dispensalud.data.ai.RemoteCareSummaryRepository): com.dante.dispensalud.domain.model.CareSummaryRepository
    @Binds @Singleton abstract fun patients(impl: RoomPatientRepository): PatientRepository
    @Binds @Singleton abstract fun treatments(impl: RoomTreatmentRepository): TreatmentRepository
    @Binds @Singleton abstract fun doses(impl: RoomDoseRepository): DoseRepository
    @Binds @Singleton abstract fun devices(impl: RoomDeviceRepository): DeviceRepository
    @Binds @Singleton abstract fun alerts(impl: RoomAlertRepository): AlertRepository
    @Binds @Singleton abstract fun remote(impl: DemoRemoteDataSource): RemoteDataSource
    @Binds @Singleton abstract fun prescriptionAssistant(impl: RemotePrescriptionAssistantRepository): PrescriptionAssistantRepository

    companion object {
        @Provides @Singleton fun elderPatient(): ElderPatientRepository = NoOpElderPatientRepository
    }
}
