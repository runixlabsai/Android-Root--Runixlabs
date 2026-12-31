package com.example.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.device.AdaptivePreferences
import com.example.device.TuningMode
import com.example.mcp.McpPreferences
import com.example.mcp.McpServiceHolder
import java.security.MessageDigest

/**
 * Guarded automation intent receiver for Tasker, MacroDroid, Wear OS companions, or adb.
 *
 * Security invariants:
 * - Disabled by default (`config.allowExternalIntents == false`).
 * - Requires `token` string extra verified in constant time against primary or per-client MCP tokens.
 * - Never executes arbitrary shell strings directly from broadcasts.
 */
class EdgeAutomationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val prefs = McpPreferences(context)
        val config = prefs.loadConfig()
        val controller = McpServiceHolder.controller

        if (!config.allowExternalIntents) {
            controller?.recordAudit("intent_api", "BLOCKED_DISABLED", false, "External intents disabled ($action)")
            return
        }

        val providedToken = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        if (!isTokenAuthorized(providedToken, config.bearerToken, config.clientTokens.map { it.token })) {
            controller?.recordAudit("intent_api", "REJECTED", false, "Invalid token for intent $action")
            return
        }

        when (action) {
            ACTION_SET_MODE -> {
                val rawMode = intent.getStringExtra(EXTRA_MODE).orEmpty().trim().uppercase()
                val mode = runCatching { TuningMode.valueOf(rawMode) }.getOrNull() ?: return
                val handled = McpServiceHolder.onSetMode?.invoke(mode.name) ?: false
                if (!handled) {
                    AdaptivePreferences(context).apply {
                        setTuningMode(mode)
                        setWidgetModeSummary(mode.displayName)
                    }
                    EdgeStatusWidgetProvider.updateAllFromPrefs(context)
                }
                controller?.recordAudit("intent_api", "ALLOWED", true, "Set mode -> ${mode.name}")
            }
            ACTION_RUN_TASK -> {
                val key = intent.getStringExtra(EXTRA_TASK_KEY).orEmpty().trim()
                if (key.isNotBlank()) {
                    val ok = McpServiceHolder.onRunTaskByKey?.invoke(key) ?: false
                    controller?.recordAudit("intent_api", if (ok) "ALLOWED" else "UNAVAILABLE", ok, "Run task $key")
                }
            }
            ACTION_TOGGLE_MCP -> {
                val enabled = intent.getBooleanExtra(EXTRA_ENABLED, false)
                if (controller != null) {
                    if (enabled && !controller.serverState.value.isRunning) {
                        controller.toggleServer()
                    } else if (!enabled && controller.serverState.value.isRunning) {
                        controller.stopServer()
                    }
                    controller.recordAudit("intent_api", "ALLOWED", true, "MCP enabled=$enabled")
                }
            }
        }
    }

    companion object {
        const val ACTION_SET_MODE = "com.aistudio.shizukuedge.action.SET_MODE"
        const val ACTION_RUN_TASK = "com.aistudio.shizukuedge.action.RUN_TASK"
        const val ACTION_TOGGLE_MCP = "com.aistudio.shizukuedge.action.TOGGLE_MCP"

        const val EXTRA_TOKEN = "token"
        const val EXTRA_MODE = "mode"
        const val EXTRA_TASK_KEY = "task_key"
        const val EXTRA_ENABLED = "enabled"

        private val SUPPORTED_ACTIONS = setOf(ACTION_SET_MODE, ACTION_RUN_TASK, ACTION_TOGGLE_MCP)

        internal fun isTokenAuthorized(
            provided: String,
            primaryToken: String,
            clientTokens: List<String>
        ): Boolean {
            if (provided.length < 16) return false
            val providedBytes = provided.toByteArray(Charsets.UTF_8)
            val candidates = listOf(primaryToken) + clientTokens
            return candidates.any { expected ->
                expected.length >= 16 &&
                    MessageDigest.isEqual(providedBytes, expected.toByteArray(Charsets.UTF_8))
            }
        }
    }
}
