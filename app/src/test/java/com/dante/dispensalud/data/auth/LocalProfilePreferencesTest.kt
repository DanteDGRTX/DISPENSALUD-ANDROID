package com.dante.dispensalud.data.auth

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.domain.auth.PresentationProfile
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LocalProfilePreferencesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = context.getSharedPreferences(LocalProfilePreferences.FILE_NAME, Context.MODE_PRIVATE)
    private val store = LocalProfilePreferences(context)

    @Before fun clearTestPreferences() { file.edit().clear().commit() }

    @Test fun normalizesKnownValuesWithoutTouchingOtherAccounts() {
        listOf("Familiar", "Enfermera", "Cuidador", "Usuario").forEachIndexed { index, value ->
            file.edit().putString(LocalProfilePreferences.key("uid-$index"), value).commit()
        }
        assertEquals(PresentationProfile.CUIDADOR, store.read("uid-0"))
        assertEquals("Cuidador", file.getString(LocalProfilePreferences.key("uid-0"), null))
        assertEquals("Enfermera", file.getString(LocalProfilePreferences.key("uid-1"), null))
        assertEquals(PresentationProfile.CUIDADOR, store.read("uid-1"))
        assertEquals(PresentationProfile.CUIDADOR, store.read("uid-2"))
        assertEquals(PresentationProfile.USUARIO, store.read("uid-3"))
        assertEquals(4, file.all.size)
    }

    @Test fun unknownOrMissingValuesRequireChoiceAndRemainIntact() {
        file.edit().putString(LocalProfilePreferences.key("uid-A"), "Administrador").commit()
        assertNull(store.read("uid-A"))
        assertNull(store.read("uid-missing"))
        assertEquals("Administrador", file.getString(LocalProfilePreferences.key("uid-A"), null))
        store.save("uid-A", PresentationProfile.USUARIO)
        assertEquals(PresentationProfile.USUARIO, LocalProfilePreferences(context).read("uid-A"))
        assertNull(store.read("uid-B"))
    }
}
