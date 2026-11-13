package com.dante.dispensalud.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.dante.dispensalud.ui.components.decodeSampled
import com.dante.dispensalud.ui.components.initialsOf
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AvatarTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `iniciales toleran nombres vacios y espacios`() {
        assertEquals("JP", initialsOf(" Juan  Pérez Gómez "))
        assertEquals("A", initialsOf("Ana"))
        assertEquals("?", initialsOf(" "))
    }

    @Test fun `foto local se decodifica con tamano limitado`() {
        val file = File.createTempFile("avatar-", ".png", context.cacheDir)
        try {
            val source = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
            file.outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }
            source.recycle()
            val decoded = decodeSampled(context, Uri.fromFile(file), 256)
            assertNotNull(decoded)
            assertTrue(decoded!!.width <= 256 && decoded.height <= 256)
            decoded.recycle()
        } finally { file.delete() }
    }

    @Test fun `foto ausente corrupta o remota devuelve null para usar iniciales`() {
        assertNull(decodeSampled(context, Uri.parse("file:///missing-avatar.png"), 256))
        assertNull(decodeSampled(context, Uri.parse("https://example.com/avatar.png"), 256))
        val file = File.createTempFile("bad-avatar-", ".png", context.cacheDir)
        try { file.writeText("no es una imagen"); assertNull(decodeSampled(context, Uri.fromFile(file), 256)) }
        finally { file.delete() }
    }
}
