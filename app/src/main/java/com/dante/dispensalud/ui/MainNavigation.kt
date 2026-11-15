package com.dante.dispensalud.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.People
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import com.dante.dispensalud.ui.components.CurvedNavItem
import com.dante.dispensalud.ui.components.CurvedNavigationBar

/** Destinos principales de la barra inferior; las rutas son las mismas del NavHost. */
internal data class MainDestination(val route: String, val title: String, val icon: ImageVector)

internal const val HOME_ROUTE = "home"

internal val mainDestinations = listOf(
    MainDestination(HOME_ROUTE, "Inicio", Icons.Outlined.Home),
    MainDestination("patients", "Pacientes", Icons.Outlined.People),
    MainDestination("history", "Historial", Icons.Outlined.History),
    MainDestination("alerts", "Alertas", Icons.Outlined.Notifications),
)

private val mainNavItems = mainDestinations.map { CurvedNavItem(it.title, it.icon) }

/** Pestaña seleccionada según el destino real del back stack (incluye grafos anidados), o -1. */
internal fun selectedMainIndex(destination: NavDestination?): Int {
    val routes = destination?.hierarchy?.mapNotNull { it.route }?.toSet().orEmpty()
    return mainDestinations.indexOfFirst { it.route in routes }
}

internal fun isMainDestination(destination: NavDestination?): Boolean = selectedMainIndex(destination) >= 0

/** Cambio de pestaña con un solo nivel sobre Inicio: Atrás vuelve a Inicio y conserva el estado. */
internal fun NavController.navigateToMainTab(route: String) {
    navigate(route) {
        popUpTo(HOME_ROUTE) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
internal fun DispensaludBottomBar(
    currentDestination: NavDestination?,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = selectedMainIndex(currentDestination)
    CurvedNavigationBar(
        items = mainNavItems,
        selectedIndex = selected,
        onItemSelected = { index -> if (index != selected) onNavigate(mainDestinations[index].route) },
        modifier = modifier,
    )
}
