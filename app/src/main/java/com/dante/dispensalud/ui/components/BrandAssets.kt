package com.dante.dispensalud.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dante.dispensalud.R
import com.dante.dispensalud.ui.theme.DispensaludColors

/** Recursos empaquetados. Ninguna imagen se carga de una ruta del equipo o de Internet. */
@Composable
fun DispensaludLogo(modifier: Modifier = Modifier, description: String? = stringResource(R.string.brand_dispensalud)) {
    Image(painterResource(R.drawable.brand_dispensalud), description, modifier, contentScale = ContentScale.Fit)
}

@Composable
fun TecsupLogo(modifier: Modifier = Modifier, width: Dp = 112.dp) {
    Image(painterResource(R.drawable.brand_tecsup), stringResource(R.string.brand_tecsup),
        modifier.width(width).aspectRatio(707f / 213f), contentScale = ContentScale.Fit)
}

@Composable
fun BrandLockup(modifier: Modifier = Modifier, compact: Boolean = false) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val dense = compact || maxWidth < 360.dp
        val showName = maxWidth >= 240.dp
        Row(horizontalArrangement = Arrangement.spacedBy(if (dense) 10.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DispensaludLogo(Modifier.height(if (dense) 28.dp else 36.dp).aspectRatio(281f / 246f),
                    description = if (showName) null else stringResource(R.string.brand_dispensalud))
                if (showName) Text("Dispensalud", style = when {
                    LocalDensity.current.fontScale > 1.4f -> MaterialTheme.typography.bodyMedium
                    dense -> MaterialTheme.typography.titleMedium
                    else -> MaterialTheme.typography.titleLarge
                }, color = DispensaludColors.TextPrimary)
            }
            VerticalDivider(Modifier.height(if (dense) 24.dp else 30.dp), color = DispensaludColors.Border)
            TecsupLogo(width = if (dense) 92.dp else 120.dp)
        }
    }
}

@Composable
fun BrandTopTitle(subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DispensaludLogo(Modifier.height(28.dp).aspectRatio(281f / 246f), description = null)
        Column {
            Text("Dispensalud", style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = DispensaludColors.Primary)
        }
    }
}

@Composable
fun PillBoxImage(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.pillbox_pro), stringResource(R.string.brand_pillbox_reference),
        modifier, contentScale = ContentScale.Fit)
}

@Composable
fun PillBoxPreview(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        PillBoxImage(Modifier.width(76.dp).height(88.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("PillBox Pro", style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.device_not_linked), color = DispensaludColors.TextSecondary)
            Text(stringResource(R.string.brand_reference_caption), style = MaterialTheme.typography.bodySmall,
                color = DispensaludColors.TextSecondary)
        }
    }
}
