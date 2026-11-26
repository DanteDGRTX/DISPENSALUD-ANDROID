package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.viewmodel.DeviceViewModel
import com.dante.dispensalud.ui.util.Formats
import org.json.JSONArray
import org.json.JSONObject

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

@Composable
fun DeviceScreen(model: DeviceViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    DisposableEffect(model) { onDispose { model.clearCredential() } }
    var name by rememberSaveable { mutableStateOf("") }
    var invitation by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Text("Mi pastillero",style=MaterialTheme.typography.headlineMedium)
        Text("Cuatro casillas con sensores y recordatorios. Retiro manual, sin motor.")
        Text("La batería alimenta el equipo; su porcentaje no se mide. Un acceso no confirma una toma.")
        if(state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(state.message.isNotEmpty()) Text(state.message,color=MaterialTheme.colorScheme.primary)
        if(state.credential.isNotEmpty()) {
            Text("Configuración privada del ESP32. Conserva esta clave fuera de capturas públicas.")
            Text(state.credential)
        }
        OutlinedButton(onClick=model::refresh,enabled=!state.busy) { Text("Actualizar") }
        OutlinedTextField(name,{name=it},label={Text("Nombre de nuevo equipo")},modifier=Modifier.fillMaxWidth())
        Button(onClick={model.create(name)},enabled=!state.busy&&name.isNotBlank()) { Text("Vincular equipo") }
        OutlinedTextField(invitation,{invitation=it},label={Text("Invitación familiar")},modifier=Modifier.fillMaxWidth())
        OutlinedButton(onClick={model.accept(invitation)},enabled=!state.busy&&invitation.isNotBlank()) { Text("Unirme a la familia") }
        if (!state.busy && state.devices.length() == 0) Text("Aún no hay equipos vinculados. Crea uno o acepta una invitación.")
        state.devices.objects().forEach { d ->
            OutlinedButton(onClick={model.select(d.getString("id"))},enabled=!state.busy,modifier=Modifier.fillMaxWidth()) {
                Text(d.getString("name") + if(d.getJSONArray("lowStock").length()>0) " · Reponer contenido" else "")
            }
        }
        state.detail?.let { d ->
            val edit=d.getString("role")!="viewer"
            Text(d.getString("name"),style=MaterialTheme.typography.titleLarge)
            Text("Permiso: "+when(d.getString("role")){"owner"->"Propietario";"caregiver"->"Cuidador";else->"Usuario de consulta"})
            Text(if(d.isNull("lastSeen")) "Aún no conectado" else "Última conexión (Perú): "+Formats.dateTime(java.time.Instant.ofEpochMilli(d.getLong("lastSeen"))))
            if(d.getJSONArray("lowStock").length()>0) Text("Quedan pocas unidades. Revisa y repón las casillas "+d.getJSONArray("lowStock"))
            val slots=remember(d.toString()) { d.getJSONArray("slots").objects().map { JSONObject(it.toString()) } }
            val treatments=d.getJSONArray("treatments").objects()
            slots.forEach { slot ->
                key(d.getString("id"),d.getLong("revision"),slot.getInt("slot")) {
                    SlotEditor(slot,treatments,d.getJSONArray("patients").objects(),edit&&!state.busy,d.getString("role")=="owner")
                }
            }
            if(edit) Button(onClick={model.saveSlots(JSONArray(slots))},enabled=!state.busy) { Text("Guardar casillas y reposición") }
            if(edit) slots.filter { !it.isNull("treatmentId") }.forEach { slot ->
                treatments.find { it.getString("id")==slot.getString("treatmentId") }?.let { t ->
                    key(t.toString()) { ScheduleEditor(t,!state.busy,model::saveSchedule) }
                }
            }
            if(d.getString("role")=="owner") {
                Text("Familia",style=MaterialTheme.typography.titleLarge)
                OutlinedButton(onClick={model.invite("caregiver")},enabled=!state.busy) { Text("Invitar cuidador") }
                OutlinedButton(onClick={model.invite("viewer")},enabled=!state.busy) { Text("Invitar usuario de consulta") }
                OutlinedButton(onClick=model::rotate,enabled=!state.busy) { Text("Renovar clave del equipo") }
                val members=d.getJSONObject("members")
                members.keys().asSequence().filter { it!=d.getString("ownerUid") }.forEach { uid ->
                    Text(uid+" · "+members.getString(uid))
                    TextButton(onClick={model.removeMember(uid)},enabled=!state.busy) { Text("Retirar acceso") }
                }
            }
            Text("Actividad reciente del equipo",style=MaterialTheme.typography.titleLarge)
            Text("Acceso detectado no equivale a una toma confirmada.")
            d.getJSONArray("events").objects().forEach { event ->
                val observed=event.optLong("observedAt",0)
                Text(if(observed>0) "Observado (Perú): "+Formats.dateTime(java.time.Instant.ofEpochMilli(observed)) else "Hora de observación desconocida")
                val received=event.optLong("receivedAt",0)
                if(received>0)Text("Recibido (Perú): "+Formats.dateTime(java.time.Instant.ofEpochMilli(received)))
                Text("Casilla "+event.getInt("slot")+" · "+when(event.getString("kind")) {
                    "ACCESS"->if(event.optBoolean("late")) "Acceso tardío detectado" else "Acceso detectado";"ALERT"->"Recordatorio";"SILENCED"->"Sonido silenciado";else->"Sin acceso dentro del plazo"
                }+if(event.optBoolean("stockApplied")) " · Stock estimado actualizado" else "")
                if(event.optBoolean("stockReviewRequired")) Text("Revisa el saldo: este acceso no se descontó porque su hora o reposición requiere comprobación.")
            }
        }
    }
}

