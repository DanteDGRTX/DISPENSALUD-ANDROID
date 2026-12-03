package com.dante.dispensalud.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dante.dispensalud.data.devices.DispenserControl
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.theme.DispenserModulePalette
import com.dante.dispensalud.viewmodel.DispenserControlTexts

/** Datos resumidos de inventario por casilla física (1..4) provenientes de GET /api/devices/v1/{id}/ y GET /{id}/control/. */
data class PillboxSlotInventory(
    val slot: Int,
    val treatmentId: String?,
    val medicineLabel: String,
    val stock: Int,
    val threshold: Int,
    val units: Int,
    val decrementOnAccess: Boolean,
    val isLowStock: Boolean,
    val stockMode: String = "SCHEDULED_ACCESS",
    val handAccessSupported: Boolean = false,
) {
    val hasAssignedTreatment: Boolean get() = !treatmentId.isNullOrBlank()
    val isHandAccessMode: Boolean get() = stockMode == "HAND_ACCESS"
    val handAccessPendingFirmware: Boolean
        get() = isHandAccessMode && decrementOnAccess && !handAccessSupported
}

/**
 * Representación visual 3D del dispensador circular DispenSalud de 4 módulos con cúpula superior
 * dividida en 4 cuadrantes, 4 indicadores LED, pantalla frontal OLED y 4 botones táctiles grandes
 * conectados a las órdenes reales SET_LED (casillas 1..4).
 */
