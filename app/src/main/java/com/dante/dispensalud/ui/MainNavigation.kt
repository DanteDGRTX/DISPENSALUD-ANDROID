package com.dante.dispensalud.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.People
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import com.dante.dispensalud.domain.auth.LocalPresentationProfile
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.ui.components.CurvedNavItem
import com.dante.dispensalud.ui.components.CurvedNavigationBar
import com.dante.dispensalud.ui.theme.DispensaludColors
import com.dante.dispensalud.viewmodel.ElderPatientScope

/** Destinos principales de la barra inferior; las rutas son las mismas del NavHost. */
internal data class MainDestination(val route: String, val title: String, val icon: ImageVector)

internal const val HOME_ROUTE = "home"

internal val mainDestinations = listOf(
    MainDestination(HOME_ROUTE, "Inicio", Icons.Outlined.Home),
    MainDestination("patients", "Pacientes", Icons.Outlined.People),
    MainDestination("history", "Historial", Icons.Outlined.History),
    MainDestination("alerts", "Alertas", Icons.Outlined.Notifications),
)

/** Tres destinos principales para el perfil Usuario (adulto mayor). */
internal val userMainDestinations = listOf(
    MainDestination(HOME_ROUTE, "Inicio", Icons.Outlined.Home),
    MainDestination("device", "Mi pastillero", Icons.Outlined.Medication),
    MainDestination("alerts", "Avisos", Icons.Outlined.Notifications),
)

internal fun destinationsForProfile(profile: PresentationProfile): List<MainDestination> =
    if (profile == PresentationProfile.USUARIO) userMainDestinations else mainDestinations

private val mainNavItems = mainDestinations.map { CurvedNavItem(it.title, it.icon) }

/** Pestaña seleccionada según el destino real del back stack (incluye grafos anidados), o -1. */
internal fun selectedMainIndex(
    destination: NavDestination?,
    profile: PresentationProfile = PresentationProfile.CUIDADOR,
): Int {
    val routes = destination?.hierarchy?.mapNotNull { it.route }?.toSet().orEmpty()
    return destinationsForProfile(profile).indexOfFirst { it.route in routes }
}

internal fun isMainDestination(
    destination: NavDestination?,
    profile: PresentationProfile = PresentationProfile.CUIDADOR,
): Boolean = selectedMainIndex(destination, profile) >= 0

/**
 * Comprueba si una ruta del NavHost está permitida en el perfil activo.
 * En Usuario bloquea pantallas de gestión y cualquier ficha distinta a la elegida por el familiar.
 */
internal fun isRouteAllowedForProfile(
    route: String?,
    patientIdArg: String?,
    profile: PresentationProfile,
    elderScope: ElderPatientScope?,
): Boolean {
    if (profile == PresentationProfile.CUIDADOR) return true
    return when (route) {
        null, HOME_ROUTE, "device", "alerts", "account" -> true
        "patient/{patientId}" -> when (elderScope) {
            is ElderPatientScope.Loading -> true
            is ElderPatientScope.Selected -> elderScope.patient.id == patientIdArg
            else -> false
        }
        else -> false
    }
}

/**
 * Cambio directo entre pestañas principales sin estados restaurados que bloqueen el retorno.
 * Inicio queda siempre en la base; cualquier otra pestaña vive un solo nivel arriba para que
 * Atrás vuelva a Inicio y cualquier repetición entre pestañas funcione siempre.
 */
internal fun NavController.navigateToMainTab(route: String) {
    if (currentBackStackEntry?.destination?.route == route) return
    if (route == HOME_ROUTE) {
        if (!popBackStack(HOME_ROUTE, inclusive = false)) {
            navigate(HOME_ROUTE) {
                popUpTo(graph.id) { inclusive = false; saveState = false }
                launchSingleTop = true
                restoreState = false
            }
        }
        return
    }
    navigate(route) {
        popUpTo(HOME_ROUTE) { inclusive = false; saveState = false }
        launchSingleTop = true
        restoreState = false
    }
}

@Composable
internal fun DispensaludBottomBar(
    currentDestination: NavDestination?,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
    profile: PresentationProfile = LocalPresentationProfile.current,
) {
    val destinations = destinationsForProfile(profile)
    val selected = selectedMainIndex(currentDestination, profile)
    val currentRoute = currentDestination?.route
    if (profile == PresentationProfile.USUARIO) {
        ElderSimpleBottomBar(
            destinations = destinations,
            selectedIndex = selected,
            onItemSelected = { index ->
                val target = destinations[index].route
                if (index != selected || currentRoute != target) onNavigate(target)
            },
            modifier = modifier,
        )
    } else {
        CurvedNavigationBar(
            items = mainNavItems,
            selectedIndex = selected,
            onItemSelected = { index ->
                val target = mainDestinations[index].route
                if (index != selected || currentRoute != target) onNavigate(target)
            },
            modifier = modifier,
        )
    }
}

/**
 * Barra inferior plana y legible para adultos mayores (perfil Usuario):
 * exactamente 3 destinos (Inicio, Mi pastillero, Avisos), sin ondas ni recortes con fuentes grandes.
 */
@Composable
internal fun ElderSimpleBottomBar(
    destinations: List<MainDestination>,
    selectedIndex: Int,
    onItemSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val insets = WindowInsets.navigationBars.union(WindowInsets.displayCutout)
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(DispensaludColors.NavSurfaceBottom)
            .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
    ) {
        HorizontalDivider(thickness = 1.dp, color = DispensaludColors.NavBorder)
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val veryTight = (maxWidth / fontScale) < 210.dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (veryTight) 4.dp else 8.dp, vertical = 8.dp)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(if (veryTight) 4.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                destinations.forEachIndexed { index, item ->
                    val isSelected = index == selectedIndex
                    val contentColor = if (isSelected) DispensaludColors.NavAccent else DispensaludColors.TextPrimary
                    val tabWeight = if (item.title.length > 8) 1.45f else 1f
                    Surface(
                        modifier = Modifier
                            .weight(tabWeight)
                            .heightIn(min = 64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .selectable(
                                selected = isSelected,
                                role = Role.Tab,
                                onClick = { onItemSelected(index) },
                            ),
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) DispensaludColors.Primary.copy(alpha = 0.18f) else Color.Transparent,
                        border = if (isSelected) BorderStroke(1.5.dp, DispensaludColors.NavAccent) else BorderStroke(1.dp, DispensaludColors.Border),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = if (veryTight) 2.dp else 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(if (veryTight) 22.dp else 26.dp),
                            )
                            Text(
                                text = item.title,
                                modifier = Modifier.fillMaxWidth(),
                                color = contentColor,
                                style = if (veryTight) MaterialTheme.typography.labelSmall else MaterialTheme.typography.titleSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                softWrap = true,
                            )
                        }
                    }
                }
            }
        }
    }
}
