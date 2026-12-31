package com.example.mcp

import org.json.JSONArray
import org.json.JSONObject

enum class McpAuthPolicy(val label: String) {
    ALLOW_AUTO("Auto"),
    REQUIRE_APPROVAL("Ask"),
    DENY("Deny")
}

enum class McpApprovalStatus {
    PENDING,
    APPROVED,
    DENIED,
    EXPIRED
}

data class McpToolSpec(
    val name: String,
    val title: String,
    val description: String,
    val isPrivileged: Boolean,
    val defaultPolicy: McpAuthPolicy,
    val inputSchemaJson: String
)

data class McpApprovalRequest(
    val id: String,
    val toolName: String,
    val toolTitle: String,
    val argumentsJson: String,
    val summary: String,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val status: McpApprovalStatus = McpApprovalStatus.PENDING,
    val resultSummary: String = ""
) {
    val isExpired: Boolean
        get() = status == McpApprovalStatus.PENDING && System.currentTimeMillis() > expiresAtMs
}

data class McpAuditEntry(
    val id: String,
    val timestampMs: Long,
    val toolName: String,
    val decision: String,
    val ok: Boolean,
    val details: String,
    val prevHash: String = "",
    val entryHash: String = ""
)

/**
 * Named per-client Bearer token so multiple hubs (desktop, Termux, CI runner)
 * can be independently authorized and revoked without rotating the primary token.
 */
data class McpClientToken(
    val id: String,
    val label: String,
    val token: String,
    val createdAtMs: Long,
    val allowedTools: Set<String> = emptySet(), // empty = all tools allowed
    val expiresAtMs: Long? = null // null = never expires
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs != null && nowMs > expiresAtMs

    fun allowsTool(toolName: String): Boolean =
        allowedTools.isEmpty() || toolName in allowedTools
}

data class McpServerConfig(
    val port: Int = DEFAULT_PORT,
    val allowLan: Boolean = false,
    val autoStart: Boolean = false,
    val foregroundServiceEnabled: Boolean = true,
    val allowExternalIntents: Boolean = false,
    val requireHmacSigning: Boolean = false,
    val requireDeviceAuthForApprovals: Boolean = false,
    val allowedClientIps: List<String> = emptyList(),
    val rateLimitPerMinute: Int = DEFAULT_RATE_LIMIT_PER_MIN,
    val bearerToken: String,
    val clientTokens: List<McpClientToken> = emptyList(),
    val toolPolicies: Map<String, McpAuthPolicy> = McpToolCatalog.defaultPolicies()
) {
    val bindHost: String get() = if (allowLan) "0.0.0.0" else "127.0.0.1"
    val displayEndpoint: String get() = "http://${if (allowLan) "<device-ip>" else "127.0.0.1"}:$port/mcp"
    val eventsEndpoint: String get() = "http://${if (allowLan) "<device-ip>" else "127.0.0.1"}:$port/mcp/events"

    companion object {
        const val DEFAULT_PORT = 8765
        const val DEFAULT_RATE_LIMIT_PER_MIN = 60
    }
}

data class McpServerState(
    val isRunning: Boolean = false,
    val bindHost: String = "127.0.0.1",
    val port: Int = McpServerConfig.DEFAULT_PORT,
    val activeEndpoint: String = "http://127.0.0.1:${McpServerConfig.DEFAULT_PORT}/mcp",
    val totalRequests: Int = 0,
    val rateLimitedCount: Int = 0,
    val activeSseClients: Int = 0,
    val mdnsAdvertising: Boolean = false,
    val lastError: String? = null
)

object McpToolCatalog {
    const val TOOL_GET_DEVICE_PROFILE = "edge_get_device_profile"
    const val TOOL_GET_SYSTEM_STATUS = "edge_get_system_status"
    const val TOOL_LIST_TASKS = "edge_list_tasks"
    const val TOOL_LIST_OPTIMIZATIONS = "edge_list_optimizations"
    const val TOOL_GET_APPROVAL_STATUS = "edge_get_approval_status"
    const val TOOL_SET_TUNING_MODE = "edge_set_tuning_mode"
    const val TOOL_RUN_TASK = "edge_run_task"
    const val TOOL_TOGGLE_OPTIMIZATION = "edge_toggle_optimization"
    const val TOOL_DISPATCH_TERMUX = "edge_dispatch_termux"
    const val TOOL_RUN_SHELL = "edge_run_shell"
    const val TOOL_MAGISK_STATUS = "magisk_get_status"
    const val TOOL_MAGISK_LIST_MODULES = "magisk_list_modules"
    const val TOOL_MAGISK_LIST_DENYLIST = "magisk_list_denylist"
    const val TOOL_MAGISK_GET_PROP = "magisk_get_resetprop"
    const val TOOL_MAGISK_DENYLIST_ADD = "magisk_denylist_add"
    const val TOOL_MAGISK_TOGGLE_MODULE = "magisk_toggle_module"

