package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mcp.AuditChainVerification
import com.example.mcp.McpApprovalRequest
import com.example.mcp.McpApprovalStatus
import com.example.mcp.McpAuditEntry
import com.example.mcp.McpAuthPolicy
import com.example.mcp.McpConfigGenerator
import com.example.mcp.McpServerConfig
import com.example.mcp.McpServerState
import com.example.mcp.McpToolCatalog
import com.example.system.rememberCredentialGate
import com.example.ui.components.ExpandableSectionCard
import com.example.ui.components.PageHeader
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.AccentPeriwinkle
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.CodeGreen
import com.example.ui.theme.CoralRed
import com.example.ui.theme.DarkAccentText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.TerminalConsoleBg
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun McpHubScreen(
    config: McpServerConfig,
    serverState: McpServerState,
    approvalRequests: List<McpApprovalRequest>,
    auditLog: List<McpAuditEntry>,
    auditVerification: AuditChainVerification = AuditChainVerification(true, 0),
    isKeystoreEncrypted: Boolean = false,
    isMdnsAdvertising: Boolean = false,
    onToggleServer: () -> Unit,
    onUpdatePort: (Int) -> Unit,
    onToggleAllowLan: (Boolean) -> Unit,
    onToggleAutoStart: (Boolean) -> Unit,
    onToggleForegroundService: (Boolean) -> Unit = {},
    onToggleExternalIntents: (Boolean) -> Unit = {},
    onToggleRequireHmac: (Boolean) -> Unit = {},
    onToggleRequireDeviceAuth: (Boolean) -> Unit = {},
    onVerifyAuditChain: () -> Unit = {},
    onUpdateAllowedIps: (String) -> Unit = {},
    onUpdateRateLimit: (Int) -> Unit = {},
    onAddClientToken: (label: String, allowedTools: Set<String>, ttlHours: Int?) -> Unit = { _, _, _ -> },
    onRevokeClientToken: (String) -> Unit = {},
    onRotateToken: () -> Unit,
    onSetToolPolicy: (String, McpAuthPolicy) -> Unit,
    onApproveRequest: (String) -> Unit,
    onDenyRequest: (String) -> Unit,
    onClearAuditLog: () -> Unit,
    onCopyText: (String, String) -> Unit,
    onInspectScript: (String, String) -> Unit,
    onInspectTlsSnippet: () -> Unit = {},
    onDispatchTermux: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showToken by remember { mutableStateOf(false) }
    var portInput by remember(config.port) { mutableStateOf(config.port.toString()) }
    var ipAllowlistInput by remember(config.allowedClientIps) { mutableStateOf(config.allowedClientIps.joinToString(", ")) }
    var rateLimitInput by remember(config.rateLimitPerMinute) { mutableStateOf(config.rateLimitPerMinute.toString()) }
    var newClientLabel by remember { mutableStateOf("") }
    var selectedTtlHours by remember { mutableStateOf<Int?>(null) }
    var selectedScopePreset by remember { mutableStateOf("ALL") }
    var showNetworkSettings by remember { mutableStateOf(false) }
    var showConnect by remember { mutableStateOf(true) }
    var showPolicies by remember { mutableStateOf(false) }
    var showActivity by remember { mutableStateOf(false) }

    val pendingRequests = approvalRequests.filter { it.status == McpApprovalStatus.PENDING && !it.isExpired }
    val dateFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val hubJson = remember(config) { McpConfigGenerator.buildHubConfigJson(config, includeTokenInline = false) }
    val bridgeScript = remember(config) { McpConfigGenerator.buildStdioBridgeScript(config) }
    val curlCmd = remember(config) { McpConfigGenerator.buildCurlTestCommand(config) }

    val headerCard: @Composable () -> Unit = {
        PageHeader(
            title = "MCP Hub",
            subtitle = if (serverState.isRunning) {
                "${serverState.activeEndpoint} • ${serverState.totalRequests} requests"
            } else {
                "Bridge Android-Root--Runixlabs to your MCP hub"
            },
            trailing = {
                StatusPill(
                    label = if (serverState.isRunning) "Live" else "Off",
                    dotColor = if (serverState.isRunning) MintGreen else TextSecondary
                )
            }
        )
    }

    val approvalsCard: @Composable () -> Unit = {
        SoftCard(
            modifier = Modifier.border(1.5.dp, SafetyAmber, RoundedCornerShape(22.dp))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Security, contentDescription = null, tint = SafetyAmber, modifier = Modifier.size(20.dp))
                Text(
                    text = "Approval Needed (${pendingRequests.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = SafetyAmber
                )
            }
            pendingRequests.forEach { req ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(TerminalConsoleBg)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(req.toolTitle, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(req.argumentsJson, color = CodeGreen, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val credentialGate = rememberCredentialGate()
                        Button(
                            onClick = {
                                credentialGate.confirm(
                                    title = "Authorize MCP Action",
                                    description = "Confirm to execute '${req.toolTitle}' requested by an MCP client.",
                                    requireAuth = config.requireDeviceAuthForApprovals
                                ) { onApproveRequest(req.id) }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MintGreen,
                                contentColor = DarkAccentText
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("mcp_approve_${req.id}")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Approve", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = { onDenyRequest(req.id) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("mcp_deny_${req.id}")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, tint = CoralRed, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Deny", color = CoralRed)
                        }
                    }
                }
            }
        }
    }

    val serverToggleCard: @Composable () -> Unit = {
        SoftCard {
            Button(
                onClick = onToggleServer,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (serverState.isRunning) CoralRed else AccentPeriwinkle,
                    contentColor = DarkAccentText
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("mcp_server_toggle_button")
            ) {
                Icon(
                    imageVector = if (serverState.isRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (serverState.isRunning) "Stop MCP Server" else "Start MCP Server",
                    style = MaterialTheme.typography.labelLarge
                )
            }
            serverState.lastError?.let { err ->
                Text(text = err, style = MaterialTheme.typography.bodySmall, color = CoralRed)
            }
        }
    }

    val connectCard: @Composable () -> Unit = {
        ExpandableSectionCard(
            title = "Connect & Auth Token",
            subtitle = "Copy token, mcp.json, or Termux stdio bridge",
            icon = Icons.Default.Key,
            iconTint = AccentIceBlue,
            expanded = showConnect,
            onToggle = { showConnect = !showConnect },
            toggleTestTag = "mcp_toggle_connect_card"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (isKeystoreEncrypted) MintGreen else AccentIceBlue,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isKeystoreEncrypted) "Keystore AES-256-GCM encrypted" else "Protected local token store",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isKeystoreEncrypted) MintGreen else TextSecondary
                    )
                }
                Text(
                    text = "SSE: ${serverState.activeSseClients}" +
                        if (isMdnsAdvertising) " • mDNS Live" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (serverState.activeSseClients > 0 || isMdnsAdvertising) MintGreen else TextSecondary,
                    fontFamily = FontFamily.Monospace
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(TerminalConsoleBg)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = if (showToken) config.bearerToken else "${config.bearerToken.take(6)}${"•".repeat(18)}${config.bearerToken.takeLast(4)}",
                    color = CodeGreen,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { showToken = !showToken },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("mcp_toggle_token_button")
                ) {
                    Icon(
                        imageVector = if (showToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (showToken) "Hide" else "Reveal", color = TextPrimary, fontSize = 12.sp)
                }
                Button(
                    onClick = { onCopyText("MCP Bearer Token", config.bearerToken) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentPeriwinkle,
                        contentColor = DarkAccentText
                    ),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("mcp_copy_token_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy Token", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onRotateToken,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("mcp_rotate_token_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = SafetyAmber, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Rotate", color = SafetyAmber, fontSize = 12.sp)
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { onCopyText("mcp.json", hubJson) },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("mcp_copy_hub_json_button")
                ) {
                    Icon(Icons.Default.Code, contentDescription = null, tint = MintGreen, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy mcp.json", color = TextPrimary, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { onInspectScript("Termux Stdio Bridge (mcp_stdio_bridge.py)", bridgeScript) },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("mcp_view_bridge_button")
                ) {
                    Text("Stdio Bridge", color = AccentIceBlue, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { onDispatchTermux(curlCmd) },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("mcp_test_curl_button")
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, tint = MintGreen, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Test", color = TextPrimary, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { onCopyText("MCP SSE Events URL", config.eventsEndpoint) },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("mcp_copy_sse_button")
                ) {
                    Text("Copy SSE URL", color = AccentIceBlue, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onInspectTlsSnippet,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("mcp_tls_proxy_button")
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MintGreen, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("HTTPS Proxy", color = MintGreen, fontSize = 12.sp)
                }
            }
        }
    }

    val policiesCard: @Composable () -> Unit = {
        val autoCount = McpToolCatalog.ALL.count { (config.toolPolicies[it.name] ?: it.defaultPolicy) == McpAuthPolicy.ALLOW_AUTO }
        val askCount = McpToolCatalog.ALL.count { (config.toolPolicies[it.name] ?: it.defaultPolicy) == McpAuthPolicy.REQUIRE_APPROVAL }
        ExpandableSectionCard(
            title = "Tool Permissions",
            subtitle = "$autoCount Auto • $askCount Ask • ${McpToolCatalog.ALL.size - autoCount - askCount} Deny",
            icon = Icons.Default.Security,
            iconTint = MintGreen,
            expanded = showPolicies,
            onToggle = { showPolicies = !showPolicies },
            toggleTestTag = "mcp_toggle_policies_card"
        ) {
            McpToolCatalog.ALL.forEach { spec ->
                val currentPolicy = config.toolPolicies[spec.name] ?: spec.defaultPolicy
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardSurfaceElevated)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(spec.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(spec.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        McpAuthPolicy.entries.forEach { policy ->
                            FilterChip(
                                selected = currentPolicy == policy,
                                onClick = { onSetToolPolicy(spec.name, policy) },
                                label = { Text(policy.label, fontSize = 11.sp) },
                                border = null,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = when (policy) {
                                        McpAuthPolicy.ALLOW_AUTO -> MintGreen.copy(alpha = 0.2f)
                                        McpAuthPolicy.REQUIRE_APPROVAL -> SafetyAmber.copy(alpha = 0.2f)
                                        McpAuthPolicy.DENY -> CoralRed.copy(alpha = 0.2f)
                                    },
                                    selectedLabelColor = when (policy) {
                                        McpAuthPolicy.ALLOW_AUTO -> MintGreen
                                        McpAuthPolicy.REQUIRE_APPROVAL -> SafetyAmber
                                        McpAuthPolicy.DENY -> CoralRed
                                    },
                                    containerColor = TerminalConsoleBg,
                                    labelColor = TextSecondary
                                ),
                                modifier = Modifier.testTag("mcp_policy_${spec.name}_${policy.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        }
    }

    val settingsCard: @Composable () -> Unit = {
        ExpandableSectionCard(
            title = "Server Settings",
            subtitle = "Port ${config.port} • ${if (config.allowLan) "LAN enabled" else "Local only"}",
            icon = Icons.Default.Settings,
            iconTint = SafetyAmber,
            expanded = showNetworkSettings,
            onToggle = { showNetworkSettings = !showNetworkSettings },
            toggleTestTag = "mcp_toggle_settings_card"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentPeriwinkle,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f).testTag("mcp_port_input")
                )
                OutlinedButton(
                    onClick = {
                        portInput.toIntOrNull()?.takeIf { it in 1024..65535 }?.let(onUpdatePort)
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("mcp_save_port_button")
                ) {
                    Text("Apply", color = TextPrimary)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Allow LAN Access", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text(
                        text = if (config.allowLan) "Listening on 0.0.0.0 (keep token secret)" else "Safer default: 127.0.0.1 only",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (config.allowLan) SafetyAmber else TextSecondary
                    )
                }
                Switch(
                    checked = config.allowLan,
                    onCheckedChange = onToggleAllowLan,
                    colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = SafetyAmber),
                    modifier = Modifier.testTag("mcp_allow_lan_switch")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Auto-start with app", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Switch(
                    checked = config.autoStart,
                    onCheckedChange = onToggleAutoStart,
                    colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen),
                    modifier = Modifier.testTag("mcp_autostart_switch")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Foreground Service", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text(
                        text = "Keeps server alive with Approve/Deny notifications",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = config.foregroundServiceEnabled,
                    onCheckedChange = onToggleForegroundService,
                    colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen),
                    modifier = Modifier.testTag("mcp_foreground_service_switch")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("External Intent API", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text(
                        text = "Tasker / MacroDroid broadcasts (Bearer token required)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (config.allowExternalIntents) SafetyAmber else TextSecondary
                    )
                }
                Switch(
                    checked = config.allowExternalIntents,
                    onCheckedChange = onToggleExternalIntents,
                    colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = SafetyAmber),
                    modifier = Modifier.testTag("mcp_external_intents_switch")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Require HMAC-SHA256 Signing", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text(
                        text = "Verify X-MCP-Signature over method, path, timestamp, nonce & body",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (config.requireHmacSigning) MintGreen else TextSecondary
                    )
                }
                Switch(
                    checked = config.requireHmacSigning,
                    onCheckedChange = onToggleRequireHmac,
                    colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen),
                    modifier = Modifier.testTag("mcp_hmac_switch")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("PIN / Biometric Approval Gate", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text(
                        text = "Confirm device lock screen before approving privileged MCP actions",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (config.requireDeviceAuthForApprovals) MintGreen else TextSecondary
                    )
                }
                Switch(
                    checked = config.requireDeviceAuthForApprovals,
                    onCheckedChange = onToggleRequireDeviceAuth,
                    colors = SwitchDefaults.colors(checkedThumbColor = DarkAccentText, checkedTrackColor = MintGreen),
                    modifier = Modifier.testTag("mcp_device_auth_switch")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (auditVerification.isValid) "Audit Chain: Intact" else "Audit Chain: Broken",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (auditVerification.isValid) MintGreen else CoralRed
                    )
                    Text(
                        text = auditVerification.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                OutlinedButton(
                    onClick = onVerifyAuditChain,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("mcp_verify_audit_button")
                ) {
                    Text("Verify", color = AccentIceBlue)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = ipAllowlistInput,
                    onValueChange = { ipAllowlistInput = it },
                    label = { Text("IP Allowlist (CSV)") },
                    placeholder = { Text("blank = allow any w/ token") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("mcp_ip_allowlist_input")
                )
                OutlinedButton(
                    onClick = { onUpdateAllowedIps(ipAllowlistInput) },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("mcp_save_ips_button")
                ) {
                    Text("Save", color = TextPrimary)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = rateLimitInput,
                    onValueChange = { rateLimitInput = it.filter(Char::isDigit).take(3) },
                    label = { Text("Rate Limit / min") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f).testTag("mcp_rate_limit_input")
                )
                OutlinedButton(
                    onClick = { rateLimitInput.toIntOrNull()?.let(onUpdateRateLimit) },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("mcp_save_rate_limit_button")
                ) {
                    Text("Save", color = TextPrimary)
                }
            }
            if (serverState.rateLimitedCount > 0) {
                Text(
                    text = "${serverState.rateLimitedCount} request(s) throttled (HTTP 429)",
                    style = MaterialTheme.typography.labelSmall,
                    color = SafetyAmber
                )
            }
            Text("Per-Client Tokens (Scoped & Expiring)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("ALL" to "All Tools", "READ" to "Read-Only", "MAGISK_READ" to "Magisk Read").forEach { (id, label) ->
                    FilterChip(
                        selected = selectedScopePreset == id,
                        onClick = { selectedScopePreset = id },
                        label = { Text(label, fontSize = 11.sp) },
                        modifier = Modifier.testTag("mcp_scope_preset_${id.lowercase()}")
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(null to "No Expiry", 24 to "24h", 168 to "7d", 720 to "30d").forEach { (hours, label) ->
                    FilterChip(
                        selected = selectedTtlHours == hours,
                        onClick = { selectedTtlHours = hours },
                        label = { Text(label, fontSize = 11.sp) },
                        modifier = Modifier.testTag("mcp_ttl_preset_${hours ?: "none"}")
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newClientLabel,
                    onValueChange = { newClientLabel = it },
                    placeholder = { Text("e.g. Desktop Hub") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("mcp_new_client_label_input")
                )
                Button(
                    onClick = {
                        if (newClientLabel.isNotBlank()) {
                            val scopes = when (selectedScopePreset) {
                                "READ" -> McpToolCatalog.ALL.filterNot { it.isPrivileged }.map { it.name }.toSet()
                                "MAGISK_READ" -> setOf(
                                    McpToolCatalog.TOOL_MAGISK_STATUS,
                                    McpToolCatalog.TOOL_MAGISK_LIST_MODULES,
                                    McpToolCatalog.TOOL_MAGISK_LIST_DENYLIST,
                                    McpToolCatalog.TOOL_MAGISK_GET_PROP
                                )
                                else -> emptySet()
                            }
                            onAddClientToken(newClientLabel, scopes, selectedTtlHours)
                            newClientLabel = ""
                        }
                    },
                    enabled = newClientLabel.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPeriwinkle, contentColor = DarkAccentText),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("mcp_add_client_token_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Issue client token", modifier = Modifier.size(18.dp))
                }
            }
            config.clientTokens.forEach { client ->
                val isExp = client.isExpired()
                val scopeSummary = if (client.allowedTools.isEmpty()) "All tools" else "${client.allowedTools.size} scoped"
                val ttlSummary = when {
                    client.expiresAtMs == null -> "No expiry"
                    isExp -> "Expired"
                    else -> "Expires ${SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(client.expiresAtMs))}"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardSurfaceElevated)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(client.label, style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontWeight = FontWeight.Medium)
                        Text(
                            text = "${client.token.take(6)}••••${client.token.takeLast(4)} • $scopeSummary",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = ttlSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isExp) CoralRed else AccentIceBlue
                        )
                    }
                    Row {
                        IconButton(
                            onClick = { onCopyText("${client.label} MCP Token", client.token) },
                            modifier = Modifier.testTag("mcp_copy_client_${client.id}")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy client token", tint = AccentIceBlue)
                        }
                        IconButton(
                            onClick = { onRevokeClientToken(client.id) },
                            modifier = Modifier.testTag("mcp_revoke_client_${client.id}")
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Revoke client token", tint = CoralRed)
                        }
                    }
                }
            }
        }
    }

    val activityCard: @Composable () -> Unit = {
        ExpandableSectionCard(
            title = "Recent Activity",
            subtitle = if (auditLog.isEmpty()) "No requests yet" else "${auditLog.size} logged event(s)",
            icon = Icons.Default.History,
            iconTint = AccentPeriwinkle,
            expanded = showActivity,
            onToggle = { showActivity = !showActivity },
            toggleTestTag = "mcp_toggle_activity_card"
        ) {
            if (auditLog.isEmpty()) {
                Text(
                    text = "Start the server and connect your MCP hub to see activity here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(
                        onClick = onClearAuditLog,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("mcp_clear_audit_button")
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Clear", color = TextSecondary, fontSize = 12.sp)
                    }
                }
                auditLog.take(20).forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardSurfaceElevated)
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${dateFmt.format(Date(entry.timestampMs))} • ${entry.toolName}",
                                color = AccentIceBlue,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(entry.details, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusPill(
                            label = if (entry.ok) "OK" else "Blocked",
                            dotColor = if (entry.ok) MintGreen else CoralRed
                        )
                    }
                }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (maxWidth >= 840.dp) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { headerCard() }
                    if (pendingRequests.isNotEmpty()) { item { approvalsCard() } }
                    item { serverToggleCard() }
                    item { connectCard() }
                    item { Spacer(Modifier.height(8.dp)) }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { policiesCard() }
                    item { settingsCard() }
                    item { activityCard() }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { headerCard() }
                if (pendingRequests.isNotEmpty()) { item { approvalsCard() } }
                item { serverToggleCard() }
                item { connectCard() }
                item { policiesCard() }
                item { settingsCard() }
                item {
                    activityCard()
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}
