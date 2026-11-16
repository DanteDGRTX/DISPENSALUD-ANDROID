package com.dante.dispensalud.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.viewmodel.AuthOperationState
import kotlinx.coroutines.launch

/** El estado de Firebase es la única puerta a la cuenta. Ningún destino de Room vive aquí. */
@Composable
fun AuthScreen(
    session: AuthSession,
    operation: AuthOperationState,
    onSignIn: (String, String) -> Unit,
    onRegister: (String, String, String, String) -> Unit,
    onResetPassword: (String) -> Unit,
    onResendVerification: () -> Unit,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
    onClearMessage: () -> Unit,
    onDemo: () -> Unit,
    selectedProfile: PresentationProfile? = null,
    onProfileSelected: (PresentationProfile) -> Unit = {},
) {
    var showAbout by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    if (showAbout) AboutDialog { showAbout = false }
    // Volver del navegador de correo vuelve a consultar Firebase, incluido el token.
    if (session is AuthSession.PendingVerification || session is AuthSession.Verified) {
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { onRefresh() }
    }
    CompositionLocalProvider(LocalContentColor provides DispensaludColors.TextPrimary) {
        GradientBackground {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
                val compact = maxHeight < 700.dp || LocalDensity.current.fontScale > 1.2f
                val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                val heroHeight = when {
                    keyboardVisible -> 72.dp
                    maxHeight < 400.dp -> 88.dp
                    LocalDensity.current.fontScale > 1.4f -> 128.dp
                    maxHeight < 620.dp -> 156.dp
                    else -> 188.dp
                }
                Column(
                    Modifier.widthIn(max = 520.dp).fillMaxSize()
                        .verticalScroll(scroll).padding(horizontal = if (compact) 16.dp else 24.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BrandLockup(compact = compact)
                    when (session) {
                        AuthSession.Restoring -> {
                            Text("Restaurando sesión…", style = MaterialTheme.typography.titleLarge)
                            PillBoxImage(Modifier.width(148.dp).height(164.dp))
                            LoadingState(cards = 1)
                        }
                        AuthSession.SignedOut -> SignedOutForm(operation, onSignIn, onRegister, onResetPassword, onClearMessage, onDemo,
                            compact = compact, heroHeight = heroHeight, onAbout = { showAbout = true },
                            onFormChanged = { scope.launch { scroll.scrollTo(0) } }, onProfileSelected = onProfileSelected)
                        is AuthSession.PendingVerification -> {
                            GlowIcon(Icons.Outlined.MarkEmailUnread, size = 72.dp)
                            AuthHeading("Verifica tu correo")
                            DsCard {
                                Text("Enviamos la verificación a:")
                                Text(session.user.email, style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(12.dp))
                                Text("Abre el enlace del correo y vuelve a Dispensalud. Si no lo encuentras, revisa spam o solicita otro envío.")
                            }
                            AuthFeedback(operation)
                            PrimaryButton("Ya verifiqué mi correo", onRefresh, Modifier.fillMaxWidth(), loading = operation.loading)
                            SecondaryButton("Reenviar verificación", onResendVerification, Modifier.fillMaxWidth(), enabled = !operation.loading)
                            TextButton(onClick = onSignOut, enabled = !operation.loading) { Text("Cerrar sesión y usar otra cuenta") }
                        }
                        is AuthSession.Verified -> {
                            GlowIcon(Icons.Outlined.VerifiedUser, size = 72.dp)
                            AuthHeading("Tu cuenta")
                            PrivatePhotoControls("profile", session.user.name)
                            DsCard {
                                if (session.user.name.isNotBlank()) Text(session.user.name, style = MaterialTheme.typography.titleLarge)
                                Text(session.user.email, color = DispensaludColors.TextSecondary, modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(16.dp))
                                Text("Tus datos se guardan por cuenta. Consulta el estado real de Firestore en la cabecera; los cambios sin conexión se conservan hasta poder sincronizarlos.")
                                Spacer(Modifier.height(12.dp))
                                Text("Los datos de demostración permanecen separados de tu cuenta.")
                            }
                            Text("Perfil de presentación", style = MaterialTheme.typography.titleMedium)
                            ProfileSelector(selectedProfile, onProfileSelected, enabled = !operation.loading)
                            if (selectedProfile == null) Text("Elige Usuario o Cuidador.", color = DispensaludColors.TextSecondary)
                            AuthFeedback(operation)
                            PrimaryButton("Cerrar sesión", onSignOut, Modifier.fillMaxWidth(), loading = operation.loading)
                            TextButton(onClick = { showAbout = true }) { Text("Acerca de Dispensalud") }
                        }
                        is AuthSession.Unavailable -> {
                            GlowIcon(Icons.Outlined.CloudOff, size = 72.dp)
                            AuthHeading("No pudimos comprobar tu sesión")
                            Text(session.message, textAlign = TextAlign.Center)
                            AuthFeedback(operation)
                            PrimaryButton("Reintentar conexión", onRefresh, Modifier.fillMaxWidth(), loading = operation.loading)
                            SecondaryButton("Cerrar sesión", onSignOut, Modifier.fillMaxWidth(), enabled = !operation.loading)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignedOutForm(
    operation: AuthOperationState,
    onSignIn: (String, String) -> Unit,
    onRegister: (String, String, String, String) -> Unit,
    onResetPassword: (String) -> Unit,
    onClearMessage: () -> Unit,
    onDemo: () -> Unit,
    compact: Boolean,
    heroHeight: androidx.compose.ui.unit.Dp,
    onAbout: () -> Unit,
    onFormChanged: () -> Unit,
    onProfileSelected: (PresentationProfile) -> Unit,
) {
    var form by rememberSaveable { mutableStateOf("login") }
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    // Deliberadamente sin rememberSaveable: las contraseñas no van al Bundle ni al disco.
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    // Conserva el tipo String para normalizar también un Bundle de la versión anterior.
    var role by rememberSaveable { mutableStateOf("") }
    val selectedProfile = PresentationProfile.fromStored(role)
    var profileError by remember { mutableStateOf<String?>(null) }
    val profileLocation = remember { BringIntoViewRequester() }
    LaunchedEffect(profileError) { if (profileError != null) profileLocation.bringIntoView() }
    LaunchedEffect(role) {
        PresentationProfile.fromStored(role)?.let {
            if (role != it.label) role = it.label
            onProfileSelected(it)
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val changeForm: (String) -> Unit = {
        keyboard?.hide()
        focus.clearFocus()
        password = ""
        confirmation = ""
        form = it
        onClearMessage()
        onFormChanged()
    }
    // Vaciar también al enviar la app al fondo; nunca persistir credenciales escritas.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { password = ""; confirmation = "" }
    BackHandler(form != "login") { if (!operation.loading) changeForm("login") }
    val submit = {
        keyboard?.hide()
        focus.clearFocus()
        if (form != "reset" && selectedProfile == null) {
            profileError = "Selecciona Usuario o Cuidador para continuar."
        } else when (form) {
            "register" -> onRegister(name, email, password, confirmation)
            "reset" -> onResetPassword(email)
            else -> onSignIn(email, password)
        }
    }

    if (form == "login") {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(buildAnnotatedString {
                append("Tu salud,\nnuestra ")
                withStyle(SpanStyle(color = DispensaludColors.Primary)) { append("prioridad") }
            }, style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().semantics { heading() })
            PillBoxImage(Modifier.fillMaxWidth().height(heroHeight))
        }
    }
    DsCard(contentPadding = PaddingValues(if (compact) 16.dp else 20.dp)) {
        val title = when (form) { "register" -> "Crear cuenta"; "reset" -> "Recuperar contraseña"; else -> "Iniciar sesión" }
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(16.dp))
        if (form != "reset") {
            Text("Selecciona tu perfil", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            ProfileSelector(selectedProfile, { role = it.label; profileError = null },
                Modifier.bringIntoViewRequester(profileLocation), enabled = !operation.loading)
            if (profileError != null) Text(requireNotNull(profileError), color = DispensaludColors.Error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Spacer(Modifier.height(16.dp))
        }
        if (form == "register") {
            AuthField(name, { name = it }, "Nombre completo", Icons.Outlined.Person, enabled = !operation.loading)
            Spacer(Modifier.height(12.dp))
        }
        AuthField(email, { email = it }, "Correo electrónico", Icons.Outlined.MailOutline,
            keyboardType = KeyboardType.Email, enabled = !operation.loading,
            last = form == "reset", onDone = submit)
        if (form != "reset") {
            Spacer(Modifier.height(12.dp))
            AuthField(password, { password = it }, "Contraseña", Icons.Outlined.Lock, secret = true,
                enabled = !operation.loading, last = form == "login", onDone = submit)
        }
        if (form == "register") {
            Text("Mínimo 6 caracteres; se aplicará la política de contraseñas del proyecto.", style = MaterialTheme.typography.bodySmall, color = DispensaludColors.TextSecondary)
            Spacer(Modifier.height(12.dp))
            AuthField(confirmation, { confirmation = it }, "Confirmar contraseña", Icons.Outlined.Lock, secret = true,
                enabled = !operation.loading, last = true, onDone = submit)
        }
        if (form == "login") {
            TextButton(onClick = { changeForm("reset") }, enabled = !operation.loading, modifier = Modifier.align(Alignment.End)) {
                Text("¿Olvidaste tu contraseña?")
            }
        } else if (form == "reset") {
            Spacer(Modifier.height(12.dp))
            Text("Te enviaremos un enlace para elegir una nueva contraseña.", color = DispensaludColors.TextSecondary)
        }
        Spacer(Modifier.height(16.dp))
        AuthFeedback(operation)
        PrimaryButton(if (form == "login") "Ingresar" else if (form == "reset") "Enviar enlace" else "Registrarme",
            submit, Modifier.fillMaxWidth(), Icons.AutoMirrored.Outlined.ArrowForward, loading = operation.loading)
    }
    if (form == "login") {
        TextButton(onClick = { changeForm("register") }, enabled = !operation.loading) { Text("¿No tienes cuenta? Crear cuenta") }
        SecondaryButton("Modo demostración", onDemo, Modifier.fillMaxWidth(), enabled = !operation.loading)
        Text("Datos ficticios locales, separados de tu cuenta.", style = MaterialTheme.typography.bodySmall, color = DispensaludColors.TextSecondary)
        TextButton(onClick = onAbout, enabled = !operation.loading) { Text("Acerca de Dispensalud") }
    } else {
        TextButton(onClick = { changeForm("login") }, enabled = !operation.loading) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Volver a iniciar sesión")
        }
    }
}

@Composable
private fun AuthHeading(title: String) {
    Text(title, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() })
}

@Composable
private fun AuthFeedback(operation: AuthOperationState) {
    val text = operation.error ?: operation.message ?: return
    Text(text, color = if (operation.error != null) DispensaludColors.Error else DispensaludColors.TextPrimary,
        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp).semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun AuthField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    icon: ImageVector,
    secret: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    enabled: Boolean = true,
    last: Boolean = false,
    onDone: () -> Unit = {},
) {
    var visible by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(label) }, shape = RoundedCornerShape(14.dp),
        leadingIcon = { Icon(icon, contentDescription = null, tint = DispensaludColors.Primary) },
        trailingIcon = if (secret) { {
            IconButton(onClick = { visible = !visible }, enabled = enabled) {
                Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (visible) "Ocultar $label" else "Mostrar $label")
            }
        } } else null,
        visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboardType,
            autoCorrectEnabled = false, imeAction = if (last) ImeAction.Done else ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }, onDone = { if (enabled) onDone() }),
    )
}
