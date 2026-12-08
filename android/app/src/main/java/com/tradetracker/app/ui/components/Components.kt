@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.tradetracker.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tradetracker.app.domain.Catalog
import com.tradetracker.app.domain.EquityPoint
import com.tradetracker.app.ui.theme.LocalPnl
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Colour for a signed amount: profit colour, loss red, or muted for ~0. */
@Composable
fun pnlColor(v: Double): Color {
    val p = LocalPnl.current
    return when {
        abs(v) < 0.005 -> MaterialTheme.colorScheme.onSurfaceVariant
        v < 0 -> p.loss
        else -> p.profit
    }
}

@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (title != null || trailing != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (title != null) Text(title, style = MaterialTheme.typography.titleMedium)
                        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (trailing != null) trailing()
                }
            }
            content()
        }
    }
}

@Composable
fun MetricTile(
    label: String, value: String, modifier: Modifier = Modifier, color: Color? = null, sub: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null, iconTint: Color? = null,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                val tint = iconTint ?: MaterialTheme.colorScheme.primary
                Box(
                    Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) { androidx.compose.material3.Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp)) }
                Spacer(Modifier.width(10.dp))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, color = color ?: MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!sub.isNullOrEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

data class Metric(
    val label: String, val value: String, val color: Color? = null, val sub: String? = null,
    val icon: androidx.compose.ui.graphics.vector.ImageVector? = null, val iconTint: Color? = null,
)

/** Grid of metric tiles, two per row. */
@Composable
fun MetricGrid(items: List<Metric>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { MetricTile(it.label, it.value, Modifier.weight(1f), it.color, it.sub, it.icon, it.iconTint) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun LineItem(label: String, value: String, valueColor: Color? = null, bold: Boolean = false, sub: String? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.SemiBold else null)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            color = valueColor ?: MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun ProgressBar(fraction: Float, color: Color = MaterialTheme.colorScheme.primary, modifier: Modifier = Modifier) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(700), label = "progress")
    Box(
        modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    ) {
        Box(Modifier.fillMaxWidth(f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(color))
    }
}

@Composable
fun <T> DropdownField(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val text = options.firstOrNull { it.first == selected }?.second ?: ""
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = text, onValueChange = {}, readOnly = true, singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (v, l) ->
                DropdownMenuItem(text = { Text(l) }, onClick = { onSelect(v); open = false })
            }
        }
    }
}

@Composable
fun NumberField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    supporting: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { s -> onChange(s.replace(',', '.').filter { it.isDigit() || it == '.' || it == '-' }) },
        label = { Text(label) },
        singleLine = true,
        readOnly = readOnly,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        supportingText = supporting?.let { { Text(it) } },
        modifier = modifier.fillMaxWidth(),
    )
}

fun String.toAmount(): Double? = replace(',', '.').trim().toDoubleOrNull()

@Composable
fun ChipRow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
}

/** 0 → 1 over [durationMs] the first time a chart appears, to drive its entrance. */
@Composable
fun rememberEntrance(durationMs: Int): Float {
    // Plays once per chart; swiping back to its tab shows it straight away
    var played by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val a = remember { androidx.compose.animation.core.Animatable(if (played) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        a.animateTo(1f, tween(durationMs, easing = androidx.compose.animation.core.LinearEasing))
        played = true
    }
    return a.value
}

/** Monthly bars with an average line. */
@Composable
fun MonthBarChart(values: List<Double>, average: Double?, modifier: Modifier = Modifier) {
    val pnl = LocalPnl.current
    val axis = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val avgColor = MaterialTheme.colorScheme.primary
    val t = rememberEntrance(1200)
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(150.dp)) {
            val maxV = max(0.0, values.maxOrNull() ?: 0.0)
            val minV = min(0.0, values.minOrNull() ?: 0.0)
            val span = (maxV - minV).takeIf { it > 0 } ?: 1.0
            val top = 8f
            val ph = size.height - top - 4f
            val y0 = top + (ph * (maxV / span)).toFloat()
            val n = values.size
            val gap = size.width / (n * 3 + 1)
            val bw = gap * 2
            drawLine(axis, Offset(0f, y0), Offset(size.width, y0), 2f)
            values.forEachIndexed { i, v ->
                val x = gap + i * (bw + gap)
                if (abs(v) < 0.005) {
                    drawRoundRect(axis, Offset(x, y0 - 2f), Size(bw, 4f), CornerRadius(2f))
                } else {
                    // bars spring up one after another
                    val local = ((t - i * 0.035f) / 0.6f).coerceIn(0f, 1f)
                    val h = max(4f, (abs(v) / span * ph).toFloat()) * androidx.compose.animation.core.EaseOutBack.transform(local)
                    val c = if (v > 0) pnl.profit else pnl.loss
                    drawRoundRect(c, Offset(x, if (v > 0) y0 - h else y0), Size(bw, h), CornerRadius(8f))
                }
            }
            if (average != null) {
                val ya = (y0 - average / span * ph).toFloat()
                drawLine(avgColor, Offset(0f, ya), Offset(size.width, ya), 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Catalog.MONTHS.forEach {
                Text(it.take(1), Modifier.weight(1f), fontSize = 11.sp, color = labelColor, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

/** Cumulative P/L line chart. */
@Composable
fun EquityChart(series: List<EquityPoint>, modifier: Modifier = Modifier) {
    val pnl = LocalPnl.current
    val axis = MaterialTheme.colorScheme.outlineVariant
    val last = series.lastOrNull()?.cum ?: 0.0
    val color = if (last >= 0) pnl.profit else pnl.loss
    val anim = androidx.compose.animation.core.FastOutSlowInEasing.transform(rememberEntrance(1300))
    Canvas(modifier.fillMaxWidth().height(140.dp)) {
        if (series.isEmpty()) return@Canvas
        val vals = series.map { it.cum }
        val maxV = max(0.0, vals.max())
        val minV = min(0.0, vals.min())
        val span = (maxV - minV).takeIf { it > 0 } ?: 1.0
        val padT = 8f; val padB = 8f
        val h = size.height - padT - padB
        val y0 = padT + (h * (maxV / span)).toFloat()
        drawLine(axis, Offset(0f, y0), Offset(size.width, y0), 2f)
        val pts = series.mapIndexed { i, p ->
            val x = if (series.size == 1) size.width / 2 else i / (series.size - 1f) * size.width
            val y = padT + (h * ((maxV - p.cum) / span)).toFloat()
            Offset(x, y)
        }
        // The line draws itself from left to right, ending part-way between points for a smooth sweep
        val pos = (pts.size - 1) * anim
        val whole = pos.toInt().coerceIn(0, pts.size - 1)
        val drawn = pts.take(whole + 1).toMutableList()
        if (whole < pts.size - 1) {
            val a = pts[whole]; val b = pts[whole + 1]; val f = pos - whole
            drawn += Offset(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
        }
        val line = Path().apply { drawn.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        val area = Path().apply {
            addPath(line)
            lineTo(drawn.last().x, y0); lineTo(drawn[0].x, y0); close()
        }
        drawPath(area, color.copy(alpha = 0.15f))
        drawPath(line, color, style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun SmallSpacer() = Spacer(Modifier.width(8.dp))
