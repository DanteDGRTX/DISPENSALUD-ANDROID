package com.dante.dispensalud.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    // El original tiene letras oscuras: se conserva su color sobre una placa clara.
    Surface(modifier = modifier.width(width), shape = RoundedCornerShape(8.dp), color = Color(0xFFF7F9FC)) {
        Image(painterResource(R.drawable.brand_tecsup), stringResource(R.string.brand_tecsup),
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth().aspectRatio(707f / 213f),
            contentScale = ContentScale.Fit)
    }
}

@Composable
fun BrandLockup(modifier: Modifier = Modifier, compact: Boolean = false) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DispensaludLogo(Modifier.height(if (compact) 32.dp else 42.dp).aspectRatio(281f / 246f), description = null)
            Text("Dispensalud", style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                color = DispensaludColors.TextPrimary)
        }
        TecsupLogo(Modifier.align(Alignment.CenterVertically), width = if (compact) 104.dp else 128.dp)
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
