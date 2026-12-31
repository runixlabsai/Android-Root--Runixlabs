package com.example.mcp

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Stores MCP Hub server configuration, per-tool authorization policies,
 * Keystore-encrypted Bearer tokens (primary + named per-client tokens),
 * IP allowlist, rate limit settings, and bounded audit logs.
 */
class McpPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadConfig(): McpServerConfig {
        val storedRawToken = prefs.getString(KEY_BEARER_TOKEN, null).orEmpty()
        var token = SecureTokenStore.decrypt(storedRawToken)
        if (token.length < 32) {
            token = generateSecureToken()
            prefs.edit { putString(KEY_BEARER_TOKEN, SecureTokenStore.encrypt(token)) }
        } else if (!storedRawToken.startsWith("enc:v1:") && SecureTokenStore.isHardwareKeystoreAvailable) {
            // Silently upgrade legacy token into Android Keystore encryption
            prefs.edit { putString(KEY_BEARER_TOKEN, SecureTokenStore.encrypt(token)) }
        }

        val policies = McpToolCatalog.defaultPolicies().toMutableMap()
        val rawPolicies = prefs.getString(KEY_TOOL_POLICIES, null)
        if (!rawPolicies.isNullOrBlank()) {
            runCatching {
                val obj = JSONObject(rawPolicies)
                obj.keys().forEach { key ->
                    if (policies.containsKey(key)) {
                        val parsed = runCatching { McpAuthPolicy.valueOf(obj.getString(key)) }.getOrNull()
                        if (parsed != null) policies[key] = parsed
                    }
                }
            }
        }

        val allowedIps = prefs.getString(KEY_ALLOWED_IPS, "")
            .orEmpty()
            .split(',', '\n', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        return McpServerConfig(
            port = prefs.getInt(KEY_PORT, McpServerConfig.DEFAULT_PORT).coerceIn(1024, 65535),
            allowLan = prefs.getBoolean(KEY_ALLOW_LAN, false),
            autoStart = prefs.getBoolean(KEY_AUTO_START, false),
            foregroundServiceEnabled = prefs.getBoolean(KEY_FGS_ENABLED, true),
            allowExternalIntents = prefs.getBoolean(KEY_ALLOW_EXTERNAL_INTENTS, false),
            requireHmacSigning = prefs.getBoolean(KEY_REQUIRE_HMAC, false),
            requireDeviceAuthForApprovals = prefs.getBoolean(KEY_REQUIRE_DEVICE_AUTH, false),
            allowedClientIps = allowedIps,
            rateLimitPerMinute = prefs.getInt(KEY_RATE_LIMIT, McpServerConfig.DEFAULT_RATE_LIMIT_PER_MIN)
                .coerceIn(5, 600),
            bearerToken = token,
            clientTokens = loadClientTokens(),
            toolPolicies = policies
        )
    }

    fun saveConfig(config: McpServerConfig) {
        val policyObj = JSONObject()
        config.toolPolicies.forEach { (k, v) -> policyObj.put(k, v.name) }
        val cleanIps = config.allowedClientIps
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(",")
        prefs.edit {
            putInt(KEY_PORT, config.port.coerceIn(1024, 65535))
            putBoolean(KEY_ALLOW_LAN, config.allowLan)
            putBoolean(KEY_AUTO_START, config.autoStart)
            putBoolean(KEY_FGS_ENABLED, config.foregroundServiceEnabled)
            putBoolean(KEY_ALLOW_EXTERNAL_INTENTS, config.allowExternalIntents)
            putBoolean(KEY_REQUIRE_HMAC, config.requireHmacSigning)
            putBoolean(KEY_REQUIRE_DEVICE_AUTH, config.requireDeviceAuthForApprovals)
            putString(KEY_ALLOWED_IPS, cleanIps)
            putInt(KEY_RATE_LIMIT, config.rateLimitPerMinute.coerceIn(5, 600))
            putString(KEY_BEARER_TOKEN, SecureTokenStore.encrypt(config.bearerToken))
            putString(KEY_TOOL_POLICIES, policyObj.toString())
        }
        saveClientTokens(config.clientTokens)
    }

    fun rotateToken(): String {
        val next = generateSecureToken()
        prefs.edit { putString(KEY_BEARER_TOKEN, SecureTokenStore.encrypt(next)) }
        return next
    }

