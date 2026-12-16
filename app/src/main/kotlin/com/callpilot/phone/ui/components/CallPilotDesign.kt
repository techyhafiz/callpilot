package com.callpilot.phone.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ui.theme.RelayTextTokens

private val avatarPalette = listOf(
    Color(0xFFBCEAE2) to Color(0xFF005A56),
    Color(0xFFD7E2FF) to Color(0xFF344F92),
    Color(0xFFFFDAD1) to Color(0xFF8D4036),
    Color(0xFFE6DAFC) to Color(0xFF694591),
    Color(0xFFFFE6BE) to Color(0xFF86500D),
    Color(0xFFD6EFD1) to Color(0xFF336432),
)

internal fun avatarColors(name: String) =
    avatarPalette[Math.floorMod(name.trim().hashCode(), avatarPalette.size)]

fun Modifier.callPilotBackground() = background(
    Brush.verticalGradient(
        0f to Color(0xFFE4F5F3),
        0.55f to Color(0xFFF1F6F6),
        1f to Color(0xFFF3F6F7),
    ),
)

/** Scale a set of translucent ribbons to the available diameter, including the small call badge. */
@Composable
fun JarvisOrb(size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size).clip(CircleShape)) {
        val d = this.size.minDimension
        drawCircle(
            Brush.radialGradient(
                listOf(Color.White, Color(0xFFA5F4E7), Color(0xFF45BEBF), Color(0xFF007579), Color(0xFF01414E)),
                center = Offset(d * .32f, d * .10f),
                radius = d,
            ),
        )
        fun ribbon(left: Float, high: Float, low: Float, right: Float, start: Color, end: Color) {
            val wave = Path().apply {
                moveTo(0f, left * d)
                cubicTo(.26f * d, high * d, .65f * d, low * d, d, right * d)
                lineTo(d, d)
                lineTo(0f, d)
                close()
            }
            drawPath(wave, Brush.linearGradient(listOf(start, end), Offset(0f, d * left), Offset(d, d)))
        }
        ribbon(.23f, .14f, .72f, .30f, Color(0xAA009099), Color(0xB3C4FFF9))
        ribbon(.31f, .53f, .21f, .60f, Color(0xCBCCFFF4), Color(0xBF007781))
        ribbon(.36f, .27f, .66f, .28f, Color(0xDA00656E), Color(0xCE35BEBC))
        ribbon(.62f, .65f, .22f, .50f, Color(0xAA86FFF1), Color(0x9D00525A))
        ribbon(.67f, .96f, .28f, .53f, Color(0xA8017D86), Color(0xACB4FFF2))
        ribbon(.82f, 1.12f, .44f, .55f, Color(0x8CA8FFF2), Color(0xCF004F5C))
        drawCircle(Brush.radialGradient(
            listOf(Color.Transparent, Color.Transparent, Color.White.copy(alpha = .47f)),
            radius = d * .51f,
        ))
    }
}

@Composable
fun PilotGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White), content = content)
}

@Composable
fun PilotHeading(title: String, link: String? = null, action: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = RelayTextTokens.titleLg)
        if (link != null) TextButton(onClick = action) { Text(link, style = RelayTextTokens.labelLg) }
    }
}

@Composable
fun PilotRow(
    title: String,
    icon: ImageVector,
    value: String? = null,
    detail: String? = null,
    selected: Boolean? = null,
    divider: Boolean = true,
    action: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected == true) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(role = Role.Button, onClick = action)
            .heightIn(min = 56.dp)
            .padding(horizontal = 15.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, Modifier.size(21.dp), tint = accent)
        Column(Modifier.weight(1f)) {
            Text(title, style = RelayTextTokens.titleMd)
            if (!detail.isNullOrBlank()) Text(detail, style = RelayTextTokens.bodyMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!value.isNullOrBlank()) Text(
            value, Modifier.weight(.90f, fill = false), style = RelayTextTokens.bodyMd,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (selected == null) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
        if (selected == true) Icon(Icons.Outlined.Check, "Selected", Modifier.size(21.dp), tint = accent)
    }
    if (divider) HorizontalDivider(Modifier.padding(start = 48.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(.64f))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PilotSheet(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    RelayModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = RelayTextTokens.headlineLg)
                IconButton(onClick = close) { Icon(Icons.Outlined.Close, "Close") }
            }
            content()
        }
    }
}

internal fun groupedRowShape(first: Boolean, last: Boolean): RoundedCornerShape {
    val top = if (first) 21.dp else 0.dp
    val bottom = if (last) 21.dp else 0.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}
