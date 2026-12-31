package com.example.data.export

import com.example.data.local.IdempotentTaskEntity
import com.example.data.local.TabS9OptimizationEntity
import com.example.device.DeviceProfile
import com.example.device.ProfileAutomationRules
import com.example.device.TuningMode
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PortableConfigBundle(
    val version: Int = BUNDLE_VERSION,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val tuningMode: TuningMode = TuningMode.AUTO,
    val automationRules: ProfileAutomationRules = ProfileAutomationRules(),
    val customTasks: List<ExportedTask> = emptyList(),
    val appliedOptimizationKeys: List<String> = emptyList(),
    val deviceHint: String = "",
    val payloadSha256: String = ""
) {
    companion object {
        const val BUNDLE_VERSION = 1
    }
}

data class ExportedTask(
    val idempotencyKey: String,
    val title: String,
    val description: String,
    val commandScript: String,
    val verificationScript: String
)

data class BundleImportResult(
    val bundle: PortableConfigBundle,
    val checksumValid: Boolean
)

/**
 * Pure JSON & Markdown serializer/deserializer using Android's bundled `org.json`
 * (zero extra dependencies) for SAF document export/import.
 */
object BundleExporter {

    fun exportConfigJson(
        tuningMode: TuningMode,
        automationRules: ProfileAutomationRules,
        customTasks: List<IdempotentTaskEntity>,
        optimizations: List<TabS9OptimizationEntity>,
        deviceProfile: DeviceProfile?
    ): String {
        val core = JSONObject().apply {
            put("version", PortableConfigBundle.BUNDLE_VERSION)
            put("exportedAtMs", System.currentTimeMillis())
            put("tuningMode", tuningMode.name)
            put("deviceHint", deviceProfile?.displayName ?: "")
            put(
                "automationRules",
                JSONObject().apply {
                    put("enabled", automationRules.enabled)
                    put("autoDexPerformance", automationRules.autoDexPerformance)
                    put("autoLowBatteryEco", automationRules.autoLowBatteryEco)
                    put("lowBatteryThresholdPercent", automationRules.lowBatteryThresholdPercent)
                    put("autoChargingPerformance", automationRules.autoChargingPerformance)
                }
            )
            val tasksArray = JSONArray()
            customTasks.forEach { task ->
                tasksArray.put(
                    JSONObject().apply {
                        put("idempotencyKey", task.idempotencyKey)
                        put("title", task.title)
                        put("description", task.description)
                        put("commandScript", task.commandScript)
                        put("verificationScript", task.verificationScript)
                    }
                )
            }
            put("customTasks", tasksArray)
            val optArray = JSONArray()
            optimizations.filter { it.isApplied }.forEach { optArray.put(it.key) }
            put("appliedOptimizationKeys", optArray)
        }

        val sha = sha256Hex(core.toString())
        val wrapper = JSONObject().apply {
            put("payload", core)
            put("sha256", sha)
        }
        return wrapper.toString(2)
    }

