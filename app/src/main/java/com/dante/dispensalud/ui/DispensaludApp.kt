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
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.createGraph
import androidx.navigation.navArgument
import com.dante.dispensalud.DispensaludApplication
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.domain.auth.AuthSession
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.viewmodel.AuthViewModel
import com.dante.dispensalud.viewmodel.AccountWorkspaceViewModel
import com.dante.dispensalud.viewmodel.DeviceViewModel
import com.dante.dispensalud.viewmodel.ElderPatientScope
import com.dante.dispensalud.viewmodel.LocalElderPatientScope
import com.dante.dispensalud.viewmodel.resolveElderPatientScope
import com.dante.dispensalud.viewmodel.PatientsViewModel
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.screens.*
import com.dante.dispensalud.ui.theme.DispensaludColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DispensaludApp(application: DispensaludApplication) {
    val auth: AuthViewModel = hiltViewModel()
    val workspace: AccountWorkspaceViewModel = hiltViewModel()
    val deviceViewModel: DeviceViewModel = hiltViewModel()
    val session by auth.session.collectAsStateWithLifecycle()
    val operation by auth.operation.collectAsStateWithLifecycle()
    val profile by auth.profile.collectAsStateWithLifecycle()
    var demo by rememberSaveable { mutableStateOf(false) }
    val activeUid = when (val current = session) {
        is AuthSession.Verified -> current.user.uid
        is AuthSession.PendingVerification -> current.user.uid
        else -> null
    }
    val current = session
    when {
        current is AuthSession.Verified -> {
            val activeProfile = profile.profile.takeIf { profile.uid == current.user.uid } ?: PresentationProfile.CUIDADOR
            if (profile.uid == current.user.uid && profile.profile == null) ProfileChoiceDialog(auth::selectProfile)
            val state by workspace.state.collectAsStateWithLifecycle()
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { auth.refreshSession() }
            CompositionLocalProvider(LocalPresentationProfile provides activeProfile) {
                AccountWorkspace(
                    user = current.user,
                    state = state,
                    onRetry = workspace::retry,
                    signingOut = operation.loading,
                    onSignOut = { workspace.revoke(); auth.signOut() },
                    accountContent = {
                        AuthScreen(
                            session = session,
                            operation = operation,
                            onSignIn = auth::signIn,
                            onRegister = auth::register,
                            onResetPassword = auth::resetPassword,
                            onResendVerification = auth::resendVerification,
                            onRefresh = auth::refreshSession,
                            onSignOut = { workspace.revoke(); auth.signOut() },
                            onClearMessage = auth::clearMessage,
                            onDemo = { auth.clearMessage(); demo = true },
                            selectedProfile = profile.profile.takeIf { profile.uid == activeUid },
                            onProfileSelected = auth::selectProfile,
                        )
                    },
                    syncContent = { AccountSyncPanel(workspace) },
                    deviceViewModel = deviceViewModel,
                )
            }
        }
        current == AuthSession.SignedOut && demo -> PatientWorkspace(demoMode = true,
            onExit = { demo = false }, welcome = { onEnter -> WelcomeScreen(application, { demo = false }, onEnter) })
        else -> AuthScreen(
            session = session,
            operation = operation,
            onSignIn = auth::signIn,
            onRegister = auth::register,
            onResetPassword = auth::resetPassword,
            onResendVerification = auth::resendVerification,
            onRefresh = auth::refreshSession,
            onSignOut = auth::signOut,
            onClearMessage = auth::clearMessage,
            onDemo = { auth.clearMessage(); demo = true },
            selectedProfile = profile.profile.takeIf { profile.uid == activeUid },
            onProfileSelected = auth::selectProfile,
        )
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
    deviceViewModel: DeviceViewModel? = null,
) {
    require(demoMode || factory != null) { "La cuenta requiere repositorios propios" }
    val presentationProfile = if (demoMode) PresentationProfile.CUIDADOR else LocalPresentationProfile.current
    val isElderUser = presentationProfile == PresentationProfile.USUARIO
    val sessionStoreOwner = checkNotNull(LocalViewModelStoreOwner.current) {
        "PatientWorkspace requiere un ViewModelStoreOwner activo"
    }
    val accountPatientsVm: PatientsViewModel? = if (demoMode) {
        null
    } else {
        workspaceViewModel(factory, sessionStoreOwner, "patients")
    }
    val accountPatientsState = accountPatientsVm?.uiState?.collectAsStateWithLifecycle()?.value
    val accountElderSelection = accountPatientsVm?.elderSelection?.collectAsStateWithLifecycle()?.value
    val elderScope: ElderPatientScope? = if (accountPatientsState != null && accountElderSelection != null) {
        resolveElderPatientScope(accountPatientsState, accountElderSelection)
    } else {
        null
    }
    LaunchedEffect(accountPatientsVm, accountPatientsState, accountElderSelection) {
        accountPatientsVm?.clearStaleElderSelectionIfNeeded()
    }
    val currentProfileState = rememberUpdatedState(presentationProfile)
    val currentElderScopeState = rememberUpdatedState(elderScope)
    val currentAccountContentState = rememberUpdatedState(accountContent)
    val currentWelcomeState = rememberUpdatedState(welcome)
    val currentDeviceViewModelState = rememberUpdatedState(deviceViewModel)
    val currentFactoryState = rememberUpdatedState(factory)

    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val currentPatientArg = entry?.arguments?.getString("patientId")
    val main = isMainDestination(entry?.destination, presentationProfile)
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    var showAbout by rememberSaveable { mutableStateOf(false) }
    if (showAbout) AboutDialog { showAbout = false }

    LaunchedEffect(presentationProfile, route, currentPatientArg, elderScope) {
        if (!isRouteAllowedForProfile(route, currentPatientArg, presentationProfile, elderScope)) {
            nav.navigateToMainTab(HOME_ROUTE)
        }
    }

    val startDestination = if (demoMode) "welcome" else HOME_ROUTE
    val navGraph = remember(nav, demoMode, sessionStoreOwner) {
        nav.createGraph(startDestination = startDestination) {
            if (demoMode) composable("welcome") {
                currentWelcomeState.value {
                    nav.navigate(HOME_ROUTE) { popUpTo("welcome") { inclusive = true } }
                }
            }
            composable(HOME_ROUTE) {
                val activeFactory = currentFactoryState.value
                DashboardScreen(
                    vm = workspaceViewModel(activeFactory, sessionStoreOwner, "dashboard"),
                    patientsVM = workspaceViewModel(activeFactory, sessionStoreOwner, "patients"),
                    treatmentsVM = workspaceViewModel(activeFactory, sessionStoreOwner, "dashboard-treatments"),
                    onPatients = {
                        if (currentProfileState.value == PresentationProfile.CUIDADOR) {
                            nav.navigateToMainTab("patients")
                        }
                    },
                    onTreatments = { id ->
                        val scope = currentElderScopeState.value
                        val allowed = currentProfileState.value == PresentationProfile.CUIDADOR ||
                            (scope is ElderPatientScope.Selected && scope.patient.id == id)
                        if (allowed) nav.navigate("patient/$id") { launchSingleTop = true }
                    },
                    onAlerts = { nav.navigateToMainTab("alerts") },
                    demoMode = demoMode,
                    doseActions = workspaceViewModel(activeFactory, sessionStoreOwner, "dashboard-dose-actions"),
                    summary = if (demoMode) null else workspaceViewModel(activeFactory, sessionStoreOwner, "care-summary"),
                    onDevice = if (demoMode) null else ({
                        if (currentProfileState.value == PresentationProfile.USUARIO) {
                            nav.navigateToMainTab("device")
                        } else {
                            nav.navigate("device") { launchSingleTop = true }
                        }
                    }),
                    onHistory = {
                        if (currentProfileState.value == PresentationProfile.CUIDADOR) {
                            nav.navigateToMainTab("history")
                        }
                    },
                    onAccount = if (demoMode) null else ({ nav.navigate("account") { launchSingleTop = true } }),
                )
            }
            composable("patients") {
                if (currentProfileState.value == PresentationProfile.USUARIO) {
                    ElderRestrictedRouteView(onGoHome = { nav.navigateToMainTab(HOME_ROUTE) })
                    return@composable
                }
                val activeFactory = currentFactoryState.value
                PatientsScreen(
                    vm = workspaceViewModel(activeFactory, sessionStoreOwner, "patients"),
                    onAdd = { nav.navigate("patient/new") },
                    onPatient = { nav.navigate("patient/$it") },
                    showElderAssignment = !demoMode,
                )
            }
            composable("patient/new") {
                if (currentProfileState.value == PresentationProfile.USUARIO) {
                    ElderRestrictedRouteView(onGoHome = { nav.navigateToMainTab(HOME_ROUTE) })
                    return@composable
                }
                PatientFormScreen(workspaceViewModel(currentFactoryState.value), onSaved = { nav.popBackStack() })
            }
            composable("patient/{patientId}", arguments = listOf(navArgument("patientId") { type = NavType.StringType })) {
                val patientId = requireNotNull(it.arguments?.getString("patientId"))
                val allowed = isRouteAllowedForProfile(
                    route = "patient/{patientId}",
                    patientIdArg = patientId,
                    profile = currentProfileState.value,
                    elderScope = currentElderScopeState.value,
                )
                if (!allowed) {
                    ElderRestrictedRouteView(onGoHome = { nav.navigateToMainTab(HOME_ROUTE) })
                    return@composable
                }
                val activeFactory = currentFactoryState.value
                TreatmentsScreen(
                    patientId = patientId,
                    vm = workspaceViewModel(activeFactory, sessionStoreOwner, "patient-treatments"),
                    patientsVM = workspaceViewModel(activeFactory, sessionStoreOwner, "patients"),
                    onAdd = {
                        if (currentProfileState.value == PresentationProfile.CUIDADOR) {
                            nav.navigate("patient/$patientId/treatment/new")
                        }
                    },
                    onEdit = { id ->
                        if (currentProfileState.value == PresentationProfile.CUIDADOR) {
                            nav.navigate("patient/$patientId/treatment/$id/edit")
                        }
                    },
                    onEditPatient = {
                        if (currentProfileState.value == PresentationProfile.CUIDADOR) {
                            nav.navigate("patient/$patientId/edit")
                        }
                    },
                    demoMode = demoMode,
                    onPatientDeleted = {
                        if (!nav.popBackStack()) nav.navigateToMainTab(HOME_ROUTE)
                    },
                )
            }
            composable("patient/{patientId}/edit") {
                if (currentProfileState.value == PresentationProfile.USUARIO) {
                    ElderRestrictedRouteView(onGoHome = { nav.navigateToMainTab(HOME_ROUTE) })
                    return@composable
                }
                PatientEditorScreen(
                    requireNotNull(it.arguments?.getString("patientId")),
                    workspaceViewModel(currentFactoryState.value),
                ) { nav.popBackStack() }
            }
            composable("patient/{patientId}/treatment/new") {
                if (currentProfileState.value == PresentationProfile.USUARIO) {
                    ElderRestrictedRouteView(onGoHome = { nav.navigateToMainTab(HOME_ROUTE) })
                    return@composable
                }
                TreatmentEditorScreen(
                    requireNotNull(it.arguments?.getString("patientId")),
                    null,
                    workspaceViewModel(currentFactoryState.value),
                ) { nav.popBackStack() }
            }
            composable("patient/{patientId}/treatment/{treatmentId}/edit") {
                if (currentProfileState.value == PresentationProfile.USUARIO) {
                    ElderRestrictedRouteView(onGoHome = { nav.navigateToMainTab(HOME_ROUTE) })
                    return@composable
                }
                TreatmentEditorScreen(
                    requireNotNull(it.arguments?.getString("patientId")),
                    requireNotNull(it.arguments?.getString("treatmentId")),
                    workspaceViewModel(currentFactoryState.value),
                ) { nav.popBackStack() }
            }
            composable("history") {
                if (currentProfileState.value == PresentationProfile.USUARIO) {
                    ElderRestrictedRouteView(onGoHome = { nav.navigateToMainTab(HOME_ROUTE) })
                    return@composable
                }
                val activeFactory = currentFactoryState.value
                HistoryScreen(
                    vm = workspaceViewModel(activeFactory, sessionStoreOwner, "history"),
                    patientsVM = workspaceViewModel(activeFactory, sessionStoreOwner, "patients"),
                    treatmentsVM = workspaceViewModel(activeFactory, sessionStoreOwner, "history-treatments"),
                    doseActions = workspaceViewModel(activeFactory, sessionStoreOwner, "history-dose-actions"),
                )
            }
            composable("alerts") {
                val activeFactory = currentFactoryState.value
                AlertsScreen(
                    vm = workspaceViewModel(activeFactory, sessionStoreOwner, "alerts"),
                    patientsVM = workspaceViewModel(activeFactory, sessionStoreOwner, "patients"),
                )
            }
            if (!demoMode) composable("device") {
                DeviceScreen(currentDeviceViewModelState.value ?: hiltViewModel())
            }
            if (!demoMode) composable("account") { currentAccountContentState.value() }
        }
    }

    CompositionLocalProvider(LocalElderPatientScope provides elderScope) {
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
                                else if (!nav.popBackStack()) nav.navigateToMainTab(HOME_ROUTE)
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
            NavHost(
                navController = nav,
                graph = navGraph,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            )
        }
    }
}

@Composable
private fun ElderRestrictedRouteView(onGoHome: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        DsCard {
            Text("Esta sección es solo para el perfil Cuidador", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                "En el perfil Usuario solo se consulta la ficha elegida por tu familiar, Mi pastillero y los avisos.",
                color = DispensaludColors.TextSecondary,
            )
            Spacer(Modifier.height(16.dp))
            PrimaryButton("Volver a Inicio", onGoHome, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private inline fun <reified T : ViewModel> workspaceViewModel(
    factory: ViewModelProvider.Factory?,
    viewModelStoreOwner: ViewModelStoreOwner? = null,
    key: String? = null,
): T {
    val owner = viewModelStoreOwner ?: checkNotNull(LocalViewModelStoreOwner.current) {
        "No hay ViewModelStoreOwner disponible"
    }
    return if (factory == null) hiltViewModel(viewModelStoreOwner = owner, key = key)
    else viewModel(viewModelStoreOwner = owner, key = key, factory = factory)
}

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
