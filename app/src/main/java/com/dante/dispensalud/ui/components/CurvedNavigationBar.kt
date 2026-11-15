package com.dante.dispensalud.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.dante.dispensalud.ui.theme.DispensaludColors
import kotlin.math.min

/** Pestaña visual de la barra inferior. La ruta y la selección viven en la capa de navegación. */
@Immutable
data class CurvedNavItem(val label: String, val icon: ImageVector)

object CurvedNavigationBarDefaults {
    /** Alto del cuerpo de la barra, bajo el borde superior. */
    val BarHeight: Dp = 64.dp
    /** Elevación de la curva sobre el borde superior. */
    val BumpHeight: Dp = 14.dp
    /** Margen sobre la cima de la curva para que el trazo y su brillo no se recorten. */
    val GlowSpace: Dp = 6.dp
    val HorizontalPadding: Dp = 8.dp
    val MaxContentWidth: Dp = 640.dp
    val MaxBumpHalfWidth: Dp = 56.dp
    /** Distancia mínima entre el pie de la curva y el borde de la pantalla. */
    val EdgeMargin: Dp = 2.dp
    val IconLift: Dp = 13.dp
}

/** Centro y semiancho de la curva, en píxeles del lienzo (siempre de izquierda a derecha). */
internal data class BumpGeometry(val centerX: Float, val halfWidth: Float) {
    val startX: Float get() = centerX - halfWidth
    val endX: Float get() = centerX + halfWidth
}

/**
 * Calcula la curva para una posición visual (puede ser fraccionaria durante la animación).
 * El semiancho se reduce cerca de los extremos para que la curva nunca salga del lienzo.
 */
internal fun bumpGeometry(
    width: Float,
    contentStart: Float,
    contentEnd: Float,
    itemCount: Int,
    position: Float,
    maxHalfWidth: Float,
    edgeMargin: Float,
): BumpGeometry {
    require(itemCount > 0) { "La barra necesita al menos una pestaña" }
    val itemWidth = (contentEnd - contentStart) / itemCount
    val center = contentStart + (position.coerceIn(0f, itemCount - 1f) + 0.5f) * itemWidth
    val desired = min(itemWidth * 0.6f, maxHalfWidth)
    val half = minOf(desired, center - edgeMargin, width - edgeMargin - center).coerceAtLeast(0f)
    return BumpGeometry(center, half)
}

/** Índice que ocupa la pestaña en pantalla: en RTL el Row coloca la primera a la derecha. */
internal fun visualIndex(index: Int, itemCount: Int, layoutDirection: LayoutDirection): Int =
    if (layoutDirection == LayoutDirection.Rtl) itemCount - 1 - index else index

/**
 * Barra inferior oscura con una línea cian que se eleva alrededor de la pestaña activa.
 * La forma se dibuja con [Canvas] y [Path]; [selectedIndex] = -1 oculta la curva.
 */
@Composable
fun CurvedNavigationBar(
    items: List<CurvedNavItem>,
    selectedIndex: Int,
    onItemSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = DispensaludColors.NavAccent,
    inactive: Color = DispensaludColors.NavInactive,
) {
    require(items.isNotEmpty()) { "La barra necesita al menos una pestaña" }
    val defaults = CurvedNavigationBarDefaults
    val layoutDirection = LocalLayoutDirection.current
    val density = LocalDensity.current
    val insets = WindowInsets.navigationBars.union(WindowInsets.displayCutout)
    val insetLeft = insets.getLeft(density, layoutDirection).toFloat()
    val insetRight = insets.getRight(density, layoutDirection).toFloat()

    var lastVisual by remember { mutableIntStateOf(0) }
    if (selectedIndex in items.indices) lastVisual = visualIndex(selectedIndex, items.size, layoutDirection)
    val position by animateFloatAsState(
        targetValue = lastVisual.toFloat(),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "curvePosition",
    )
    val curveAlpha by animateFloatAsState(
        targetValue = if (selectedIndex in items.indices) 1f else 0f,
        animationSpec = tween(280),
        label = "curveAlpha",
    )

    Box(modifier.fillMaxWidth()) {
        Canvas(Modifier.matchParentSize()) {
            val available = size.width - insetLeft - insetRight
            val content = min(available, defaults.MaxContentWidth.toPx())
            val padding = defaults.HorizontalPadding.toPx()
            val start = insetLeft + (available - content) / 2f + padding
            val geometry = bumpGeometry(
                width = size.width,
                contentStart = start,
                contentEnd = start + content - 2 * padding,
                itemCount = items.size,
                position = position,
                maxHalfWidth = defaults.MaxBumpHalfWidth.toPx(),
                edgeMargin = defaults.EdgeMargin.toPx(),
            )
            drawCurvedBar(geometry, accent, curveAlpha)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(top = defaults.GlowSpace),
            contentAlignment = Alignment.TopCenter,
        ) {
            Row(
                Modifier
                    .widthIn(max = defaults.MaxContentWidth)
                    .fillMaxWidth()
                    .height(defaults.BumpHeight + defaults.BarHeight)
                    .padding(horizontal = defaults.HorizontalPadding)
                    .selectableGroup(),
            ) {
                items.forEachIndexed { index, item ->
                    CurvedNavItemView(item, index == selectedIndex, { onItemSelected(index) }, accent, inactive)
                }
            }
        }
    }
}

