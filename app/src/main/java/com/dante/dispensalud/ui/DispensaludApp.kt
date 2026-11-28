package com.dante.dispensalud.ui

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.dante.dispensalud.DispensaludApplication
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.viewmodel.AuthViewModel
import com.dante.dispensalud.viewmodel.AccountWorkspaceViewModel
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.screens.*
import com.dante.dispensalud.ui.theme.DispensaludColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DispensaludApp(application: DispensaludApplication) {
    val auth: AuthViewModel = hiltViewModel()
    val workspace: AccountWorkspaceViewModel = hiltViewModel()
    val session by auth.session.collectAsStateWithLifecycle()
    val operation by auth.operation.collectAsStateWithLifecycle()
    val profile by auth.profile.collectAsStateWithLifecycle()
    var demo by rememberSaveable { mutableStateOf(false) }
    val activeUid = when (val current = session) {
        is AuthSession.Verified -> current.user.uid
        is AuthSession.PendingVerification -> current.user.uid
        else -> null
    }
    val authContent: @Composable () -> Unit = {
        AuthScreen(session, operation, auth::signIn, auth::register, auth::resetPassword,
            auth::resendVerification, auth::refreshSession, auth::signOut, auth::clearMessage,
            onDemo = { auth.clearMessage(); demo = true },
            selectedProfile = profile.profile.takeIf { profile.uid == activeUid }, onProfileSelected = auth::selectProfile)
    }
    val current = session
    when {
        current is AuthSession.Verified -> {
            val activeProfile = profile.profile.takeIf { profile.uid == current.user.uid } ?: PresentationProfile.CUIDADOR
            if (profile.uid == current.user.uid && profile.profile == null) ProfileChoiceDialog(auth::selectProfile)
            val state by workspace.state.collectAsStateWithLifecycle()
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { auth.refreshSession() }
            CompositionLocalProvider(LocalPresentationProfile provides activeProfile) {
                AccountWorkspace(current.user, state, workspace::retry, operation.loading,
                    onSignOut = { workspace.revoke(); auth.signOut() }, accountContent = authContent, syncContent = { AccountSyncPanel(workspace) })
            }
        }
        current == AuthSession.SignedOut && demo -> PatientWorkspace(demoMode = true,
            onExit = { demo = false }, welcome = { onEnter -> WelcomeScreen(application, { demo = false }, onEnter) })
        else -> authContent()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PatientWorkspace(
    demoMode: Boolean,
    onExit: () -> Unit,
    factory: ViewModelProvider.Factory? = null,
    exitEnabled: Boolean = true,
    accountContent: @Composable () -> Unit = {},
    welcome: @Composable (onEnter: () -> Unit) -> Unit = {},
    syncContent: @Composable () -> Unit = {},
) {
    require(demoMode || factory != null) { "La cuenta requiere repositorios propios" }
    val presentationProfile = if (demoMode) PresentationProfile.CUIDADOR else LocalPresentationProfile.current
    val isElderUser = presentationProfile == PresentationProfile.USUARIO
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val main = isMainDestination(entry?.destination, presentationProfile)
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    var showAbout by rememberSaveable { mutableStateOf(false) }
    if (showAbout) AboutDialog { showAbout = false }
    Scaffold(
        containerColor = DispensaludColors.Background,
        topBar = { Column {
            if (route != "welcome") TopAppBar(
                title = {
                    BrandTopTitle(if (demoMode) "MODO DEMOSTRACIÓN" else "MI CUENTA")
                },
                navigationIcon = {
                    if (!main) IconButton(
                        onClick = {
                            if (backDispatcher?.hasEnabledCallbacks() == true) backDispatcher.onBackPressed()
                            else nav.popBackStack()
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Volver")
                    }
                },
                actions = {
                    if (demoMode) IconButton(onClick = { showAbout = true }) { Icon(Icons.Outlined.Info, "Acerca de Dispensalud") }
                    if (!demoMode && !isElderUser && route != "device") IconButton(onClick = { nav.navigate("device") { launchSingleTop = true } }) {
                        Icon(Icons.Outlined.Medication, "Mi pastillero")
                    }
                    if (!demoMode && route != "account") IconButton(onClick = { nav.navigate("account") { launchSingleTop = true } }) {
                        Icon(Icons.Outlined.PersonOutline, "Mi cuenta")
                    }
                    IconButton(onClick = onExit, enabled = exitEnabled) {
                        Icon(Icons.AutoMirrored.Outlined.ExitToApp, if (demoMode) "Salir de demostración" else "Cerrar sesión")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DispensaludColors.Background),
                expandedHeight = 64.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.8f),
            )
            if (!demoMode) syncContent()
        } },
        bottomBar = {
            if (main) DispensaludBottomBar(entry?.destination, onNavigate = nav::navigateToMainTab, profile = presentationProfile)
        },
    ) { padding ->
        NavHost(nav, startDestination = if (demoMode) "welcome" else "home", modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            if (demoMode) composable("welcome") {
                welcome {
                    nav.navigate("home") { popUpTo("welcome") { inclusive = true } }
                }
            }
            composable("home") {
                DashboardScreen(workspaceViewModel(factory), workspaceViewModel(factory), workspaceViewModel(factory),
                    onPatients = { nav.navigate("patients") },
                    onTreatments = { nav.navigate("patient/$it") },
                    onAlerts = { if (isElderUser) nav.navigateToMainTab("alerts") else nav.navigate("alerts") },
                    demoMode = demoMode, doseActions = workspaceViewModel(factory),
                    summary = if (demoMode) null else workspaceViewModel(factory),
                    onDevice = if (demoMode) null else ({
                        if (isElderUser) nav.navigateToMainTab("device")
                        else nav.navigate("device") { launchSingleTop = true }
                    }),
                    onHistory = { nav.navigate("history") },
                    onAccount = if (demoMode) null else ({ nav.navigate("account") { launchSingleTop = true } }))
            }
            composable("patients") {
                PatientsScreen(workspaceViewModel(factory),
                    onAdd = { nav.navigate("patient/new") },
                    onPatient = { nav.navigate("patient/$it") })
            }
            composable("patient/new") {
                PatientFormScreen(workspaceViewModel(factory), onSaved = { nav.popBackStack() })
            }
            composable("patient/{patientId}", arguments = listOf(navArgument("patientId") { type = NavType.StringType })) {
                val patientId = requireNotNull(it.arguments?.getString("patientId"))
                TreatmentsScreen(patientId, workspaceViewModel(factory), workspaceViewModel(factory),
                    onAdd = { nav.navigate("patient/$patientId/treatment/new") },
                    onEdit = { id -> nav.navigate("patient/$patientId/treatment/$id/edit") },
                    onEditPatient = { nav.navigate("patient/$patientId/edit") })
            }
            composable("patient/{patientId}/edit") {
                PatientEditorScreen(requireNotNull(it.arguments?.getString("patientId")), workspaceViewModel(factory)) { nav.popBackStack() }
            }
            composable("patient/{patientId}/treatment/new") {
                TreatmentEditorScreen(requireNotNull(it.arguments?.getString("patientId")), null, workspaceViewModel(factory)) { nav.popBackStack() }
            }
            composable("patient/{patientId}/treatment/{treatmentId}/edit") {
                TreatmentEditorScreen(requireNotNull(it.arguments?.getString("patientId")),
                    requireNotNull(it.arguments?.getString("treatmentId")), workspaceViewModel(factory)) { nav.popBackStack() }
            }
            composable("history") { HistoryScreen(workspaceViewModel(factory), workspaceViewModel(factory), workspaceViewModel(factory), doseActions = workspaceViewModel(factory)) }
            composable("alerts") { AlertsScreen(workspaceViewModel(factory), workspaceViewModel(factory)) }
            if (!demoMode) composable("device") { DeviceScreen(hiltViewModel()) }
            if (!demoMode) composable("account") { accountContent() }
        }
    }
}

@Composable
private inline fun <reified T : ViewModel> workspaceViewModel(factory: ViewModelProvider.Factory?): T =
    if (factory == null) hiltViewModel() else viewModel(factory = factory)

@Composable
private fun WelcomeScreen(application: DispensaludApplication, onExit: () -> Unit, onEnter: () -> Unit) {
    val initialization by application.demoInitialization.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
    ) {
        BrandLockup(compact = true)
        PillBoxPreview()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Dispensalud", style = MaterialTheme.typography.displaySmall)
            Text("El cuidado, a tu alcance.", style = MaterialTheme.typography.titleLarge, color = DispensaludColors.TextSecondary)
        }
        DsCard {
            Text("Prototipo académico", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            Text("Explora pacientes, tratamientos, historial y alertas con datos de ejemplo guardados en este teléfono.")
            Spacer(Modifier.height(12.dp))
            Text("El dispensador es de demostración. No conecta con hardware ni dispensa medicamentos.", color = DispensaludColors.TextSecondary)
        }
        when (val result = initialization) {
            null -> LoadingState(cards = 1)
            is AppResult.Failure -> ErrorState(result.error, application::retryDemoInitialization)
            is AppResult.Success -> PrimaryButton("Entrar en modo demostración", onEnter, Modifier.fillMaxWidth(), Icons.AutoMirrored.Outlined.ArrowForward)
        }
        Text("Sin cuenta ni conexión a Internet. Usa información ficticia para tu presentación.", style = MaterialTheme.typography.bodySmall, color = DispensaludColors.TextSecondary)
        TextButton(onClick = onExit) { Text("Volver a iniciar sesión") }
    }
}
