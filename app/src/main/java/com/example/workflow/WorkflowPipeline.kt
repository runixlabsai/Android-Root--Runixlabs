package com.example.workflow

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * A multi-step task pipeline chaining task keys sequentially with
 * optional stop-on-error and governor rollback protection.
 */
data class WorkflowPipeline(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String = "",
    val taskKeys: List<String>,
    val stopOnError: Boolean = true,
    val rollbackOnFailure: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class PipelineRunState(
    val pipelineId: String = "",
    val pipelineName: String = "",
    val isRunning: Boolean = false,
    val currentStepIndex: Int = -1,
    val totalSteps: Int = 0,
    val currentStepLabel: String = "",
    val completedSteps: Int = 0,
    val rolledBack: Boolean = false,
    val lastSummary: String = ""
)

object WorkflowPipelineCodec {

    fun encodeList(pipelines: List<WorkflowPipeline>): String {
        val array = JSONArray()
        pipelines.forEach { pipeline ->
            val obj = JSONObject()
                .put("id", pipeline.id)
                .put("name", pipeline.name)
                .put("description", pipeline.description)
                .put("stopOnError", pipeline.stopOnError)
                .put("rollbackOnFailure", pipeline.rollbackOnFailure)
                .put("createdAtMillis", pipeline.createdAtMillis)
            val keys = JSONArray()
            pipeline.taskKeys.forEach { keys.put(it) }
            obj.put("taskKeys", keys)
            array.put(obj)
        }
        return array.toString()
    }

    fun decodeList(raw: String?): List<WorkflowPipeline> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                    val name = obj.optString("name").trim()
                    if (name.isBlank()) continue
                    val keysArray = obj.optJSONArray("taskKeys") ?: JSONArray()
                    val taskKeys = buildList {
                        for (j in 0 until keysArray.length()) {
                            val k = keysArray.optString(j).trim()
                            if (k.isNotEmpty()) add(k)
                        }
                    }
                    if (taskKeys.isEmpty()) continue
                    add(
                        WorkflowPipeline(
                            id = id,
                            name = name,
                            description = obj.optString("description", ""),
                            taskKeys = taskKeys,
                            stopOnError = obj.optBoolean("stopOnError", true),
                            rollbackOnFailure = obj.optBoolean("rollbackOnFailure", true),
                            createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun defaultPipelines(): List<WorkflowPipeline> = listOf(
        WorkflowPipeline(
            id = "preset_preflight_stack",
            name = "Preflight & Health Check",
            description = "Verify runtime links, Termux paths, and SQLite WAL status.",
            taskKeys = listOf("env_check", "wal_check", "status_report"),
            stopOnError = true,
            rollbackOnFailure = false
        ),
        WorkflowPipeline(
            id = "preset_edge_boost",
            name = "Edge Stack Bring-Up",
            description = "Ensure background daemons are up and inspect local AI readiness.",
            taskKeys = listOf("env_check", "sv_status", "llama_health"),
            stopOnError = true,
            rollbackOnFailure = true
        )
    )
}
