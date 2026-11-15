package com.dante.dispensalud.data.remote

import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.model.DeviceStatus
import java.time.Clock
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

fun interface RemoteDataSource {
    suspend fun fetchDeviceStatus(current: DeviceStatus): AppResult<DeviceStatus>
}

/** Demostración local: no contacta un dispensador ni un servidor. Conserva el estado recibido. */
@Singleton
class DemoRemoteDataSource @Inject constructor(private val clock: Clock) : RemoteDataSource {
    override suspend fun fetchDeviceStatus(current: DeviceStatus): AppResult<DeviceStatus> =
        AppResult.Success(current.copy(ultimaSincronizacion = clock.instant().truncatedTo(ChronoUnit.MILLIS)))
}
