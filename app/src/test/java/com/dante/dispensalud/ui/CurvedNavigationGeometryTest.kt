package com.dante.dispensalud.ui

import androidx.compose.ui.unit.LayoutDirection
import com.dante.dispensalud.ui.components.bumpGeometry
import com.dante.dispensalud.ui.components.visualIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Geometría de la curva: centrada en cada pestaña y sin salirse de la barra en los extremos. */
class CurvedNavigationGeometryTest {
    private val density = 2.75f
    private fun px(dp: Float) = dp * density

    private fun geometryFor(widthDp: Float, index: Float) = bumpGeometry(
        width = px(widthDp),
        contentStart = px(8f),
        contentEnd = px(widthDp - 8f),
        itemCount = 4,
        position = index,
        maxHalfWidth = px(56f),
        edgeMargin = px(2f),
    )

    @Test fun `la curva se centra en cada pestana`() {
        val itemWidth = px(360f - 16f) / 4
        for (i in 0..3) {
            val geometry = geometryFor(360f, i.toFloat())
            assertEquals(px(8f) + (i + 0.5f) * itemWidth, geometry.centerX, 0.01f)
            assertTrue(geometry.halfWidth > px(24f))
        }
    }

    @Test fun `la curva no se recorta en los extremos de pantallas estrechas y anchas`() {
        for (width in listOf(280f, 320f, 360f, 411f, 600f, 840f)) {
            val first = geometryFor(width, 0f)
            val last = geometryFor(width, 3f)
            assertTrue("inicio fuera en $width dp", first.startX >= px(2f) - 0.01f)
            assertTrue("final fuera en $width dp", last.endX <= px(width - 2f) + 0.01f)
            assertTrue("curva colapsada en $width dp", first.halfWidth > px(20f) && last.halfWidth > px(20f))
        }
    }

    @Test fun `la posicion animada desplaza la curva de forma continua y acotada`() {
        val from = geometryFor(360f, 0f)
        val middle = geometryFor(360f, 1.5f)
        val to = geometryFor(360f, 3f)
        assertTrue(from.centerX < middle.centerX && middle.centerX < to.centerX)
        assertEquals(from.centerX, geometryFor(360f, -1f).centerX, 0.01f)
        assertEquals(to.centerX, geometryFor(360f, 9f).centerX, 0.01f)
    }

    @Test fun `en RTL la primera pestana ocupa el extremo derecho`() {
        assertEquals(0, visualIndex(0, 4, LayoutDirection.Ltr))
        assertEquals(3, visualIndex(0, 4, LayoutDirection.Rtl))
        assertEquals(0, visualIndex(3, 4, LayoutDirection.Rtl))
    }
}