    private fun loadClientTokens(): List<McpClientToken> {
        val raw = prefs.getString(KEY_CLIENT_TOKENS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val token = SecureTokenStore.decrypt(o.optString("token"))
                    if (token.length < 16) continue
                    val scopesArr = o.optJSONArray("allowedTools")
                    val allowedTools = if (scopesArr != null) {
                        buildSet {
                            for (j in 0 until scopesArr.length()) {
                                val t = scopesArr.optString(j).trim()
                                if (t.isNotEmpty()) add(t)
                            }
                        }
                    } else {
                        emptySet()
                    }
                    val expiresAt = if (o.has("expiresAtMs") && !o.isNull("expiresAtMs")) {
                        o.optLong("expiresAtMs").takeIf { it > 0L }
                    } else {
                        null
                    }
                    add(
                        McpClientToken(
                            id = o.optString("id"),
                            label = o.optString("label").ifBlank { "Client" },
                            token = token,
                            createdAtMs = o.optLong("createdAtMs"),
                            allowedTools = allowedTools,
                            expiresAtMs = expiresAt
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveClientTokens(tokens: List<McpClientToken>) {
        val arr = JSONArray()
        tokens.take(12).forEach { ct ->
            val scopesArr = JSONArray()
            ct.allowedTools.sorted().forEach { scopesArr.put(it) }
            arr.put(
                JSONObject().apply {
                    put("id", ct.id)
                    put("label", ct.label.take(48))
                    put("token", SecureTokenStore.encrypt(ct.token))
                    put("createdAtMs", ct.createdAtMs)
                    put("allowedTools", scopesArr)
                    if (ct.expiresAtMs != null) put("expiresAtMs", ct.expiresAtMs)
                }
            )
        }
        prefs.edit { putString(KEY_CLIENT_TOKENS, arr.toString()) }
    }

    fun loadAuditLog(): List<McpAuditEntry> {
        val raw = prefs.getString(KEY_AUDIT_LOG, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        McpAuditEntry(
                            id = o.optString("id"),
                            timestampMs = o.optLong("timestampMs"),
                            toolName = o.optString("toolName"),
                            decision = o.optString("decision"),
                            ok = o.optBoolean("ok"),
                            details = o.optString("details"),
                            prevHash = o.optString("prevHash"),
                            entryHash = o.optString("entryHash")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveAuditLog(entries: List<McpAuditEntry>) {
        val trimmed = entries.take(MAX_AUDIT_ENTRIES)
        val arr = JSONArray()
        trimmed.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("timestampMs", e.timestampMs)
                    put("toolName", e.toolName)
                    put("decision", e.decision)
                    put("ok", e.ok)
                    put("details", e.details.take(300))
                    put("prevHash", e.prevHash)
                    put("entryHash", e.entryHash)
                }
            )
        }
        prefs.edit { putString(KEY_AUDIT_LOG, arr.toString()) }
    }

    companion object {
        private const val PREFS_NAME = "shizuku_edge_mcp_prefs"
        private const val KEY_BEARER_TOKEN = "mcp_bearer_token"
        private const val KEY_CLIENT_TOKENS = "mcp_client_tokens"
        private const val KEY_PORT = "mcp_port"
        private const val KEY_ALLOW_LAN = "mcp_allow_lan"
        private const val KEY_AUTO_START = "mcp_auto_start"
        private const val KEY_FGS_ENABLED = "mcp_fgs_enabled"
        private const val KEY_ALLOW_EXTERNAL_INTENTS = "mcp_allow_external_intents"
        private const val KEY_REQUIRE_HMAC = "mcp_require_hmac"
        private const val KEY_REQUIRE_DEVICE_AUTH = "mcp_require_device_auth"
        private const val KEY_ALLOWED_IPS = "mcp_allowed_ips"
        private const val KEY_RATE_LIMIT = "mcp_rate_limit_per_min"
        private const val KEY_TOOL_POLICIES = "mcp_tool_policies"
        private const val KEY_AUDIT_LOG = "mcp_audit_log"
        private const val MAX_AUDIT_ENTRIES = 80

        fun generateSecureToken(numBytes: Int = 32): String {
            val bytes = ByteArray(numBytes)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
