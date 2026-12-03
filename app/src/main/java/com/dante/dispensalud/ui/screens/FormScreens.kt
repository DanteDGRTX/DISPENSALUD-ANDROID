package com.dante.dispensalud.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dante.dispensalud.domain.model.Patient
import com.dante.dispensalud.domain.model.Treatment
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.ui.theme.DispenserModulePalette
import com.dante.dispensalud.ui.util.*
import com.dante.dispensalud.viewmodel.*

@Composable
private fun FormField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    keyboard: KeyboardType = KeyboardType.Text,
    hint: String? = null,
    multiline: Boolean = false,
    last: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    val softwareKeyboard = LocalSoftwareKeyboardController.current
    val imeAction = when {
        multiline -> ImeAction.Default
        last -> ImeAction.Done
        else -> ImeAction.Next
    }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        singleLine = !multiline,
        minLines = if (multiline) 3 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onNext = { focus.moveFocus(FocusDirection.Down) },
            onDone = {
                softwareKeyboard?.hide()
                focus.clearFocus()
                onDone?.invoke()
            },
        ),
        supportingText = hint?.let { { Text(it) } },
    )
}

@Composable
private fun FormError(message: String?) {
    if (message != null) Text(message, color = DispensaludColors.Error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
}

@Composable
internal fun DiscardChangesDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = DispensaludColors.Card,
                contentColor = DispensaludColors.TextPrimary,
                border = androidx.compose.foundation.BorderStroke(1.dp, DispensaludColors.Border),
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text("¿Descartar cambios?", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Tienes cambios sin guardar. Si sales ahora, se perderán los datos ingresados.",
                        color = DispensaludColors.TextSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Seguir editando", color = DispensaludColors.Primary)
                        }
                        TextButton(onClick = onConfirm) {
                            Text("Descartar", color = DispensaludColors.Error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PatientFormScreen(
    vm: PatientsViewModel,
    onSaved: () -> Unit,
    original: Patient? = null,
    onUpdate: ((Patient) -> Unit)? = null,
    initialSelectedPhotoOverride: String? = null,
) {
    val operation by vm.operationState.collectAsStateWithLifecycle()
    val initialName = original?.nombre.orEmpty()
    val initialAge = original?.edad?.toString().orEmpty()
    val initialContact = original?.contactoEmergencia.orEmpty()
    val initialNotes = original?.notas.orEmpty()
    val initialPhoto = original?.foto
    val draftPatientId = rememberSaveable(original?.id) { original?.id ?: com.dante.dispensalud.domain.model.DataConventions.newId() }
    val photoSubject = "patient:$draftPatientId"
    val (photoModel, photoState) = rememberPrivatePhotoViewModel(photoSubject)
    var name by rememberSaveable(original?.id) { mutableStateOf(initialName) }
    var age by rememberSaveable(original?.id) { mutableStateOf(initialAge) }
    var contact by rememberSaveable(original?.id) { mutableStateOf(initialContact) }
    var notes by rememberSaveable(original?.id) { mutableStateOf(initialNotes) }
    var photo by rememberSaveable(original?.id, initialSelectedPhotoOverride) {
        mutableStateOf<String?>(initialSelectedPhotoOverride ?: initialPhoto)
    }
    var photoShareMutation by rememberSaveable(original?.id) { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    var awaitingPhotoUpload by rememberSaveable(original?.id) { mutableStateOf(false) }
    var localPatientSaved by rememberSaveable(original?.id) { mutableStateOf(false) }
    var error by rememberSaveable(original?.id) { mutableStateOf<String?>(null) }
    var submitted by rememberSaveable(original?.id) { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable(original?.id) { mutableStateOf(false) }
    val photoUploadBusy = awaitingPhotoUpload && photoState.busy
    val photoUploadFailed = awaitingPhotoUpload && photoState.failedMutation == photoShareMutation
    val photoUploadConfirmed = awaitingPhotoUpload && photoState.confirmedMutation == photoShareMutation && photoState.metadata.state == "ready"
    val busy = operation.isRunning || submitted || photoUploadBusy
    val dirty = !localPatientSaved && (name != initialName || age != initialAge || contact != initialContact ||
        notes != initialNotes || photo != initialPhoto)
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            photo = uri.toString()
            photoShareMutation = java.util.UUID.randomUUID().toString()
            awaitingPhotoUpload = false
        } catch (_: SecurityException) { error = "No se pudo conservar acceso a la foto. Elige otra imagen local." }
    }
    LaunchedEffect(photoUploadConfirmed) {
        if (photoUploadConfirmed) {
            awaitingPhotoUpload = false
            onSaved()
        }
    }
    OperationEffect(
        state = vm.operationState,
        submitted = submitted,
        onSuccess = {
            submitted = false
            localPatientSaved = true
            val selectedPhoto = photo
            val shouldUploadToWeb = !selectedPhoto.isNullOrBlank() &&
                selectedPhoto != initialPhoto &&
                photoModel != null &&
                photoState.uid != null
            if (shouldUploadToWeb) {
                awaitingPhotoUpload = true
                photoModel.upload(selectedPhoto!!, photoShareMutation)
            } else {
                onSaved()
            }
        },
        onError = {
            submitted = false
            if (vm.operationState.value == UiState.Empty) error = it.message
        },
    )
    if (confirmDiscard) {
        DiscardChangesDialog(
            onConfirm = { confirmDiscard = false; onSaved() },
            onDismiss = { confirmDiscard = false },
        )
    }
    BackHandler(busy || dirty) {
        if (!busy) confirmDiscard = true
    }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreenHeading(if (original == null) "Agregar paciente" else "Editar paciente", "Los campos con * son obligatorios.")
        PatientAvatar(name, photo, size = 72.dp, subject = if (photo == initialPhoto && original != null) photoSubject else null)
        SecondaryButton("Elegir foto local", { picker.launch(arrayOf("image/*")) }, enabled = !busy, icon = Icons.Outlined.AddPhotoAlternate)
        if (photo != null) {
            Text(
                if (photoState.uid != null) {
                    "La foto elegida se guardará en este teléfono y se compartirá de forma privada con la web tras guardar el paciente."
                } else {
                    "La foto elegida se guardará localmente en este teléfono."
                },
                style = MaterialTheme.typography.bodySmall,
                color = DispensaludColors.TextSecondary,
            )
            TextButton(onClick = { photo = null; awaitingPhotoUpload = false }, enabled = !busy) { Text("Quitar referencia local") }
        }
        if (original != null) {
            PrivatePhotoControls(photoSubject, name, localPhoto = photo, allowPick = false)
        } else {
            Text(
                "Al pulsar Guardar paciente se registrará su identificador y, si elegiste una foto con sesión verificada, se subirá de forma privada a la web.",
                style = MaterialTheme.typography.bodySmall,
                color = DispensaludColors.TextSecondary,
            )
        }
        if (photoUploadBusy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Paciente guardado. Compartiendo foto privada con la web…", color = DispensaludColors.Primary)
        }
        if (photoUploadFailed) {
            DsCard(borderColor = DispensaludColors.Error) {
                Text(
                    "El paciente y su foto local se guardaron en este teléfono, pero no se pudo compartir la foto con la web: ${photoState.message}",
                    color = DispensaludColors.Error,
                )
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    text = "Reintentar compartir foto con la web",
                    onClick = {
                        val targetUri = photo ?: return@PrimaryButton
                        photoModel?.upload(targetUri, photoShareMutation)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.Refresh,
                    enabled = !photoState.busy,
                )
                TextButton(
                    onClick = { awaitingPhotoUpload = false; onSaved() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !photoState.busy,
                ) {
                    Text("Continuar solo con foto local")
                }
            }
        }
        FormField(name, { name = it; error = null }, "Nombre completo *", !busy && !localPatientSaved)
        FormField(age, { age = it; error = null }, "Edad *", !busy && !localPatientSaved, KeyboardType.Number, "Entre 0 y 130 años")
        FormField(contact, { contact = it; error = null }, "Contacto de emergencia *", !busy && !localPatientSaved, hint = "Nombre y teléfono de contacto")
        FormField(notes, { notes = it; error = null }, "Notas (opcional)", !busy && !localPatientSaved, multiline = true)
        FormError(error)
        if (operation is UiState.Error) OperationErrorText((operation as UiState.Error).error)
        if (!localPatientSaved) {
            PrimaryButton("Guardar paciente", {
                if (busy) return@PrimaryButton
                error = null
                try {
                    val validated = validatePatientForm(name, age, contact, photo, notes, original)
                    val patient = if (original == null) validated.copy(id = draftPatientId) else validated
                    keyboard?.hide()
                    focus.clearFocus()
                    if (original == null) {
                        vm.createPatient(patient)
                    } else {
                        (onUpdate ?: vm::updatePatient).invoke(patient)
                    }
                    submitted = true
                } catch (invalid: IllegalArgumentException) { error = invalid.message }
            }, Modifier.fillMaxWidth(), Icons.Outlined.Save, loading = busy)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun PatientEditorScreen(patientId: String, vm: PatientsViewModel, onSaved: () -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    when(val current=state) {
        UiState.Loading -> LoadingState()
        is UiState.Error -> ErrorState(current.error,vm::retry)
        UiState.Empty -> EmptyState("Paciente no disponible","Vuelve a la lista para consultar los pacientes de esta cuenta.")
        is UiState.Success -> {
            val original=current.data.find { it.id == patientId }
            if(original==null) EmptyState("Paciente no disponible","Vuelve a la lista de pacientes.")
            else key(original.id) { PatientFormScreen(vm,onSaved,original,onUpdate=vm::updatePatient) }
        }
    }
}

@Composable
fun TreatmentEditorScreen(patientId: String, treatmentId: String?, vm: TreatmentViewModel, onSaved: () -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(patientId) { vm.selectPatient(patientId) }
    if (treatmentId == null) TreatmentForm(patientId, null, vm, onSaved)
    else when (val current = state) {
        UiState.Loading -> LoadingState()
        UiState.Empty -> EmptyState(
            title = "Tratamiento no disponible",
            message = "Vuelve al paciente y consulta sus tratamientos.",
            actionLabel = "Volver al paciente",
            onAction = onSaved,
        )
        is UiState.Error -> ErrorState(current.error, vm::retry)
        is UiState.Success -> {
            val original = current.data.find { it.id == treatmentId && it.patientId == patientId }
            if (original == null) EmptyState(
                title = "Tratamiento no disponible",
                message = "Vuelve al paciente y consulta sus tratamientos.",
                actionLabel = "Volver al paciente",
                onAction = onSaved,
            )
            else key(original.id) { TreatmentForm(patientId, original, vm, onSaved) }
        }
    }
}

@Composable
private fun TreatmentForm(patientId: String, original: Treatment?, vm: TreatmentViewModel, onSaved: () -> Unit) {
    val operation by vm.operationState.collectAsStateWithLifecycle()
    val prescription by vm.prescriptionState.collectAsStateWithLifecycle()
    val initialMedicine = original?.medicamento.orEmpty()
    val initialDose = original?.dosis.orEmpty()
    val initialTimes = original?.horarios?.joinToString { Formats.time(it) }.orEmpty()
    val initialCompartment = original?.compartimento?.toString().orEmpty()
    val initialStart = rememberSaveable(original?.id) { (original?.fechaInicio ?: Formats.today()).toString() }
    val initialEnd = original?.fechaFin?.toString().orEmpty()
    val initialActive = original?.activo ?: true
    var medicine by rememberSaveable(original?.id) { mutableStateOf(initialMedicine) }
    var dose by rememberSaveable(original?.id) { mutableStateOf(initialDose) }
    var times by rememberSaveable(original?.id) { mutableStateOf(initialTimes) }
    var compartment by rememberSaveable(original?.id) { mutableStateOf(initialCompartment) }
    var start by rememberSaveable(original?.id) { mutableStateOf(initialStart) }
    var end by rememberSaveable(original?.id) { mutableStateOf(initialEnd) }
    var active by rememberSaveable(original?.id) { mutableStateOf(initialActive) }
    var error by rememberSaveable(original?.id) { mutableStateOf<String?>(null) }
    var submitted by rememberSaveable(original?.id) { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable(original?.id) { mutableStateOf(false) }
    var lastAppliedVersion by rememberSaveable(original?.id) { mutableLongStateOf(0L) }
    val extracting = prescription is PrescriptionUiState.Loading
    val busy = operation.isRunning || submitted
    val dirty = medicine != initialMedicine || dose != initialDose || times != initialTimes ||
        compartment != initialCompartment || start != initialStart || end != initialEnd || active != initialActive
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val recipePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            error = null
            vm.extractPrescription(patientId, uri.toString())
        }
    }
    LaunchedEffect(prescription) {
        val ready = prescription as? PrescriptionUiState.Ready ?: return@LaunchedEffect
        if (ready.appliedVersion > lastAppliedVersion) {
            lastAppliedVersion = ready.appliedVersion
            ready.draft.medicamento?.let { medicine = it }
            ready.draft.dosis?.let { dose = it }
            if (ready.draft.horarios.isNotEmpty()) {
                times = ready.draft.horarios.joinToString { Formats.time(it) }
            }
            ready.draft.fechaInicio?.let { start = it.toString() }
            ready.draft.fechaFin?.let { end = it.toString() }
            error = null
        }
    }
    OperationEffect(vm.operationState, submitted, onSuccess = { submitted = false; onSaved() }, onError = {
        submitted = false
        if (vm.operationState.value == UiState.Empty) error = it.message
    })
    if (confirmDiscard) {
        DiscardChangesDialog(
            onConfirm = {
                vm.cancelPrescriptionExtraction()
                confirmDiscard = false
                onSaved()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
    BackHandler(busy || extracting || dirty) {
        if (extracting) {
            vm.cancelPrescriptionExtraction()
        } else if (!busy) {
            confirmDiscard = true
        }
    }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreenHeading(if (original == null) "Agregar tratamiento" else "Editar tratamiento", "Registro manual o borrador asistido · campos con * obligatorios")
        PrescriptionAssistantSection(
            state = prescription,
            busy = busy,
            onPickImage = { recipePicker.launch(arrayOf("image/*")) },
            onCancel = vm::cancelPrescriptionExtraction,
            onRetry = { vm.retryPrescriptionExtraction(patientId) },
            onConfirmReview = { confirmed ->
                error = null
                vm.confirmPrescriptionReview(confirmed)
            },
            onManualFallback = {
                error = null
                vm.dismissPrescriptionAssistant()
            },
        )
        FormField(medicine, { medicine = it; error = null }, "Medicamento *", !busy && !extracting)
        FormField(dose, { dose = it; error = null }, "Dosis indicada *", !busy && !extracting, hint = "Transcribe la indicación de la receta")
        FormField(times, { times = it; error = null }, "Horarios *", !busy && !extracting, hint = "Formato de 24 horas: 08:00, 20:00. Sin repetir.")
        if (original != null && original.compartimento !in 1..4) {
            InfoBanner(
                text = "Este tratamiento conservaba el compartimento histórico ${original.compartimento} (numeración antigua de 28). El pastillero físico tiene 4 casillas: indica un número del 1 al 4 para guardar.",
                icon = Icons.Outlined.WarningAmber,
                color = DispensaludColors.Warning,
                title = "Reasignación de casilla física requerida",
            )
        }
        FormField(compartment, { compartment = it; error = null }, "Casilla física *", !busy && !extracting, KeyboardType.Number, "Casilla del 1 al 4 (1 Azul, 2 Verde, 3 Rojo, 4 Amarillo)")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DispenserModulePalette.slots.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pair.forEach { moduleVisual ->
                        val isSelected = compartment.trim().toIntOrNull() == moduleVisual.slot
                        val enabled = !busy && !extracting
                        OutlinedButton(
                            onClick = { compartment = moduleVisual.slot.toString(); error = null },
                            enabled = enabled,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (enabled) moduleVisual.accent else DispensaludColors.Border,
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isSelected) moduleVisual.container else DispensaludColors.Card,
                                contentColor = if (isSelected) moduleVisual.onContainer else DispensaludColors.TextPrimary,
                                disabledContainerColor = DispensaludColors.CardElevated,
                                disabledContentColor = DispensaludColors.TextSecondary,
                            ),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) moduleVisual.onContainer else moduleVisual.accent)
                                    .border(1.dp, moduleVisual.accent, CircleShape),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "${moduleVisual.slot} · ${moduleVisual.colorName}",
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
        FormField(start, { start = it; error = null }, "Fecha de inicio *", !busy && !extracting, hint = "AAAA-MM-DD, por ejemplo ${Formats.today()}")
        FormField(end, { end = it; error = null }, "Fecha final (opcional)", !busy && !extracting, hint = "AAAA-MM-DD. Deja vacío si no hay fecha final.", last = true)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Tratamiento activo", modifier = Modifier.weight(1f).padding(top = 12.dp))
            Switch(active, { active = it }, enabled = !busy && !extracting)
        }
        InfoBanner("En una cuenta verificada se programan los próximos 7 días. Cambiar horarios conserva el historial y los registros manuales. Sin dispositivo vinculado; no se dispensa medicación.", Icons.Outlined.Info)
        FormError(error)
        if (operation is UiState.Error) OperationErrorText((operation as UiState.Error).error)
        PrimaryButton("Guardar tratamiento", {
            if (busy || extracting) return@PrimaryButton
            val readyPrescription = prescription as? PrescriptionUiState.Ready
            if (readyPrescription != null && !readyPrescription.reviewConfirmed) {
                error = "Confirma que revisaste medicamento, dosis y horarios del borrador extraído, o pulsa Continuar con registro manual."
                return@PrimaryButton
            }
            error = null
            try {
                val treatment = validateTreatmentForm(patientId, original, medicine, dose, times, compartment, start, end, active)
                keyboard?.hide()
                focus.clearFocus()
                if (original == null) vm.createTreatment(patientId, treatment.medicamento, treatment.dosis, treatment.horarios,
                    treatment.compartimento, treatment.fechaInicio, treatment.fechaFin, treatment.activo)
                else vm.updateTreatment(treatment)
                submitted = true
            } catch (invalid: IllegalArgumentException) { error = invalid.message }
        }, Modifier.fillMaxWidth(), Icons.Outlined.Save, enabled = !extracting, loading = busy)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
internal fun PrescriptionAssistantSection(
    state: PrescriptionUiState,
    busy: Boolean,
    onPickImage: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onConfirmReview: (Boolean) -> Unit,
    onManualFallback: () -> Unit,
) {
    DsCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlowIcon(Icons.Outlined.DocumentScanner, size = 44.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Asistente de receta (IA)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Extrae un borrador revisable desde una foto local. No diagnostica, prescribe, modifica ni dispensa por sí solo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = DispensaludColors.TextSecondary,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        when (state) {
            PrescriptionUiState.Idle -> {
                SecondaryButton(
                    text = "Extraer borrador de receta (IA)",
                    onClick = onPickImage,
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.DocumentScanner,
                    enabled = !busy,
                )
            }
            is PrescriptionUiState.Loading -> {
                Column(
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = DispensaludColors.Primary)
                    Text("Analizando imagen de la receta…", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Puedes cancelar en cualquier momento y continuar con el registro manual.",
                        style = MaterialTheme.typography.bodySmall,
                        color = DispensaludColors.TextSecondary,
                    )
                    SecondaryButton(
                        text = "Cancelar extracción",
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Outlined.Close,
                        enabled = !busy,
                    )
                }
            }
            is PrescriptionUiState.Cancelled -> {
                Column(
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    InfoBanner(
                        text = "Extracción cancelada. Los datos escritos en el formulario se conservan.",
                        icon = Icons.Outlined.Info,
                        color = DispensaludColors.Warning,
                        title = "Análisis cancelado",
                    )
                    SecondaryButton(
                        text = "Reintentar extracción",
                        onClick = onRetry,
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Outlined.Refresh,
                        enabled = !busy,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(onClick = onPickImage, enabled = !busy) { Text("Elegir otra receta") }
                        TextButton(onClick = onManualFallback, enabled = !busy) { Text("Continuar con registro manual") }
                    }
                }
            }
            is PrescriptionUiState.Error -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OperationErrorText(state.error)
                    SecondaryButton(
                        text = "Reintentar extracción",
                        onClick = onRetry,
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Outlined.Refresh,
                        enabled = !busy,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(onClick = onPickImage, enabled = !busy) { Text("Elegir otra receta") }
                        TextButton(onClick = onManualFallback, enabled = !busy) { Text("Continuar con registro manual") }
                    }
                }
            }
            is PrescriptionUiState.Ready -> {
                Column(
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.incomplete) {
                        val missing = state.draft.missingRequiredFields.joinToString(", ")
                        InfoBanner(
                            text = "Extracción incompleta. Completa o verifica manualmente: $missing.",
                            icon = Icons.Outlined.WarningAmber,
                            color = DispensaludColors.Warning,
                            title = "Borrador parcial de receta",
                        )
                    } else {
                        InfoBanner(
                            text = "Borrador aplicado al formulario. Verifica cada campo frente a la receta original antes de guardar.",
                            icon = Icons.AutoMirrored.Outlined.FactCheck,
                            color = DispensaludColors.Success,
                            title = "Borrador extraído con IA",
                        )
                    }
                    state.draft.advertencias.forEach { warning ->
                        Text(
                            text = "Aviso: $warning",
                            style = MaterialTheme.typography.bodySmall,
                            color = DispensaludColors.Warning,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = state.reviewConfirmed,
                            onCheckedChange = onConfirmReview,
                            enabled = !busy,
                        )
                        Text(
                            text = "Confirmo que revisé medicamento, dosis y horarios con la receta original",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(onClick = onRetry, enabled = !busy) { Text("Reintentar extracción") }
                        TextButton(onClick = onManualFallback, enabled = !busy) { Text("Continuar con registro manual") }
                    }
                }
            }
        }
    }
}
