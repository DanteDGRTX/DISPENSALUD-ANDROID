package com.dante.dispensalud.viewmodel

import androidx.lifecycle.*
import com.dante.dispensalud.data.photos.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class PrivatePhotoViewModelTest {
    @get:Rule val main=MainDispatcherRule()
    private val store=ViewModelStore()
    private var uploadAnswer:suspend ()->SharedPhoto={SharedPhoto.empty("profile")}
    private var loads=0
    private var uploads=0
    private val uid=MutableStateFlow<String?>("photo-account-a")
    private val source=object:PrivatePhotoSource {
        override val uid=this@PrivatePhotoViewModelTest.uid
        override suspend fun load(subject:String,force:Boolean):PhotoSnapshot { loads++;return PhotoSnapshot(SharedPhoto.empty(subject),byteArrayOf(1)) }
        override suspend fun upload(subject:String,uri:String,etag:String,mutation:String):SharedPhoto { uploads++;return uploadAnswer() }
        override suspend fun delete(subject:String,etag:String)=SharedPhoto.empty(subject)
    }
    private fun vm()=ViewModelProvider(store,object:ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>)=PrivatePhotoViewModel(source) as T
    })[PrivatePhotoViewModel::class.java]
    private fun TestScope.observe(vm:PrivatePhotoViewModel)=backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
    @After fun clear() { store.clear() }
    @Test fun observesMetadataOnlyWhileTheScreenIsSubscribed()=runTest {
        val vm=vm();vm.open("profile");runCurrent();assertEquals(0,loads)
        val subscription=observe(vm);runCurrent();assertEquals(1,loads);assertFalse(vm.state.value.blocked)
        subscription.cancel();runCurrent();advanceTimeBy(30000);runCurrent();assertEquals(1,loads)
    }
    @Test fun doesNotConfirmAnUploadBeforeTheServerAcknowledgesIt()=runTest {
        val pending=CompletableDeferred<SharedPhoto>();uploadAnswer={pending.await()}
        val vm=vm();observe(vm);vm.open("profile");runCurrent()
        vm.upload("file://synthetic-local","request-one");vm.upload("file://synthetic-local","request-two");runCurrent()
        assertEquals(1,uploads);assertNull(vm.state.value.confirmedMutation)
        pending.complete(SharedPhoto.empty("profile"));runCurrent()
        assertEquals("request-one",vm.state.value.confirmedMutation)
    }
    @Test fun logoutCancelsTheUploadAndClearsPrivateBytes()=runTest {
        var cancelled=false;uploadAnswer={try { awaitCancellation() } finally { cancelled=true }}
        val vm=vm();observe(vm);vm.open("profile");runCurrent();assertNotNull(vm.state.value.bytes)
        vm.upload("file://synthetic-local","request-one");runCurrent();uid.value=null;runCurrent()
        assertTrue(cancelled);assertNull(vm.state.value.bytes);assertNull(vm.state.value.confirmedMutation)
        uid.value="photo-account-b";runCurrent();assertNull(vm.state.value.uid)
    }
    @Test fun conflictBlocksWritesAndKeepsAnExplicitError()=runTest {
        uploadAnswer={throw PhotoFailure("Conflicto: actualiza la referencia.",409)}
        val vm=vm();observe(vm);vm.open("profile");runCurrent();vm.upload("file://synthetic-local","request-one");runCurrent()
        assertTrue(vm.state.value.blocked);assertTrue(vm.state.value.message.contains("Conflicto"));assertNull(vm.state.value.confirmedMutation)
        vm.refresh();runCurrent();assertFalse(vm.state.value.blocked)
    }
}
