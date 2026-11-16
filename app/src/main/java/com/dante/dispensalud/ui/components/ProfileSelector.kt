package com.dante.dispensalud.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.dante.dispensalud.R
import com.dante.dispensalud.domain.auth.PresentationProfile
import com.dante.dispensalud.ui.theme.DispensaludColors

@Composable
fun ProfileSelector(selected: PresentationProfile?, onSelected: (PresentationProfile) -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth < 230.dp || LocalDensity.current.fontScale > 1.4f) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PresentationProfile.entries.forEach { ProfileTile(it, selected == it, { onSelected(it) }, Modifier.fillMaxWidth(), enabled) }
            }
        } else {
            Row(Modifier.selectableGroup().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PresentationProfile.entries.forEach { ProfileTile(it, selected == it, { onSelected(it) }, Modifier.weight(1f).fillMaxHeight(), enabled) }
            }
        }
    }
}

@Composable
private fun ProfileTile(profile: PresentationProfile, selected: Boolean, onClick: () -> Unit, modifier: Modifier, enabled: Boolean) {
    Surface(modifier.heightIn(min = 120.dp).clip(RoundedCornerShape(16.dp))
        .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
        .semantics(mergeDescendants = true) {}, shape = RoundedCornerShape(16.dp),
        color = if (selected) DispensaludColors.Primary.copy(alpha = .14f) else DispensaludColors.Background,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) DispensaludColors.Primary else DispensaludColors.Border)) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
            Image(painterResource(if (profile == PresentationProfile.USUARIO) R.drawable.profile_user else R.drawable.profile_caregiver),
                null, Modifier.width(80.dp).height(64.dp), contentScale = ContentScale.Fit)
            Text(profile.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                color = if (enabled) DispensaludColors.TextPrimary else DispensaludColors.TextSecondary)
        }
    }
}

@Composable
fun ProfileChoiceDialog(onSelected: (PresentationProfile) -> Unit) {
    Dialog(onDismissRequest = {}) {
        Surface(shape = RoundedCornerShape(20.dp), color = DispensaludColors.Card, contentColor = DispensaludColors.TextPrimary) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Elige tu perfil", style = MaterialTheme.typography.titleLarge)
                Text("Puedes cambiarlo después en Mi cuenta.")
                ProfileSelector(null, onSelected)
            }
        }
    }
}
