package com.dante.dispensalud.data.sync

import android.app.Activity
import android.app.Application
import android.os.Bundle
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Solo primer plano. No servicio, alarmas ni promesa de ejecución con la app cerrada. */
@Singleton
class ForegroundSyncLifecycle @Inject constructor() : Application.ActivityLifecycleCallbacks {
    private var started = 0
    private val mutableForeground = MutableStateFlow(false)
    val foreground = mutableForeground.asStateFlow()
    override fun onActivityStarted(activity: Activity) { started++; mutableForeground.value = true }
    override fun onActivityStopped(activity: Activity) { started = (started - 1).coerceAtLeast(0); mutableForeground.value = started > 0 }
    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