    fun parseConfigJson(rawJson: String): Result<BundleImportResult> = runCatching {
        val root = JSONObject(rawJson)
        val hasWrapper = root.has("payload")
        val core = if (hasWrapper) root.getJSONObject("payload") else root
        val expectedSha = if (hasWrapper) root.optString("sha256", "") else ""
        val actualSha = sha256Hex(core.toString())
        val checksumValid = expectedSha.isBlank() || expectedSha.equals(actualSha, ignoreCase = true)

        val modeRaw = core.optString("tuningMode", TuningMode.AUTO.name)
        val mode = runCatching { TuningMode.valueOf(modeRaw) }.getOrDefault(TuningMode.AUTO)

        val rulesJson = core.optJSONObject("automationRules")
        val rules = if (rulesJson != null) {
            ProfileAutomationRules(
                enabled = rulesJson.optBoolean("enabled", false),
                autoDexPerformance = rulesJson.optBoolean("autoDexPerformance", true),
                autoLowBatteryEco = rulesJson.optBoolean("autoLowBatteryEco", true),
                lowBatteryThresholdPercent = rulesJson.optInt("lowBatteryThresholdPercent", 25).coerceIn(5, 80),
                autoChargingPerformance = rulesJson.optBoolean("autoChargingPerformance", false)
            )
        } else {
            ProfileAutomationRules()
        }

        val customTasks = mutableListOf<ExportedTask>()
        val tasksArray = core.optJSONArray("customTasks")
        if (tasksArray != null) {
            for (i in 0 until tasksArray.length()) {
                val obj = tasksArray.optJSONObject(i) ?: continue
                val key = obj.optString("idempotencyKey").trim()
                val title = obj.optString("title").trim()
                val cmd = obj.optString("commandScript")
                if (key.isNotEmpty() && title.isNotEmpty() && cmd.isNotBlank()) {
                    customTasks += ExportedTask(
                        idempotencyKey = if (key.startsWith("custom_")) key else "custom_$key",
                        title = title,
                        description = obj.optString("description"),
                        commandScript = cmd,
                        verificationScript = obj.optString("verificationScript")
                    )
                }
            }
        }

        val appliedKeys = mutableListOf<String>()
        val optArray = core.optJSONArray("appliedOptimizationKeys")
        if (optArray != null) {
            for (i in 0 until optArray.length()) {
                val k = optArray.optString(i)
                if (k.isNotBlank()) appliedKeys += k
            }
        }

        BundleImportResult(
            bundle = PortableConfigBundle(
                version = core.optInt("version", PortableConfigBundle.BUNDLE_VERSION),
                exportedAtMs = core.optLong("exportedAtMs", 0L),
                tuningMode = mode,
                automationRules = rules,
                customTasks = customTasks,
                appliedOptimizationKeys = appliedKeys,
                deviceHint = core.optString("deviceHint", ""),
                payloadSha256 = actualSha
            ),
            checksumValid = checksumValid
        )
    }

    fun formatMarkdownAuditReport(
        deviceProfile: DeviceProfile?,
        activeBackend: String,
        tuningMode: TuningMode,
        tasks: List<IdempotentTaskEntity>,
        optimizations: List<TabS9OptimizationEntity>
    ): String {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)
        return buildString {
            appendLine("# Android-Root--Runixlabs Audit Report")
            appendLine()
            appendLine("- **Generated:** ${dateFmt.format(Date())}")
            if (deviceProfile != null) {
                appendLine("- **Device:** ${deviceProfile.displayName} (Android ${deviceProfile.androidVersion}, API ${deviceProfile.sdkInt})")
                appendLine("- **SoC / ABI:** ${deviceProfile.cpu.socLabel} / `${deviceProfile.cpu.abi}` (${deviceProfile.cpu.totalCores} cores)")
                appendLine("- **RAM:** ${deviceProfile.memory.availableRamMb}MB free / ${deviceProfile.memory.totalRamMb}MB total")
                appendLine("- **Thermal / Battery:** ${deviceProfile.thermalPower.thermalStatusLabel} / ${deviceProfile.thermalPower.batteryPercent}% (${deviceProfile.thermalPower.batteryTempCelsius}°C)")
            }
            appendLine("- **Active Backend:** $activeBackend")
            appendLine("- **Tuning Mode:** ${tuningMode.displayName}")
            appendLine()
            appendLine("## Applied Optimizations (${optimizations.count { it.isApplied }}/${optimizations.size})")
            appendLine()
            optimizations.forEach { opt ->
                val mark = if (opt.isApplied) "x" else " "
                appendLine("- [$mark] **${opt.title}** (`${opt.key}`)")
            }
            appendLine()
            appendLine("## Task Execution Ledger (${tasks.size} tasks)")
            appendLine()
            tasks.forEach { task ->
                val lastRun = if (task.lastExecutedAt > 0L) dateFmt.format(Date(task.lastExecutedAt)) else "Never"
                appendLine("### ${task.title}")
                appendLine("- Key: `${task.idempotencyKey}`")
                appendLine("- Status: **${task.status}** | Runs: ${task.executionCount} | Last: $lastRun")
                appendLine("- SHA-256: `${task.sha256Hash}`")
                if (task.outputLog.isNotBlank()) {
                    appendLine("```text")
                    appendLine(task.outputLog.trim())
                    appendLine("```")
                }
                appendLine()
            }
        }
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
