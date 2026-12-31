package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.LlamaBenchmarkEntity
import com.example.data.local.RunitDaemonEntity
import com.example.device.AdaptiveTuningPlan
import com.example.device.DeviceProfile
import com.example.edge.BenchmarkAutoTuner
import com.example.edge.BenchmarkRecommendation
import com.example.edge.LocalGgufFile
import com.example.edge.ModelFit
import com.example.edge.RecommendedGgufModel
import com.example.edge.ThermalTrendInsight
import com.example.root.MagiskModuleInfo
import com.example.termux.DaemonHealthSnapshot
import com.example.ui.components.ExpandableSectionCard
import com.example.ui.components.PageHeader
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.AccentPeriwinkle
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.DarkAccentText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.TerminalConsoleBg
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServicesScreen(
    daemons: List<RunitDaemonEntity>,
    daemonHealth: Map<String, DaemonHealthSnapshot>,
    deviceProfile: DeviceProfile?,
    tuningPlan: AdaptiveTuningPlan?,
    isRootGranted: Boolean,
    magiskModules: List<MagiskModuleInfo>,
    isLoadingModules: Boolean,
    recommendedModels: List<RecommendedGgufModel>,
    localModels: List<LocalGgufFile>,
    isScanningModels: Boolean,
    llamaBenchmarkCommand: String,
    benchmarks: List<LlamaBenchmarkEntity> = emptyList(),
    thermalInsight: ThermalTrendInsight? = null,
    udsServerCode: String,
    onRefreshHealth: () -> Unit,
    onDispatchTermux: (String) -> Unit,
    onRefreshModules: () -> Unit,
    onToggleModule: (String, Boolean) -> Unit,
    onInstallBootHook: () -> Unit,
    onRemoveBootHook: () -> Unit,
    onScanLocalModels: () -> Unit,
    onApplyBenchmarkRecommendation: (BenchmarkRecommendation) -> Unit = {},
    onRecordBenchmarkRaw: (String, String) -> Boolean = { _, _ -> false },
    onRecordBenchmarkManual: (String, Float, Float) -> Unit = { _, _, _ -> },
    onDeleteBenchmark: (Long) -> Unit = {},
    onInspectScript: (String, String) -> Unit,
    onCopyScript: (String, String) -> Unit,
    onLaunchTermux: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var modulesExpanded by remember { mutableStateOf(false) }
    var modelsExpanded by remember { mutableStateOf(false) }
    var ipcExpanded by remember { mutableStateOf(false) }
    var showLogBenchDialog by remember { mutableStateOf(false) }
    val benchRecommendation = remember(benchmarks) { BenchmarkAutoTuner.recommendFromHistory(benchmarks) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            PageHeader(
                title = "Daemons & AI",
                subtitle = tuningPlan?.let {
                    "Auto-tuned: ${it.llamaThreads} threads • ${it.sqliteMmapMb}MB mmap"
                } ?: "Background services, root modules, and local models",
                trailing = {
                    IconButton(
                        onClick = onRefreshHealth,
                        modifier = Modifier.testTag("probe_daemon_health_button")
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Probe daemon health",
                            tint = AccentIceBlue
                        )
                    }
                }
            )
        }

        items(daemons, key = { it.serviceName }) { daemon ->
            val health = daemonHealth[daemon.serviceName]
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = daemon.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "${daemon.serviceName} • ${daemon.socketOrPort}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentIceBlue,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    StatusBadge(status = health?.statusLabel ?: daemon.status)
                }

                Text(
                    text = daemon.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                if (health != null) {
                    Text(
                        text = health.details,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (health.isRunning) MintGreen else SafetyAmber,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Spacer(Modifier.height(2.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onDispatchTermux(daemon.runScript) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentPeriwinkle,
                            contentColor = DarkAccentText
                        ),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("run_termux_${daemon.serviceName}")
                    ) {
                        Icon(
                            Icons.Default.Terminal,
                            contentDescription = null,
                            tint = DarkAccentText,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Run in Termux", style = MaterialTheme.typography.labelLarge)
                    }

                    OutlinedButton(
                        onClick = { onInspectScript("${daemon.title} (run script)", daemon.runScript) },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("inspect_daemon_${daemon.serviceName}")
                    ) {
                        Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Script", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    }

                    OutlinedButton(
                        onClick = { onCopyScript("${daemon.serviceName} run script", daemon.runScript) },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("copy_daemon_${daemon.serviceName}")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Progressive disclosure: Magisk / KernelSU / APatch Modules
        item {
            ExpandableSectionCard(
                title = "Root Modules & Boot Hook",
                subtitle = when {
                    !isRootGranted -> "Requires root access on Home"
                    isLoadingModules -> "Scanning modules…"
                    else -> "${magiskModules.size} modules installed"
                },
                icon = Icons.Default.Security,
                iconTint = AccentIceBlue,
                expanded = modulesExpanded,
                onToggle = { modulesExpanded = !modulesExpanded },
                toggleTestTag = "toggle_modules_section"
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onInstallBootHook,
                        enabled = isRootGranted,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentPeriwinkle,
                            contentColor = DarkAccentText
                        ),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("install_magisk_hook_button")
                    ) {
                        Text("Install Boot Hook", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onRemoveBootHook,
                        enabled = isRootGranted,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("remove_magisk_hook_button")
                    ) {
                        Text("Remove Hook", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                    IconButton(
                        onClick = onRefreshModules,
                        modifier = Modifier.testTag("refresh_magisk_modules_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh modules", tint = AccentIceBlue)
                    }
                }

                when {
                    !isRootGranted -> Text(
                        text = "Authorize Magisk, KernelSU, or APatch on the Home tab to manage modules and boot hooks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    isLoadingModules -> Text(
                        text = "Scanning /data/adb/modules…",
                        style = MaterialTheme.typography.bodySmall,
                        color = AccentIceBlue
                    )
                    magiskModules.isEmpty() -> Text(
                        text = "No modules found under /data/adb/modules/.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    else -> magiskModules.forEach { mod ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${mod.name} (${mod.version})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "${mod.id} • ${mod.author}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Switch(
                                checked = mod.isEnabled,
                                onCheckedChange = { onToggleModule(mod.id, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = DarkAccentText,
                                    checkedTrackColor = MintGreen
                                ),
                                modifier = Modifier.testTag("toggle_module_${mod.id}")
                            )
                        }
                    }
                }
            }
        }

        // Progressive disclosure: On-Device llama.cpp Model Hub
        item {
            ExpandableSectionCard(
                title = "Local AI Model Hub",
                subtitle = if (localModels.isNotEmpty()) {
                    "${localModels.size} local GGUF • ${recommendedModels.size} recommended"
                } else {
                    "${recommendedModels.size} recommended models & bench"
                },
                icon = Icons.Default.Memory,
                iconTint = MintGreen,
                expanded = modelsExpanded,
                onToggle = { modelsExpanded = !modelsExpanded },
                toggleTestTag = "toggle_models_section"
            ) {
                OutlinedButton(
                    onClick = onScanLocalModels,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("scan_local_models_button")
                ) {
                    Text(
                        text = if (isScanningModels) "Scanning ~/models…" else "Scan ~/models",
                        style = MaterialTheme.typography.labelLarge,
                        color = AccentIceBlue
                    )
                }

                if (thermalInsight?.isWarning == true) {
                    Text(
                        text = thermalInsight.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = SafetyAmber,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag("services_thermal_warning")
                    )
                }

                if (benchRecommendation != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(TerminalConsoleBg)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Auto-Tuner Insight • ${benchRecommendation.modelName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MintGreen
                        )
                        Text(
                            text = benchRecommendation.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                        Button(
                            onClick = { onApplyBenchmarkRecommendation(benchRecommendation) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MintGreen,
                                contentColor = DarkAccentText
                            ),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("apply_benchmark_recommendation_button")
                        ) {
                            Text("Apply ${benchRecommendation.bestMode.displayName}", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (localModels.isNotEmpty()) {
                    Text(
                        text = "Found: " + localModels.joinToString { "${it.filename} (${it.sizeMb}MB)" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MintGreen,
                        fontFamily = FontFamily.Monospace
                    )
                }

                recommendedModels.forEach { model ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${model.displayName} (${model.quant}, ~${model.approxDiskMb}MB)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary
                            )
                            Text(
                                text = model.useCase,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = model.fit.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = when (model.fit) {
                                ModelFit.OPTIMAL -> MintGreen
                                ModelFit.GOOD -> AccentIceBlue
                                ModelFit.TIGHT -> SafetyAmber
                                ModelFit.OVER_BUDGET -> TextSecondary
                            }
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onCopyScript("llama-bench Command", llamaBenchmarkCommand) },
                        colors = ButtonDefaults.buttonColors(containerColor = CardSurfaceElevated),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("copy_llama_bench_button")
                    ) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = null,
                            tint = AccentIceBlue,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Copy llama-bench", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = { onLaunchTermux(llamaBenchmarkCommand) },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("run_llama_bench_button")
                    ) {
                        Icon(
                            Icons.Default.Terminal,
                            contentDescription = null,
                            tint = MintGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Run Bench", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = { showLogBenchDialog = true },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("log_llama_bench_button")
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = null,
                            tint = AccentIceBlue,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Log Bench", color = AccentIceBlue, style = MaterialTheme.typography.labelLarge)
                    }
                }

                if (benchmarks.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Benchmark History (${benchmarks.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = AccentIceBlue
                    )
                    benchmarks.take(8).forEach { bench ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(TerminalConsoleBg)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bench.modelName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "pp ${String.format(Locale.US, "%.1f", bench.promptTokPerSec)} • tg ${String.format(Locale.US, "%.1f", bench.genTokPerSec)} t/s • ${bench.tuningMode} (${bench.threads}t)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MintGreen,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            IconButton(
                                onClick = { onDeleteBenchmark(bench.id) },
                                modifier = Modifier.testTag("delete_bench_${bench.id}")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete benchmark", tint = TextSecondary)
                            }
                        }
                    }
                }
            }
        }

        // Progressive disclosure: Unix Domain Socket IPC Server
        item {
            ExpandableSectionCard(
                title = "Unix Socket IPC Daemon",
                subtitle = "${deviceProfile?.cpu?.abi ?: "ARM64"} FastAPI bridge • ${tuningPlan?.sqliteMmapMb ?: 64}MB mmap",
                icon = Icons.Default.Code,
                iconTint = AccentPeriwinkle,
                expanded = ipcExpanded,
                onToggle = { ipcExpanded = !ipcExpanded },
                toggleTestTag = "toggle_ipc_section"
            ) {
                Text(
                    text = "Local ASGI server bound to \$PREFIX/var/run/shizuku_bridge.sock with SQLite WAL mmap and SHA-256 idempotency.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onInspectScript("Adaptive UDS IPC Daemon (server.py)", udsServerCode) },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("view_python_daemon_button")
                    ) {
                        Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("View server.py", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    }

                    Button(
                        onClick = { onCopyScript("server.py", udsServerCode) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentPeriwinkle,
                            contentColor = DarkAccentText
                        ),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("copy_python_daemon_button")
                    ) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = null,
                            tint = DarkAccentText,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Copy", color = DarkAccentText, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }

    if (showLogBenchDialog) {
        var modelInput by remember { mutableStateOf(tuningPlan?.recommendedModelHint ?: "") }
        var rawOutputInput by remember { mutableStateOf("") }
        var ppInput by remember { mutableStateOf("") }
        var tgInput by remember { mutableStateOf("") }
        var parseError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showLogBenchDialog = false },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Record llama-bench", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("Model name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("bench_model_input")
                    )
                    OutlinedTextField(
                        value = rawOutputInput,
                        onValueChange = { rawOutputInput = it; parseError = null },
                        label = { Text("Paste llama-bench output (optional)") },
                        placeholder = { Text("| pp128 | 145.2 | or tg=18.4") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("bench_raw_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = ppInput,
                            onValueChange = { ppInput = it },
                            label = { Text("pp t/s") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("bench_pp_input")
                        )
                        OutlinedTextField(
                            value = tgInput,
                            onValueChange = { tgInput = it },
                            label = { Text("tg t/s") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("bench_tg_input")
                        )
                    }
                    parseError?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = SafetyAmber, fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (rawOutputInput.isNotBlank()) {
                            val ok = onRecordBenchmarkRaw(modelInput, rawOutputInput)
                            if (ok) showLogBenchDialog = false
                            else parseError = "Could not detect pp/tg numbers. Enter them manually."
                        } else {
                            val pp = ppInput.toFloatOrNull()
                            val tg = tgInput.toFloatOrNull()
                            if (pp != null || tg != null) {
                                onRecordBenchmarkManual(modelInput, pp ?: 0f, tg ?: 0f)
                                showLogBenchDialog = false
                            } else {
                                parseError = "Paste output or enter pp/tg values."
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPeriwinkle, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("save_bench_button")
                ) {
                    Text("Save", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showLogBenchDialog = false }, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
