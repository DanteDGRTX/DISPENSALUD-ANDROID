package com.dante.dispensalud.ui

import com.dante.dispensalud.domain.sync.*
import com.dante.dispensalud.ui.components.*
import org.junit.Assert.*
import org.junit.Test

class RealSyncPresentationTest {
    @Test fun synchronizationRequiresConfirmationFromController() {
        assertEquals(SyncVisualState.Paused,SyncState().visualState())
        assertEquals(SyncVisualState.Paused,SyncState(SyncStatus.SYNCED).visualState())
        assertEquals(SyncVisualState.Synced,SyncState(SyncStatus.SYNCED,lastSuccessMillis=1000).visualState())
        assertEquals(SyncVisualState.PendingChanges(3),SyncState(SyncStatus.SYNCED,3,lastSuccessMillis=1000).visualState())
        assertEquals(SyncVisualState.Syncing,SyncState(SyncStatus.SYNCING,3).visualState())
        assertTrue(SyncState(SyncStatus.ERROR,3,error=SyncError.PERMISSION).visualState() is SyncVisualState.SyncError)
        assertEquals(SyncVisualState.Conflicts(2),SyncState(SyncStatus.ERROR,3,2,SyncError.CONFLICT).visualState())
        assertEquals(SyncVisualState.Paused,SyncState(SyncStatus.INACTIVE,lastSuccessMillis=1000).visualState())
    }
}
