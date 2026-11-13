package com.dante.dispensalud.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.dante.dispensalud.DispensaludApplication
import com.dante.dispensalud.domain.AppResult
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.screens.*
import com.dante.dispensalud.ui.theme.DispensaludColors

private data class Destination(val route: String, val title: String, val icon: ImageVector)
private val destinations = listOf(
    Destination("home", "Inicio", Icons.Outlined.Home),
    Destination("patients", "Pacientes", Icons.Outlined.People),
    Destination("history", "Historial", Icons.Outlined.History),
    Destination("alerts", "Alertas", Icons.Outlined.Notifications),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DispensaludApp(application: DispensaludApplication) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val main = destinations.any { it.route == route }
    Scaffold(
        containerColor = DispensaludColors.Background,
        topBar = {
            if (route != "welcome") TopAppBar(
                title = {
                    Column {
                        Text("Dispensalud", style = MaterialTheme.typography.titleLarge)
                        Text("MODO DEMOSTRACIÓN", style = MaterialTheme.typography.labelSmall, color = DispensaludColors.Primary)
                    }
                },
                navigationIcon = {
                    if (!main) IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Volver")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DispensaludColors.Background),
            )
        },
        bottomBar = {
            if (main) NavigationBar(containerColor = DispensaludColors.Card) {
                destinations.forEach { destination ->
                    NavigationBarItem(
                        selected = route == destination.route,
                        onClick = {
                            nav.navigate(destination.route) {
                                popUpTo("home") { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(destination.icon, null) },
                        label = { Text(destination.title, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = DispensaludColors.TextPrimary,
                            selectedTextColor = DispensaludColors.Primary,
                            indicatorColor = DispensaludColors.PrimaryContainer,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = "welcome", modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            composable("welcome") {
                WelcomeScreen(application) {
                    nav.navigate("home") { popUpTo("welcome") { inclusive = true } }
                }
            }
            composable("home") {
                DashboardScreen(hiltViewModel(), hiltViewModel(), hiltViewModel(),
                    onPatients = { nav.navigate("patients") },
                    onTreatments = { nav.navigate("patient/$it") },
                    onAlerts = { nav.navigate("alerts") })
            }
            composable("patients") {
                PatientsScreen(hiltViewModel(),
                    onAdd = { nav.navigate("patient/new") },
                    onPatient = { nav.navigate("patient/$it") })
            }
            composable("patient/new") {
                PatientFormScreen(hiltViewModel(), onSaved = { nav.popBackStack() })
            }
            composable("patient/{patientId}", arguments = listOf(navArgument("patientId") { type = NavType.StringType })) {
                val patientId = requireNotNull(it.arguments?.getString("patientId"))
                TreatmentsScreen(patientId, hiltViewModel(), hiltViewModel(),
                    onAdd = { nav.navigate("patient/$patientId/treatment/new") },
                    onEdit = { id -> nav.navigate("patient/$patientId/treatment/$id/edit") })
            }
            composable("patient/{patientId}/treatment/new") {
                TreatmentEditorScreen(requireNotNull(it.arguments?.getString("patientId")), null, hiltViewModel()) { nav.popBackStack() }
            }
            composable("patient/{patientId}/treatment/{treatmentId}/edit") {
                TreatmentEditorScreen(requireNotNull(it.arguments?.getString("patientId")),
                    requireNotNull(it.arguments?.getString("treatmentId")), hiltViewModel()) { nav.popBackStack() }
            }
            composable("history") { HistoryScreen(hiltViewModel(), hiltViewModel(), hiltViewModel()) }
            composable("alerts") { AlertsScreen(hiltViewModel(), hiltViewModel()) }
        }
    }
}

@Composable
private fun WelcomeScreen(application: DispensaludApplication, onEnter: () -> Unit) {
    val initialization by application.demoInitialization.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
    ) {
        GlowIcon(Icons.Outlined.Medication, size = 80.dp)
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
    }
}
