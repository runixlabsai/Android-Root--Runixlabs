package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.SavedDeviceProfileEntity
import com.example.device.AdaptiveTuningPlan
import com.example.device.DeviceProfile
import com.example.device.ProfileAutomationRules
import com.example.device.TelemetrySample
import com.example.device.TuningMode
import com.example.edge.ThermalTrendInsight
import com.example.shizuku.SystemStatus
import com.example.shizuku.WatchdogStatus
import com.example.shizuku.WirelessAdbDiscoveryState
import com.example.system.MaintenanceAction
import com.example.system.ScheduledMaintenanceConfig
import com.example.workflow.RecipeActionType
import com.example.workflow.RecipeTrigger
import com.example.workflow.TriggerRecipe
import com.example.workflow.WorkflowPipeline
import com.example.ui.components.ExpandableSectionCard
import com.example.ui.components.PageHeader
import com.example.ui.components.QuickActionTile
import com.example.ui.components.ReadinessItem
import com.example.ui.components.ReadinessScorecard
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetrySparkline
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.AccentPeriwinkle
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.CodeGreen
import com.example.ui.theme.DarkAccentText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.TerminalConsoleBg
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    systemStatus: SystemStatus,
    deviceProfile: DeviceProfile?,
    tuningPlan: AdaptiveTuningPlan?,
    tuningMode: TuningMode,
    automationRules: ProfileAutomationRules,
    activeRuleNotice: String?,
    telemetryHistory: List<TelemetrySample>,
    thermalInsight: ThermalTrendInsight? = null,
    mdnsState: WirelessAdbDiscoveryState,
    watchdogStatus: WatchdogStatus = WatchdogStatus(),
    savedProfiles: List<SavedDeviceProfileEntity> = emptyList(),
    triggerRecipes: List<TriggerRecipe> = emptyList(),
    pipelines: List<WorkflowPipeline> = emptyList(),
    scheduledMaintenance: ScheduledMaintenanceConfig = ScheduledMaintenanceConfig(),
    isExecutingBatch: Boolean,
    onRefresh: () -> Unit,
    onSetTuningMode: (TuningMode) -> Unit,
    onUpdateAutomationRules: (ProfileAutomationRules) -> Unit,
    onToggleWatchdog: (Boolean) -> Unit = {},
    onSaveProfile: (String) -> Unit = {},
    onApplyProfile: (SavedDeviceProfileEntity) -> Unit = {},
    onDeleteProfile: (Long) -> Unit = {},
    onAddRecipe: (String, RecipeTrigger, Int, RecipeActionType, String) -> Unit = { _, _, _, _, _ -> },
    onToggleRecipe: (String, Boolean) -> Unit = { _, _ -> },
    onDeleteRecipe: (String) -> Unit = {},
    onUpdateScheduledMaintenance: (ScheduledMaintenanceConfig) -> Unit = {},
    onToggleMdnsDiscovery: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onRequestMagiskRoot: () -> Unit,
    onLaunchMagisk: () -> Unit,
    onOpenMagiskHub: () -> Unit = {},
    onInspectScript: (String, String) -> Unit,
    onExecuteAll: () -> Unit,
    onLaunchTermux: () -> Unit,
    onLaunchShizuku: () -> Unit,
    onCopyScript: (String, String) -> Unit,
    onGeneratePairingCmd: (String, String, String) -> String,
    masterScript: String,
    magiskBootScript: String,
    readinessItems: List<ReadinessItem> = emptyList(),
    showReadinessCard: Boolean = false,
    onDismissReadiness: () -> Unit = {},
    onOpenCommandPalette: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var pairingPort by remember { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("") }
    var connectPort by remember { mutableStateOf("") }
    var generatedPairingCmd by remember { mutableStateOf("") }
    var newProfileName by remember { mutableStateOf("") }

    // Progressive disclosure: keep the Home view calm and scannable on first load.
    var showMetrics by remember { mutableStateOf(true) }
    var showAutomation by remember { mutableStateOf(false) }
    var showRecipes by remember { mutableStateOf(false) }
    var showCreateRecipeDialog by remember { mutableStateOf(false) }
    var showScheduledJobs by remember { mutableStateOf(false) }
    var showSavedProfiles by remember { mutableStateOf(false) }
    var showPairing by remember { mutableStateOf(false) }
    var showDeviceDetails by remember { mutableStateOf(false) }

    LaunchedEffect(mdnsState.pairingPort) {
        if (mdnsState.pairingPort.isNotBlank()) pairingPort = mdnsState.pairingPort
    }
    LaunchedEffect(mdnsState.connectPort) {
        if (mdnsState.connectPort.isNotBlank()) connectPort = mdnsState.connectPort
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PageHeader(
            title = "Android-Root--Runixlabs",
            subtitle = deviceProfile?.let {
                "${it.displayName} • Android ${it.androidVersion}"
            } ?: "Detecting device…",
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenCommandPalette,
                        modifier = Modifier.testTag("open_command_palette_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Command palette (Ctrl+K)",
                            tint = AccentIceBlue
                        )
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("refresh_status_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh status",
                            tint = AccentIceBlue
                        )
                    }
                }
            }
        )

        if (showReadinessCard && readinessItems.isNotEmpty()) {
            ReadinessScorecard(
                items = readinessItems,
                onDismiss = onDismissReadiness
            )
        }

        // Hero Status Summary
        SoftCard {
            val isPrivileged = systemStatus.magiskStatus.isRootGranted ||
                (systemStatus.isShizukuRunning && systemStatus.isShizukuPermissionGranted)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isPrivileged) "Ready to automate" else "Setup needed",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    Text(
                        text = "Backend: ${systemStatus.activeExecutionBackend}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                StatusPill(
                    label = if (isPrivileged) "Connected" else "Sandbox",
                    dotColor = if (isPrivileged) MintGreen else SafetyAmber
                )
            }

            // Compact 3-dot connection strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MiniStatusChip(
                    label = "Shizuku",
                    value = when {
                        systemStatus.isShizukuRunning && systemStatus.isShizukuPermissionGranted -> "Ready"
                        systemStatus.isShizukuRunning -> "Auth"
                        systemStatus.isShizukuInstalled -> "Stopped"
                        else -> "Missing"
                    },
                    ok = systemStatus.isShizukuRunning && systemStatus.isShizukuPermissionGranted,
                    onClick = if (systemStatus.isShizukuRunning && !systemStatus.isShizukuPermissionGranted) {
                        onRequestShizukuPermission
                    } else {
                        onLaunchShizuku
                    },
                    modifier = Modifier.weight(1f)
                )
                MiniStatusChip(
                    label = "Root",
                    value = if (systemStatus.magiskStatus.isRootGranted) "Granted"
                    else if (systemStatus.magiskStatus.hasAnyRootManager) "Request"
                    else "None",
                    ok = systemStatus.magiskStatus.isRootGranted,
                    onClick = if (systemStatus.magiskStatus.hasAnyRootManager && !systemStatus.magiskStatus.isRootGranted) {
                        onRequestMagiskRoot
                    } else {
                        onLaunchMagisk
                    },
                    modifier = Modifier.weight(1f)
                )
                MiniStatusChip(
                    label = "Termux",
                    value = if (systemStatus.isTermuxInstalled) "Ready" else "Missing",
                    ok = systemStatus.isTermuxInstalled,
                    onClick = onLaunchTermux,
                    modifier = Modifier.weight(1f)
                )
            }

            // Show authorization CTA only when an ungranted manager is detected
            if (systemStatus.magiskStatus.hasAnyRootManager && !systemStatus.magiskStatus.isRootGranted) {
                Button(
                    onClick = onRequestMagiskRoot,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentPeriwinkle,
                        contentColor = DarkAccentText
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("authorize_magisk_button")
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Authorize ${systemStatus.magiskStatus.managerName} Root", fontWeight = FontWeight.SemiBold)
                }
            } else if (systemStatus.isShizukuRunning && !systemStatus.isShizukuPermissionGranted) {
                Button(
                    onClick = onRequestShizukuPermission,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SafetyAmber,
                        contentColor = DarkAccentText
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("authorize_shizuku_button")
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Authorize Shizuku", fontWeight = FontWeight.SemiBold)
                }
            }
            OutlinedButton(
                onClick = onOpenMagiskHub,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("open_magisk_hub_button")
            ) {
                Icon(Icons.Default.Security, contentDescription = null, tint = AccentIceBlue, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (systemStatus.magiskStatus.isRootGranted) {
                        "Open Magisk Control Center"
                    } else {
                        "Full Root Guide (${systemStatus.magiskStatus.targetBootPartition}.img)"
                    },
                    color = AccentIceBlue
                )
            }
        }

        // Primary Actions Cluster
        SoftCard {
            Button(
                onClick = onExecuteAll,
                enabled = !isExecutingBatch,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentPeriwinkle,
                    contentColor = DarkAccentText
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("execute_all_button")
            ) {
                if (isExecutingBatch) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = DarkAccentText,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Running tasks…", fontWeight = FontWeight.SemiBold)
                } else {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Run All Pending Tasks", style = MaterialTheme.typography.labelLarge)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickActionTile(
                    label = "Termux",
                    icon = Icons.Default.Terminal,
                    tint = MintGreen,
                    onClick = onLaunchTermux,
                    testTag = "launch_termux_button",
                    modifier = Modifier.weight(1f)
                )
                QuickActionTile(
                    label = "Setup.sh",
                    icon = Icons.Default.ContentCopy,
                    tint = SafetyAmber,
                    onClick = { onCopyScript("Setup Script", masterScript) },
                    testTag = "copy_master_script_button",
                    modifier = Modifier.weight(1f)
                )
                if (magiskBootScript.isNotBlank()) {
                    QuickActionTile(
                        label = "Boot Hook",
                        icon = Icons.Default.Security,
                        tint = AccentIceBlue,
                        onClick = { onInspectScript("Magisk service.d Boot Hook", magiskBootScript) },
                        testTag = "view_magisk_boot_button",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Clean Mode Selector + Slim RAM Bar
        if (deviceProfile != null && tuningPlan != null) {
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Performance Profile",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = activeRuleNotice ?: tuningPlan.profileName,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (activeRuleNotice != null) MintGreen else AccentIceBlue
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TuningMode.entries.forEach { mode ->
                        FilterChip(
                            selected = tuningMode == mode,
                            onClick = { onSetTuningMode(mode) },
                            label = { Text(mode.shortLabel) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SurfaceContainerHigh,
                                selectedLabelColor = AccentIceBlue,
                                containerColor = CardSurfaceElevated,
                                labelColor = TextSecondary
                            ),
                            border = null,
                            modifier = Modifier.testTag("tuning_mode_${mode.name.lowercase()}")
                        )
                    }
                }

                val ramPercent = deviceProfile.memory.usedRamPercent
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Memory",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Text(
                            text = "$ramPercent% • ${deviceProfile.memory.availableRamMb} MB free",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (ramPercent / 100f).coerceIn(0f, 1f) },
                        color = if (ramPercent > 85) SafetyAmber else AccentPeriwinkle,
                        trackColor = TerminalConsoleBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }
            }
        }

        // Progressive Disclosure: Live Telemetry Charts
        if (telemetryHistory.isNotEmpty()) {
            val latest = telemetryHistory.last()
            ExpandableSectionCard(
                title = "Live Telemetry",
                subtitle = "RAM ${latest.ramUsedPercent}% • ${String.format(Locale.US, "%.1f", latest.batteryTempCelsius)}°C • ${latest.batteryPercent}% battery",
                icon = Icons.Default.Insights,
                iconTint = AccentPeriwinkle,
                expanded = showMetrics,
                onToggle = { showMetrics = !showMetrics },
                toggleTestTag = "toggle_metrics_button"
            ) {
                TelemetrySparkline(
                    label = "RAM Usage",
                    samples = telemetryHistory.map { it.ramUsedPercent.toFloat() },
                    currentValueText = "${latest.ramUsedPercent}%",
                    accentColor = if (latest.ramUsedPercent > 85) SafetyAmber else AccentPeriwinkle,
                    unitSuffix = "%",
                    minFloor = 0f,
                    maxCeiling = 100f
                )
                TelemetrySparkline(
                    label = "Battery Temperature",
                    samples = telemetryHistory.map { it.batteryTempCelsius },
                    currentValueText = "${String.format(Locale.US, "%.1f", latest.batteryTempCelsius)}°C",
                    accentColor = if (latest.batteryTempCelsius >= 40f) SafetyAmber else MintGreen,
                    unitSuffix = "°C"
                )
                val cpuSamples = telemetryHistory.map { it.peakCurrentCpuMhz.toFloat() }
                if (cpuSamples.any { it > 0f }) {
                    TelemetrySparkline(
                        label = "CPU Peak Clock",
                        samples = cpuSamples,
                        currentValueText = "${latest.peakCurrentCpuMhz} MHz",
                        accentColor = AccentIceBlue,
                        unitSuffix = " MHz"
                    )
                }
                thermalInsight?.let { insight ->
                    Text(
                        text = insight.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (insight.isWarning) SafetyAmber else MintGreen
                    )
                }
            }
        }

        // Progressive Disclosure: Automation Rules
        ExpandableSectionCard(
            title = "Automation Rules",
            subtitle = if (automationRules.enabled) "Active — auto-switches with DeX & battery" else "Tap to configure automatic profile rules",
            icon = Icons.Default.AutoAwesome,
            iconTint = MintGreen,
            expanded = showAutomation,
            onToggle = { showAutomation = !showAutomation },
            toggleTestTag = "toggle_automation_rules_button"
        ) {
            RuleSwitchRow(
                label = "Enable Automation",
                checked = automationRules.enabled,
                onCheckedChange = { onUpdateAutomationRules(automationRules.copy(enabled = it)) },
                testTag = "automation_rules_master_switch"
            )
            RuleSwitchRow(
                label = "DeX / Desktop → Performance",
                checked = automationRules.autoDexPerformance,
                onCheckedChange = { onUpdateAutomationRules(automationRules.copy(autoDexPerformance = it)) },
                testTag = "rule_dex_perf_switch"
            )
            RuleSwitchRow(
                label = "Charging → Performance",
                checked = automationRules.autoChargingPerformance,
                onCheckedChange = { onUpdateAutomationRules(automationRules.copy(autoChargingPerformance = it)) },
                testTag = "rule_charging_perf_switch"
            )
            RuleSwitchRow(
                label = "Low Battery → Eco (≤ ${automationRules.lowBatteryThresholdPercent}%)",
                checked = automationRules.autoLowBatteryEco,
                onCheckedChange = { onUpdateAutomationRules(automationRules.copy(autoLowBatteryEco = it)) },
                testTag = "rule_low_battery_switch"
            )
            Slider(
                value = automationRules.lowBatteryThresholdPercent.toFloat().coerceIn(10f, 50f),
                onValueChange = { onUpdateAutomationRules(automationRules.copy(lowBatteryThresholdPercent = it.toInt())) },
                valueRange = 10f..50f,
                steps = 7,
                colors = SliderDefaults.colors(
                    thumbColor = AccentPeriwinkle,
                    activeTrackColor = AccentPeriwinkle
                ),
                modifier = Modifier.testTag("rule_battery_threshold_slider")
            )
            RuleSwitchRow(
                label = "Shizuku Watchdog (auto-heal / alert)",
                checked = watchdogStatus.enabled,
                onCheckedChange = onToggleWatchdog,
                testTag = "shizuku_watchdog_switch"
            )
            Text(
                text = watchdogStatus.lastEventMessage +
                    if (watchdogStatus.healAttempts > 0) " (${watchdogStatus.healAttempts} event(s))" else "",
                style = MaterialTheme.typography.bodySmall,
                color = if (watchdogStatus.enabled) MintGreen else TextSecondary
            )
        }

        // Progressive Disclosure: Visual When -> Then Trigger Recipes
        ExpandableSectionCard(
            title = "Trigger Recipes",
            subtitle = if (triggerRecipes.isEmpty()) "Custom When → Then rules" else "${triggerRecipes.count { it.enabled }} active of ${triggerRecipes.size}",
            icon = Icons.Default.AutoAwesome,
            iconTint = AccentPeriwinkle,
            expanded = showRecipes,
            onToggle = { showRecipes = !showRecipes },
            toggleTestTag = "toggle_recipes_card"
        ) {
            triggerRecipes.forEach { recipe ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardSurfaceElevated)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(recipe.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            text = "When ${recipe.trigger.label} → ${recipe.actionType.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = recipe.enabled,
                            onCheckedChange = { onToggleRecipe(recipe.id, it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen)
                        )
                        IconButton(onClick = { onDeleteRecipe(recipe.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete recipe", tint = TextSecondary)
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { showCreateRecipeDialog = true },
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("add_recipe_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("New Recipe", color = AccentIceBlue)
            }
        }

        // Progressive Disclosure: Scheduled Maintenance (JobScheduler)
        ExpandableSectionCard(
            title = "Scheduled Maintenance",
            subtitle = if (scheduledMaintenance.enabled) {
                "${scheduledMaintenance.action.label} every ${scheduledMaintenance.intervalHours}h"
            } else {
                "Battery & Wi-Fi constrained background jobs"
            },
            icon = Icons.Default.Schedule,
            iconTint = SafetyAmber,
            expanded = showScheduledJobs,
            onToggle = { showScheduledJobs = !showScheduledJobs },
            toggleTestTag = "toggle_scheduled_jobs_card"
        ) {
            RuleSwitchRow(
                label = "Enable Scheduled Job",
                checked = scheduledMaintenance.enabled,
                onCheckedChange = { onUpdateScheduledMaintenance(scheduledMaintenance.copy(enabled = it)) },
                testTag = "scheduled_job_switch"
            )
            Text("Interval", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 6, 12, 24).forEach { hrs ->
                    FilterChip(
                        selected = scheduledMaintenance.intervalHours == hrs,
                        onClick = { onUpdateScheduledMaintenance(scheduledMaintenance.copy(intervalHours = hrs)) },
                        label = { Text("${hrs}h") },
                        border = null
                    )
                }
            }
            Text("Action", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MaintenanceAction.entries.forEach { act ->
                    FilterChip(
                        selected = scheduledMaintenance.action == act,
                        onClick = { onUpdateScheduledMaintenance(scheduledMaintenance.copy(action = act)) },
                        label = { Text(act.label, fontSize = 11.sp) },
                        border = null
                    )
                }
            }
            RuleSwitchRow(
                label = "Require charging",
                checked = scheduledMaintenance.requireCharging,
                onCheckedChange = { onUpdateScheduledMaintenance(scheduledMaintenance.copy(requireCharging = it)) },
                testTag = "scheduled_job_charging_switch"
            )
            RuleSwitchRow(
                label = "Require unmetered Wi-Fi",
                checked = scheduledMaintenance.requireUnmeteredWifi,
                onCheckedChange = { onUpdateScheduledMaintenance(scheduledMaintenance.copy(requireUnmeteredWifi = it)) },
                testTag = "scheduled_job_wifi_switch"
            )
            Text(
                text = "Status: ${scheduledMaintenance.lastResult}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }

        // Progressive Disclosure: Named Per-Device Saved Profiles
        if (deviceProfile != null) {
            val matchingProfiles = savedProfiles.filter { it.fingerprint == deviceProfile.fingerprint }
            ExpandableSectionCard(
                title = "Saved Device Profiles",
                subtitle = if (matchingProfiles.isEmpty()) {
                    "Save presets for ${deviceProfile.displayName}"
                } else {
                    "${matchingProfiles.size} preset(s) saved for this device"
                },
                icon = Icons.Default.Bookmark,
                iconTint = AccentIceBlue,
                expanded = showSavedProfiles,
                onToggle = { showSavedProfiles = !showSavedProfiles },
                toggleTestTag = "toggle_saved_profiles_button"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newProfileName,
                        onValueChange = { newProfileName = it },
                        placeholder = { Text("e.g. Docked Desk") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentPeriwinkle,
                            unfocusedBorderColor = BorderSubtle,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.weight(1f).testTag("save_profile_name_input")
                    )
                    Button(
                        onClick = {
                            if (newProfileName.isNotBlank()) {
                                onSaveProfile(newProfileName)
                                newProfileName = ""
                            }
                        },
                        enabled = newProfileName.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentPeriwinkle,
                            contentColor = DarkAccentText
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.heightIn(min = 52.dp).testTag("save_profile_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Save current profile", modifier = Modifier.size(18.dp))
                    }
                }
                if (matchingProfiles.isEmpty()) {
                    Text(
                        text = "Save your current tuning mode and automation rules to switch back in one tap.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                } else {
                    matchingProfiles.forEach { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(CardSurfaceElevated)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(preset.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(
                                    text = "${preset.tuningMode} • Eco ≤${preset.lowBatteryThreshold}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(
                                    onClick = { onApplyProfile(preset) },
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("apply_profile_${preset.id}")
                                ) {
                                    Text("Apply", color = AccentIceBlue, fontSize = 12.sp)
                                }
                                IconButton(
                                    onClick = { onDeleteProfile(preset.id) },
                                    modifier = Modifier.testTag("delete_profile_${preset.id}")
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete profile", tint = TextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Progressive Disclosure: Wireless Debugging Pairing
        ExpandableSectionCard(
            title = "Wireless Debugging Setup",
            subtitle = if (mdnsState.pairingPort.isNotBlank() || mdnsState.connectPort.isNotBlank()) {
                "Ports detected automatically"
            } else {
                "Pair Shizuku without a PC"
            },
            icon = Icons.Default.Wifi,
            iconTint = AccentIceBlue,
            expanded = showPairing,
            onToggle = { showPairing = !showPairing },
            toggleTestTag = "toggle_pairing_button"
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = pairingPort,
                    onValueChange = { pairingPort = it },
                    label = { Text("Pair Port") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentPeriwinkle,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f).testTag("pairing_port_input")
                )
                OutlinedTextField(
                    value = pairingCode,
                    onValueChange = { pairingCode = it },
                    label = { Text("6-Digit Code") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentPeriwinkle,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f).testTag("pairing_code_input")
                )
            }
            OutlinedTextField(
                value = connectPort,
                onValueChange = { connectPort = it },
                label = { Text("Connect Port") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentPeriwinkle,
                    unfocusedBorderColor = BorderSubtle,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                modifier = Modifier.fillMaxWidth().testTag("connect_port_input")
            )
            Text(
                text = mdnsState.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = if (mdnsState.pairingPort.isNotBlank() || mdnsState.connectPort.isNotBlank()) MintGreen else TextSecondary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onToggleMdnsDiscovery,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("mdns_discover_button")
                ) {
                    Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (mdnsState.isScanning) "Stop Scan" else "Auto-Discover", color = TextPrimary)
                }
                Button(
                    onClick = { generatedPairingCmd = onGeneratePairingCmd(pairingPort, pairingCode, connectPort) },
                    colors = ButtonDefaults.buttonColors(containerColor = SurfaceContainerHigh),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("generate_pairing_cmd_button")
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, tint = AccentIceBlue, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Generate", color = TextPrimary)
                }
                if (generatedPairingCmd.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { onCopyScript("ADB Pairing Command", generatedPairingCmd) },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("copy_pairing_cmd_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy", color = TextPrimary)
                    }
                }
            }
            if (generatedPairingCmd.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(TerminalConsoleBg)
                        .padding(12.dp)
                ) {
                    Text(
                        text = generatedPairingCmd,
                        color = CodeGreen,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Progressive Disclosure: Hardware & Tuning Details
        if (deviceProfile != null && tuningPlan != null) {
            ExpandableSectionCard(
                title = "Hardware Details",
                subtitle = "${deviceProfile.cpu.socLabel} • ${deviceProfile.cpu.totalCores} cores • ${deviceProfile.display.currentRefreshRateHz.toInt()} Hz",
                icon = Icons.Default.Tune,
                iconTint = SafetyAmber,
                expanded = showDeviceDetails,
                onToggle = { showDeviceDetails = !showDeviceDetails },
                toggleTestTag = "toggle_adaptive_details_button"
            ) {
                Text(
                    text = "Display: ${deviceProfile.display.desktopMode.displayName} (${deviceProfile.display.currentRefreshRateHz.toInt()} Hz)",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary
                )
                Text(
                    text = "CPU Affinity: ${tuningPlan.cpuAffinityMask} • ${tuningPlan.llamaThreads} threads • ctx ${tuningPlan.llamaContextSize}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text(
                    text = "SQLite MMAP: ${tuningPlan.sqliteMmapMb} MB • Model hint: ${tuningPlan.recommendedModelHint}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(2.dp))
                tuningPlan.adaptiveReasons.forEach { reason ->
                    Text(
                        text = "• $reason",
                        style = MaterialTheme.typography.bodySmall,
                        color = MintGreen
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }

    if (showCreateRecipeDialog) {
        var recipeName by remember { mutableStateOf("") }
        var selectedTrigger by remember { mutableStateOf(RecipeTrigger.DEX_CONNECTED) }
        var selectedAction by remember { mutableStateOf(RecipeActionType.SET_MODE) }
        var selectedMode by remember { mutableStateOf(TuningMode.PERFORMANCE) }
        var selectedPipelineId by remember { mutableStateOf(pipelines.firstOrNull()?.id.orEmpty()) }

        AlertDialog(
            onDismissRequest = { showCreateRecipeDialog = false },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("New Trigger Recipe", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = recipeName,
                        onValueChange = { recipeName = it },
                        label = { Text("Recipe Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_recipe_name_input")
                    )
                    Text("When:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RecipeTrigger.entries.forEach { trig ->
                            FilterChip(
                                selected = selectedTrigger == trig,
                                onClick = { selectedTrigger = trig },
                                label = { Text(trig.label, fontSize = 11.sp) },
                                border = null
                            )
                        }
                    }
                    Text("Then:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RecipeActionType.entries.forEach { act ->
                            FilterChip(
                                selected = selectedAction == act,
                                onClick = { selectedAction = act },
                                label = { Text(act.label, fontSize = 11.sp) },
                                border = null
                            )
                        }
                    }
                    if (selectedAction == RecipeActionType.SET_MODE) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TuningMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = selectedMode == mode,
                                    onClick = { selectedMode = mode },
                                    label = { Text(mode.shortLabel, fontSize = 11.sp) },
                                    border = null
                                )
                            }
                        }
                    } else if (pipelines.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pipelines.take(6).forEach { pipe ->
                                FilterChip(
                                    selected = selectedPipelineId == pipe.id,
                                    onClick = { selectedPipelineId = pipe.id },
                                    label = { Text(pipe.name.take(18), fontSize = 11.sp) },
                                    border = null
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = if (selectedAction == RecipeActionType.SET_MODE) {
                            selectedMode.name
                        } else {
                            selectedPipelineId
                        }
                        onAddRecipe(recipeName, selectedTrigger, 25, selectedAction, target)
                        showCreateRecipeDialog = false
                    },
                    enabled = recipeName.isNotBlank() &&
                        (selectedAction == RecipeActionType.SET_MODE || selectedPipelineId.isNotBlank()),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPeriwinkle, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("save_recipe_button")
                ) {
                    Text("Save", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showCreateRecipeDialog = false }, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun MiniStatusChip(
    label: String,
    value: String,
    ok: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dotColor: Color = if (ok) MintGreen else SafetyAmber
    Column(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CardSurfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun RuleSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = DarkAccentText,
                checkedTrackColor = MintGreen
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}
