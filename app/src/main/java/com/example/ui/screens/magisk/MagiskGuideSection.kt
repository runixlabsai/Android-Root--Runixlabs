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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.root.MagiskRootGuide
import com.example.root.MagiskStatus
import com.example.root.RootGuidePlan
import com.example.ui.components.ExpandableSectionCard
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.AccentPeriwinkle
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.CodeGreen
import com.example.ui.theme.DarkAccentText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.TerminalConsoleBg
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MagiskHeroCard(
    magiskStatus: MagiskStatus,
    plan: RootGuidePlan,
    onRefreshStatus: () -> Unit,
    onRequestRoot: () -> Unit,
    onLaunchMagisk: () -> Unit,
    onOpenRebootMenu: () -> Unit
) {
    SoftCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (magiskStatus.isRootGranted) {
                        "${magiskStatus.managerName} Root Active"
                    } else {
                        "Root Readiness"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${plan.deviceLabel} • ${plan.flashMethodLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            StatusPill(
                label = if (magiskStatus.isRootGranted) "UID 0" else magiskStatus.rootStateLabel.take(14),
                dotColor = if (magiskStatus.isRootGranted) MintGreen else SafetyAmber
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatusPill(
                label = "Target: ${magiskStatus.targetBootPartition}.img",
                dotColor = AccentIceBlue
            )
            StatusPill(
                label = magiskStatus.slotSummary,
                dotColor = AccentPeriwinkle
            )
            StatusPill(
                label = when (magiskStatus.isBootloaderUnlocked) {
                    true -> "Bootloader Unlocked"
                    false -> "Bootloader Locked"
                    null -> "BL: ${magiskStatus.verifiedBootState}"
                },
                dotColor = when (magiskStatus.isBootloaderUnlocked) {
                    true -> MintGreen
                    false -> SafetyAmber
                    null -> TextSecondary
                }
            )
            if (magiskStatus.selinuxMode != "unknown") {
                StatusPill(
                    label = "SELinux: ${magiskStatus.selinuxMode}",
                    dotColor = if (magiskStatus.selinuxMode.equals("Enforcing", true)) MintGreen else SafetyAmber
                )
            }
        }

        if (magiskStatus.magiskVersion.isNotBlank()) {
            Text(
                text = "Version ${magiskStatus.magiskVersion} (${magiskStatus.magiskVersionCode}) • ${magiskStatus.magiskPath.ifBlank { "/data/adb/magisk" }}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = AccentIceBlue
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!magiskStatus.isRootGranted) {
                Button(
                    onClick = onRequestRoot,
                    colors = ButtonDefaults.buttonColors(containerColor = MintGreen, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_request_root_button")
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Authorize Root", fontWeight = FontWeight.SemiBold)
                }
            }
            OutlinedButton(
                onClick = onRefreshStatus,
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_refresh_status_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Refresh", color = TextPrimary)
            }
            if (magiskStatus.hasAnyRootManager) {
                OutlinedButton(
                    onClick = onLaunchMagisk,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_open_app_button")
                ) {
                    Text("Open ${magiskStatus.managerName}", color = AccentIceBlue)
                }
            }
            if (magiskStatus.isRootGranted) {
                OutlinedButton(
                    onClick = onOpenRebootMenu,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("magisk_reboot_menu_button")
                ) {
                    Icon(Icons.Default.PowerSettingsNew, contentDescription = null, tint = SafetyAmber, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reboot…", color = SafetyAmber)
                }
            }
        }
    }
}

@Composable
fun MagiskGuideCard(
    plan: RootGuidePlan,
    checkedSteps: Set<String>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onToggleRootStep: (String) -> Unit,
    onCopyText: (String, String) -> Unit
) {
    val completedCount = plan.steps.count { it.autoDetectedDone || it.id in checkedSteps }
    ExpandableSectionCard(
        title = "Full Root Guide (${plan.partitionTarget}.img)",
        subtitle = "$completedCount/${plan.steps.size} steps complete • ${plan.flashMethodLabel}",
        icon = Icons.Default.Security,
        iconTint = SafetyAmber,
        expanded = expanded,
        onToggle = onToggleExpanded,
        toggleTestTag = "magisk_toggle_guide_card"
    ) {
        LinearProgressIndicator(
            progress = { (completedCount.toFloat() / plan.steps.size.coerceAtLeast(1)).coerceIn(0f, 1f) },
            color = MintGreen,
            trackColor = TerminalConsoleBg,
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50))
        )

        plan.oemWarning?.let { warning ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SafetyAmber.copy(alpha = 0.14f))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = SafetyAmber, modifier = Modifier.size(18.dp))
                Text(warning, style = MaterialTheme.typography.bodySmall, color = SafetyAmber)
            }
        }

        plan.steps.forEach { step ->
            val isDone = step.autoDetectedDone || step.id in checkedSteps
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isDone) MintGreen.copy(alpha = 0.08f) else CardSurfaceElevated)
                    .clickable { onToggleRootStep(step.id) }
                    .padding(12.dp)
                    .testTag("root_step_${step.id}"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isDone) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = if (isDone) "Step completed" else "Mark step complete",
                        tint = if (isDone) MintGreen else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "${step.stepNumber}. ${step.title}",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isDone) MintGreen else TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (step.autoDetectedDone) {
                        StatusPill(label = "Detected", dotColor = MintGreen)
                    }
                }
                Text(step.summary, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                step.warningNote?.let { note ->
                    Text(note, style = MaterialTheme.typography.labelSmall, color = SafetyAmber)
                }
                step.commands.forEach { (label, cmd) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(TerminalConsoleBg)
                            .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = AccentIceBlue)
                            Text(cmd, color = CodeGreen, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        }
                        IconButton(
                            onClick = { onCopyText(label, cmd) },
                            modifier = Modifier.testTag("copy_cmd_${step.id}_${label.hashCode()}")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy $label", tint = AccentIceBlue)
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = { onCopyText("Official Magisk Releases", MagiskRootGuide.OFFICIAL_MAGISK_RELEASES_URL) },
            shape = RoundedCornerShape(50),
            modifier = Modifier.heightIn(min = 48.dp).testTag("copy_magisk_url_button")
        ) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Copy Official Magisk Release URL", color = AccentIceBlue)
        }
    }
}
