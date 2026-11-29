package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.util.Formats
import com.dante.dispensalud.viewmodel.*
import java.time.*
import java.time.format.DateTimeFormatter

@Composable
internal fun ManualDoseDialog(dose: DoseEvent, omitted: Boolean, vm: DoseActionsViewModel, onClose: () -> Unit) {
    val operation by vm.operationState.collectAsStateWithLifecycle()
    val initial = remember { Instant.now().atZone(Formats.zone) }
    var date by remember { mutableStateOf(initial.toLocalDate().toString()) }
    var time by remember { mutableStateOf(initial.format(DateTimeFormatter.ofPattern("HH:mm"))) }
    var error by remember { mutableStateOf<String?>(null) }
    var submitted by remember { mutableStateOf(false) }
    val busy = submitted && operation == UiState.Loading
    LaunchedEffect(operation, submitted) { if (submitted && operation is UiState.Success) onClose() }
    Dialog(
        onDismissRequest = { if (!busy) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = DispensaludColors.Card,
                contentColor = DispensaludColors.TextPrimary,
                border = BorderStroke(1.dp, DispensaludColors.Border),
            ) {
                Column(
                    modifier = Modifier.imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = if (omitted) "Confirmar omisión" else "Confirmar toma manual",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (!omitted) {
                        Text("Confirmación manual: Ya tomé mi dosis", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("Programada: ${Formats.dateTime(dose.fechaHoraProgramada)}")
                    Text(
                        if (omitted) {
                            "Confirma que esta dosis fue omitida. No se deduce una omisión por el paso del tiempo."
                        } else {
                            "Confirma la ingestión que registras y su hora real. El sensor de la casilla solo detecta entradas de mano para estimar el stock y no confirma la toma ni descuenta stock nuevamente aquí."
                        },
                        color = DispensaludColors.TextSecondary,
                    )
                    if (!omitted) {
                        OutlinedTextField(
                            value = date,
                            onValueChange = { date = it; error = null },
                            label = { Text("Fecha real (AAAA-MM-DD)") },
                            singleLine = true,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = time,
                            onValueChange = { time = it; error = null },
                            label = { Text("Hora real (HH:mm, Lima)") },
                            singleLine = true,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Se clasifica como tardía si la hora real supera el horario programado; en caso contrario, tomada.",
                            style = MaterialTheme.typography.bodySmall,
                            color = DispensaludColors.TextSecondary,
                        )
                    }
                    Text("Procedencia: Registro manual", style = MaterialTheme.typography.labelMedium)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (submitted && operation is UiState.Error) OperationErrorText((operation as UiState.Error).error)
                    Spacer(Modifier.height(4.dp))
                    PrimaryButton(
                        text = if (omitted) "Confirmar omisión" else "Confirmar toma",
                        onClick = {
                            if (!busy) try {
                                if (omitted) {
                                    vm.recordOmitted(dose.id)
                                } else {
                                    require(time.matches(Regex("([01][0-9]|2[0-3]):[0-5][0-9]"))) { "Introduce una hora válida HH:mm" }
                                    val actual = LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(Formats.zone).toInstant()
                                    require(!actual.isAfter(Instant.now())) { "La toma no puede estar en el futuro" }
                                    vm.recordTaken(dose.id, actual)
                                }
                                submitted = true
                            } catch (_: java.time.format.DateTimeParseException) {
                                error = "Introduce una fecha válida AAAA-MM-DD"
                            } catch (e: IllegalArgumentException) {
                                error = e.message
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        loading = busy,
                    )
                    TextButton(
                        onClick = onClose,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Cancelar")
                    }
                }
            }
        }
    }
}
