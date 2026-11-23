package com.dante.dispensalud.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SyncProblem
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dante.dispensalud.R
import com.dante.dispensalud.domain.AppError
import com.dante.dispensalud.domain.ErrorCode
import com.dante.dispensalud.ui.theme.DispensaludColors

/** Carga: barra de progreso y tarjetas esqueleto con pulso suave. */
@Composable
fun LoadingState(modifier: Modifier = Modifier, cards: Int = 3) {
    val description = stringResource(R.string.state_loading)
    val transition = rememberInfiniteTransition(label = "skeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.35f, targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp)
            .semantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth(),
            color = DispensaludColors.Primary,
            trackColor = DispensaludColors.Border,
        )
        repeat(cards) {
            DsCard(modifier = Modifier.alpha(pulse)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(DispensaludColors.Border))
                    Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.height(16.dp).fillMaxWidth(0.6f).clip(RoundedCornerShape(6.dp)).background(DispensaludColors.Border))
                        Box(Modifier.height(12.dp).width(120.dp).clip(RoundedCornerShape(6.dp)).background(DispensaludColors.Border))
                    }
                }
            }
        }
    }
}

/** Vacío: icono, mensaje y una acción útil opcional. */
@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.Inbox,
    actionLabel: String? = null,
    actionIcon: ImageVector? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlowIcon(icon, size = 72.dp)
        Text(title, style = MaterialTheme.typography.titleLarge, color = DispensaludColors.TextPrimary, textAlign = TextAlign.Center)
        Text(message, style = MaterialTheme.typography.bodyLarge, color = DispensaludColors.TextSecondary, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            PrimaryButton(text = actionLabel, onClick = onAction, icon = actionIcon, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** Error: explicación legible y botón Reintentar conectado a retry(). */
@Composable
fun ErrorState(error: AppError, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlowIcon(Icons.Outlined.ErrorOutline, tint = DispensaludColors.Error, size = 72.dp)
        Text(
            stringResource(R.string.state_error_title),
            style = MaterialTheme.typography.titleLarge,
            color = DispensaludColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            errorMessage(error),
            style = MaterialTheme.typography.bodyLarge,
            color = DispensaludColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        PrimaryButton(
            text = stringResource(R.string.action_retry),
            onClick = onRetry,
            icon = Icons.Outlined.Refresh,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** Traduce un AppError a un mensaje legible; las validaciones conservan el texto del modelo. */
@Composable
fun errorMessage(error: AppError): String = when (error.code) {
    ErrorCode.VALIDATION -> error.message.ifBlank { stringResource(R.string.error_validation) }
    ErrorCode.NOT_FOUND -> stringResource(R.string.error_not_found)
    ErrorCode.CONFLICT -> stringResource(R.string.error_conflict)
    ErrorCode.STORAGE -> stringResource(R.string.error_storage)
    ErrorCode.REMOTE -> error.message.ifBlank { stringResource(R.string.error_remote) }
    ErrorCode.ACCESS_DENIED -> error.message.ifBlank { "La sesión cambió. Vuelve a abrir tu cuenta para acceder a sus datos." }
    ErrorCode.UNKNOWN -> stringResource(R.string.error_unknown)
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.heightIn(min = 52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = DispensaludColors.PrimaryContainer,
            contentColor = DispensaludColors.OnPrimary,
            disabledContainerColor = DispensaludColors.Border,
            disabledContentColor = DispensaludColors.TextSecondary,
        ),
    ) {
        if (loading) {
            androidx.compose.material3.CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = DispensaludColors.TextPrimary,
            )
            Box(Modifier.width(10.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Box(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 52.dp),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, DispensaludColors.Primary.copy(alpha = if (enabled) 0.7f else 0.3f)),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = DispensaludColors.Primary,
            disabledContentColor = DispensaludColors.TextSecondary,
        ),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Box(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Mensaje de error de una operación, anunciado por lectores de pantalla. */
@Composable
fun OperationErrorText(error: AppError, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DispensaludColors.Error.copy(alpha = 0.12f))
            .padding(12.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = DispensaludColors.Error)
        Text(errorMessage(error), color = DispensaludColors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Estados visuales reutilizables para la sincronización con la nube.
 * Preparados para conectarse al contrato real de Firestore que entregará Codex.
 */
@Immutable
sealed interface SyncVisualState {
    data object Syncing : SyncVisualState
    data object Synced : SyncVisualState
    data object Paused : SyncVisualState
    data class Conflicts(val count: Int) : SyncVisualState
    data class PendingChanges(val pendingCount: Int? = null) : SyncVisualState
    data class SyncError(val detail: String? = null) : SyncVisualState
}

/** Insignia compacta reutilizable para "Sincronizando", "Cambios pendientes" o "Error de sincronización". */
@Composable
fun SyncStatusBadge(state: SyncVisualState, modifier: Modifier = Modifier) {
    val label = when (state) {
        SyncVisualState.Synced -> "Sincronizado"
        SyncVisualState.Paused -> "Sincronización en pausa"
        is SyncVisualState.Conflicts -> "Conflictos (${state.count})"
        SyncVisualState.Syncing -> stringResource(R.string.sync_state_syncing)
        is SyncVisualState.PendingChanges -> {
            val base = stringResource(R.string.sync_state_pending)
            if (state.pendingCount != null && state.pendingCount > 0) "$base (${state.pendingCount})" else base
        }
        is SyncVisualState.SyncError -> stringResource(R.string.sync_state_error)
    }
    val color: Color = when (state) {
        SyncVisualState.Synced -> DispensaludColors.Success
        SyncVisualState.Paused -> DispensaludColors.TextSecondary
        is SyncVisualState.Conflicts -> DispensaludColors.Warning
        SyncVisualState.Syncing -> DispensaludColors.Primary
        is SyncVisualState.PendingChanges -> DispensaludColors.Warning
        is SyncVisualState.SyncError -> DispensaludColors.Error
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (state) {
            SyncVisualState.Synced, SyncVisualState.Paused, is SyncVisualState.Conflicts -> Icon(
                Icons.Outlined.Sync, null, tint=color, modifier=Modifier.size(16.dp))
            SyncVisualState.Syncing -> CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = color,
            )
            is SyncVisualState.PendingChanges -> Icon(
                Icons.Outlined.CloudUpload,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(16.dp),
            )
            is SyncVisualState.SyncError -> Icon(
                Icons.Outlined.SyncProblem,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(text = label, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SyncingBadge(modifier: Modifier = Modifier) {
    SyncStatusBadge(SyncVisualState.Syncing, modifier)
}

@Composable
fun PendingChangesBadge(pendingCount: Int? = null, modifier: Modifier = Modifier) {
    SyncStatusBadge(SyncVisualState.PendingChanges(pendingCount), modifier)
}

@Composable
fun SyncErrorBadge(detail: String? = null, modifier: Modifier = Modifier) {
    SyncStatusBadge(SyncVisualState.SyncError(detail), modifier)
}

/**
 * Tarjeta/aviso reutilizable de estado de sincronización con detalle y acción opcional de reintento.
 * No se conecta a booleanos ficticios; se enlaza cuando el ViewModel exponga el contrato real.
 */
@Composable
fun SyncStatusBanner(
    state: SyncVisualState,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    val (title, detail, color, icon) = when (state) {
        SyncVisualState.Synced -> SyncBannerSpec("Sincronizado", "Cambios confirmados por Firestore. Se comprueban novedades con la app abierta.", DispensaludColors.Success, Icons.Outlined.Sync)
        SyncVisualState.Paused -> SyncBannerSpec("Sincronización en pausa", "Aún no se ha confirmado una sincronización de esta sesión. Se reanuda con la app abierta.", DispensaludColors.TextSecondary, Icons.Outlined.Sync)
        is SyncVisualState.Conflicts -> SyncBannerSpec("${state.count} conflictos por revisar", "Hay versiones distintas. Revisa los valores antes de elegir cuál conservar.", DispensaludColors.Warning, Icons.Outlined.SyncProblem)
        SyncVisualState.Syncing -> SyncBannerSpec(
            title = stringResource(R.string.sync_state_syncing),
            detail = stringResource(R.string.sync_state_syncing_detail),
            color = DispensaludColors.Primary,
            icon = Icons.Outlined.Sync,
        )
        is SyncVisualState.PendingChanges -> SyncBannerSpec(
            title = stringResource(R.string.sync_state_pending),
            detail = stringResource(R.string.sync_state_pending_detail),
            color = DispensaludColors.Warning,
            icon = Icons.Outlined.CloudUpload,
        )
        is SyncVisualState.SyncError -> SyncBannerSpec(
            title = stringResource(R.string.sync_state_error),
            detail = state.detail?.takeIf { it.isNotBlank() } ?: stringResource(R.string.sync_state_error_detail),
            color = DispensaludColors.Error,
            icon = Icons.Outlined.SyncProblem,
        )
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(14.dp)
            .semantics {
                liveRegion = if (state is SyncVisualState.SyncError) LiveRegionMode.Assertive else LiveRegionMode.Polite
            },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state is SyncVisualState.Syncing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = color,
                )
            } else {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = DispensaludColors.TextPrimary)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = DispensaludColors.TextSecondary)
            }
        }
        if (state !is SyncVisualState.Syncing && onRetry != null) {
            SecondaryButton(
                text = stringResource(R.string.action_retry),
                onClick = onRetry,
                icon = Icons.Outlined.Refresh,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private data class SyncBannerSpec(
    val title: String,
    val detail: String,
    val color: Color,
    val icon: ImageVector,
)
