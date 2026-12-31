package com.example.ui.screens.magisk

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.root.MagiskDenyListEntry
import com.example.root.MagiskStatus
import com.example.ui.components.ExpandableSectionCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.AccentPeriwinkle
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.CoralRed
import com.example.ui.theme.DarkAccentText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.TerminalConsoleBg
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val SENSITIVE_KEYWORDS = listOf("bank", "pay", "wallet", "gms", "chase", "venmo", "paypal", "finance", "credit", "health")

private val CURATED_CANDIDATES = listOf(
    "com.google.android.gms",
    "com.google.android.apps.walletnfcrel",
    "com.paypal.android.p2pmobile",
    "com.venmo",
    "com.chase.sig.android"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MagiskDenyListCard(
    magiskStatus: MagiskStatus,
    denyList: List<MagiskDenyListEntry>,
    installedPackages: List<String>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onToggleZygisk: (Boolean) -> Unit,
    onToggleDenyListEnforced: (Boolean) -> Unit,
    onRefreshDenyList: () -> Unit,
    onRefreshInstalledPackages: () -> Unit,
    onAddDenyList: (String, String) -> Unit,
    onRemoveDenyList: (String, String) -> Unit
) {
    var denyPkgInput by remember { mutableStateOf("") }
    var denyProcInput by remember { mutableStateOf("") }
    var pickerSearch by remember { mutableStateOf("") }
    var showAppPicker by remember { mutableStateOf(false) }

    val deniedPkgs = remember(denyList) { denyList.map { it.packageName }.toSet() }
    val sourcePackages = remember(installedPackages) {
        if (installedPackages.isNotEmpty()) installedPackages else CURATED_CANDIDATES
    }
    val filteredPickerPackages = remember(sourcePackages, pickerSearch) {
        val list = if (pickerSearch.isBlank()) sourcePackages
        else sourcePackages.filter { it.contains(pickerSearch, ignoreCase = true) }
        list.take(24)
    }

    ExpandableSectionCard(
        title = "Zygisk & DenyList",
        subtitle = "Zygisk: ${if (magiskStatus.isZygiskEnabled) "ON" else "OFF"} • ${denyList.size} denied",
        icon = Icons.Default.Visibility,
        iconTint = AccentPeriwinkle,
        expanded = expanded,
        onToggle = onToggleExpanded,
        toggleTestTag = "magisk_toggle_denylist_card"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Zygisk", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Text("Run Magisk parts in Zygote (reboot to apply)", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Switch(
                checked = magiskStatus.isZygiskEnabled,
                enabled = magiskStatus.isRootGranted,
                onCheckedChange = onToggleZygisk,
                colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen),
                modifier = Modifier.testTag("magisk_zygisk_switch")
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Enforce DenyList", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Text("Hide root mounts from listed processes", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Switch(
                checked = magiskStatus.isDenyListEnforced,
                enabled = magiskStatus.isRootGranted,
                onCheckedChange = onToggleDenyListEnforced,
                colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen),
                modifier = Modifier.testTag("magisk_denylist_switch")
            )
        }

        // Manual entry + app picker toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = denyPkgInput,
                onValueChange = { denyPkgInput = it },
                label = { Text("Package") },
                placeholder = { Text("com.example.bank") },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("magisk_denylist_pkg_input")
            )
            OutlinedTextField(
                value = denyProcInput,
                onValueChange = { denyProcInput = it },
                label = { Text("Process") },
                placeholder = { Text("optional") },
                singleLine = true,
                modifier = Modifier.weight(0.7f).testTag("magisk_denylist_proc_input")
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = {
                    if (denyPkgInput.isNotBlank()) {
                        onAddDenyList(denyPkgInput, denyProcInput)
                        denyPkgInput = ""
                        denyProcInput = ""
                    }
                },
                enabled = magiskStatus.isRootGranted && denyPkgInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = AccentPeriwinkle, contentColor = DarkAccentText),
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_denylist_add_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add")
            }
            OutlinedButton(
                onClick = {
                    showAppPicker = !showAppPicker
                    if (showAppPicker && installedPackages.isEmpty() && magiskStatus.isRootGranted) {
                        onRefreshInstalledPackages()
                    }
                },
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_toggle_app_picker_button")
            ) {
                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (showAppPicker) "Hide Apps" else "Pick App", color = AccentIceBlue)
            }
            OutlinedButton(
                onClick = onRefreshDenyList,
                enabled = magiskStatus.isRootGranted,
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_denylist_refresh_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reload", color = TextPrimary)
            }
        }

        if (showAppPicker) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(TerminalConsoleBg)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = pickerSearch,
                    onValueChange = { pickerSearch = it },
                    placeholder = { Text("Filter installed packages…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
                    trailingIcon = if (pickerSearch.isNotBlank()) {
                        {
                            IconButton(onClick = { pickerSearch = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear filter", tint = TextSecondary)
                            }
                        }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("denylist_picker_search_input")
                )
                Text(
                    text = if (installedPackages.isNotEmpty()) {
                        "Zero-permission root query • Tap a package to toggle DenyList"
                    } else {
                        "Common candidates (authorize root for full installed list)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                filteredPickerPackages.forEach { pkg ->
                    val isDenied = pkg in deniedPkgs
                    val isSensitive = SENSITIVE_KEYWORDS.any { pkg.contains(it, ignoreCase = true) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isDenied) MintGreen.copy(alpha = 0.1f) else CardSurfaceElevated)
                            .clickable(enabled = magiskStatus.isRootGranted) {
                                if (isDenied) onRemoveDenyList(pkg, "")
                                else onAddDenyList(pkg, "")
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pkg, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = TextPrimary)
                            if (isSensitive) {
                                Text("Integrity / Banking candidate", style = MaterialTheme.typography.labelSmall, color = SafetyAmber)
                            }
                        }
                        FilterChip(
                            selected = isDenied,
                            onClick = {
                                if (isDenied) onRemoveDenyList(pkg, "")
                                else onAddDenyList(pkg, "")
                            },
                            enabled = magiskStatus.isRootGranted,
                            label = { Text(if (isDenied) "Denied" else "Add", fontSize = 10.sp) },
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MintGreen.copy(alpha = 0.25f),
                                selectedLabelColor = MintGreen
                            )
                        )
                    }
                }
            }
        }

        if (denyList.isEmpty()) {
            Text(
                text = if (magiskStatus.isRootGranted) "No DenyList entries yet." else "Authorize root to manage DenyList entries.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            denyList.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardSurfaceElevated)
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.packageName, style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontFamily = FontFamily.Monospace)
                        if (entry.processName.isNotBlank() && entry.processName != entry.packageName) {
                            Text(entry.processName, style = MaterialTheme.typography.labelSmall, color = AccentIceBlue, fontFamily = FontFamily.Monospace)
                        }
                    }
                    StatusPill(label = "Hidden", dotColor = MintGreen)
                    IconButton(
                        onClick = { onRemoveDenyList(entry.packageName, entry.processName) },
                        modifier = Modifier.testTag("magisk_denylist_rm_${entry.packageName}")
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove ${entry.packageName}", tint = CoralRed)
                    }
                }
            }
        }
    }
}
