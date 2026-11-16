package com.dante.dispensalud.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dante.dispensalud.ui.components.*
import com.dante.dispensalud.ui.theme.DispensaludColors

/** Se abre encima de la pantalla actual: volver conserva la navegación y los formularios. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(containerColor = DispensaludColors.Background, topBar = {
            TopAppBar(title = { Text("Acerca de Dispensalud") }, expandedHeight = 64.dp * LocalDensity.current.fontScale.coerceIn(1f, 2f), navigationIcon = {
                IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Volver") }
            })
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
                .verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                BrandLockup()
                DsCard {
                    Text("El cuidado, a tu alcance.", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(12.dp))
                    Text("Proyecto académico para organizar pacientes, tratamientos y eventos de medicación.")
                    Spacer(Modifier.height(12.dp))
                    Text("Cada cuenta conserva su base local y sincroniza con su espacio privado de Firestore mientras la app está abierta. El modo demostración se mantiene separado.")
                    Spacer(Modifier.height(12.dp))
                    Text("Sin dispositivo vinculado. Las imágenes del producto son de referencia; no indican conexión física ni dispensación.")
                }
                Text("La demostración utiliza datos ficticios y permanece separada de las cuentas.", color = DispensaludColors.TextSecondary)
                SecondaryButton("Volver", onDismiss, Modifier.fillMaxWidth())
            }
        }
    }
}