@Composable
private fun RowScope.CurvedNavItemView(
    item: CurvedNavItem,
    selected: Boolean,
    onClick: () -> Unit,
    accent: Color,
    inactive: Color,
) {
    val color by animateColorAsState(if (selected) accent else inactive, tween(320), label = "tabColor")
    val lift by animateDpAsState(
        targetValue = if (selected) -CurvedNavigationBarDefaults.IconLift else 0.dp,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
        label = "tabLift",
    )
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(
                selected = selected,
                interactionSource = null,
                indication = ripple(bounded = false, radius = 36.dp, color = accent),
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(top = CurvedNavigationBarDefaults.BumpHeight, start = 2.dp, end = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            item.icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.offset { IntOffset(0, lift.roundToPx()) }.size(24.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            item.label,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Curva tipo campana con tangentes horizontales en los pies y en la cima. */
private fun Path.bump(geometry: BumpGeometry, base: Float, apex: Float) {
    val c = geometry.centerX
    val h = geometry.halfWidth
    cubicTo(c - h * 0.45f, base, c - h * 0.55f, apex, c, apex)
    cubicTo(c + h * 0.55f, apex, c + h * 0.45f, base, c + h, base)
}

private fun DrawScope.drawCurvedBar(geometry: BumpGeometry, accent: Color, curveAlpha: Float) {
    val defaults = CurvedNavigationBarDefaults
    val apex = defaults.GlowSpace.toPx()
    val base = apex + defaults.BumpHeight.toPx()
    val hasBump = geometry.halfWidth > 0f

    val outline = Path().apply {
        moveTo(0f, base)
        if (hasBump) {
            lineTo(geometry.startX, base)
            bump(geometry, base, apex)
        }
        lineTo(size.width, base)
    }
    val body = Path().apply {
        addPath(outline)
        lineTo(size.width, size.height)
        lineTo(0f, size.height)
        close()
    }

    drawPath(
        body,
        Brush.verticalGradient(
            listOf(DispensaludColors.NavSurfaceTop, DispensaludColors.NavSurfaceBottom),
            startY = apex,
            endY = size.height,
        ),
    )
    // Brillo azul discreto bajo la pestaña activa, recortado a la forma de la barra.
    if (hasBump && curveAlpha > 0f) {
        clipPath(body) {
            drawCircle(
                Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.16f * curveAlpha), Color.Transparent),
                    center = Offset(geometry.centerX, base),
                    radius = geometry.halfWidth * 1.2f,
                ),
                radius = geometry.halfWidth * 1.2f,
                center = Offset(geometry.centerX, base),
            )
        }
    }
    // Borde fino de toda la barra con un halo azul muy tenue.
    drawPath(outline, accent.copy(alpha = 0.06f), style = Stroke(width = 4.dp.toPx()))
    drawPath(outline, DispensaludColors.NavBorder, style = Stroke(width = 1.dp.toPx()))

    if (!hasBump || curveAlpha <= 0f) return
    val curve = Path().apply {
        moveTo(geometry.startX, base)
        bump(geometry, base, apex)
    }
    fun curveBrush(alpha: Float) = Brush.horizontalGradient(
        0f to accent.copy(alpha = 0f),
        0.22f to accent.copy(alpha = alpha * curveAlpha),
        0.78f to accent.copy(alpha = alpha * curveAlpha),
        1f to accent.copy(alpha = 0f),
        startX = geometry.startX,
        endX = geometry.endX,
    )
    drawPath(curve, curveBrush(0.10f), style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round))
    drawPath(curve, curveBrush(0.22f), style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round))
    drawPath(curve, curveBrush(1f), style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
}
