package com.example.ui.screens.magisk

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.root.MagiskModuleInfo
import com.example.root.MagiskSafetyGuard
import com.example.root.MagiskStatus
import com.example.root.ModuleSnapshot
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MagiskModulesCard(
    magiskStatus: MagiskStatus,
    magiskModules: List<MagiskModuleInfo>,
    moduleSnapshots: List<ModuleSnapshot>,
    isBootloopGuardInstalled: Boolean,
    isLoadingModules: Boolean,
    isInstallingModule: Boolean,
    moduleInstallLog: String?,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onRefreshModules: () -> Unit,
    onToggleModule: (String, Boolean) -> Unit,
    onToggleModuleRemove: (String, Boolean) -> Unit,
    onPickModuleZip: () -> Unit,
    onClearModuleInstallLog: () -> Unit,
    onConfirmRemoveAll: () -> Unit,
    onCaptureSnapshot: (String) -> Unit,
    onRestoreSnapshot: (ModuleSnapshot) -> Unit,
    onToggleBootloopGuard: (Boolean) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var snapshotLabel by remember { mutableStateOf("") }
    val dateFmt = remember { SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()) }

    val filteredModules = remember(magiskModules, searchQuery) {
        if (searchQuery.isBlank()) magiskModules
        else magiskModules.filter {
            it.name.contains(searchQuery, true) ||
                it.id.contains(searchQuery, true) ||
                it.description.contains(searchQuery, true)
        }
    }

    ExpandableSectionCard(
        title = "Modules, Snapshots & Safety Guard",
        subtitle = "${magiskModules.size} installed • ${if (isBootloopGuardInstalled) "Bootguard ON" else "Bootguard OFF"}",
        icon = Icons.Default.Extension,
        iconTint = MintGreen,
        expanded = expanded,
        onToggle = onToggleExpanded,
        toggleTestTag = "magisk_toggle_modules_card"
    ) {
        // Bootloop recovery guard toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (isBootloopGuardInstalled) MintGreen.copy(alpha = 0.08f) else CardSurfaceElevated)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Shield,
                    contentDescription = null,
                    tint = if (isBootloopGuardInstalled) MintGreen else SafetyAmber,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text("Bootloop Recovery Guard", style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Disables modules after 3 failed boots",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
            Switch(
                checked = isBootloopGuardInstalled,
                enabled = magiskStatus.isRootGranted,
                onCheckedChange = onToggleBootloopGuard,
                colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen),
                modifier = Modifier.testTag("magisk_bootloop_guard_switch")
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onPickModuleZip,
                enabled = magiskStatus.isRootGranted && !isInstallingModule,
                colors = ButtonDefaults.buttonColors(containerColor = AccentPeriwinkle, contentColor = DarkAccentText),
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_install_zip_button")
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (isInstallingModule) "Installing…" else "Install .zip", fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onRefreshModules,
                enabled = magiskStatus.isRootGranted && !isLoadingModules,
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_refresh_modules_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Refresh", color = TextPrimary)
            }
            OutlinedButton(
                onClick = onConfirmRemoveAll,
                enabled = magiskStatus.isRootGranted && magiskModules.isNotEmpty(),
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_remove_all_button")
            ) {
                Icon(Icons.Default.Delete, contentDescription = null, tint = CoralRed, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Remove All", color = CoralRed)
            }
        }

        // Module Snapshot & Diff bar
        if (magiskStatus.isRootGranted && magiskModules.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = snapshotLabel,
                    onValueChange = { snapshotLabel = it },
                    placeholder = { Text("Snapshot label (optional)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("module_snapshot_label_input")
                )
                OutlinedButton(
                    onClick = {
                        onCaptureSnapshot(snapshotLabel.ifBlank { "Snapshot ${dateFmt.format(Date())}" })
                        snapshotLabel = ""
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("capture_module_snapshot_button")
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp), tint = AccentIceBlue)
                    Spacer(Modifier.width(4.dp))
                    Text("Save", color = AccentIceBlue, fontSize = 12.sp)
                }
            }

            if (moduleSnapshots.isNotEmpty()) {
                val latest = moduleSnapshots.first()
                val diff = remember(latest, magiskModules) {
                    MagiskSafetyGuard.diffSnapshots(latest, magiskModules)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(TerminalConsoleBg)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.History, contentDescription = null, tint = AccentIceBlue, modifier = Modifier.size(16.dp))
                        Column {
                            Text(latest.label, style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                            Text(diff.summary(), style = MaterialTheme.typography.labelSmall, color = if (diff.hasChanges) SafetyAmber else MintGreen)
                        }
                    }
                    OutlinedButton(
                        onClick = { onRestoreSnapshot(latest) },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("restore_module_snapshot_button")
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null, tint = MintGreen, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Restore", color = MintGreen, fontSize = 11.sp)
                    }
                }
            }
        }

        if (moduleInstallLog != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(TerminalConsoleBg)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(moduleInstallLog, color = CodeGreen, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                OutlinedButton(
                    onClick = onClearModuleInstallLog,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Dismiss Log", color = TextSecondary, fontSize = 11.sp)
                }
            }
        }

        if (magiskModules.isNotEmpty()) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search modules…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
                trailingIcon = if (searchQuery.isNotBlank()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search", tint = TextSecondary)
                        }
                    }
                } else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("magisk_module_search_input")
            )
        }

        if (filteredModules.isEmpty()) {
            Text(
                text = when {
                    !magiskStatus.isRootGranted -> "Authorize root to list, toggle, snapshot, and flash modules via CLI."
                    searchQuery.isNotBlank() -> "No modules match '$searchQuery'."
                    else -> "No modules found under /data/adb/modules."
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            filteredModules.forEach { mod ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardSurfaceElevated)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${mod.name} (${mod.version})", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("by ${mod.author} • ${mod.id}", style = MaterialTheme.typography.labelSmall, color = AccentIceBlue)
                        }
                        Switch(
                            checked = mod.isEnabled,
                            onCheckedChange = { onToggleModule(mod.id, it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen),
                            modifier = Modifier.testTag("magisk_module_switch_${mod.id}")
                        )
                    }
                    if (mod.description.isNotBlank()) {
                        Text(mod.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (mod.hasZygisk) StatusPill(label = "Zygisk", dotColor = AccentPeriwinkle)
                        if (mod.hasWebUi) StatusPill(label = "WebUI", dotColor = AccentIceBlue)
                        if (mod.isPendingUpdate) StatusPill(label = "Pending Update", dotColor = SafetyAmber)
                        if (mod.isPendingRemove) StatusPill(label = "Removing on Reboot", dotColor = CoralRed)
                    }
                    OutlinedButton(
                        onClick = { onToggleModuleRemove(mod.id, !mod.isPendingRemove) },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_module_remove_${mod.id}")
                    ) {
                        Text(
                            text = if (mod.isPendingRemove) "Undo Remove" else "Remove on Reboot",
                            color = if (mod.isPendingRemove) MintGreen else CoralRed,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}
