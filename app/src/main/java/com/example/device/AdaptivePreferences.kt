package com.example.device

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

class AdaptivePreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getTuningMode(): TuningMode {
        val raw = prefs.getString(KEY_TUNING_MODE, TuningMode.AUTO.name) ?: TuningMode.AUTO.name
        return runCatching { TuningMode.valueOf(raw) }.getOrDefault(TuningMode.AUTO)
    }

    fun setTuningMode(mode: TuningMode) {
        prefs.edit { putString(KEY_TUNING_MODE, mode.name) }
    }

    fun getLastDeviceFingerprint(): String? {
        return prefs.getString(KEY_LAST_FINGERPRINT, null)
    }

    fun setLastDeviceFingerprint(fingerprint: String) {
        prefs.edit { putString(KEY_LAST_FINGERPRINT, fingerprint) }
    }

    fun getAutomationRules(): ProfileAutomationRules {
        return ProfileAutomationRules(
            enabled = prefs.getBoolean(KEY_RULE_ENABLED, false),
            autoDexPerformance = prefs.getBoolean(KEY_RULE_DEX_PERF, true),
            autoLowBatteryEco = prefs.getBoolean(KEY_RULE_LOW_BAT_ECO, true),
            lowBatteryThresholdPercent = prefs.getInt(KEY_RULE_LOW_BAT_THRESHOLD, 25).coerceIn(5, 80),
            autoChargingPerformance = prefs.getBoolean(KEY_RULE_CHARGING_PERF, false)
        )
    }

    fun setAutomationRules(rules: ProfileAutomationRules) {
        prefs.edit {
            putBoolean(KEY_RULE_ENABLED, rules.enabled)
            putBoolean(KEY_RULE_DEX_PERF, rules.autoDexPerformance)
            putBoolean(KEY_RULE_LOW_BAT_ECO, rules.autoLowBatteryEco)
            putInt(KEY_RULE_LOW_BAT_THRESHOLD, rules.lowBatteryThresholdPercent.coerceIn(5, 80))
            putBoolean(KEY_RULE_CHARGING_PERF, rules.autoChargingPerformance)
        }
    }

    fun getGovernorSnapshot(): Map<String, Boolean>? {
        val raw = prefs.getString(KEY_GOV_SNAPSHOT, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, Boolean>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = obj.optBoolean(k, false)
            }
            map
        }.getOrNull()
    }

    fun setGovernorSnapshot(snapshot: Map<String, Boolean>) {
        val obj = JSONObject()
        snapshot.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit { putString(KEY_GOV_SNAPSHOT, obj.toString()) }
    }

    fun getWidgetDeviceName(): String =
        prefs.getString(KEY_WIDGET_DEVICE, "Android-Root--Runixlabs Device") ?: "Android-Root--Runixlabs Device"

    fun setWidgetDeviceName(value: String) {
        prefs.edit { putString(KEY_WIDGET_DEVICE, value) }
    }

    fun getWidgetModeSummary(): String =
        prefs.getString(KEY_WIDGET_MODE, TuningMode.AUTO.displayName) ?: TuningMode.AUTO.displayName

    fun setWidgetModeSummary(value: String) {
        prefs.edit { putString(KEY_WIDGET_MODE, value) }
    }

    fun getWidgetBackendLabel(): String =
        prefs.getString(KEY_WIDGET_BACKEND, "Local Sandbox") ?: "Local Sandbox"

    fun setWidgetBackendLabel(value: String) {
        prefs.edit { putString(KEY_WIDGET_BACKEND, value) }
    }

    fun getWatchdogEnabled(): Boolean = prefs.getBoolean(KEY_WATCHDOG_ENABLED, false)

    fun setWatchdogEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_WATCHDOG_ENABLED, enabled) }
    }

    fun getWorkflowPipelinesJson(): String? = prefs.getString(KEY_WORKFLOW_PIPELINES, null)

    fun setWorkflowPipelinesJson(json: String) {
        prefs.edit { putString(KEY_WORKFLOW_PIPELINES, json) }
    }

    fun getTriggerRecipesJson(): String? = prefs.getString(KEY_TRIGGER_RECIPES, null)

    fun setTriggerRecipesJson(json: String) {
        prefs.edit { putString(KEY_TRIGGER_RECIPES, json) }
    }

    fun getShellHistory(): List<String> {
        val raw = prefs.getString(KEY_SHELL_HISTORY, null) ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun setShellHistory(commands: List<String>) {
        val arr = org.json.JSONArray()
        commands.take(12).forEach { arr.put(it) }
        prefs.edit { putString(KEY_SHELL_HISTORY, arr.toString()) }
    }

    fun getScheduledMaintenance(): com.example.system.ScheduledMaintenanceConfig {
        val raw = prefs.getString(KEY_SCHEDULED_MAINTENANCE, null)
            ?: return com.example.system.ScheduledMaintenanceConfig()
        return runCatching {
            val obj = JSONObject(raw)
            val action = runCatching {
                com.example.system.MaintenanceAction.valueOf(obj.optString("action"))
            }.getOrDefault(com.example.system.MaintenanceAction.HEALTH_PROBE)
            com.example.system.ScheduledMaintenanceConfig(
                enabled = obj.optBoolean("enabled", false),
                intervalHours = obj.optInt("intervalHours", 6).coerceIn(1, 24),
                requireCharging = obj.optBoolean("requireCharging", true),
                requireUnmeteredWifi = obj.optBoolean("requireUnmeteredWifi", false),
                action = action,
                lastRunMs = obj.optLong("lastRunMs", 0L),
                lastResult = obj.optString("lastResult", "Not scheduled")
            )
        }.getOrDefault(com.example.system.ScheduledMaintenanceConfig())
    }

    fun setScheduledMaintenance(cfg: com.example.system.ScheduledMaintenanceConfig) {
        val obj = JSONObject()
            .put("enabled", cfg.enabled)
            .put("intervalHours", cfg.intervalHours.coerceIn(1, 24))
            .put("requireCharging", cfg.requireCharging)
            .put("requireUnmeteredWifi", cfg.requireUnmeteredWifi)
            .put("action", cfg.action.name)
            .put("lastRunMs", cfg.lastRunMs)
            .put("lastResult", cfg.lastResult)
        prefs.edit { putString(KEY_SCHEDULED_MAINTENANCE, obj.toString()) }
    }

    fun getCheckedRootSteps(): Set<String> =
        prefs.getStringSet(KEY_ROOT_GUIDE_CHECKED, emptySet())?.toSet() ?: emptySet()

    fun setCheckedRootSteps(steps: Set<String>) {
        prefs.edit { putStringSet(KEY_ROOT_GUIDE_CHECKED, steps) }
    }

    fun getDynamicColorEnabled(): Boolean = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)

    fun setDynamicColorEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_DYNAMIC_COLOR, enabled) }
    }

    fun getModuleSnapshotsJson(): String? = prefs.getString(KEY_MODULE_SNAPSHOTS, null)

    fun setModuleSnapshotsJson(json: String) {
        prefs.edit { putString(KEY_MODULE_SNAPSHOTS, json) }
    }

    fun isReadinessDismissed(): Boolean = prefs.getBoolean(KEY_READINESS_DISMISSED, false)

    fun setReadinessDismissed(dismissed: Boolean) {
        prefs.edit { putBoolean(KEY_READINESS_DISMISSED, dismissed) }
    }

    companion object {
        private const val PREFS_NAME = "shizuku_edge_adaptive_prefs"
        private const val KEY_TUNING_MODE = "tuning_mode"
        private const val KEY_LAST_FINGERPRINT = "last_device_fingerprint"
        private const val KEY_RULE_ENABLED = "rule_enabled"
        private const val KEY_RULE_DEX_PERF = "rule_dex_perf"
        private const val KEY_RULE_LOW_BAT_ECO = "rule_low_bat_eco"
        private const val KEY_RULE_LOW_BAT_THRESHOLD = "rule_low_bat_threshold"
        private const val KEY_RULE_CHARGING_PERF = "rule_charging_perf"
        private const val KEY_GOV_SNAPSHOT = "governor_snapshot_json"
        private const val KEY_WIDGET_DEVICE = "widget_device_name"
        private const val KEY_WIDGET_MODE = "widget_mode_summary"
        private const val KEY_WIDGET_BACKEND = "widget_backend_label"
        private const val KEY_WATCHDOG_ENABLED = "shizuku_watchdog_enabled"
        private const val KEY_WORKFLOW_PIPELINES = "workflow_pipelines_json"
        private const val KEY_TRIGGER_RECIPES = "trigger_recipes_json"
        private const val KEY_SHELL_HISTORY = "shell_history_json"
        private const val KEY_SCHEDULED_MAINTENANCE = "scheduled_maintenance_json"
        private const val KEY_ROOT_GUIDE_CHECKED = "root_guide_checked_steps"
        private const val KEY_DYNAMIC_COLOR = "material_you_dynamic_color"
        private const val KEY_MODULE_SNAPSHOTS = "magisk_module_snapshots_json"
        private const val KEY_READINESS_DISMISSED = "dashboard_readiness_dismissed"
    }
}
