package com.dante.dispensalud.ui.theme

import androidx.compose.ui.graphics.Color

/** Paleta "Dispensalud Dark M3" tomada de la hoja Design System de Stitch. */
object DispensaludColors {
    val Background = Color(0xFF0B0E14)
    val BackgroundGradientEnd = Color(0xFF141922)
    val Card = Color(0xFF171C26)
    val CardElevated = Color(0xFF1C2230)
    val Border = Color(0xFF232A36)
    val Primary = Color(0xFF2E9BFF)
    val PrimaryContainer = Color(0xFF1565D8)
    val OnPrimary = Color(0xFFFFFFFF)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFA9B3C1)
    val Success = Color(0xFF3DDC97)
    val Warning = Color(0xFFFFB547)
    val Error = Color(0xFFFF5C5C)
    val OnStatus = Color(0xFF0B0E14)

    // Barra de navegación inferior con curva activa.
    val NavAccent = Color(0xFF2FD4FF)
    val NavInactive = Color(0xFFA9B3C1)
    val NavSurfaceTop = Color(0xFF131A27)
    val NavSurfaceBottom = Color(0xFF0E121B)
    val NavBorder = Color(0xFF26324A)

    // Paleta coherente de los 4 módulos físicos del pastillero (ambos perfiles).
    val Module1Blue = Color(0xFF2E9BFF)
    val Module1BlueContainer = Color(0xFF1565D8)
    val Module2Green = Color(0xFF22C55E)
    val Module2GreenContainer = Color(0xFF15803D)
    val Module3Red = Color(0xFFFF5252)
    val Module3RedContainer = Color(0xFFC62828)
    val Module4Yellow = Color(0xFFFACC15)
    val Module4YellowContainer = Color(0xFFEAB308)
}

/** Identidad visual coherente por módulo físico (1=Azul, 2=Verde, 3=Rojo, 4=Amarillo). */
data class DispenserModuleVisual(
    val slot: Int,
    val colorName: String,
    val accent: Color,
    val container: Color,
    val onContainer: Color,
)

object DispenserModulePalette {
    val slots: List<DispenserModuleVisual> = listOf(
        DispenserModuleVisual(
            slot = 1,
            colorName = "Azul",
            accent = DispensaludColors.Module1Blue,
            container = DispensaludColors.Module1BlueContainer,
            onContainer = DispensaludColors.OnPrimary,
        ),
        DispenserModuleVisual(
            slot = 2,
            colorName = "Verde",
            accent = DispensaludColors.Module2Green,
            container = DispensaludColors.Module2GreenContainer,
            onContainer = DispensaludColors.OnPrimary,
        ),
        DispenserModuleVisual(
            slot = 3,
            colorName = "Rojo",
            accent = DispensaludColors.Module3Red,
            container = DispensaludColors.Module3RedContainer,
            onContainer = DispensaludColors.OnPrimary,
        ),
        DispenserModuleVisual(
            slot = 4,
            colorName = "Amarillo",
            accent = DispensaludColors.Module4Yellow,
            container = DispensaludColors.Module4YellowContainer,
            onContainer = DispensaludColors.OnStatus,
        ),
    )

    fun forSlot(slot: Int): DispenserModuleVisual? = slots.getOrNull(slot - 1)
}
