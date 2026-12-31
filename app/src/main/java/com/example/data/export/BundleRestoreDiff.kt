package com.example.data.export

import org.json.JSONArray
import org.json.JSONObject

data class BundleRestoreDiffSummary(
    val addedTasks: Int,
    val overwrittenTasks: Int,
    val addedPipelines: Int,
    val overwrittenPipelines: Int,
    val addedProfiles: Int,
    val isValidBundle: Boolean,
    val error: String? = null
) {
    val totalChanges: Int
        get() = addedTasks + overwrittenTasks + addedPipelines + overwrittenPipelines + addedProfiles

    fun summary(): String {
        if (!isValidBundle) return error ?: "Invalid bundle JSON."
        if (totalChanges == 0) return "No new items found in bundle."
        val parts = mutableListOf<String>()
        if (addedTasks > 0) parts += "+$addedTasks task(s)"
        if (overwrittenTasks > 0) parts += "$overwrittenTasks task update(s)"
        if (addedPipelines > 0) parts += "+$addedPipelines pipeline(s)"
        if (overwrittenPipelines > 0) parts += "$overwrittenPipelines pipeline update(s)"
        if (addedProfiles > 0) parts += "+$addedProfiles profile(s)"
        return parts.joinToString(" • ")
    }
}

/**
 * Computes a dry-run diff comparing an imported (or decrypted) Android-Root--Runixlabs JSON bundle
 * against existing task keys, pipeline names, and profile count before restoring.
 */
object BundleRestoreDiff {

    fun analyze(
        bundleJson: String,
        existingTaskKeys: Set<String>,
        existingPipelineNames: Set<String>
    ): BundleRestoreDiffSummary {
        return try {
            val obj = JSONObject(bundleJson)
            val tasksArr = obj.optJSONArray("tasks") ?: JSONArray()
            var addedTasks = 0
            var overwrittenTasks = 0
            for (i in 0 until tasksArr.length()) {
                val key = tasksArr.optJSONObject(i)?.optString("idempotencyKey").orEmpty().trim()
                if (key.isEmpty()) continue
                if (key in existingTaskKeys) overwrittenTasks++ else addedTasks++
            }

            val pipeArr = obj.optJSONArray("pipelines") ?: JSONArray()
            var addedPipes = 0
            var overwrittenPipes = 0
            for (i in 0 until pipeArr.length()) {
                val name = pipeArr.optJSONObject(i)?.optString("name").orEmpty().trim()
                if (name.isEmpty()) continue
                if (name in existingPipelineNames) overwrittenPipes++ else addedPipes++
            }

            val profilesArr = obj.optJSONArray("profiles") ?: obj.optJSONArray("savedProfiles") ?: JSONArray()
            BundleRestoreDiffSummary(
                addedTasks = addedTasks,
                overwrittenTasks = overwrittenTasks,
                addedPipelines = addedPipes,
                overwrittenPipelines = overwrittenPipes,
                addedProfiles = profilesArr.length(),
                isValidBundle = true
            )
        } catch (t: Throwable) {
            BundleRestoreDiffSummary(
                addedTasks = 0,
                overwrittenTasks = 0,
                addedPipelines = 0,
                overwrittenPipelines = 0,
                addedProfiles = 0,
                isValidBundle = false,
                error = "Could not parse bundle: ${t.message}"
            )
        }
    }
}
