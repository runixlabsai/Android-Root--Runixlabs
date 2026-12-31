package com.example.mcp

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Callback interface separating transport/auth enforcement from actual
 * Android/Room/Shizuku tool execution logic.
 */
interface McpToolExecutor {
    suspend fun executeAuthorizedTool(toolName: String, arguments: JSONObject): McpToolExecutionResult
    suspend fun readResource(uri: String): JSONObject? = null
    fun findApprovalRequest(requestId: String): McpApprovalRequest?
    fun queueApprovalRequest(spec: McpToolSpec, arguments: JSONObject): McpApprovalRequest
    fun recordAudit(toolName: String, decision: String, ok: Boolean, details: String)
    fun currentConfig(): McpServerConfig
}

data class McpToolExecutionResult(
    val ok: Boolean,
    val contentJson: JSONObject,
    val summary: String
)

/**
 * Hardened embedded MCP Streamable HTTP / JSON-RPC 2.0 + SSE event server.
 *
 * Safeguards:
 * - Binds to loopback `127.0.0.1` by default (LAN requires explicit opt-in).
 * - Optional client IP allowlist (loopback always allowed).
 * - Sliding-window per-IP rate limiting (returns HTTP 429).
 * - Constant-time Bearer auth supporting primary token + named per-client tokens.
 * - Real-time Bearer-authenticated Server-Sent Events at `GET /mcp/events` (capped at 4 clients).
 * - Caps request headers (16 KB) & payloads (256 KB); never emits wildcard CORS headers.
 */
