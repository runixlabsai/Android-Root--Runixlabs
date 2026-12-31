package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.example.data.local.IdempotentTaskEntity
import com.example.shizuku.ShellSafetyGuard
import com.example.ui.components.ExpandableSectionCard
import com.example.ui.components.PageHeader
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.workflow.PipelineRunState
import com.example.workflow.WorkflowPipeline
import com.example.workflow.WorkflowPreflightAnalyzer
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.AccentPeriwinkle
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CardSurface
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
fun TasksScreen(
    tasks: List<IdempotentTaskEntity>,
    pipelines: List<WorkflowPipeline> = emptyList(),
    pipelineRunState: PipelineRunState = PipelineRunState(),
    shellHistory: List<String> = emptyList(),
    shellOutput: String = "",
    isShellStreaming: Boolean = false,
    onRunPipeline: (WorkflowPipeline) -> Unit = {},
    onCreatePipeline: (name: String, description: String, taskKeys: List<String>, stopOnError: Boolean, rollbackOnFailure: Boolean) -> Unit = { _, _, _, _, _ -> },
    onDeletePipeline: (String) -> Unit = {},
    onExecuteTask: (IdempotentTaskEntity) -> Unit,
    onDryRunTask: (IdempotentTaskEntity) -> Unit,
    onCreateCustomTask: (title: String, description: String, commandScript: String, verificationScript: String) -> Unit,
    onDeleteCustomTask: (String) -> Unit,
    onRunInteractiveShell: (command: String, preferredBackend: String) -> Unit = { _, _ -> },
    onStopStreamingShell: () -> Unit = {},
    onInspectScript: (String, String) -> Unit,
    onCopyScript: (String, String) -> Unit,
    onLaunchTermuxWithScript: (String) -> Unit,
    onResetTasks: () -> Unit,
    modifier: Modifier = Modifier
) {
    var customCommand by remember { mutableStateOf("") }
    var preferredBackend by remember { mutableStateOf("AUTO") }
    var pendingDangerousCommand by remember { mutableStateOf<Pair<String, String>?>(null) }
    var expandedTaskKey by remember { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showCreatePipelineDialog by remember { mutableStateOf(false) }
    var showPipelines by remember { mutableStateOf(false) }
    var showQuickShell by remember { mutableStateOf(false) }
    var taskSearch by remember { mutableStateOf("") }
    var preflightPipeline by remember { mutableStateOf<WorkflowPipeline?>(null) }

    val filteredTasks = remember(tasks, taskSearch) {
        if (taskSearch.isBlank()) tasks
        else tasks.filter {
            it.title.contains(taskSearch, true) ||
                it.description.contains(taskSearch, true) ||
                it.idempotencyKey.contains(taskSearch, true)
        }
    }

    val completedCount = tasks.count { it.status == "SUCCESS" }

    val triggerShellCommand: (String) -> Unit = { raw ->
        val clean = raw.trim()
        if (clean.isNotEmpty()) {
            val riskReason = ShellSafetyGuard.inspectCommand(clean)
            if (riskReason != null) {
                pendingDangerousCommand = clean to riskReason
            } else {
                onRunInteractiveShell(clean, preferredBackend)
                customCommand = ""
            }
        }
    }

    val pipelinesCard: @Composable () -> Unit = {
        ExpandableSectionCard(
            title = "Workflow Pipelines",
            subtitle = if (pipelineRunState.isRunning) {
                "Running: ${pipelineRunState.currentStepLabel} (${pipelineRunState.currentStepIndex + 1}/${pipelineRunState.totalSteps})"
            } else {
                "${pipelines.size} saved chain(s) with rollback support"
            },
            icon = Icons.Default.AccountTree,
            iconTint = MintGreen,
            expanded = showPipelines || pipelineRunState.isRunning,
            onToggle = { showPipelines = !showPipelines },
            toggleTestTag = "toggle_pipelines_card"
        ) {
            if (pipelineRunState.isRunning && pipelineRunState.totalSteps > 0) {
                LinearProgressIndicator(
                    progress = {
                        ((pipelineRunState.currentStepIndex + 1).toFloat() / pipelineRunState.totalSteps.toFloat()).coerceIn(0f, 1f)
                    },
                    color = MintGreen,
                    trackColor = TerminalConsoleBg,
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50))
                )
            } else if (pipelineRunState.lastSummary.isNotBlank()) {
                Text(
                    text = "${pipelineRunState.pipelineName}: ${pipelineRunState.lastSummary}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (pipelineRunState.rolledBack) SafetyAmber else MintGreen
                )
            }

            pipelines.forEach { pipeline ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(TerminalConsoleBg)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pipeline.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(
                                text = "${pipeline.taskKeys.size} step(s)" +
                                    (if (pipeline.stopOnError) " • stop on error" else "") +
                                    (if (pipeline.rollbackOnFailure) " • auto-rollback" else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentIceBlue
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = { onRunPipeline(pipeline) },
                                enabled = !pipelineRunState.isRunning,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MintGreen,
                                    contentColor = DarkAccentText
                                ),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("run_pipeline_${pipeline.id}")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Run", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            IconButton(
                                onClick = { onDeletePipeline(pipeline.id) },
                                modifier = Modifier.testTag("delete_pipeline_${pipeline.id}")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete pipeline", tint = TextSecondary)
                            }
                        }
                    }
                    if (pipeline.description.isNotBlank()) {
                        Text(pipeline.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    OutlinedButton(
                        onClick = { preflightPipeline = pipeline },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("preflight_pipeline_${pipeline.id}")
                    ) {
                        Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(14.dp), tint = AccentIceBlue)
                        Spacer(Modifier.width(4.dp))
                        Text("Pre-flight Diff", color = AccentIceBlue, fontSize = 11.sp)
                    }
                }
            }

            OutlinedButton(
                onClick = { showCreatePipelineDialog = true },
                shape = RoundedCornerShape(50),
                modifier = Modifier.heightIn(min = 48.dp).testTag("create_pipeline_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("New Pipeline", color = AccentIceBlue)
            }
        }
    }

    val interactiveShellCard: @Composable () -> Unit = {
        ExpandableSectionCard(
            title = "Interactive Shell Drawer",
            subtitle = "Backend: $preferredBackend • History & safety guard active",
            icon = Icons.Default.Terminal,
            iconTint = AccentIceBlue,
            expanded = showQuickShell || shellOutput.isNotBlank(),
            onToggle = { showQuickShell = !showQuickShell },
            toggleTestTag = "toggle_quick_shell_button"
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Backend:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                listOf("AUTO", "ROOT").forEach { backend ->
                    FilterChip(
                        selected = preferredBackend == backend,
                        onClick = { preferredBackend = backend },
                        label = { Text(backend, fontSize = 11.sp) },
                        border = null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = if (backend == "ROOT") SafetyAmber.copy(alpha = 0.25f) else AccentPeriwinkle.copy(alpha = 0.25f),
                            selectedLabelColor = if (backend == "ROOT") SafetyAmber else AccentIceBlue
                        ),
                        modifier = Modifier.testTag("shell_backend_${backend.lowercase()}")
                    )
                }
            }

            if (shellHistory.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    shellHistory.take(6).forEachIndexed { idx, cmd ->
                        FilterChip(
                            selected = false,
                            onClick = { customCommand = cmd },
                            label = { Text(cmd.take(22), fontSize = 10.sp, fontFamily = FontFamily.Monospace) },
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = TerminalConsoleBg,
                                labelColor = AccentIceBlue
                            ),
                            modifier = Modifier.testTag("shell_history_chip_$idx")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = customCommand,
                    onValueChange = { customCommand = it },
                    placeholder = { Text("e.g. dumpsys battery") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentPeriwinkle,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f).testTag("custom_command_input")
                )
                if (isShellStreaming) {
                    Button(
                        onClick = onStopStreamingShell,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CoralRed,
                            contentColor = DarkAccentText
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.heightIn(min = 52.dp).testTag("stop_streaming_shell_button")
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop command", modifier = Modifier.size(18.dp))
                    }
                } else {
                    Button(
                        onClick = { triggerShellCommand(customCommand) },
                        enabled = customCommand.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentPeriwinkle,
                            contentColor = DarkAccentText
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.heightIn(min = 52.dp).testTag("run_custom_command_button")
                    ) {
                        Icon(Icons.Default.Send, contentDescription = "Run command", modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (shellOutput.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(TerminalConsoleBg)
                        .padding(12.dp)
                ) {
                    Text(
                        text = shellOutput,
                        color = CodeGreen,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.testTag("interactive_shell_output")
                    )
                }
            }
        }
    }

    val taskCardItem: @Composable (IdempotentTaskEntity) -> Unit = { task ->
        val isExpanded = expandedTaskKey == task.idempotencyKey
        val pillColor = when (task.status.uppercase()) {
            "SUCCESS" -> MintGreen
            "FAILED" -> CoralRed
            "RUNNING" -> AccentPeriwinkle
            else -> SafetyAmber
        }
        val pillText = when (task.status.uppercase()) {
            "SUCCESS" -> "Done"
            "FAILED" -> "Failed"
            "RUNNING" -> "Running"
            else -> "Ready"
        }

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
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = task.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = if (isExpanded) 10 else 2
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(label = pillText, dotColor = pillColor)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { onExecuteTask(task) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentPeriwinkle,
                        contentColor = DarkAccentText
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("run_task_${task.idempotencyKey}")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (task.status == "SUCCESS") "Run Again" else "Run Task", fontWeight = FontWeight.SemiBold)
                }

                IconButton(
                    onClick = { expandedTaskKey = if (isExpanded) null else task.idempotencyKey },
                    modifier = Modifier.testTag("expand_task_${task.idempotencyKey}")
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (isExpanded) "Hide options" else "More options",
                        tint = AccentIceBlue
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onDryRunTask(task) },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("dry_run_task_${task.idempotencyKey}")
                        ) {
                            Text("Preview", color = AccentIceBlue, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { onInspectScript(task.title, task.commandScript) },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("inspect_task_${task.idempotencyKey}")
                        ) {
                            Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Source", color = TextPrimary, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { onCopyScript(task.title, task.commandScript) },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("copy_task_${task.idempotencyKey}")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy", color = TextPrimary, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { onLaunchTermuxWithScript(task.commandScript) },
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Termux", color = MintGreen, fontSize = 12.sp)
                        }
                        if (task.idempotencyKey.startsWith("custom_")) {
                            IconButton(
                                onClick = { onDeleteCustomTask(task.idempotencyKey) },
                                modifier = Modifier.testTag("delete_task_${task.idempotencyKey}")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete custom task", tint = CoralRed)
                            }
                        }
                    }

                    if (task.outputLog.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(TerminalConsoleBg)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = task.outputLog.trim(),
                                color = CodeGreen,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        }
    }

    val headerBlock: @Composable () -> Unit = {
        PageHeader(
            title = "Tasks",
            subtitle = "$completedCount of ${tasks.size} verified • Safe to re-run",
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onResetTasks,
                        modifier = Modifier.testTag("reset_tasks_button")
                    ) {
                        Icon(Icons.Default.Replay, contentDescription = "Reset tasks for replay", tint = TextSecondary)
                    }
                    IconButton(
                        onClick = { showCreateDialog = true },
                        modifier = Modifier.testTag("create_custom_task_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add custom task", tint = AccentPeriwinkle)
                    }
                }
            }
        )
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isSplitPane = maxWidth >= 840.dp
        if (isSplitPane) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1.1f).fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { headerBlock() }
                    item {
                        OutlinedTextField(
                            value = taskSearch,
                            onValueChange = { taskSearch = it },
                            placeholder = { Text("Search tasks…") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
                            trailingIcon = if (taskSearch.isNotBlank()) {
                                { IconButton(onClick = { taskSearch = "" }) { Icon(Icons.Default.Close, contentDescription = "Clear search", tint = TextSecondary) } }
                            } else null,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("tasks_search_input")
                        )
                    }
                    items(filteredTasks, key = { it.idempotencyKey }) { task -> taskCardItem(task) }
                    item { Spacer(Modifier.height(8.dp)) }
                }
                LazyColumn(
                    modifier = Modifier.weight(0.9f).fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { pipelinesCard() }
                    item { interactiveShellCard() }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { headerBlock() }
                item { pipelinesCard() }
                item {
                    OutlinedTextField(
                        value = taskSearch,
                        onValueChange = { taskSearch = it },
                        placeholder = { Text("Search tasks…") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
                        trailingIcon = if (taskSearch.isNotBlank()) {
                            { IconButton(onClick = { taskSearch = "" }) { Icon(Icons.Default.Close, contentDescription = "Clear search", tint = TextSecondary) } }
                        } else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("tasks_search_input")
                    )
                }
                items(filteredTasks, key = { it.idempotencyKey }) { task -> taskCardItem(task) }
                item {
                    interactiveShellCard()
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    preflightPipeline?.let { pipeline ->
        val summary = remember(pipeline, tasks) { WorkflowPreflightAnalyzer.analyze(pipeline, tasks) }
        AlertDialog(
            onDismissRequest = { preflightPipeline = null },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Pre-flight: ${summary.pipelineName}", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "${summary.stepCount} step(s) • ${summary.totalMutations} target state item(s) detected",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (summary.hasPotentiallyDestructiveStep) SafetyAmber else MintGreen
                    )
                    if (summary.settingsKeysTouched.isNotEmpty()) {
                        Text("Settings: ${summary.settingsKeysTouched.joinToString(", ")}", color = AccentIceBlue, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                    if (summary.systemPropsTouched.isNotEmpty()) {
                        Text("Props: ${summary.systemPropsTouched.joinToString(", ")}", color = AccentIceBlue, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                    if (summary.pathsTouched.isNotEmpty()) {
                        Text("Paths: ${summary.pathsTouched.joinToString(", ")}", color = CodeGreen, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                    if (summary.totalMutations == 0) {
                        Text("Read-only inspection steps detected.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRunPipeline(pipeline)
                        preflightPipeline = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MintGreen, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Run Pipeline", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                OutlinedButton(onClick = { preflightPipeline = null }, shape = RoundedCornerShape(50)) {
                    Text("Close", color = TextSecondary)
                }
            }
        )
    }

    pendingDangerousCommand?.let { (cmd, reason) ->
        AlertDialog(
            onDismissRequest = { pendingDangerousCommand = null },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Confirm Risky Command", color = CoralRed, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Safety guard flagged this command:\n$reason",
                        style = MaterialTheme.typography.bodySmall,
                        color = SafetyAmber
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(TerminalConsoleBg)
                            .padding(10.dp)
                    ) {
                        Text(cmd, color = CodeGreen, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRunInteractiveShell(cmd, preferredBackend)
                        customCommand = ""
                        pendingDangerousCommand = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralRed, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_dangerous_shell_button")
                ) {
                    Text("Run Anyway", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { pendingDangerousCommand = null },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("cancel_dangerous_shell_button")
                ) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showCreateDialog) {
        var newTitle by remember { mutableStateOf("") }
        var newDesc by remember { mutableStateOf("") }
        var newCmd by remember { mutableStateOf("") }
        var newVerify by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("New Custom Task", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_task_title_input")
                    )
                    OutlinedTextField(
                        value = newDesc,
                        onValueChange = { newDesc = it },
                        label = { Text("Description (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_task_desc_input")
                    )
                    OutlinedTextField(
                        value = newCmd,
                        onValueChange = { newCmd = it },
                        label = { Text("Command") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("new_task_cmd_input")
                    )
                    OutlinedTextField(
                        value = newVerify,
                        onValueChange = { newVerify = it },
                        label = { Text("Verification Check (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_task_verify_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateCustomTask(newTitle, newDesc, newCmd, newVerify)
                        showCreateDialog = false
                    },
                    enabled = newTitle.isNotBlank() && newCmd.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentPeriwinkle,
                        contentColor = DarkAccentText
                    ),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("save_custom_task_button")
                ) {
                    Text("Save", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showCreateDialog = false }, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showCreatePipelineDialog) {
        var pipeName by remember { mutableStateOf("") }
        var pipeDesc by remember { mutableStateOf("") }
        var stopOnError by remember { mutableStateOf(true) }
        var rollbackOnFailure by remember { mutableStateOf(true) }
        val selectedKeys = remember { mutableStateListOf<String>() }

        AlertDialog(
            onDismissRequest = { showCreatePipelineDialog = false },
            containerColor = CardSurface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("New Workflow Pipeline", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pipeName,
                        onValueChange = { pipeName = it },
                        label = { Text("Pipeline Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_pipeline_name_input")
                    )
                    OutlinedTextField(
                        value = pipeDesc,
                        onValueChange = { pipeDesc = it },
                        label = { Text("Description (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Select tasks in order:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        tasks.take(10).forEach { task ->
                            val isSelected = selectedKeys.contains(task.idempotencyKey)
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    if (isSelected) selectedKeys.remove(task.idempotencyKey)
                                    else selectedKeys.add(task.idempotencyKey)
                                },
                                label = { Text(task.title.take(18), fontSize = 11.sp) },
                                border = null,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentPeriwinkle.copy(alpha = 0.25f),
                                    selectedLabelColor = AccentIceBlue
                                )
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Stop on first error", color = TextPrimary, style = MaterialTheme.typography.bodySmall)
                        Switch(
                            checked = stopOnError,
                            onCheckedChange = { stopOnError = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Rollback governor on failure", color = TextPrimary, style = MaterialTheme.typography.bodySmall)
                        Switch(
                            checked = rollbackOnFailure,
                            onCheckedChange = { rollbackOnFailure = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreatePipeline(pipeName, pipeDesc, selectedKeys.toList(), stopOnError, rollbackOnFailure)
                        showCreatePipelineDialog = false
                    },
                    enabled = pipeName.isNotBlank() && selectedKeys.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentPeriwinkle,
                        contentColor = DarkAccentText
                    ),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("save_pipeline_button")
                ) {
                    Text("Save", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showCreatePipelineDialog = false }, shape = RoundedCornerShape(50)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
