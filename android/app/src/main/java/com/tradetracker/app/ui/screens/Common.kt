@file:OptIn(ExperimentalMaterial3Api::class)

package com.tradetracker.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import com.tradetracker.app.ui.ScreenContext
import com.tradetracker.app.ui.components.NumberField
import com.tradetracker.app.ui.components.toAmount
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs

/** Money text that counts up/down to its new value. */
@Composable
fun AnimatedMoney(value: Double, format: (Double) -> String, style: TextStyle, color: Color, modifier: Modifier = Modifier, arrow: Boolean = false) {
    // Counts up from zero the first time it appears, then glides between values.
    // Swiping back to a tab shows the number straight away instead of counting up again.
    val target = value.toFloat()
    var played by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val anim = remember { androidx.compose.animation.core.Animatable(if (played) target else 0f) }
    androidx.compose.runtime.LaunchedEffect(target) {
        anim.animateTo(target, tween(1100, easing = androidx.compose.animation.core.EaseOutCubic))
        played = true
    }
    val shown = if (!anim.isRunning && abs(anim.value - target) < 0.01f) value else anim.value.toDouble()
    // ▲ for profit, ▼ for loss, so the direction reads at a glance (not only by colour)
    val prefix = if (!arrow || abs(value) < 0.005) "" else if (value > 0) "▲ " else "▼ "
    Text(prefix + format(shown), style = style, color = color, modifier = modifier, maxLines = 1)
}

@Composable
fun YearPicker(ctx: ScreenContext) {
    val year by ctx.vm.year.collectAsState()
    var open by remember { mutableStateOf(false) }
    val now = LocalDate.now().year
    val ys = ctx.data.trades.mapNotNull { it.date.take(4).toIntOrNull() }
    val lo = minOf(now - 4, ys.minOrNull() ?: now)
    val hi = maxOf(now + 1, ys.maxOrNull() ?: now)
    Box {
        TextButton(onClick = { open = true }) {
            Text(year.toString())
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose year")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (hi downTo lo).forEach { y ->
                DropdownMenuItem(text = { Text(y.toString()) }, onClick = { ctx.vm.year.value = y; open = false })
            }
        }
    }
}

@Composable
fun BasisToggle(ctx: ScreenContext, modifier: Modifier = Modifier) {
    val basis = ctx.data.settings.basis
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        listOf("net" to "After tax", "gross" to "Before tax").forEachIndexed { i, (k, l) ->
            SegmentedButton(
                selected = basis == k,
                onClick = { ctx.vm.updateSettings { it.copy(basis = k) } },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
            ) { Text(l) }
        }
    }
}

@Composable
fun DatePickerButton(label: String, date: String, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.material3.OutlinedButton(onClick = { open = true }, modifier = modifier) {
        Text("$label  $date")
    }
    if (open) {
        val initial = runCatching { LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
        val state = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

/** Small dialog with one or more number fields. Values are passed back as text. */
@Composable
fun NumberDialog(
    title: String,
    fields: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onConfirm: (List<Double?>) -> Unit,
    note: String? = null,
) {
    var values by remember { mutableStateOf(fields.map { it.second }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (note != null) Text(note)
                fields.forEachIndexed { i, (label, _) ->
                    NumberField(label, values[i], { v -> values = values.toMutableList().also { it[i] = v } })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(values.map { it.toAmount() }) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

fun Double.plain(): String = if (this == Math.floor(this) && abs(this) < 1e12) this.toLong().toString() else this.toString()
