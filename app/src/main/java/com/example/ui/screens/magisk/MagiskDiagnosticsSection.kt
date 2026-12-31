package com.example.ui.screens.magisk

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.root.IntegrityAndPartitionTool
import com.example.root.IntegrityCheckItem
import com.example.root.IntegrityLevel
import com.example.root.MagiskStatus
import com.example.root.SelinuxAvcDecoder
import com.example.ui.components.ExpandableSectionCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.AccentPeriwinkle
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.CodeGreen
import com.example.ui.theme.CoralRed
import com.example.ui.theme.DarkAccentText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.TerminalConsoleBg
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MagiskHooksCard(
    magiskStatus: MagiskStatus,
    magiskBootScript: String,
    postFsDataTemplate: String,
    sepolicyTemplate: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onInstallServiceDHook: () -> Unit,
    onRemoveServiceDHook: () -> Unit,
    onInstallPostFsDataHook: () -> Unit,
    onRemovePostFsDataHook: () -> Unit,
    onInspectScript: (String, String) -> Unit
) {
    ExpandableSectionCard(
        title = "Boot Hooks & SELinux",
        subtitle = "service.d: ${if (magiskStatus.isBootHookInstalled) "ON" else "OFF"} • post-fs-data.d: ${if (magiskStatus.isPostFsDataHookInstalled) "ON" else "OFF"}",
        icon = Icons.Default.Terminal,
        iconTint = AccentIceBlue,
        expanded = expanded,
        onToggle = onToggleExpanded,
        toggleTestTag = "magisk_toggle_hooks_card"
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = if (magiskStatus.isBootHookInstalled) onRemoveServiceDHook else onInstallServiceDHook,
                enabled = magiskStatus.isRootGranted,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (magiskStatus.isBootHookInstalled) CoralRed else MintGreen,
                    contentColor = DarkAccentText
                ),
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_serviced_hook_button")
            ) {
                Text(if (magiskStatus.isBootHookInstalled) "Remove service.d" else "Install service.d", fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = if (magiskStatus.isPostFsDataHookInstalled) onRemovePostFsDataHook else onInstallPostFsDataHook,
                enabled = magiskStatus.isRootGranted,
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_pfd_hook_button")
            ) {
                Text(
                    text = if (magiskStatus.isPostFsDataHookInstalled) "Remove post-fs-data" else "Install post-fs-data",
                    color = if (magiskStatus.isPostFsDataHookInstalled) CoralRed else AccentIceBlue
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = { onInspectScript("service.d Boot Hook", magiskBootScript) },
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Preview service.d", color = TextPrimary, fontSize = 12.sp) }
            OutlinedButton(
                onClick = { onInspectScript("post-fs-data.d Template", postFsDataTemplate) },
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Preview post-fs-data", color = TextPrimary, fontSize = 12.sp) }
            OutlinedButton(
                onClick = { onInspectScript("Magisk sepolicy.rule Template", sepolicyTemplate) },
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("sepolicy.rule", color = SafetyAmber, fontSize = 12.sp) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MagiskToolsCard(
    magiskStatus: MagiskStatus,
    resetPropResult: String?,
    magiskDbOutput: List<String>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onReadResetProp: (String) -> Unit,
    onSetResetProp: (String, String, Boolean, Boolean) -> Unit,
    onConfirmDeleteProp: (String) -> Unit,
    onQueryMagiskDb: (String) -> Unit
) {
    var propNameInput by remember { mutableStateOf("ro.boot.verifiedbootstate") }
    var propValueInput by remember { mutableStateOf("") }
    var propNoTrigger by remember { mutableStateOf(true) }
    var propPersistent by remember { mutableStateOf(false) }
    var sqlQueryInput by remember { mutableStateOf("SELECT * FROM settings;") }

    ExpandableSectionCard(
        title = "resetprop & magisk.db Inspector",
        subtitle = "Read-only SQLite guard • Sanitized property edits",
        icon = Icons.Default.Tune,
        iconTint = AccentPeriwinkle,
        expanded = expanded,
        onToggle = onToggleExpanded,
        toggleTestTag = "magisk_toggle_tools_card"
    ) {
        Text("resetprop", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        OutlinedTextField(
            value = propNameInput,
            onValueChange = { propNameInput = it },
            label = { Text("Property Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("magisk_prop_name_input")
        )
        OutlinedTextField(
            value = propValueInput,
            onValueChange = { propValueInput = it },
            label = { Text("New Value (for Set)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("magisk_prop_value_input")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = propNoTrigger, onCheckedChange = { propNoTrigger = it }, modifier = Modifier.testTag("magisk_prop_notrigger_switch"))
                Spacer(Modifier.width(4.dp))
                Text("-n (no trigger)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = propPersistent, onCheckedChange = { propPersistent = it }, modifier = Modifier.testTag("magisk_prop_persist_switch"))
                Spacer(Modifier.width(4.dp))
                Text("-p (persist)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = { onReadResetProp(propNameInput) },
                enabled = magiskStatus.isRootGranted && propNameInput.isNotBlank(),
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_prop_read_button")
            ) { Text("Read", color = AccentIceBlue) }
            Button(
                onClick = { onSetResetProp(propNameInput, propValueInput, propNoTrigger, propPersistent) },
                enabled = magiskStatus.isRootGranted && propNameInput.isNotBlank() && propValueInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = AccentPeriwinkle, contentColor = DarkAccentText),
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_prop_set_button")
            ) { Text("Set", fontWeight = FontWeight.SemiBold) }
            OutlinedButton(
                onClick = { onConfirmDeleteProp(propNameInput) },
                enabled = magiskStatus.isRootGranted && propNameInput.isNotBlank(),
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_prop_delete_button")
            ) { Text("Delete", color = CoralRed) }
        }
        if (resetPropResult != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(TerminalConsoleBg)
                    .padding(10.dp)
            ) {
                Text(resetPropResult, color = CodeGreen, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        }

        Spacer(Modifier.width(4.dp))
        Text("magisk.db (Read-Only SELECT)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("settings", "policies", "denylist").forEach { table ->
                FilterChip(
                    selected = false,
                    onClick = { sqlQueryInput = "SELECT * FROM $table;" },
                    label = { Text(table, fontSize = 11.sp) },
                    modifier = Modifier.testTag("magisk_db_chip_$table")
                )
            }
        }
        OutlinedTextField(
            value = sqlQueryInput,
            onValueChange = { sqlQueryInput = it },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("magisk_db_sql_input")
        )
        OutlinedButton(
            onClick = { onQueryMagiskDb(sqlQueryInput) },
            enabled = magiskStatus.isRootGranted && sqlQueryInput.isNotBlank(),
            shape = RoundedCornerShape(50),
            modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_db_run_button")
        ) {
            Icon(Icons.Default.Storage, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Run Read-Only Query", color = AccentIceBlue)
        }
        if (magiskDbOutput.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(TerminalConsoleBg)
                    .padding(10.dp)
            ) {
                Text(magiskDbOutput.joinToString("\n"), color = CodeGreen, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MagiskIntegrityAndBackupCard(
    magiskStatus: MagiskStatus,
    integrityChecks: List<IntegrityCheckItem>,
    backupResult: String?,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onRefreshIntegrity: () -> Unit,
    onRequestPartitionBackup: (String) -> Unit
) {
    ExpandableSectionCard(
        title = "Integrity Checks & Partition Backup",
        subtitle = "AVB / signing checks • Safe dd backup to Download/",
        icon = Icons.Default.Security,
        iconTint = MintGreen,
        expanded = expanded,
        onToggle = onToggleExpanded,
        toggleTestTag = "magisk_toggle_integrity_card"
    ) {
        integrityChecks.forEach { item ->
            val dot = when (item.level) {
                IntegrityLevel.PASS -> MintGreen
                IntegrityLevel.WARN -> SafetyAmber
                IntegrityLevel.INFO -> AccentIceBlue
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardSurfaceElevated)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.label, style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontWeight = FontWeight.Medium)
                    Text(item.note, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(label = item.value.take(14), dotColor = dot)
            }
        }

        OutlinedButton(
            onClick = onRefreshIntegrity,
            shape = RoundedCornerShape(50),
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Re-check Properties", color = TextPrimary)
        }

        Text("Back up Boot Partitions (Read-Only dd + SHA-256)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IntegrityAndPartitionTool.BACKUP_PARTITIONS.forEach { part ->
                OutlinedButton(
                    onClick = { onRequestPartitionBackup(part) },
                    enabled = magiskStatus.isRootGranted,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("backup_partition_$part")
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, tint = AccentIceBlue, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Backup $part", color = AccentIceBlue, fontSize = 12.sp)
                }
            }
        }
        if (!backupResult.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(TerminalConsoleBg)
                    .padding(10.dp)
            ) {
                Text(backupResult, color = CodeGreen, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MagiskLogAndAvcCard(
    magiskStatus: MagiskStatus,
    magiskLogLines: List<String>,
    avcLines: List<String>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onRefreshLogs: () -> Unit,
    onCopySepolicy: (String, String) -> Unit,
    onAnalyzeWithLocalLlama: (String) -> Unit
) {
    val generatedPolicy = remember(avcLines) { SelinuxAvcDecoder.generateSepolicyBlock(avcLines) }
    val denialsCount = remember(avcLines) { SelinuxAvcDecoder.parseDenials(avcLines).size }

    ExpandableSectionCard(
        title = "Live magisk.log & AVC Decoder",
        subtitle = "${magiskLogLines.size} log lines • $denialsCount unique AVC rule(s)",
        icon = Icons.Default.Terminal,
        iconTint = SafetyAmber,
        expanded = expanded,
        onToggle = onToggleExpanded,
        toggleTestTag = "magisk_toggle_logs_card"
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = onRefreshLogs,
                enabled = magiskStatus.isRootGranted,
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_refresh_logs_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Capture Logs", color = TextPrimary)
            }
            if (denialsCount > 0) {
                OutlinedButton(
                    onClick = { onCopySepolicy("Generated sepolicy.rule", generatedPolicy) },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_copy_avc_rules_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = MintGreen, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy sepolicy.rule", color = MintGreen)
                }
            }
            if (magiskLogLines.isNotEmpty() || avcLines.isNotEmpty()) {
                OutlinedButton(
                    onClick = {
                        val snippet = (magiskLogLines.takeLast(30) + avcLines.takeLast(20)).joinToString("\n")
                        onAnalyzeWithLocalLlama(snippet)
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_analyze_log_ai_button")
                ) {
                    Text("Analyze w/ Local LLM", color = AccentIceBlue, fontSize = 12.sp)
                }
            }
        }

        if (avcLines.isNotEmpty()) {
            Text("Decoded sepolicy.rule Preview", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(TerminalConsoleBg)
                    .padding(10.dp)
            ) {
                Text(generatedPolicy, color = CodeGreen, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        }

        if (magiskLogLines.isNotEmpty()) {
            Text("magisk.log (tail)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(TerminalConsoleBg)
                    .padding(10.dp)
            ) {
                Text(magiskLogLines.takeLast(30).joinToString("\n"), color = CodeGreen, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            }
        } else {
            Text(
                text = if (magiskStatus.isRootGranted) "Tap 'Capture Logs' to read /cache/magisk.log and SELinux denials." else "Authorize root to read magisk.log and decode AVC denials.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}
