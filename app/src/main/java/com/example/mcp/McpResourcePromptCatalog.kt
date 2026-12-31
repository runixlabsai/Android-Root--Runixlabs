package com.example.mcp

import org.json.JSONArray
import org.json.JSONObject

data class McpResourceSpec(
    val uri: String,
    val name: String,
    val description: String,
    val mimeType: String = "application/json"
)

data class McpPromptArgument(
    val name: String,
    val description: String,
    val required: Boolean = false
)

data class McpPromptSpec(
    val name: String,
    val description: String,
    val arguments: List<McpPromptArgument> = emptyList()
)

/**
 * Defines read-only MCP Resources (`edge://...`) and reusable diagnostic Prompts
 * so connected AI agents can inspect device state and launch structured triage workflows.
 */
object McpResourcePromptCatalog {

    const val URI_DEVICE_PROFILE = "edge://device/profile"
    const val URI_SYSTEM_STATUS = "edge://system/status"
    const val URI_MAGISK_MODULES = "edge://magisk/modules"
    const val URI_MAGISK_INTEGRITY = "edge://magisk/integrity"
    const val URI_TELEMETRY_RECENT = "edge://telemetry/recent"
    const val URI_AUDIT_LATEST = "edge://audit/latest"

    val RESOURCES: List<McpResourceSpec> = listOf(
        McpResourceSpec(
            uri = URI_DEVICE_PROFILE,
            name = "Device Profile",
            description = "Detected hardware model, RAM, display refresh rate, thermal status, and tuning plan."
        ),
        McpResourceSpec(
            uri = URI_SYSTEM_STATUS,
            name = "System Backend Status",
            description = "Live readiness of Shizuku, Magisk/KernelSU/APatch, Termux, and Samsung DeX."
        ),
        McpResourceSpec(
            uri = URI_MAGISK_MODULES,
            name = "Installed Root Modules",
            description = "Enabled, disabled, and pending-removal Magisk/KernelSU/APatch modules."
        ),
        McpResourceSpec(
            uri = URI_MAGISK_INTEGRITY,
            name = "AVB & Integrity Props",
            description = "Read-only verified boot, build tags, debuggable, and secure property checks."
        ),
        McpResourceSpec(
            uri = URI_TELEMETRY_RECENT,
            name = "Recent Telemetry",
            description = "Latest RAM, thermal, and battery snapshots collected in-session."
        ),
        McpResourceSpec(
            uri = URI_AUDIT_LATEST,
            name = "MCP Audit Trail",
            description = "Recent hash-chained MCP tool decisions and chain verification result."
        )
    )

    val PROMPTS: List<McpPromptSpec> = listOf(
        McpPromptSpec(
            name = "diagnose_bootloop_risk",
            description = "Evaluates installed root modules, boot hooks, and bootloop guard status before rebooting.",
            arguments = listOf(
                McpPromptArgument("focusModule", "Optional module ID suspected of causing instability", required = false)
            )
        ),
        McpPromptSpec(
            name = "triage_avc_denials",
            description = "Reviews SELinux avc: denied entries and recommends minimal least-privilege sepolicy rules.",
            arguments = listOf(
                McpPromptArgument("logSnippet", "Optional raw AVC denial lines to triage", required = false)
            )
        ),
        McpPromptSpec(
            name = "tune_dex_governor",
            description = "Suggests balanced or performance governor changes based on live thermals and RAM headroom."
        ),
        McpPromptSpec(
            name = "audit_mcp_security",
            description = "Audits MCP exposure, HMAC signing, token scopes, and audit hash-chain integrity."
        )
    )

    fun resourcesToJsonArray(): JSONArray {
        val arr = JSONArray()
        RESOURCES.forEach { r ->
            arr.put(
                JSONObject()
                    .put("uri", r.uri)
                    .put("name", r.name)
                    .put("description", r.description)
                    .put("mimeType", r.mimeType)
            )
        }
        return arr
    }

    fun promptsToJsonArray(): JSONArray {
        val arr = JSONArray()
        PROMPTS.forEach { p ->
            val argsArr = JSONArray()
            p.arguments.forEach { a ->
                argsArr.put(
                    JSONObject()
                        .put("name", a.name)
                        .put("description", a.description)
                        .put("required", a.required)
                )
            }
            arr.put(
                JSONObject()
                    .put("name", p.name)
                    .put("description", p.description)
                    .put("arguments", argsArr)
            )
        }
        return arr
    }

    fun renderPrompt(name: String, arguments: JSONObject): JSONObject? {
        val spec = PROMPTS.firstOrNull { it.name == name } ?: return null
        val promptText = when (name) {
            "diagnose_bootloop_risk" -> {
                val mod = arguments.optString("focusModule", "").trim()
                val modClause = if (mod.isNotEmpty()) " Pay special attention to module '$mod'." else ""
                "Read '$URI_SYSTEM_STATUS' and '$URI_MAGISK_MODULES'. Identify any bootloop risk factors (conflicting modules, missing bootloop guard, pending updates, or Zygisk flags) and recommend safe rollback steps.$modClause"
            }
            "triage_avc_denials" -> {
                val snippet = arguments.optString("logSnippet", "").trim()
                val extra = if (snippet.isNotEmpty()) "\n\nLog snippet:\n$snippet" else ""
                "Review the SELinux avc: denied entries and propose minimal, least-privilege Magisk sepolicy.rule lines without permissive wildcards. Explain each permission before applying.$extra"
            }
            "tune_dex_governor" ->
                "Read '$URI_DEVICE_PROFILE' and '$URI_TELEMETRY_RECENT'. Recommend whether to use ECO, BALANCED, or PERFORMANCE mode and list which governor toggles help most without overheating."
            "audit_mcp_security" ->
                "Read '$URI_SYSTEM_STATUS' and '$URI_AUDIT_LATEST'. Verify audit hash-chain integrity, flag any overly permissive tool policies or missing HMAC signing, and summarize hardening steps."
            else -> return null
        }

        val message = JSONObject()
            .put("role", "user")
            .put("content", JSONObject().put("type", "text").put("text", promptText))
        return JSONObject()
            .put("description", spec.description)
            .put("messages", JSONArray().put(message))
    }
}