class McpServerEngine(
    private val executor: McpToolExecutor
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val rateBuckets = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val seenNonces = ConcurrentHashMap<String, Long>()
    private val activeSessions = ConcurrentHashMap<String, Long>()
    private val sseSubscribers = CopyOnWriteArrayList<SseClient>()

    private val _state = MutableStateFlow(McpServerState())
    val state: StateFlow<McpServerState> = _state.asStateFlow()

    @Synchronized
    fun start(config: McpServerConfig) {
        stop()
        val bindAddress = try {
            InetAddress.getByName(config.bindHost)
        } catch (t: Throwable) {
            _state.value = McpServerState(
                isRunning = false,
                port = config.port,
                lastError = "Invalid bind address: ${t.message}"
            )
            return
        }

        val socket = try {
            ServerSocket(config.port, 16, bindAddress)
        } catch (t: Throwable) {
            _state.value = McpServerState(
                isRunning = false,
                bindHost = config.bindHost,
                port = config.port,
                lastError = "Unable to bind port ${config.port}: ${t.message}"
            )
            return
        }

        serverSocket = socket
        _state.value = McpServerState(
            isRunning = true,
            bindHost = config.bindHost,
            port = socket.localPort,
            activeEndpoint = "http://${if (config.allowLan) "<device-ip>" else "127.0.0.1"}:${socket.localPort}/mcp",
            totalRequests = _state.value.totalRequests,
            rateLimitedCount = _state.value.rateLimitedCount,
            activeSseClients = 0,
            lastError = null
        )

        acceptJob = scope.launch {
            while (!socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: Throwable) {
                    break
                }
                launch { handleClient(client) }
            }
        }
    }

    @Synchronized
    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        sseSubscribers.forEach { runCatching { it.socket.close() } }
        sseSubscribers.clear()
        rateBuckets.clear()
        seenNonces.clear()
        activeSessions.clear()
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = _state.value.copy(isRunning = false, activeSseClients = 0)
    }

    /**
     * Broadcasts a JSON-RPC notification over active SSE (`GET /mcp/events`) connections.
     */
    fun publishEvent(eventName: String, payload: JSONObject) {
        if (sseSubscribers.isEmpty()) return
        val frame = buildSseFrame(eventName, payload)
        val bytes = frame.toByteArray(Charsets.UTF_8)
        sseSubscribers.forEach { client ->
            val ok = runCatching {
                synchronized(client.output) {
                    client.output.write(bytes)
                    client.output.flush()
                }
            }.isSuccess
            if (!ok) {
                sseSubscribers.remove(client)
                runCatching { client.socket.close() }
            }
        }
        _state.value = _state.value.copy(activeSseClients = sseSubscribers.size)
    }

    fun publishProgress(operationId: String, phase: String, progress: Float, message: String) {
        val payload = JSONObject()
            .put("operationId", operationId)
            .put("phase", phase)
            .put("progress", progress.coerceIn(0f, 1f).toDouble())
            .put("message", message.take(240))
            .put("timestampMs", System.currentTimeMillis())
        publishEvent("edge/progress", payload)
    }

    private suspend fun handleClient(socket: Socket) {
        val remoteIp = normalizeIp(socket.inetAddress?.hostAddress.orEmpty())
        val config = executor.currentConfig()

        // 1. Optional IP Allowlist check before reading request body
        if (!isClientIpAllowed(remoteIp, config.allowedClientIps)) {
            executor.recordAudit("network", "IP_BLOCKED", false, "Blocked non-allowlisted IP: $remoteIp")
            runCatching {
                socket.use {
                    writeHttpResponse(
                        it.getOutputStream(),
                        403,
                        "Forbidden",
                        """{"jsonrpc":"2.0","id":null,"error":{"code":-32005,"message":"Client IP not in allowlist"}}"""
                    )
                }
            }
            return
        }

        // 2. Per-IP sliding-window rate limit
        if (!allowRateLimit(remoteIp, config.rateLimitPerMinute)) {
            _state.value = _state.value.copy(rateLimitedCount = _state.value.rateLimitedCount + 1)
            executor.recordAudit("network", "RATE_LIMITED", false, "Exceeded ${config.rateLimitPerMinute}/min from $remoteIp")
            runCatching {
                socket.use {
                    writeHttpResponse(
                        it.getOutputStream(),
                        429,
                        "Too Many Requests",
                        """{"jsonrpc":"2.0","id":null,"error":{"code":-32006,"message":"Rate limit exceeded"}}"""
                    )
                }
            }
            return
        }

        val input = try {
            socket.soTimeout = 10_000
            BufferedInputStream(socket.getInputStream())
        } catch (_: Throwable) {
            runCatching { socket.close() }
            return
        }
        val output = socket.getOutputStream()

        val request = parseHttpRequest(input) ?: run {
            socket.use { writeHttpResponse(output, 400, "Bad Request", """{"error":"Malformed HTTP request"}""") }
            return
        }

        if (request.method == "GET" && request.path == "/health") {
            socket.use {
                val health = JSONObject()
                    .put("ok", true)
                    .put("server", "android-root--runixlabs-mcp")
                    .put("protocol", MCP_PROTOCOL_VERSION)
                    .put("sseClients", sseSubscribers.size)
                writeHttpResponse(output, 200, "OK", health.toString())
            }
            return
        }

        val authHeader = request.headers["authorization"].orEmpty()
        val authClient = authenticateClient(authHeader, config)

        // 3. Bearer-authenticated real-time Server-Sent Events stream
        if (request.method == "GET" && request.path == "/mcp/events") {
            if (authClient == null) {
                executor.recordAudit("auth", "REJECTED", false, "Unauthorized SSE attempt from $remoteIp")
                socket.use {
                    writeHttpResponse(
                        output,
                        401,
                        "Unauthorized",
                        """{"jsonrpc":"2.0","id":null,"error":{"code":-32001,"message":"Unauthorized: valid non-expired Bearer token required"}}"""
                    )
                }
                return
            }
            if (sseSubscribers.size >= MAX_SSE_CLIENTS) {
                socket.use {
                    writeHttpResponse(output, 503, "Service Unavailable", """{"error":"Max SSE subscribers reached"}""")
                }
                return
            }
            serveSseStream(socket, output, authClient.label)
            return
        }

        socket.use {
            // Streamable HTTP session termination
            if (request.method == "DELETE" && request.path == "/mcp") {
                if (authClient == null) {
                    writeHttpResponse(output, 401, "Unauthorized", """{"error":"Unauthorized"}""")
                    return
                }
                val sessionId = request.headers["mcp-session-id"].orEmpty().trim()
                if (sessionId.isNotEmpty()) activeSessions.remove(sessionId)
                writeHttpResponse(output, 204, "No Content", "")
                return
            }

            if (request.method != "POST" || request.path != "/mcp") {
                writeHttpResponse(output, 404, "Not Found", """{"error":"Use GET /health, GET /mcp/events, POST /mcp, or DELETE /mcp"}""")
                return
            }

            if (request.bodyTooLarge) {
                writeHttpResponse(output, 413, "Payload Too Large", """{"error":"Body exceeds 256KB limit"}""")
                return
            }

            if (authClient == null) {
                executor.recordAudit("auth", "REJECTED", false, "Invalid or expired Bearer token from $remoteIp")
                writeHttpResponse(
                    output,
                    401,
                    "Unauthorized",
                    """{"jsonrpc":"2.0","id":null,"error":{"code":-32001,"message":"Unauthorized: valid non-expired Bearer token required"}}"""
                )
                return
            }

            // Optional replay protection headers when sent by LAN/automated hubs
            val replayError = validateReplayHeaders(
                timestampHeader = request.headers["x-mcp-timestamp"],
                nonceHeader = request.headers["x-mcp-nonce"]
            )
            if (replayError != null) {
                executor.recordAudit("auth", "REPLAY_BLOCKED", false, "[$remoteIp] $replayError")
                writeHttpResponse(
                    output,
                    409,
                    "Conflict",
                    """{"jsonrpc":"2.0","id":null,"error":{"code":-32007,"message":"$replayError"}}"""
                )
                return
            }

            // Optional or required HMAC-SHA256 request signing
            val hmacError = McpRequestSigner.verify(
                secret = authClient.matchedToken,
                method = request.method,
                path = request.path,
                timestampHeader = request.headers[McpRequestSigner.HEADER_TIMESTAMP],
                nonceHeader = request.headers[McpRequestSigner.HEADER_NONCE],
                signatureHeader = request.headers[McpRequestSigner.HEADER_SIGNATURE],
                body = request.body,
                requireSignature = config.requireHmacSigning
            )
            if (hmacError != null) {
                executor.recordAudit("auth", "HMAC_FAILED", false, "[$remoteIp] $hmacError")
                writeHttpResponse(
                    output,
                    401,
                    "Unauthorized",
                    """{"jsonrpc":"2.0","id":null,"error":{"code":-32008,"message":"$hmacError"}}"""
                )
                return
            }

            _state.value = _state.value.copy(totalRequests = _state.value.totalRequests + 1)

            val responseBody = handleJsonRpcBody(request.body, config, authClient.label, authClient.allowedTools)
            val incomingSession = request.headers["mcp-session-id"]?.trim().orEmpty()
            val responseSession = when {
                incomingSession.isNotEmpty() -> {
                    activeSessions[incomingSession] = System.currentTimeMillis()
                    incomingSession
                }
                request.body.contains("\"initialize\"") -> {
                    UUID.randomUUID().toString().also { activeSessions[it] = System.currentTimeMillis() }
                }
                else -> null
            }
            val extraHeaders = if (responseSession != null) {
                mapOf("Mcp-Session-Id" to responseSession)
            } else {
                emptyMap()
            }
            if (responseBody == null) {
                writeHttpResponse(output, 202, "Accepted", "", extraHeaders)
            } else {
                writeHttpResponse(output, 200, "OK", responseBody, extraHeaders)
            }
        }
    }

    private suspend fun serveSseStream(socket: Socket, output: OutputStream, clientLabel: String) {
        val sseClient = SseClient(socket, output, clientLabel)
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/event-stream; charset=utf-8\r\n")
            append("Cache-Control: no-cache, no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: keep-alive\r\n\r\n")
        }
        val opened = runCatching {
            socket.soTimeout = 0
            synchronized(output) {
                output.write(headers.toByteArray(Charsets.UTF_8))
                val hello = buildSseFrame(
                    "edge/connected",
                    JSONObject().put("client", clientLabel).put("protocol", MCP_PROTOCOL_VERSION)
                )
                output.write(hello.toByteArray(Charsets.UTF_8))
                output.flush()
            }
        }.isSuccess
        if (!opened) {
            runCatching { socket.close() }
            return
        }

        sseSubscribers.add(sseClient)
        _state.value = _state.value.copy(activeSseClients = sseSubscribers.size)
        try {
            // Keep SSE connection alive with periodic heartbeat comments until client disconnects
            while (!socket.isClosed && sseSubscribers.contains(sseClient)) {
                delay(15_000L)
                val beat = runCatching {
                    synchronized(output) {
                        output.write(": heartbeat\n\n".toByteArray(Charsets.UTF_8))
                        output.flush()
                    }
                }.isSuccess
                if (!beat) break
            }
        } finally {
            sseSubscribers.remove(sseClient)
            runCatching { socket.close() }
            _state.value = _state.value.copy(activeSseClients = sseSubscribers.size)
        }
    }

    internal suspend fun handleJsonRpcBody(
        rawBody: String,
        config: McpServerConfig,
        clientLabel: String = "Primary",
        allowedTools: Set<String> = emptySet()
    ): String? {
        val trimmed = rawBody.trim()
        if (trimmed.startsWith("[")) {
            val batch = try {
                JSONArray(trimmed)
            } catch (_: Throwable) {
                return jsonRpcError(JSONObject.NULL, -32700, "Parse error: invalid JSON batch").toString()
            }
            if (batch.length() == 0) {
                return jsonRpcError(JSONObject.NULL, -32600, "Invalid Request: empty batch").toString()
            }
            val responses = JSONArray()
            val maxBatch = minOf(batch.length(), 16)
            for (i in 0 until maxBatch) {
                val item = batch.optJSONObject(i)
                if (item == null) {
                    responses.put(jsonRpcError(JSONObject.NULL, -32600, "Invalid batch item"))
                    continue
                }
                val r = handleJsonRpc(item.toString(), config, clientLabel, allowedTools)
                if (r != null) responses.put(r)
            }
            return if (responses.length() == 0) null else responses.toString()
        }
        return handleJsonRpc(trimmed, config, clientLabel, allowedTools)?.toString()
    }

    internal suspend fun handleJsonRpc(
        rawBody: String,
        config: McpServerConfig,
        clientLabel: String = "Primary",
        allowedTools: Set<String> = emptySet()
    ): JSONObject? {
        val req = try {
            JSONObject(rawBody)
        } catch (_: Throwable) {
            return jsonRpcError(JSONObject.NULL, -32700, "Parse error: invalid JSON")
        }

        val id = if (req.has("id")) req.get("id") else JSONObject.NULL
        val method = req.optString("method", "")
        val params = req.optJSONObject("params") ?: JSONObject()

        return when (method) {
            "notifications/initialized" -> null
            "initialize" -> {
                val caps = JSONObject()
                    .put("tools", JSONObject().put("listChanged", false))
                    .put("resources", JSONObject().put("listChanged", false).put("subscribe", false))
                    .put("prompts", JSONObject().put("listChanged", false))
                val result = JSONObject().apply {
                    put("protocolVersion", MCP_PROTOCOL_VERSION)
                    put("capabilities", caps)
                    put(
                        "serverInfo",
                        JSONObject()
                            .put("name", "android-root--runixlabs-mcp")
                            .put("version", "2.2.0")
                    )
                }
                jsonRpcResult(id, result)
            }
            "ping" -> jsonRpcResult(id, JSONObject())
            "tools/list" -> jsonRpcResult(id, JSONObject().put("tools", McpToolCatalog.toMcpToolsJsonArray()))
            "tools/call" -> handleToolCall(id, params, config, clientLabel, allowedTools)
            "resources/list" -> jsonRpcResult(id, JSONObject().put("resources", McpResourcePromptCatalog.resourcesToJsonArray()))
            "resources/read" -> {
                val uri = params.optString("uri", "").trim()
                if (uri.isBlank()) {
                    jsonRpcError(id, -32602, "Missing required argument: uri")
                } else {
                    val data = executor.readResource(uri)
                    if (data == null) {
                        jsonRpcError(id, -32002, "Resource not found: $uri")
                    } else {
                        val content = JSONObject()
                            .put("uri", uri)
                            .put("mimeType", "application/json")
                            .put("text", data.toString(2))
                        jsonRpcResult(id, JSONObject().put("contents", JSONArray().put(content)))
                    }
                }
            }
            "prompts/list" -> jsonRpcResult(id, JSONObject().put("prompts", McpResourcePromptCatalog.promptsToJsonArray()))
            "prompts/get" -> {
                val name = params.optString("name", "").trim()
                val args = params.optJSONObject("arguments") ?: JSONObject()
                val rendered = McpResourcePromptCatalog.renderPrompt(name, args)
                if (rendered == null) {
                    jsonRpcError(id, -32602, "Unknown prompt: $name")
                } else {
                    jsonRpcResult(id, rendered)
                }
            }
            else -> jsonRpcError(id, -32601, "Method not found: $method")
        }
    }

    private suspend fun handleToolCall(
        id: Any,
        params: JSONObject,
        config: McpServerConfig,
        clientLabel: String,
        allowedTools: Set<String>
    ): JSONObject {
        val toolName = params.optString("name", "").trim()
        val args = params.optJSONObject("arguments") ?: JSONObject()
        val spec = McpToolCatalog.findByName(toolName)
            ?: return jsonRpcError(id, -32602, "Unknown tool: $toolName")

        if (allowedTools.isNotEmpty() && toolName !in allowedTools && toolName != McpToolCatalog.TOOL_GET_APPROVAL_STATUS) {
            executor.recordAudit(toolName, "DENIED_BY_SCOPE", false, "[$clientLabel] Token scope denies tool")
            return jsonRpcError(id, -32003, "Token scope does not allow tool '$toolName'.")
        }

        if (toolName == McpToolCatalog.TOOL_GET_APPROVAL_STATUS) {
            val reqId = args.optString("requestId", "").trim()
            if (reqId.isBlank()) {
                return jsonRpcError(id, -32602, "Missing required argument: requestId")
            }
            val found = executor.findApprovalRequest(reqId)
                ?: return jsonRpcError(id, -32004, "Approval request not found: $reqId")
            val payload = JSONObject().apply {
                put("requestId", found.id)
                put("toolName", found.toolName)
                put("status", if (found.isExpired) McpApprovalStatus.EXPIRED.name else found.status.name)
                put("resultSummary", found.resultSummary)
            }
            return wrapToolContent(id, payload, isError = false)
        }

        val policy = config.toolPolicies[toolName] ?: spec.defaultPolicy
        return when (policy) {
            McpAuthPolicy.DENY -> {
                executor.recordAudit(toolName, "DENIED_BY_POLICY", false, "[$clientLabel] Blocked by user policy")
                jsonRpcError(id, -32003, "Tool '$toolName' is denied by Android-Root--Runixlabs policy.")
            }
            McpAuthPolicy.REQUIRE_APPROVAL -> {
                val pending = executor.queueApprovalRequest(spec, args)
                executor.recordAudit(toolName, "PENDING_APPROVAL", true, "[$clientLabel] Queued ${pending.id.take(8)}")
                val payload = JSONObject().apply {
                    put("status", "pending_approval")
                    put("requestId", pending.id)
                    put("toolName", spec.name)
                    put("expiresAtMs", pending.expiresAtMs)
                    put("message", "Authorization required in Android-Root--Runixlabs notification or MCP Hub tab. Poll edge_get_approval_status with requestId.")
                }
                publishEvent("edge/approvalQueued", payload)
                wrapToolContent(id, payload, isError = false)
            }
            McpAuthPolicy.ALLOW_AUTO -> {
                val execResult = try {
                    executor.executeAuthorizedTool(toolName, args)
                } catch (t: Throwable) {
                    Log.w(TAG, "MCP tool execution error: $toolName", t)
                    McpToolExecutionResult(
                        ok = false,
                        contentJson = JSONObject().put("error", t.message ?: "Execution error"),
                        summary = t.message ?: "Execution error"
                    )
                }
                executor.recordAudit(toolName, "AUTO_ALLOWED", execResult.ok, "[$clientLabel] ${execResult.summary}")
                wrapToolContent(id, execResult.contentJson, isError = !execResult.ok)
            }
        }
    }

    internal fun isClientIpAllowed(ip: String, allowlist: List<String>): Boolean {
        val cleanAllow = allowlist.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanAllow.isEmpty()) return true
        val norm = normalizeIp(ip)
        if (norm == "127.0.0.1" || norm == "::1" || norm == "localhost") return true
        return cleanAllow.any { entry ->
            if (entry.endsWith("*")) {
                norm.startsWith(entry.removeSuffix("*"))
            } else {
                norm.equals(normalizeIp(entry), ignoreCase = true)
            }
        }
    }

    internal fun allowRateLimit(ip: String, limitPerMinute: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        val safeLimit = limitPerMinute.coerceIn(5, 600)
        val windowStart = nowMs - 60_000L
        val bucket = rateBuckets.computeIfAbsent(ip) { ArrayDeque() }
        synchronized(bucket) {
            while (bucket.isNotEmpty() && bucket.first() < windowStart) {
                bucket.removeFirst()
            }
            if (bucket.size >= safeLimit) return false
            bucket.addLast(nowMs)
            return true
        }
    }

    internal fun authenticateToken(headerValue: String, config: McpServerConfig, nowMs: Long = System.currentTimeMillis()): String? =
        authenticateClient(headerValue, config, nowMs)?.label

    internal fun authenticateClient(
        headerValue: String,
        config: McpServerConfig,
        nowMs: Long = System.currentTimeMillis()
    ): AuthenticatedClient? {
        if (!headerValue.startsWith("Bearer ", ignoreCase = true)) return null
        val provided = headerValue.substring(7).trim()
        if (provided.isEmpty()) return null
        val providedBytes = provided.toByteArray(Charsets.UTF_8)

        if (config.bearerToken.length >= 16 &&
            MessageDigest.isEqual(providedBytes, config.bearerToken.toByteArray(Charsets.UTF_8))
        ) {
            return AuthenticatedClient("Primary", emptySet(), config.bearerToken)
        }

        config.clientTokens.forEach { client ->
            if (!client.isExpired(nowMs) &&
                client.token.length >= 16 &&
                MessageDigest.isEqual(providedBytes, client.token.toByteArray(Charsets.UTF_8))
            ) {
                return AuthenticatedClient(client.label, client.allowedTools, client.token)
            }
        }
        return null
    }

    internal fun validateReplayHeaders(
        timestampHeader: String?,
        nonceHeader: String?,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        if (timestampHeader.isNullOrBlank() && nonceHeader.isNullOrBlank()) return null
        if (!timestampHeader.isNullOrBlank()) {
            val ts = timestampHeader.trim().toLongOrNull()
                ?: return "Invalid X-MCP-Timestamp header"
            val tsMs = if (ts < 10_000_000_000L) ts * 1000L else ts
            if (kotlin.math.abs(nowMs - tsMs) > REPLAY_WINDOW_MS) {
                return "Request timestamp outside allowed ±5 minute window"
            }
        }
        if (!nonceHeader.isNullOrBlank()) {
            val nonce = nonceHeader.trim()
            if (nonce.length < 8 || nonce.length > 128) {
                return "Invalid X-MCP-Nonce length"
            }
            val cutoff = nowMs - REPLAY_WINDOW_MS
            if (seenNonces.size > MAX_NONCE_CACHE) {
                seenNonces.entries.removeIf { it.value < cutoff }
            }
            val prev = seenNonces.putIfAbsent(nonce, nowMs)
            if (prev != null && prev >= cutoff) {
                return "Duplicate X-MCP-Nonce detected (replay rejected)"
            }
            seenNonces[nonce] = nowMs
        }
        return null
    }

    internal data class AuthenticatedClient(
        val label: String,
        val allowedTools: Set<String>,
        val matchedToken: String = ""
    )

    private fun normalizeIp(raw: String): String =
        raw.substringAfterLast("%").removePrefix("::ffff:").trim()

    private fun wrapToolContent(id: Any, data: JSONObject, isError: Boolean): JSONObject {
        val contentItem = JSONObject()
            .put("type", "text")
            .put("text", data.toString(2))
        val result = JSONObject()
            .put("content", JSONArray().put(contentItem))
            .put("isError", isError)
        return jsonRpcResult(id, result)
    }

    private fun jsonRpcResult(id: Any, result: JSONObject): JSONObject =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("result", result)

    private fun jsonRpcError(id: Any, code: Int, message: String): JSONObject =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("error", JSONObject().put("code", code).put("message", message))

    private data class SseClient(
        val socket: Socket,
        val output: OutputStream,
        val label: String
    )

    private data class ParsedHttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String,
        val bodyTooLarge: Boolean
    )

    private fun parseHttpRequest(input: BufferedInputStream): ParsedHttpRequest? {
        val headerBuf = ByteArrayOutputStream()
        var matchState = 0
        while (headerBuf.size() < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            headerBuf.write(b)
            matchState = when {
                matchState == 0 && b == '\r'.code -> 1
                matchState == 1 && b == '\n'.code -> 2
                matchState == 2 && b == '\r'.code -> 3
                matchState == 3 && b == '\n'.code -> 4
                else -> 0
            }
            if (matchState == 4) break
        }
        if (matchState != 4) return null

        val headerText = headerBuf.toString(Charsets.UTF_8.name())
        val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        val requestParts = lines.first().split(" ")
        if (requestParts.size < 2) return null
        val method = requestParts[0].uppercase()
        val rawPath = requestParts[1].substringBefore("?")

        val headers = mutableMapOf<String, String>()
        lines.drop(1).forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }

        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        if (contentLength > MAX_BODY_BYTES) {
            return ParsedHttpRequest(method, rawPath, headers, "", bodyTooLarge = true)
        }

        val bodyBytes = ByteArray(contentLength)
        var readTotal = 0
        while (readTotal < contentLength) {
            val n = input.read(bodyBytes, readTotal, contentLength - readTotal)
            if (n == -1) break
            readTotal += n
        }
        val body = String(bodyBytes, 0, readTotal, Charsets.UTF_8)
        return ParsedHttpRequest(method, rawPath, headers, body, bodyTooLarge = false)
    }

    private fun writeHttpResponse(
        output: OutputStream,
        code: Int,
        reason: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            if (bytes.isNotEmpty()) append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            extraHeaders.forEach { (k, v) -> append("$k: $v\r\n") }
            append("Connection: close\r\n\r\n")
        }
        runCatching {
            output.write(headers.toByteArray(Charsets.UTF_8))
            if (bytes.isNotEmpty()) output.write(bytes)
            output.flush()
        }
    }

    companion object {
        private const val TAG = "McpServerEngine"
        const val MCP_PROTOCOL_VERSION = "2025-03-26"
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val MAX_BODY_BYTES = 256 * 1024
        private const val MAX_SSE_CLIENTS = 4
        private const val REPLAY_WINDOW_MS = 5 * 60 * 1000L
        private const val MAX_NONCE_CACHE = 512

        fun buildSseFrame(eventName: String, payload: JSONObject): String {
            val notification = JSONObject()
                .put("jsonrpc", "2.0")
                .put("method", eventName)
                .put("params", payload)
            return "event: $eventName\ndata: $notification\n\n"
        }
    }
}
