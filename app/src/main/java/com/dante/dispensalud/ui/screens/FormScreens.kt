package com.dante.dispensalud.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.domain.model.Treatment
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.util.*
import com.dante.dispensalud.viewmodel.*

@Composable
private fun FormField(value: String, onChange: (String) -> Unit, label: String, enabled: Boolean,
    keyboard: KeyboardType = KeyboardType.Text, hint: String? = null, multiline: Boolean = false) {
    val focus = LocalFocusManager.current
    OutlinedTextField(value, onChange, label = { Text(label) }, enabled = enabled,
        modifier = Modifier.fillMaxWidth(), singleLine = !multiline, minLines = if (multiline) 3 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (multiline) ImeAction.Default else ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
        supportingText = hint?.let { { Text(it) } })
}

@Composable
private fun FormError(message: String?) {
    if (message != null) Text(message, color = DispensaludColors.Error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
}

@Composable
fun PatientFormScreen(vm: PatientsViewModel, onSaved: () -> Unit) {
    val operation by vm.operationState.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var age by rememberSaveable { mutableStateOf("") }
    var contact by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val busy = operation.isRunning || submitted
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            photo = uri.toString()
        } catch (_: SecurityException) { error = "No se pudo conservar acceso a la foto. Elige otra imagen local." }
    }
    OperationEffect(vm.operationState, submitted, onSuccess = { submitted = false; onSaved() }, onError = {
        submitted = false
        if (vm.operationState.value == UiState.Empty) error = it.message
    })
    BackHandler(busy) { /* Esperar a que termine la escritura local. */ }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreenHeading("Agregar paciente", "Los campos con * son obligatorios.")
        PatientAvatar(name, photo, size = 72.dp)
        SecondaryButton("Elegir foto local", { picker.launch(arrayOf("image/*")) }, enabled = !busy, icon = Icons.Outlined.AddPhotoAlternate)
        if (photo != null) TextButton(onClick = { photo = null }, enabled = !busy) { Text("Quitar foto") }
        FormField(name, { name = it; error = null }, "Nombre completo *", !busy)
        FormField(age, { age = it; error = null }, "Edad *", !busy, KeyboardType.Number, "Entre 0 y 130 años")
        FormField(contact, { contact = it; error = null }, "Contacto de emergencia *", !busy, hint = "Nombre y teléfono de contacto")
        FormField(notes, { notes = it; error = null }, "Notas (opcional)", !busy, multiline = true)
        FormError(error)
        if (operation is UiState.Error) OperationErrorText((operation as UiState.Error).error)
        PrimaryButton("Guardar paciente", {
            error = null
            try {
                val patient = validatePatientForm(name, age, contact, photo, notes)
                focus.clearFocus()
                vm.addPatient(patient.nombre, patient.edad, patient.contactoEmergencia, patient.foto, patient.notas)
                submitted = true
            } catch (invalid: IllegalArgumentException) { error = invalid.message }
        }, Modifier.fillMaxWidth(), Icons.Outlined.Save, loading = busy)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun TreatmentEditorScreen(patientId: String, treatmentId: String?, vm: TreatmentViewModel, onSaved: () -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(patientId) { vm.selectPatient(patientId) }
    if (treatmentId == null) TreatmentForm(patientId, null, vm, onSaved)
    else when (val current = state) {
        UiState.Loading -> LoadingState()
        UiState.Empty -> EmptyState("Tratamiento no disponible", "Vuelve al paciente y consulta sus tratamientos.")
        is UiState.Error -> ErrorState(current.error, vm::retry)
        is UiState.Success -> {
            val original = current.data.find { it.id == treatmentId && it.patientId == patientId }
            if (original == null) EmptyState("Tratamiento no disponible", "Vuelve al paciente y consulta sus tratamientos.")
            else key(original.id) { TreatmentForm(patientId, original, vm, onSaved) }
        }
    }
}

@Composable
private fun TreatmentForm(patientId: String, original: Treatment?, vm: TreatmentViewModel, onSaved: () -> Unit) {
    val operation by vm.operationState.collectAsStateWithLifecycle()
    var medicine by rememberSaveable { mutableStateOf(original?.medicamento.orEmpty()) }
    var dose by rememberSaveable { mutableStateOf(original?.dosis.orEmpty()) }
    var times by rememberSaveable { mutableStateOf(original?.horarios?.joinToString { Formats.time(it) }.orEmpty()) }
    var compartment by rememberSaveable { mutableStateOf(original?.compartimento?.toString().orEmpty()) }
    var start by rememberSaveable { mutableStateOf((original?.fechaInicio ?: Formats.today()).toString()) }
    var end by rememberSaveable { mutableStateOf(original?.fechaFin?.toString().orEmpty()) }
    var active by rememberSaveable { mutableStateOf(original?.activo ?: true) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val busy = operation.isRunning || submitted
    val focus = LocalFocusManager.current
    OperationEffect(vm.operationState, submitted, onSuccess = { submitted = false; onSaved() }, onError = {
        submitted = false
        if (vm.operationState.value == UiState.Empty) error = it.message
    })
    BackHandler(busy) { }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreenHeading(if (original == null) "Agregar tratamiento" else "Editar tratamiento", "Registro manual · campos con * obligatorios")
        FormField(medicine, { medicine = it; error = null }, "Medicamento *", !busy)
        FormField(dose, { dose = it; error = null }, "Dosis indicada *", !busy, hint = "Transcribe la indicación de la receta")
        FormField(times, { times = it; error = null }, "Horarios *", !busy, hint = "Formato de 24 horas: 08:00, 20:00. Sin repetir.")
        FormField(compartment, { compartment = it; error = null }, "Compartimento *", !busy, KeyboardType.Number, "Número del 1 al 28")
        FormField(start, { start = it; error = null }, "Fecha de inicio *", !busy, hint = "AAAA-MM-DD, por ejemplo ${Formats.today()}")
        FormField(end, { end = it; error = null }, "Fecha final (opcional)", !busy, hint = "AAAA-MM-DD. Deja vacío si no hay fecha final.")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Tratamiento activo", modifier = Modifier.weight(1f).padding(top = 12.dp))
            Switch(active, { active = it }, enabled = !busy)
        }
        InfoBanner("Este registro conserva el historial existente. La generación automática de dosis y la conexión al dispensador están pendientes.", Icons.Outlined.Info)
        FormError(error)
        if (operation is UiState.Error) OperationErrorText((operation as UiState.Error).error)
        PrimaryButton("Guardar tratamiento", {
            error = null
            try {
                val treatment = validateTreatmentForm(patientId, original, medicine, dose, times, compartment, start, end, active)
                focus.clearFocus()
                if (original == null) vm.createTreatment(patientId, treatment.medicamento, treatment.dosis, treatment.horarios,
                    treatment.compartimento, treatment.fechaInicio, treatment.fechaFin, treatment.activo)
                else vm.updateTreatment(treatment)
                submitted = true
            } catch (invalid: IllegalArgumentException) { error = invalid.message }
        }, Modifier.fillMaxWidth(), Icons.Outlined.Save, loading = busy)
        Spacer(Modifier.height(16.dp))
    }
}
