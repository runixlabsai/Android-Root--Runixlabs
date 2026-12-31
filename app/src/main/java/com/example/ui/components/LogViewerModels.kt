package com.example.ui.components

import com.example.data.local.IdempotentTaskEntity
import com.example.mcp.McpAuditEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogSource(val label: String) {
    ALL("All"),
    TASKS("Tasks"),
    MCP("MCP"),
    DAEMONS("Daemons"),
    SYSTEM("System")
}

data class LogLine(
    val id: String,
    val timestampMillis: Long,
    val source: LogSource,
    val level: String,
    val message: String
)

private val ANSI_ESCAPE_REGEX = Regex("\\u001B\\[[;?0-9]*[ -/]*[@-~]")
private val TIME_FORMAT = SimpleDateFormat("HH:mm:ss", Locale.US)

/**
 * Strips ANSI color/control escape sequences so terminal logs read cleanly.
 */
fun stripAnsi(input: String): String {
    if (input.isEmpty()) return ""
    return ANSI_ESCAPE_REGEX.replace(input, "").replace("\r", "")
}

fun formatLogTime(timestampMillis: Long): String = synchronized(TIME_FORMAT) {
    if (timestampMillis <= 0L) "--:--:--" else TIME_FORMAT.format(Date(timestampMillis))
}

/**
 * Combines executed tasks, MCP audit events, optional daemon tail lines, and
 * runtime/system status into a single timestamp-ordered log stream.
 */
fun buildUnifiedLogs(
    tasks: List<IdempotentTaskEntity>,
    mcpAudit: List<McpAuditEntry>,
    daemonTailLines: List<String>,
    systemLines: List<String>
): List<LogLine> {
    val combined = ArrayList<LogLine>(
        tasks.size + mcpAudit.size + daemonTailLines.size + systemLines.size
    )

    tasks
        .filter { it.lastExecutedAt > 0L || it.outputLog.isNotBlank() }
        .sortedByDescending { it.lastExecutedAt }
        .take(40)
        .forEach { task ->
            val level = when (task.status.uppercase(Locale.US)) {
                "SUCCESS", "SKIPPED" -> "OK"
                "FAILED" -> "ERR"
                else -> "INFO"
            }
            val cleanOut = stripAnsi(task.outputLog.ifBlank { task.title })
                .lineSequence()
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
                .take(180)
            combined.add(
                LogLine(
                    id = "task_${task.idempotencyKey}_${task.lastExecutedAt}",
                    timestampMillis = task.lastExecutedAt,
                    source = LogSource.TASKS,
                    level = level,
                    message = "[${task.idempotencyKey}] ${task.status} (#${task.executionCount}) · $cleanOut"
                )
            )
        }

    mcpAudit.take(50).forEach { entry ->
        val level = when {
            !entry.ok -> "WARN"
            entry.decision.contains("APPROVED", ignoreCase = true) -> "OK"
            else -> "INFO"
        }
        val cleanDetail = stripAnsi(entry.details).take(180)
        combined.add(
            LogLine(
                id = "mcp_${entry.id}",
                timestampMillis = entry.timestampMs,
                source = LogSource.MCP,
                level = level,
                message = "${entry.toolName} ${entry.decision} · $cleanDetail"
            )
        )
    }

    val now = System.currentTimeMillis()
    daemonTailLines.take(60).forEachIndexed { index, raw ->
        val clean = stripAnsi(raw).trim()
        if (clean.isNotEmpty()) {
            val level = when {
                clean.contains("error", ignoreCase = true) || clean.contains("fail", ignoreCase = true) -> "ERR"
                clean.contains("warn", ignoreCase = true) -> "WARN"
                else -> "INFO"
            }
            combined.add(
                LogLine(
                    id = "daemon_$index",
                    timestampMillis = now - (daemonTailLines.size - index) * 500L,
                    source = LogSource.DAEMONS,
                    level = level,
                    message = clean.take(220)
                )
            )
        }
    }

    systemLines.forEachIndexed { index, raw ->
        val clean = stripAnsi(raw).trim()
        if (clean.isNotEmpty()) {
            combined.add(
                LogLine(
                    id = "sys_$index",
                    timestampMillis = now - (systemLines.size - index) * 1000L,
                    source = LogSource.SYSTEM,
                    level = "INFO",
                    message = clean.take(200)
                )
            )
        }
    }

    return combined.sortedByDescending { it.timestampMillis }.take(150)
}
