package com.dante.dispensalud.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.ui.util.Formats
import com.dante.dispensalud.viewmodel.*

@Composable
fun CareSummaryCard(patientId: String, model: CareSummaryViewModel) {
    LaunchedEffect(patientId) { model.selectPatient(patientId) }
    val state by model.state.collectAsStateWithLifecycle()
    DsCard {
        Text("Resumen de registros con IA",style=MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text("Solo se envían cantidades del día. Se usan los registros disponibles en este teléfono; sincroniza para incluir cambios de otros dispositivos.",style=MaterialTheme.typography.bodySmall)
        when (val current = state) {
            CareSummaryState.Idle -> TextButton(onClick=model::generate) { Text("Generar resumen con IA") }
            CareSummaryState.Loading -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Generando resumen…") }
            CareSummaryState.Waiting -> Text("Los registros cambiaron. El resumen se actualizará respetando el intervalo entre consultas.")
            CareSummaryState.Insufficient -> Text("Datos insuficientes: se necesitan tratamientos activos y oportunidades cuyo horario ya llegó. No se generó un resultado de IA.")
            is CareSummaryState.Error -> {
                OperationErrorText(current.error)
                TextButton(onClick=model::generate) { Text("Reintentar resumen") }
            }
            is CareSummaryState.Ready -> {
                if (current.patientId == patientId) {
                    Text(current.value.text,modifier=Modifier.padding(vertical=8.dp))
                    Text("Generado: ${Formats.dateTime(current.value.generatedAt)} · ${current.value.provider}",style=MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text("Resumen informativo. Los registros manuales y accesos no verifican ingesta. No modifica tu tratamiento.",style=MaterialTheme.typography.bodySmall)
    }
}