    val ALL: List<McpToolSpec> = listOf(
        McpToolSpec(
            name = TOOL_GET_DEVICE_PROFILE,
            title = "Read Device Profile",
            description = "Returns detected hardware, RAM, display mode, thermal state, and active tuning plan.",
            isPrivileged = false,
            defaultPolicy = McpAuthPolicy.ALLOW_AUTO,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_GET_SYSTEM_STATUS,
            title = "Read Backend Status",
            description = "Returns Shizuku, Magisk/KernelSU, Termux, and active execution backend status.",
            isPrivileged = false,
            defaultPolicy = McpAuthPolicy.ALLOW_AUTO,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_LIST_TASKS,
            title = "List Idempotent Tasks",
            description = "Lists configured Android-Root--Runixlabs tasks with idempotency keys, status, and SHA-256 hashes.",
            isPrivileged = false,
            defaultPolicy = McpAuthPolicy.ALLOW_AUTO,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_LIST_OPTIMIZATIONS,
            title = "List Governor Optimizations",
            description = "Lists adaptive device governor toggles and their applied states.",
            isPrivileged = false,
            defaultPolicy = McpAuthPolicy.ALLOW_AUTO,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_GET_APPROVAL_STATUS,
            title = "Check Approval Status",
            description = "Checks status and result of a previously queued authorization request ID.",
            isPrivileged = false,
            defaultPolicy = McpAuthPolicy.ALLOW_AUTO,
            inputSchemaJson = """{"type":"object","properties":{"requestId":{"type":"string"}},"required":["requestId"],"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_MAGISK_STATUS,
            title = "Read Magisk Status",
            description = "Returns root readiness, init_boot/boot target, A/B slot, Zygisk, DenyList, and SELinux state.",
            isPrivileged = false,
            defaultPolicy = McpAuthPolicy.ALLOW_AUTO,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_MAGISK_LIST_MODULES,
            title = "List Magisk Modules",
            description = "Lists installed Magisk/KernelSU/APatch modules and their enable/Zygisk flags.",
            isPrivileged = false,
            defaultPolicy = McpAuthPolicy.ALLOW_AUTO,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_MAGISK_LIST_DENYLIST,
            title = "List Magisk DenyList",
            description = "Returns package/process entries configured on the Magisk DenyList.",
            isPrivileged = false,
            defaultPolicy = McpAuthPolicy.ALLOW_AUTO,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_MAGISK_GET_PROP,
            title = "Read System Property",
            description = "Reads a sanitized system property via resetprop.",
            isPrivileged = false,
            defaultPolicy = McpAuthPolicy.ALLOW_AUTO,
            inputSchemaJson = """{"type":"object","properties":{"propName":{"type":"string"}},"required":["propName"],"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_SET_TUNING_MODE,
            title = "Set Tuning Mode",
            description = "Switches the device tuning mode to AUTO, PERFORMANCE, BALANCED, or ECO.",
            isPrivileged = true,
            defaultPolicy = McpAuthPolicy.REQUIRE_APPROVAL,
            inputSchemaJson = """{"type":"object","properties":{"mode":{"type":"string","enum":["AUTO","PERFORMANCE","BALANCED","ECO"]}},"required":["mode"],"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_RUN_TASK,
            title = "Execute Idempotent Task",
            description = "Runs a registered task by its exact idempotencyKey and runs post-state verification.",
            isPrivileged = true,
            defaultPolicy = McpAuthPolicy.REQUIRE_APPROVAL,
            inputSchemaJson = """{"type":"object","properties":{"idempotencyKey":{"type":"string"}},"required":["idempotencyKey"],"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_TOGGLE_OPTIMIZATION,
            title = "Toggle Governor Optimization",
            description = "Applies or reverts a specific governor optimization by its exact key.",
            isPrivileged = true,
            defaultPolicy = McpAuthPolicy.REQUIRE_APPROVAL,
            inputSchemaJson = """{"type":"object","properties":{"key":{"type":"string"}},"required":["key"],"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_DISPATCH_TERMUX,
            title = "Dispatch Termux Script",
            description = "Sends a script to Termux via RUN_COMMAND (with clipboard fallback).",
            isPrivileged = true,
            defaultPolicy = McpAuthPolicy.REQUIRE_APPROVAL,
            inputSchemaJson = """{"type":"object","properties":{"script":{"type":"string"},"background":{"type":"boolean"}},"required":["script"],"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_MAGISK_DENYLIST_ADD,
            title = "Add App to DenyList",
            description = "Adds a sanitized package (and optional process) to the Magisk DenyList.",
            isPrivileged = true,
            defaultPolicy = McpAuthPolicy.REQUIRE_APPROVAL,
            inputSchemaJson = """{"type":"object","properties":{"packageName":{"type":"string"},"processName":{"type":"string"}},"required":["packageName"],"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_MAGISK_TOGGLE_MODULE,
            title = "Toggle Magisk Module",
            description = "Enables or disables an installed Magisk module (reboot required to take effect).",
            isPrivileged = true,
            defaultPolicy = McpAuthPolicy.REQUIRE_APPROVAL,
            inputSchemaJson = """{"type":"object","properties":{"moduleId":{"type":"string"},"enable":{"type":"boolean"}},"required":["moduleId","enable"],"additionalProperties":false}"""
        ),
        McpToolSpec(
            name = TOOL_RUN_SHELL,
            title = "Execute Shell Command",
            description = "Executes a raw command through the active privileged backend. Locked to Deny by default.",
            isPrivileged = true,
            defaultPolicy = McpAuthPolicy.DENY,
            inputSchemaJson = """{"type":"object","properties":{"command":{"type":"string"}},"required":["command"],"additionalProperties":false}"""
        )
    )

    fun findByName(name: String): McpToolSpec? = ALL.firstOrNull { it.name == name }

    fun defaultPolicies(): Map<String, McpAuthPolicy> = ALL.associate { it.name to it.defaultPolicy }

    fun toMcpToolsJsonArray(): JSONArray {
        val arr = JSONArray()
        ALL.forEach { spec ->
            arr.put(
                JSONObject().apply {
                    put("name", spec.name)
                    put("description", spec.description)
                    put("inputSchema", JSONObject(spec.inputSchemaJson))
                }
            )
        }
        return arr
    }
}
