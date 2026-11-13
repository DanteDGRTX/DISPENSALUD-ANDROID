package com.dante.dispensalud.data

import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.DispensaludApplication
import com.dante.dispensalud.domain.AppResult
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = DispensaludApplication::class)
class ApplicationStartupTest {
    @Test fun `Application arranca con grafo Hilt real e inicializa Room sin crash`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<DispensaludApplication>()
        val result = withTimeout(15_000) { app.demoInitialization.filterNotNull().first() }
        assertTrue("La inicialización debe terminar correctamente: $result", result is AppResult.Success)
    }
}
