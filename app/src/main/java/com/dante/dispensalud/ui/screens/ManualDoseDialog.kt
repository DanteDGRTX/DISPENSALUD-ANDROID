package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.domain.model.*
import com.dante.dispensalud.ui.components.*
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
    LaunchedEffect(operation,submitted) { if(submitted && operation is UiState.Success) onClose() }
    AlertDialog(onDismissRequest={if(!busy) onClose()},title={Text(if(omitted) "Confirmar omisión" else "Confirmar toma manual")},
        text={Column(Modifier.imePadding().heightIn(max=390.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("Programada: ${Formats.dateTime(dose.fechaHoraProgramada)}")
            Text(if(omitted) "Confirma que esta dosis fue omitida. No se deduce una omisión por el paso del tiempo."
                else "Confirma la ingestión que registras y su hora real. Este registro no acredita dispensación ni retiro del equipo.")
            if(!omitted) {
                OutlinedTextField(date,{date=it;error=null},label={Text("Fecha real (AAAA-MM-DD)")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
                OutlinedTextField(time,{time=it;error=null},label={Text("Hora real (HH:mm, Lima)")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
                Text("Se clasifica como tardía si la hora real supera el horario programado; en caso contrario, tomada.",style=MaterialTheme.typography.bodySmall)
            }
            Text("Procedencia: Registro manual",style=MaterialTheme.typography.labelMedium)
            error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
            if(submitted && operation is UiState.Error) OperationErrorText((operation as UiState.Error).error)
        }},
        confirmButton={PrimaryButton(if(omitted) "Confirmar omisión" else "Confirmar toma",{
            if(!busy) try {
                if(omitted) vm.recordOmitted(dose.id)
                else {
                    require(time.matches(Regex("([01][0-9]|2[0-3]):[0-5][0-9]"))) { "Introduce una hora válida HH:mm" }
                    val actual=LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(Formats.zone).toInstant()
                    require(!actual.isAfter(Instant.now())) { "La toma no puede estar en el futuro" }
                    vm.recordTaken(dose.id,actual)
                }
                submitted=true
            } catch(_:java.time.format.DateTimeParseException) { error="Introduce una fecha válida AAAA-MM-DD" }
            catch(e:IllegalArgumentException) { error=e.message }
        },loading=busy)},dismissButton={TextButton(onClick=onClose,enabled=!busy) {Text("Cancelar")}})
}
