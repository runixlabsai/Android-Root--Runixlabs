package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.IdempotentTaskEntity
import com.example.device.AdaptiveTuningPlan
import com.example.mcp.McpAuditEntry
import com.example.ui.components.ExpandableSectionCard
import com.example.ui.components.LogSource
import com.example.ui.components.PageHeader
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusBadge
import com.example.ui.components.buildUnifiedLogs
import com.example.ui.components.formatLogTime
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.AccentPeriwinkle
import com.example.ui.theme.CodeGreen
import com.example.ui.theme.CoralRed
import com.example.ui.theme.DarkAccentText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.TerminalConsoleBg
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuditLogScreen(
    tasks: List<IdempotentTaskEntity>,
    tuningPlan: AdaptiveTuningPlan?,
    mcpAuditLog: List<McpAuditEntry> = emptyList(),
    daemonLogLines: List<String> = emptyList(),
    systemLogLines: List<String> = emptyList(),
    isLoadingDaemonLogs: Boolean = false,
    localAiAnalysis: String? = null,
    isAnalyzingLog: Boolean = false,
    onRefreshDaemonLogs: () -> Unit = {},
    onAnalyzeLogWithLocalLlama: (String) -> Unit = {},
    onClearLocalAiAnalysis: () -> Unit = {},
    auditVerification: com.example.mcp.AuditChainVerification? = null,
    onVerifyAuditChain: () -> Unit = {},
    onExportRedactedDiagnostics: () -> Unit = {},
    onResetTasks: () -> Unit,
    onCopyAudit: (String) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onExportEncryptedJson: () -> Unit = {},
    onImportEncryptedJson: () -> Unit = {},
    onExportDiagnostics: () -> Unit = {},
    onExportMarkdown: () -> Unit,
    dynamicColorEnabled: Boolean = false,
    onToggleDynamicColor: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val executedTasks = tasks.filter { it.executionCount > 0 }
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }
    val mmapLabel = tuningPlan?.sqliteMmapMb?.let { "${it}MB mmap" } ?: "auto mmap"

    var showLiveLogs by remember { mutableStateOf(false) }
    var selectedSource by remember { mutableStateOf(LogSource.ALL) }
    var logSearch by remember { mutableStateOf("") }

    val unifiedLogs = remember(tasks, mcpAuditLog, daemonLogLines, systemLogLines) {
        buildUnifiedLogs(tasks, mcpAuditLog, daemonLogLines, systemLogLines)
    }
    val filteredLogs = remember(unifiedLogs, selectedSource, logSearch) {
        unifiedLogs.filter { line ->
            (selectedSource == LogSource.ALL || line.source == selectedSource) &&
                (logSearch.isBlank() || line.message.contains(logSearch, ignoreCase = true))
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            PageHeader(
                title = "Audit & Backup",
                subtitle = "${executedTasks.size} recorded runs • SQLite WAL ($mmapLabel)",
                trailing = {
                    IconButton(
                        onClick = onResetTasks,
                        modifier = Modifier.testTag("clear_audit_button")
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Reset audit log",
                            tint = TextSecondary
                        )
                    }
                }
            )
        }

        item {
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Material You Dynamic Color", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            text = if (dynamicColorEnabled) "Using wallpaper palette (Android 12+)" else "Using Obsidian / Periwinkle signature palette",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = dynamicColorEnabled,
                        onCheckedChange = onToggleDynamicColor,
                        colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen),
                        modifier = Modifier.testTag("dynamic_color_toggle_switch")
                    )
                }
            }
        }

        item {
            SoftCard {
                Text(
                    text = "Backup & Export",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Text(
                    text = "Save or restore tasks and audit history using Android's system file picker.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onExportJson,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("export_json_bundle_button")
                    ) {
                        Text("Export JSON", color = AccentIceBlue, style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onImportJson,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("import_json_bundle_button")
                    ) {
                        Text("Import JSON", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onExportMarkdown,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("export_markdown_audit_button")
                    ) {
                        Text("Markdown", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onExportEncryptedJson,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("export_encrypted_bundle_button")
                    ) {
                        Text("Export Encrypted", color = MintGreen, style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onImportEncryptedJson,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("import_encrypted_bundle_button")
                    ) {
                        Text("Import Encrypted", color = MintGreen, style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onExportDiagnostics,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("export_diagnostics_button")
                    ) {
                        Text("Diagnostics", color = SafetyAmber, style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onExportRedactedDiagnostics,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("export_redacted_diagnostics_button")
                    ) {
                        Text("Redacted Report", color = AccentPeriwinkle, style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onVerifyAuditChain,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("audit_verify_chain_button")
                    ) {
                        val valid = auditVerification?.isValid != false
                        Text(
                            text = if (valid) "Verify Chain" else "Chain Broken!",
                            color = if (valid) MintGreen else CoralRed,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val report = buildString {
                                appendLine("=== ANDROID-ROOT--RUNIXLABS AUDIT REPORT ===")
                                appendLine("Generated: ${dateFormat.format(Date())}")
                                appendLine("Total Records: ${executedTasks.size}")
                                appendLine()
                                for (t in executedTasks) {
                                    appendLine("Task: ${t.title}")
                                    appendLine("Key: ${t.idempotencyKey}")
                                    appendLine("Status: ${t.status}")
                                    appendLine("Executions: ${t.executionCount}")
                                    appendLine("Last Run: ${if (t.lastExecutedAt > 0) dateFormat.format(Date(t.lastExecutedAt)) else "N/A"}")
                                    appendLine("Log:\n${t.outputLog}")
                                    appendLine("----------------------------------------")
                                }
                            }
                            onCopyAudit(report)
                        },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("copy_audit_report_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Progressive disclosure: Live unified ANSI-stripped log viewer
        item {
            ExpandableSectionCard(
                title = "Live Log Viewer",
                subtitle = "${filteredLogs.size} line(s) • Search & filter Tasks, MCP, Daemons",
                icon = Icons.Default.Terminal,
                iconTint = MintGreen,
                expanded = showLiveLogs,
                onToggle = { showLiveLogs = !showLiveLogs },
                toggleTestTag = "toggle_live_log_viewer_card"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = logSearch,
                        onValueChange = { logSearch = it },
                        placeholder = { Text("Search logs…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("live_log_search_input")
                    )
                    OutlinedButton(
                        onClick = onRefreshDaemonLogs,
                        enabled = !isLoadingDaemonLogs,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("refresh_daemon_logs_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isLoadingDaemonLogs) "…" else "Tail", color = AccentIceBlue, fontSize = 12.sp)
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LogSource.entries.forEach { source ->
                        FilterChip(
                            selected = selectedSource == source,
                            onClick = { selectedSource = source },
                            label = { Text(source.label, fontSize = 11.sp) },
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentPeriwinkle.copy(alpha = 0.25f),
                                selectedLabelColor = AccentIceBlue
                            ),
                            modifier = Modifier.testTag("log_filter_${source.name.lowercase()}")
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(TerminalConsoleBg)
                        .padding(12.dp)
                ) {
                    if (filteredLogs.isEmpty()) {
                        Text(
                            text = "No matching log entries.",
                            color = TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            filteredLogs.take(40).forEach { entry ->
                                val tint = when (entry.level) {
                                    "ERR" -> CoralRed
                                    "WARN" -> SafetyAmber
                                    "OK" -> CodeGreen
                                    else -> TextSecondary
                                }
                                Text(
                                    text = "${formatLogTime(entry.timestampMillis)} [${entry.source.label}] ${entry.message}",
                                    color = tint,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            val snippet = filteredLogs.take(25).joinToString("\n") {
                                "[${it.source.label}] ${it.message}"
                            }
                            onAnalyzeLogWithLocalLlama(snippet)
                        },
                        enabled = !isAnalyzingLog && filteredLogs.isNotEmpty(),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("analyze_logs_local_llama_button")
                    ) {
                        Text(
                            text = if (isAnalyzingLog) "Analyzing locally…" else "Ask Local llama-server",
                            color = MintGreen,
                            fontSize = 12.sp
                        )
                    }
                    if (!localAiAnalysis.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = onClearLocalAiAnalysis,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("clear_local_ai_analysis_button")
                        ) {
                            Text("Clear", color = TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
                if (!localAiAnalysis.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(TerminalConsoleBg)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = localAiAnalysis,
                            color = AccentIceBlue,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.testTag("local_ai_analysis_output")
                        )
                    }
                }
            }
        }

        if (executedTasks.isEmpty()) {
            item {
                SoftCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp, horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Default.History,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "No Runs Recorded Yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Run a task from the Tasks tab or apply a tweak on Tune to build your audit trail.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(executedTasks, key = { it.idempotencyKey }) { task ->
                SoftCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = task.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "${task.executionCount}x • ${task.idempotencyKey}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentIceBlue,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusBadge(status = task.status)
                    }

                    if (task.lastExecutedAt > 0) {
                        Text(
                            text = dateFormat.format(Date(task.lastExecutedAt)),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    if (task.outputLog.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(TerminalConsoleBg)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = task.outputLog,
                                color = CodeGreen,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}