@Composable
fun CircularPillboxVisualController(
    deviceName: String,
    connectionBadgeText: String,
    control: DispenserControl?,
    slotInventories: Map<Int, PillboxSlotInventory>,
    effectiveNow: Long,
    busy: Boolean,
    isElderUser: Boolean,
    buttonHeight: Dp,
    onSetLed: (slot: Int, on: Boolean) -> Unit,
    onSilenceReminder: (slot: Int) -> Unit = {},
    hasLinkedDevice: Boolean = control != null || slotInventories.isNotEmpty(),
    isOnlineForActions: Boolean = control?.isConnectionFreshAt(effectiveNow) == true,
    modifier: Modifier = Modifier,
) {
    val fontScale = LocalDensity.current.fontScale
    DsCard(
        modifier = modifier.fillMaxWidth(),
        glow = true,
        borderColor = DispensaludColors.Primary.copy(alpha = 0.6f),
        contentPadding = PaddingValues(if (isElderUser) 20.dp else 16.dp),
    ) {
        Text(
            text = "Controlador visual del pastillero (4 módulos)",
            style = MaterialTheme.typography.titleLarge.copy(fontSize = if (isElderUser) 22.sp else 20.sp),
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (!hasLinkedDevice) {
                "Sin equipo vinculado. Las 4 casillas y sus botones se muestran como vista del controlador y permanecen deshabilitados hasta vincular y conectar tu pastillero."
            } else {
                "El indicador luminoso solo se muestra encendido cuando el pastillero lo informa. Toca los botones de cada módulo para encender o apagar su luz guía."
            },
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = if (isElderUser) 17.sp else 14.sp),
            color = DispensaludColors.TextSecondary,
            modifier = Modifier.fillMaxWidth(),
        )
        if (!hasLinkedDevice) {
            Spacer(Modifier.height(8.dp))
            StatusBadge(
                text = "Sin equipo vinculado",
                color = DispensaludColors.Warning,
                icon = Icons.Outlined.LinkOff,
            )
        }
        Spacer(Modifier.height(14.dp))

        // 1. 3D-Styled Circular 4-Module Dispenser Illustration (Canvas)
        val reportedLeds = (1..4).map { slot -> control?.reported?.leds?.getOrNull(slot - 1) == true }
        val pendingDesired = (1..4).map { slot ->
            control?.desiredSlotEffectiveStatus(slot, effectiveNow) in setOf("pending", "received")
        }
        val activeReminders = (1..4).map { slot -> control?.isSlotReminderActive(slot) == true }

        Pillbox3DCylinderCanvas(
            reportedLeds = reportedLeds,
            pendingDesired = pendingDesired,
            activeReminders = activeReminders,
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .semantics {
                    contentDescription = "Dispensador circular de 4 módulos DispenSalud. " +
                        (1..4).joinToString { s ->
                            val colorName = DispenserModulePalette.forSlot(s)?.colorName.orEmpty()
                            val lit = if (reportedLeds[s - 1]) "luz encendida" else "luz apagada"
                            "Módulo $s ($colorName): $lit"
                        }
                },
        )

        Spacer(Modifier.height(12.dp))

        // 2. Front OLED Display Readout Panel
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF070B12),
            border = BorderStroke(1.5.dp, DispensaludColors.Primary.copy(alpha = 0.45f)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = deviceName.ifBlank { "Pastillero DispenSalud" },
                    style = MaterialTheme.typography.titleMedium,
                    color = DispensaludColors.Primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "OLED · $connectionBadgeText",
                    style = MaterialTheme.typography.labelLarge,
                    color = DispensaludColors.TextPrimary,
                    modifier = Modifier.fillMaxWidth(),
                )
                val activeLitSlots = (1..4).filter { reportedLeds[it - 1] }
                Text(
                    text = when {
                        !hasLinkedDevice -> "Vincula o selecciona un pastillero para consultar inventario y activar controles."
                        activeLitSlots.isEmpty() -> "Luces informadas por el equipo: todas apagadas"
                        else -> "Luces encendidas informadas: Casilla ${activeLitSlots.joinToString(", ")}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = DispensaludColors.TextSecondary,
                )
                if (control != null) {
                    Text(
                        text = DispenserControlTexts.buzzerStatusTitle(control, effectiveNow),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (control.reported?.buzzer?.active == true) DispensaludColors.Warning else DispensaludColors.TextSecondary,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // 3. Four Large Tactile Module Buttons + LED Status & Estimated Inventory
        Text(
            text = "Botones táctiles de los 4 módulos",
            style = MaterialTheme.typography.titleMedium.copy(fontSize = if (isElderUser) 20.sp else 18.sp),
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val twoCols = maxWidth >= 440.dp && fontScale < 1.3f
            if (twoCols) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TactileModuleControlTile(1, control, slotInventories[1], effectiveNow, busy, isElderUser, buttonHeight, hasLinkedDevice, isOnlineForActions, onSetLed, onSilenceReminder, Modifier.weight(1f))
                        TactileModuleControlTile(2, control, slotInventories[2], effectiveNow, busy, isElderUser, buttonHeight, hasLinkedDevice, isOnlineForActions, onSetLed, onSilenceReminder, Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TactileModuleControlTile(3, control, slotInventories[3], effectiveNow, busy, isElderUser, buttonHeight, hasLinkedDevice, isOnlineForActions, onSetLed, onSilenceReminder, Modifier.weight(1f))
                        TactileModuleControlTile(4, control, slotInventories[4], effectiveNow, busy, isElderUser, buttonHeight, hasLinkedDevice, isOnlineForActions, onSetLed, onSilenceReminder, Modifier.weight(1f))
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    (1..4).forEach { slot ->
                        TactileModuleControlTile(
                            slot = slot,
                            control = control,
                            inventory = slotInventories[slot],
                            effectiveNow = effectiveNow,
                            busy = busy,
                            isElderUser = isElderUser,
                            buttonHeight = buttonHeight,
                            hasLinkedDevice = hasLinkedDevice,
                            isOnlineForActions = isOnlineForActions,
                            onSetLed = onSetLed,
                            onSilenceReminder = onSilenceReminder,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TactileModuleControlTile(
    slot: Int,
    control: DispenserControl?,
    inventory: PillboxSlotInventory?,
    effectiveNow: Long,
    busy: Boolean,
    isElderUser: Boolean,
    buttonHeight: Dp,
    hasLinkedDevice: Boolean,
    isOnlineForActions: Boolean,
    onSetLed: (slot: Int, on: Boolean) -> Unit,
    onSilenceReminder: (slot: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val index = slot - 1
    val moduleVisual = requireNotNull(DispenserModulePalette.forSlot(slot))
    val moduleColor = moduleVisual.accent
    val reportedLed = control?.reported?.leds?.getOrNull(index)
    val reminderActive = control?.isSlotReminderActive(slot) == true
    val reminderSilenced = control?.isSlotReminderSilenced(slot) == true
    val otherAudibleSlots = control?.otherAudibleSlots(slot).orEmpty()
    val desiredSlot = control?.desired?.get(slot)
    val latestCommand = control?.commandForDesired(slot)
    val desiredStatus = control?.desiredSlotEffectiveStatus(slot, effectiveNow)
    val canControl = hasLinkedDevice && isOnlineForActions && control != null && control.canSetLed(slot, effectiveNow) && !busy
    val canSilence = hasLinkedDevice && isOnlineForActions && control != null && control.canSilenceReminder(slot, effectiveNow) && !busy
    val targetTurnOn = reportedLed != true

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = DispensaludColors.Background.copy(alpha = 0.7f),
        border = BorderStroke(
            width = if (reportedLed == true || reminderActive) 2.dp else 1.5.dp,
            color = when {
                reminderActive -> DispensaludColors.Warning
                reportedLed == true -> moduleColor
                else -> moduleColor.copy(alpha = 0.45f)
            },
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Glowing circular LED indicator dot
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (reportedLed == true) moduleColor else moduleColor.copy(alpha = 0.25f))
                        .border(2.dp, moduleColor, CircleShape),
                )
                Text(
                    text = "Módulo $slot",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = if (isElderUser) 20.sp else 18.sp),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
            }
            StatusBadge(
                text = "Color ${moduleVisual.colorName}",
                color = moduleColor,
            )
            Text(
                text = when {
                    !hasLinkedDevice -> "Sin equipo vinculado"
                    reportedLed == true -> "LED encendido"
                    reportedLed == false -> "LED apagado"
                    else -> "Sin reporte"
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (reportedLed == true) moduleColor else DispensaludColors.TextSecondary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth(),
            )

            if (!hasLinkedDevice) {
                Text(
                    text = "Sin equipo vinculado · sin inventario cargado",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DispensaludColors.TextSecondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (inventory != null && inventory.hasAssignedTreatment) {
                Text(
                    text = inventory.medicineLabel,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = if (isElderUser) 19.sp else 16.sp),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Quedan ${inventory.stock} estimadas",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = if (isElderUser) 20.sp else 17.sp),
                    color = if (inventory.isLowStock) DispensaludColors.Warning else DispensaludColors.Primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (inventory.isLowStock) {
                    Text(
                        text = "Stock bajo (aviso en ${inventory.threshold}) · Pide reposición a tu familiar",
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.Warning,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (inventory.handAccessPendingFirmware) {
                    Text(
                        text = "Pendiente de actualizar firmware (2.1.0-hand-stock) para descuento automático por entrada de mano.",
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.Warning,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Text(
                    text = "Sin medicamento asignado",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DispensaludColors.TextSecondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Requested / command status summary
            val requestedAction = when {
                latestCommand?.action == "SILENCE_REMINDER" -> "Silenciar aviso"
                desiredSlot != null -> if (desiredSlot.on) "Encender" else "Apagar"
                latestCommand?.requestedLedOn != null -> if (latestCommand.requestedLedOn == true) "Encender" else "Apagar"
                else -> null
            }
            if (requestedAction != null && desiredStatus != null) {
                Text(
                    text = "Orden ($requestedAction): ${DispenserControlTexts.commandStatusLabel(desiredStatus)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = DispensaludColors.TextSecondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (reminderSilenced) {
                Text(
                    text = "Aviso actual silenciado · no confirma toma ni descuenta stock",
                    style = MaterialTheme.typography.bodySmall,
                    color = DispensaludColors.Primary,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (otherAudibleSlots.isNotEmpty()) {
                    Text(
                        text = "El buzzer sigue activo por Casilla ${otherAudibleSlots.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.Warning,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (reminderActive) {
                Text(
                    text = "Recordatorio activo en casilla $slot (silenciar no confirma toma ni descuenta stock).",
                    style = MaterialTheme.typography.bodySmall,
                    color = DispensaludColors.Warning,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (otherAudibleSlots.isNotEmpty()) {
                    Text(
                        text = "El buzzer también suena por Casilla ${otherAudibleSlots.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.Warning,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (control?.supports("SILENCE_REMINDER") != true) {
                    Text(
                        text = "Silenciar aviso: Requiere actualización del equipo",
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.Warning,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedButton(
                    onClick = { onSilenceReminder(slot) },
                    enabled = canSilence,
                    modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VolumeOff,
                        contentDescription = null,
                        tint = if (canSilence) DispensaludColors.Warning else DispensaludColors.TextSecondary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Apagar luz y silenciar aviso (módulo $slot)",
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Large physical-style tactile push button on the dispenser controller
            Button(
                onClick = { onSetLed(slot, targetTurnOn) },
                enabled = canControl,
                modifier = Modifier.fillMaxWidth().heightIn(min = buttonHeight),
                shape = RoundedCornerShape(14.dp),
                border = if (reportedLed == true && canControl) BorderStroke(1.5.dp, moduleColor) else null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (reportedLed == true) DispensaludColors.Card else moduleVisual.container,
                    contentColor = if (reportedLed == true) DispensaludColors.TextPrimary else moduleVisual.onContainer,
                    disabledContainerColor = DispensaludColors.CardElevated,
                    disabledContentColor = DispensaludColors.TextSecondary,
                ),
            ) {
                Icon(
                    imageVector = Icons.Outlined.PowerSettingsNew,
                    contentDescription = null,
                    tint = when {
                        !canControl -> DispensaludColors.TextSecondary
                        reportedLed == true -> moduleColor
                        else -> moduleVisual.onContainer
                    },
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (reportedLed == true) "Botón casilla $slot: Apagar LED" else "Botón casilla $slot: Encender LED",
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun Pillbox3DCylinderCanvas(
    reportedLeds: List<Boolean>,
    pendingDesired: List<Boolean>,
    activeReminders: List<Boolean>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val bodyWidth = minOf(w * 0.82f, 340.dp.toPx())
        val left = cx - bodyWidth / 2f
        val right = cx + bodyWidth / 2f
        val topRimY = h * 0.24f
        val domeRx = bodyWidth / 2f
        val domeRy = h * 0.20f
        val bottomY = h * 0.88f
        val baseRy = h * 0.08f

        // 1. Dark base shadow & base ring
        drawOval(
            color = Color(0xFF05080D),
            topLeft = Offset(left - 6f, bottomY - baseRy),
            size = Size(bodyWidth + 12f, baseRy * 2.2f),
        )

        // 2. 3D Cylindrical white/pearl body with horizontal lighting gradient
        val bodyPath = Path().apply {
            moveTo(left, topRimY)
            lineTo(left + bodyWidth * 0.03f, bottomY)
            quadraticTo(cx, bottomY + baseRy * 1.3f, right - bodyWidth * 0.03f, bottomY)
            lineTo(right, topRimY)
            close()
        }
        drawPath(
            path = bodyPath,
            brush = Brush.horizontalGradient(
                0.0f to Color(0xFFBCC8D6),
                0.22f to Color(0xFFEEF3F8),
                0.55f to Color(0xFFFFFFFF),
                0.85f to Color(0xFFD5E0EC),
                1.0f to Color(0xFF9AAABF),
                startX = left,
                endX = right,
            ),
        )

        // 3. Curved Front Dark OLED Display Screen on Cylinder Body
        val screenW = bodyWidth * 0.68f
        val screenH = h * 0.20f
        val screenLeft = cx - screenW / 2f
        val screenTop = topRimY + domeRy + h * 0.04f
        drawRoundRect(
            color = Color(0xFF0A101A),
            topLeft = Offset(screenLeft, screenTop),
            size = Size(screenW, screenH),
            cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
        )
        drawRoundRect(
            color = Color(0xFF29B6F6).copy(alpha = 0.55f),
            topLeft = Offset(screenLeft, screenTop),
            size = Size(screenW, screenH),
            cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
            style = Stroke(width = 1.5.dp.toPx()),
        )

        // 4. Four Front Pill Windows & Four Circular Physical Buttons with Module Color Rings
        val buttonsY = screenTop + screenH + h * 0.14f
        val windowY = screenTop + screenH + h * 0.03f
        val slotSpacing = screenW / 4f
        for (i in 0 until 4) {
            val slotVisual = DispenserModulePalette.slots[i]
            val slotCx = screenLeft + slotSpacing * (i + 0.5f)
            val winW = slotSpacing * 0.66f
            val winH = h * 0.065f
            drawRoundRect(
                color = Color(0xFF1C2636),
                topLeft = Offset(slotCx - winW / 2f, windowY),
                size = Size(winW, winH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
            drawRoundRect(
                color = slotVisual.accent.copy(alpha = if (reportedLeds.getOrElse(i) { false }) 0.95f else 0.55f),
                topLeft = Offset(slotCx - winW / 2f, windowY),
                size = Size(winW, winH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                style = Stroke(width = 1.5.dp.toPx()),
            )
            // Physical button outer dark bezel
            val btnRadius = minOf(slotSpacing * 0.25f, 11.dp.toPx())
            drawCircle(
                color = Color(0xFF151C26),
                radius = btnRadius,
                center = Offset(slotCx, buttonsY),
            )
            // Coherent module color LED ring around physical button (1=Azul, 2=Verde, 3=Rojo, 4=Amarillo)
            val ringColor = if (reportedLeds.getOrElse(i) { false }) slotVisual.accent else slotVisual.accent.copy(alpha = 0.65f)
            drawCircle(
                color = ringColor,
                radius = btnRadius * 0.78f,
                center = Offset(slotCx, buttonsY),
                style = Stroke(width = 2.dp.toPx()),
            )
        }

        // 5. Top 3D Circular Transparent Dome & 4-Quadrant Blue Dividers
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF1B4F82), Color(0xFF102A45), Color(0xFF243B55)),
                center = Offset(cx, topRimY),
                radius = domeRx,
            ),
            topLeft = Offset(left, topRimY - domeRy),
            size = Size(bodyWidth, domeRy * 2f),
        )

        // Blue cross dividers (+ / X) separating the 4 physical compartments
        val dividerColor = Color(0xFF1E88E5)
        drawLine(
            color = dividerColor,
            start = Offset(left + domeRx * 0.12f, topRimY),
            end = Offset(right - domeRx * 0.12f, topRimY),
            strokeWidth = 6.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = dividerColor,
            start = Offset(cx, topRimY - domeRy * 0.86f),
            end = Offset(cx, topRimY + domeRy * 0.86f),
            strokeWidth = 6.dp.toPx(),
            cap = StrokeCap.Round,
        )

        // Center blue hub cylinder
        drawOval(
            color = Color(0xFF2196F3),
            topLeft = Offset(cx - domeRx * 0.22f, topRimY - domeRy * 0.26f),
            size = Size(domeRx * 0.44f, domeRy * 0.52f),
        )

        // 6. Four Quadrant LEDs (Casilla 1: Top-Left, Casilla 2: Top-Right, Casilla 3: Bottom-Left, Casilla 4: Bottom-Right)
        val ledPositions = listOf(
            Offset(cx - domeRx * 0.42f, topRimY - domeRy * 0.42f), // Casilla 1
            Offset(cx + domeRx * 0.42f, topRimY - domeRy * 0.42f), // Casilla 2
            Offset(cx - domeRx * 0.42f, topRimY + domeRy * 0.42f), // Casilla 3
            Offset(cx + domeRx * 0.42f, topRimY + domeRy * 0.42f), // Casilla 4
        )
        ledPositions.forEachIndexed { idx, pos ->
            val color = DispenserModulePalette.slots[idx].accent
            val isLit = reportedLeds.getOrElse(idx) { false }
            val isPending = pendingDesired.getOrElse(idx) { false }
            val isReminder = activeReminders.getOrElse(idx) { false }
            val baseRadius = 7.dp.toPx()

            if (isLit) {
                // Multi-layer radial glow when reported ON by device
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0.25f), Color.Transparent),
                        center = pos,
                        radius = baseRadius * 3.0f,
                    ),
                    radius = baseRadius * 3.0f,
                    center = pos,
                )
                drawCircle(color = Color.White, radius = baseRadius * 0.75f, center = pos)
                drawCircle(color = color, radius = baseRadius, center = pos, style = Stroke(width = 2.5.dp.toPx()))
            } else {
                // Unlit LED lens with coherent module color ring
                drawCircle(color = color.copy(alpha = 0.35f), radius = baseRadius * 0.8f, center = pos)
                drawCircle(color = color.copy(alpha = 0.80f), radius = baseRadius * 0.8f, center = pos, style = Stroke(width = 1.5.dp.toPx()))
            }

            if (isPending || isReminder) {
                // Halo ring indicating pending command or active reminder
                drawCircle(
                    color = if (isReminder) DispensaludColors.Warning else DispensaludColors.Primary,
                    radius = baseRadius * 1.7f,
                    center = pos,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        // Transparent acrylic dome outer rim highlight
        drawOval(
            color = Color(0xFFDCE7F3),
            topLeft = Offset(left, topRimY - domeRy),
            size = Size(bodyWidth, domeRy * 2f),
            style = Stroke(width = 4.dp.toPx()),
        )
    }
}
