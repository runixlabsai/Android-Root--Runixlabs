package com.example.system

import com.example.device.DeviceProfile
import com.example.mcp.AuditChainVerification
import com.example.mcp.McpAuditEntry
import com.example.mcp.McpServerConfig
import com.example.mcp.McpServerState
import com.example.root.IntegrityCheckItem
import com.example.root.MagiskModuleInfo
import com.example.shizuku.SystemStatus
import org.json.JSONArray
import org.json.JSONObject

/**
 * Generates a safe, redacted diagnostic JSON bundle suitable for sharing or bug triage.
 * Automatically scrubs Bearer tokens, client tokens, IP allowlists, and serial-like values.
 */
object RedactedDiagnosticsExporter {

    private val BEARER_REGEX = Regex("""(?i)bearer\s+[a-z0-9._~+/-]{12,}""")
    private val HEX_SECRET_REGEX = Regex("""\b[a-fA-F0-9]{32,}\b""")
    private val IPV4_REGEX = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")

    fun sanitizeText(input: String): String {
        return input
            .replace(BEARER_REGEX, "Bearer [REDACTED]")
            .replace(HEX_SECRET_REGEX) { match ->
                val v = match.value
                "${v.take(6)}…[REDACTED_HEX]"
            }
            .replace(IPV4_REGEX) { match ->
                val ip = match.value
                if (ip == "127.0.0.1" || ip == "0.0.0.0") ip else "[REDACTED_IP]"
            }
    }

    fun buildRedactedBundleJson(
        profile: DeviceProfile?,
        status: SystemStatus,
        mcpConfig: McpServerConfig,
        mcpState: McpServerState,
        auditEntries: List<McpAuditEntry>,
        auditVerification: AuditChainVerification,
        magiskModules: List<MagiskModuleInfo>,
        integrityChecks: List<IntegrityCheckItem>,
        recentLogs: List<String>
    ): String {
        val root = JSONObject()
        root.put("format", "shizuku_edge_redacted_diagnostics_v1")
        root.put("generatedAtMs", System.currentTimeMillis())

        val dev = JSONObject().apply {
            put("model", profile?.displayName ?: "unknown")
            put("android", status.androidVersion)
            put("abi", status.abi)
            put("soc", status.cpuModel)
            put("ramTotalMb", profile?.memory?.totalRamMb ?: 0)
            put("dexActive", status.isSamsungDeXActive)
            put("shizukuRunning", status.isShizukuRunning)
            put("termuxInstalled", status.isTermuxInstalled)
        }
        root.put("device", dev)

        val ms = status.magiskStatus
        val magisk = JSONObject().apply {
            put("manager", ms.managerName)
            put("rootGranted", ms.isRootGranted)
            put("version", ms.magiskVersion)
            put("targetPartition", ms.targetBootPartition)
            put("abSlot", ms.abSlotSuffix)
            put("zygiskEnabled", ms.isZygiskEnabled)
            put("denyListEnforced", ms.isDenyListEnforced)
            put("selinuxMode", ms.selinuxMode)
            put("verifiedBoot", ms.verifiedBootState)
            put("moduleCount", magiskModules.size)
            put("enabledModuleCount", magiskModules.count { it.isEnabled })
        }
        root.put("magisk", magisk)

        val checksArr = JSONArray()
        integrityChecks.forEach { item ->
            checksArr.put(
                JSONObject()
                    .put("key", item.key)
                    .put("level", item.level.name)
                    .put("value", sanitizeText(item.value))
            )
        }
        root.put("integrityChecks", checksArr)

        val mcp = JSONObject().apply {
            put("isRunning", mcpState.isRunning)
            put("allowLan", mcpConfig.allowLan)
            put("requireHmac", mcpConfig.requireHmacSigning)
            put("requireAuthGate", mcpConfig.requireDeviceAuthForApprovals)
            put("port", mcpState.port)
            put("totalRequests", mcpState.totalRequests)
            put("rateLimitedCount", mcpState.rateLimitedCount)
            put("activeSseClients", mcpState.activeSseClients)
            put("clientTokenCount", mcpConfig.clientTokens.size)
            put("ipAllowlistCount", mcpConfig.allowedClientIps.size)
            put("bearerToken", "[REDACTED]")
            put("auditChainValid", auditVerification.isValid)
            put("auditChainChecked", auditVerification.checkedCount)
            put("auditCount", auditEntries.size)
        }
        root.put("mcp", mcp)

        val logsArr = JSONArray()
        recentLogs.takeLast(80).forEach { line -> logsArr.put(sanitizeText(line)) }
        root.put("recentDiagnostics", logsArr)

        return root.toString(2)
    }
}
