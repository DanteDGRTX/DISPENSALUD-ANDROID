package com.dante.dispensalud

import android.app.Application
import android.util.Log
import com.dante.dispensalud.data.demo.DemoDataSeeder
import com.dante.dispensalud.domain.AppResult
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

@HiltAndroidApp
class DispensaludApplication : Application() {
    @Inject lateinit var demoDataSeeder: DemoDataSeeder
    @Inject lateinit var syncLifecycle: com.dante.dispensalud.data.sync.ForegroundSyncLifecycle
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _demoInitialization = MutableStateFlow<AppResult<Boolean>?>(null)
    val demoInitialization: StateFlow<AppResult<Boolean>?> = _demoInitialization.asStateFlow()
    private var initializationJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(syncLifecycle)
        retryDemoInitialization()
    }

    fun retryDemoInitialization() {
        if (initializationJob?.isActive == true) return
        _demoInitialization.value = null
        initializationJob = applicationScope.launch {
            val result = demoDataSeeder.seed()
            _demoInitialization.value = result
            if (result is AppResult.Failure) {
                Log.e("Dispensalud", "No se pudo inicializar la demostración: ${result.error.code}")
            }
        }
    }
}
