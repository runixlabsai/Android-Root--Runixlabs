package com.example.workflow

import com.example.data.local.IdempotentTaskEntity

data class PreflightDeltaSummary(
    val pipelineName: String,
    val stepCount: Int,
    val settingsKeysTouched: List<String>,
    val systemPropsTouched: List<String>,
    val pathsTouched: List<String>,
    val hasPotentiallyDestructiveStep: Boolean
) {
    val totalMutations: Int
        get() = settingsKeysTouched.size + systemPropsTouched.size + pathsTouched.size
}

/**
 * Static pre-flight analyzer inspecting chained task scripts before execution
 * to surface which Android settings, system properties, and filesystem paths
 * will be read or modified.
 */
object WorkflowPreflightAnalyzer {

    private val SETTINGS_PUT_REGEX = Regex(
        """\bsettings\s+(?:put|delete)\s+(global|system|secure)\s+([a-zA-Z0-9_.-]+)""",
        RegexOption.IGNORE_CASE
    )
    private val PROP_REGEX = Regex(
        """\b(?:resetprop|setprop)\s+(?:-[np]\s+)?'?([a-zA-Z0-9_.-]+)'?""",
        RegexOption.IGNORE_CASE
    )
    private val PATH_WRITE_REGEX = Regex(
        """(?:/data/adb/[a-zA-Z0-9_./-]+|/data/local/tmp/[a-zA-Z0-9_./-]+|/sdcard/[a-zA-Z0-9_./-]+)"""
    )
    private val DESTRUCTIVE_HINT_REGEX = Regex(
        """\b(rm\s+-rf|reboot|pm\s+clear|pm\s+uninstall|resetprop\s+--delete)\b""",
        RegexOption.IGNORE_CASE
    )

    fun analyze(pipeline: WorkflowPipeline, tasks: List<IdempotentTaskEntity>): PreflightDeltaSummary {
        val taskByKey = tasks.associateBy { it.idempotencyKey }
        val settings = linkedSetOf<String>()
        val props = linkedSetOf<String>()
        val paths = linkedSetOf<String>()
        var destructive = false

        pipeline.taskKeys.forEach { key ->
            val script = taskByKey[key]?.commandScript.orEmpty()
            if (script.isBlank()) return@forEach
            SETTINGS_PUT_REGEX.findAll(script).forEach { m ->
                settings += "${m.groupValues[1].lowercase()}.${m.groupValues[2]}"
            }
            PROP_REGEX.findAll(script).forEach { m ->
                val prop = m.groupValues[1]
                if (!prop.startsWith("--")) props += prop
            }
            PATH_WRITE_REGEX.findAll(script).forEach { m ->
                paths += m.value
            }
            if (DESTRUCTIVE_HINT_REGEX.containsMatchIn(script)) {
                destructive = true
            }
        }

        return PreflightDeltaSummary(
            pipelineName = pipeline.name,
            stepCount = pipeline.taskKeys.size,
            settingsKeysTouched = settings.toList().sorted(),
            systemPropsTouched = props.toList().sorted(),
            pathsTouched = paths.toList().sorted(),
            hasPotentiallyDestructiveStep = destructive
        )
    }
}
