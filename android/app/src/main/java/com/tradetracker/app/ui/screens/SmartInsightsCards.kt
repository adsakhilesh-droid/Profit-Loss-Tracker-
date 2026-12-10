package com.tradetracker.app.ui.screens

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tradetracker.app.domain.ClaudeSummary
import com.tradetracker.app.domain.InsightTone
import com.tradetracker.app.domain.SmartInsights
import com.tradetracker.app.domain.TaxEngine
import com.tradetracker.app.ui.components.Muted
import com.tradetracker.app.ui.components.SectionCard
import com.tradetracker.app.ui.theme.LocalPnl

/** Tips worked out on the phone from the user's trades. Free and offline. */
@Composable
fun SmartInsightsCard(e: TaxEngine, year: Int, basis: String, onAskClaude: () -> Unit) {
    val list = remember(e, year, basis) { SmartInsights.build(e, year, basis) }
    var all by rememberSaveable { mutableStateOf(false) }
    val pnl = LocalPnl.current
    SectionCard(
        "Smart insights",
        subtitle = "Worked out on your phone · free and offline",
        trailing = { Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
    ) {
        if (list.isEmpty()) {
            Muted("Add a few more trades this year and tips about your patterns will show up here.")
        } else {
            val shown = if (all) list else list.take(4)
            shown.forEach { ins ->
                val (icon, tint) = when (ins.tone) {
                    InsightTone.GOOD -> Icons.AutoMirrored.Filled.TrendingUp to pnl.profit
                    InsightTone.BAD -> Icons.AutoMirrored.Filled.TrendingDown to pnl.loss
                    InsightTone.TAX -> Icons.Filled.Receipt to pnl.warn
                    InsightTone.INFO -> Icons.Filled.Lightbulb to MaterialTheme.colorScheme.primary
                }
                InsightRow(icon, tint, ins.title, ins.body)
            }
            if (list.size > 4) {
                TextButton(onClick = { all = !all }) { Text(if (all) "Show fewer" else "Show all ${list.size}") }
            }
        }
        FilledTonalButton(onClick = onAskClaude, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Ask Claude about my trades")
        }
    }
}

@Composable
private fun InsightRow(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, title: String, body: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.size(2.dp))
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Lets the user check the summary, then copies it and hands it to the Claude app,
 * so they ask under their own Claude plan. No API key, no cost.
 */
@Composable
fun AskClaudeDialog(e: TaxEngine, year: Int, basis: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var includeTrades by rememberSaveable { mutableStateOf(true) }
    var question by rememberSaveable { mutableStateOf("") }
    val text = remember(e, year, basis, includeTrades, question) { ClaudeSummary.build(e, year, basis, includeTrades, question) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.AutoAwesome, contentDescription = null) },
        title = { Text("Ask Claude") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Copies a summary of $year and opens Claude, so you can ask under your own Claude plan at no extra cost. Nothing leaves your phone until you send it there.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = question, onValueChange = { question = it },
                    label = { Text("Your question (optional)") },
                    placeholder = { Text("e.g. Why do I lose on Fridays?") },
                    modifier = Modifier.fillMaxWidth(), maxLines = 3,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Include trade names", style = MaterialTheme.typography.bodyMedium)
                        Text("Notes, tags and brokers are never included", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = includeTrades, onCheckedChange = { includeTrades = it })
                }
                Text("Preview", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(
                    Modifier.fillMaxWidth().heightIn(max = 180.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp)
                        .verticalScroll(rememberScrollState()),
                ) { Text(text, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(onClick = { openInClaude(context, text); onDismiss() }) { Text("Copy & open Claude") }
        },
        dismissButton = {
            TextButton(onClick = { copy(context, text); Toast.makeText(context, "Summary copied", Toast.LENGTH_SHORT).show(); onDismiss() }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy only")
            }
        },
    )
}

private const val CLAUDE_PACKAGE = "com.anthropic.claude"

private fun copy(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Trade summary", text))
}

/**
 * Copies the summary, then tries, in order: sharing it straight into the Claude app,
 * opening the Claude app, and claude.ai in the browser with the text filled in.
 */
fun openInClaude(context: Context, text: String) {
    copy(context, text)
    val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        .setPackage(CLAUDE_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (start(context, share)) {
        Toast.makeText(context, "Summary copied. If Claude opens empty, paste it.", Toast.LENGTH_LONG).show()
        return
    }
    context.packageManager.getLaunchIntentForPackage(CLAUDE_PACKAGE)?.let {
        if (start(context, it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
            Toast.makeText(context, "Summary copied. Paste it into a new chat.", Toast.LENGTH_LONG).show()
            return
        }
    }
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/new?q=" + Uri.encode(text)))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (start(context, web)) {
        Toast.makeText(context, "Summary copied. If the chat opens empty, paste it.", Toast.LENGTH_LONG).show()
    } else {
        Toast.makeText(context, "Summary copied. Open Claude and paste it.", Toast.LENGTH_LONG).show()
    }
}

private fun start(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent); true
} catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
