package com.dante.dispensalud.viewmodel

import androidx.lifecycle.*
import com.dante.dispensalud.data.account.LocalTestAuth
import com.dante.dispensalud.data.devices.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk=[35],application=android.app.Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceViewModelTest {
    @get:Rule val main=MainDispatcherRule()
    private val store=ViewModelStore()
    private val auth=LocalTestAuth().apply { verify("device-account") }
    private fun vm(gateway:DeviceGateway):DeviceViewModel=ViewModelProvider(store,object:ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>)=DeviceViewModel(auth,gateway) as T
    })[DeviceViewModel::class.java]
    @After fun clear() { store.clear() }
    @Test fun creationSecretSurvivesFailureOfTheFollowingDetailRequest()=runTest {
        val vm=vm(DeviceGateway { path,method,_ -> when {
            method=="POST" -> JSONObject().put("id","a".repeat(24)).put("secret","one-time-test-secret")
            path.isNotEmpty() -> throw DeviceFailure("Detalle no disponible",503)
            else -> JSONObject("{\"devices\":[]}")
        } });runCurrent();vm.create("Casa");runCurrent()
        assertTrue(vm.state.value.credential.contains("one-time-test-secret"))
        assertEquals("Detalle no disponible",vm.state.value.message)
    }
    @Test fun logoutCancelsThePendingRequestAndClearsAllDeviceState()=runTest {
        var cancelled=false
        val vm=vm(DeviceGateway { _,_,_ -> try { awaitCancellation() } finally { cancelled=true } })
        runCurrent();auth.signOut();runCurrent()
        assertTrue(cancelled);assertFalse(vm.state.value.busy);assertTrue(vm.state.value.credential.isEmpty())
        assertEquals(0,vm.state.value.devices.length())
    }
    @Test fun rapidRepeatedActionsDoNotCreateTwoDevices()=runTest {
        var posts=0
        val vm=vm(DeviceGateway { _,method,_ -> if(method=="POST") { posts++;awaitCancellation() } else JSONObject("{\"devices\":[]}") })
        runCurrent();vm.create("Casa");vm.create("Casa");runCurrent();assertEquals(1,posts)
    }
    @Test fun incompleteApiDetailIsAnErrorAndNeverReachesTheScreen()=runTest {
        val vm=vm(DeviceGateway { path,_,_ -> if(path.isEmpty()) JSONObject("{\"devices\":[]}") else JSONObject("{\"id\":\"invalid\"}") })
        runCurrent();vm.select("a".repeat(24));runCurrent()
        assertNull(vm.state.value.detail);assertTrue(vm.state.value.message.isNotEmpty())
    }
}
