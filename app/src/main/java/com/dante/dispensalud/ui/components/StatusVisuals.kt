package com.dante.dispensalud.ui.components

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HighlightOff
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.dante.dispensalud.R
import com.dante.dispensalud.domain.model.AlertType
import com.dante.dispensalud.domain.model.DoseEvent
import com.dante.dispensalud.domain.model.DoseStatus
import com.dante.dispensalud.ui.theme.DispensaludColors
import java.time.Instant

data class StatusVisual(@StringRes val label: Int, val color: Color, val icon: ImageVector)

/** Estado visible de una dosis. PENDING se muestra como Programada o, si ya venció, sin registro. */
fun DoseEvent.visual(now: Instant): StatusVisual = when (estado) {
    DoseStatus.TAKEN -> StatusVisual(R.string.dose_taken, DispensaludColors.Success, Icons.Outlined.CheckCircle)
    DoseStatus.LATE -> StatusVisual(R.string.dose_late, DispensaludColors.Warning, Icons.Outlined.Schedule)
    DoseStatus.MISSED -> StatusVisual(R.string.dose_missed, DispensaludColors.Error, Icons.Outlined.HighlightOff)
    DoseStatus.PENDING -> if (fechaHoraProgramada.isAfter(now)) {
        StatusVisual(R.string.dose_scheduled, DispensaludColors.Primary, Icons.Outlined.Alarm)
    } else {
        StatusVisual(R.string.dose_pending_overdue, DispensaludColors.TextSecondary, Icons.Outlined.HourglassEmpty)
    }
}

fun DoseStatus.filterVisual(): StatusVisual = when (this) {
    DoseStatus.TAKEN -> StatusVisual(R.string.dose_taken, DispensaludColors.Success, Icons.Outlined.CheckCircle)
    DoseStatus.LATE -> StatusVisual(R.string.dose_late, DispensaludColors.Warning, Icons.Outlined.Schedule)
    DoseStatus.PENDING -> StatusVisual(R.string.dose_scheduled, DispensaludColors.Primary, Icons.Outlined.Alarm)
    DoseStatus.MISSED -> StatusVisual(R.string.dose_missed, DispensaludColors.Error, Icons.Outlined.HighlightOff)
}

data class AlertVisual(
    @StringRes val title: Int,
    @StringRes val severity: Int,
    @StringRes val filterLabel: Int,
    val color: Color,
    val icon: ImageVector,
)

fun AlertType.visual(): AlertVisual = when (this) {
    AlertType.DOSIS_OMITIDA -> AlertVisual(
        R.string.alert_type_missed, R.string.alert_severity_critical, R.string.alert_filter_missed,
        DispensaludColors.Error, Icons.Outlined.Medication,
    )
    AlertType.STOCK_BAJO -> AlertVisual(
        R.string.alert_type_stock, R.string.alert_severity_warning, R.string.alert_filter_stock,
        DispensaludColors.Warning, Icons.Outlined.Inventory2,
    )
    AlertType.BATERIA_BAJA -> AlertVisual(
        R.string.alert_type_battery, R.string.alert_severity_device, R.string.alert_filter_battery,
        DispensaludColors.Warning, Icons.Outlined.BatteryAlert,
    )
    AlertType.DESCONECTADO -> AlertVisual(
        R.string.alert_type_disconnected, R.string.alert_severity_device, R.string.alert_filter_disconnected,
        DispensaludColors.Primary, Icons.Outlined.WifiOff,
    )
}