@Composable
private fun SlotEditor(slot: JSONObject,treatments: List<JSONObject>,patients: List<JSONObject>,enabled: Boolean,canAssign: Boolean) {
    var stock by rememberSaveable { mutableStateOf(slot.getInt("stock").toString()) }
    var units by rememberSaveable { mutableStateOf(slot.getInt("units").toString()) }
    var threshold by rememberSaveable { mutableStateOf(slot.getInt("threshold").toString()) }
    var automatic by rememberSaveable { mutableStateOf(slot.getBoolean("decrementOnAccess")) }
    var recount by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(slot.optString("treatmentId","")) }
    SideEffect {
        slot.put("stock",stock.toIntOrNull() ?: -1).put("units",units.toIntOrNull() ?: -1)
            .put("threshold",threshold.toIntOrNull() ?: -1).put("decrementOnAccess",automatic)
            .put("recount",recount).put("treatmentId",selected.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
    }
    var expanded by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("Casilla "+slot.getInt("slot"),style=MaterialTheme.typography.titleMedium)
            Box {
                OutlinedButton(onClick={expanded=true},enabled=enabled&&canAssign) { Text(treatments.find { it.getString("id")==selected }?.let{t->t.getString("medicamento")+" · "+(patients.find { it.getString("id")==t.getString("patientId") }?.getString("name")?:"Persona asignada") }?:"Sin asignar") }
                DropdownMenu(expanded,{expanded=false}) {
                    DropdownMenuItem(text={Text("Sin asignar")},onClick={selected="";slot.put("treatmentId",JSONObject.NULL);expanded=false})
                    treatments.filter { it.getInt("compartimento")==slot.getInt("slot") }.forEach { t ->
                        DropdownMenuItem(text={Text(t.getString("medicamento")+" · "+(patients.find{it.getString("id")==t.getString("patientId")}?.getString("name")?:"Persona asignada"))},onClick={selected=t.getString("id");slot.put("treatmentId",selected);expanded=false})
                    }
                }
            }
            OutlinedTextField(stock,{stock=it;slot.put("stock",it.toIntOrNull()?:-1)},label={Text("Unidades restantes estimadas")},enabled=enabled,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            OutlinedTextField(units,{units=it;slot.put("units",it.toIntOrNull()?:-1)},label={Text("Unidades por acceso")},enabled=enabled,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            OutlinedTextField(threshold,{threshold=it;slot.put("threshold",it.toIntOrNull()?:-1)},label={Text("Avisar cuando queden")},enabled=enabled,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            Row { Checkbox(automatic,{automatic=it;slot.put("decrementOnAccess",it)},enabled=enabled);Text("Descontar stock estimado por acceso") }
            Row { Checkbox(recount,{recount=it;slot.put("recount",it)},enabled=enabled);Text("He contado o repuesto esta casilla") }
            Text("El sensor no cuenta pastillas. Corrige la cantidad al reponer.")
        }
    }
}

@Composable
private fun ScheduleEditor(t: JSONObject,enabled: Boolean,save: (JSONObject,String,Boolean)->Unit) {
    var hours by rememberSaveable { mutableStateOf((0 until t.getJSONArray("horarios").length()).joinToString(", ") { t.getJSONArray("horarios").getString(it) }) }
    var active by rememberSaveable { mutableStateOf(t.getBoolean("activo")) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("Horario: "+t.getString("medicamento"))
            OutlinedTextField(hours,{hours=it},label={Text("Hora de Perú: 08:00, 20:00")},enabled=enabled)
            Row { Checkbox(active,{active=it},enabled=enabled);Text("Tratamiento activo") }
            Button(onClick={save(t,hours,active)},enabled=enabled) { Text("Guardar horarios") }
        }
    }
}
