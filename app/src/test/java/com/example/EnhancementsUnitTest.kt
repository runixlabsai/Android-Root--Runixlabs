package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.IdempotentTaskEntity
import com.example.data.local.LlamaBenchmarkEntity
import com.example.data.local.SavedDeviceProfileEntity
import com.example.edge.LlamaModelHub
import com.example.mcp.McpApprovalRequest
import com.example.mcp.McpAuditEntry
import com.example.mcp.McpClientToken
import com.example.mcp.McpServerConfig
import com.example.mcp.McpServerEngine
import com.example.mcp.McpToolExecutionResult
import com.example.mcp.McpToolExecutor
import com.example.mcp.McpToolSpec
import com.example.mcp.SecureTokenStore
import com.example.system.EdgeAutomationReceiver
import com.example.ui.components.buildUnifiedLogs
import com.example.ui.components.stripAnsi
import com.example.workflow.WorkflowPipeline
import com.example.workflow.WorkflowPipelineCodec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EnhancementsUnitTest {

    private fun fakeEngine(): McpServerEngine {
        val dummyExecutor = object : McpToolExecutor {
            override suspend fun executeAuthorizedTool(toolName: String, arguments: JSONObject) =
                McpToolExecutionResult(true, JSONObject(), "ok")
            override fun findApprovalRequest(requestId: String): McpApprovalRequest? = null
            override fun queueApprovalRequest(spec: McpToolSpec, arguments: JSONObject): McpApprovalRequest {
                throw UnsupportedOperationException()
            }
            override fun recordAudit(toolName: String, decision: String, ok: Boolean, details: String) {}
            override fun currentConfig() = McpServerConfig(bearerToken = "primary_token_1234567890")
        }
        return McpServerEngine(dummyExecutor)
    }

    @Test
    fun secureTokenStore_roundTripsAndReadsLegacyPlaintext() {
        val secret = "tok_9f8e7d6c5b4a3210abcdef"
        val encrypted = SecureTokenStore.encrypt(secret)
        assertTrue(encrypted.startsWith("enc:v1:") || encrypted.startsWith("plain:"))
        assertEquals(secret, SecureTokenStore.decrypt(encrypted))
        assertEquals("legacy_unprefixed_token", SecureTokenStore.decrypt("legacy_unprefixed_token"))
    }

    @Test
    fun mcpEngine_enforcesIpAllowlistWithLoopbackAlwaysAllowed() {
        val engine = fakeEngine()
        assertTrue(engine.isClientIpAllowed("192.168.1.99", emptyList()))
        assertTrue(engine.isClientIpAllowed("127.0.0.1", listOf("192.168.1.10")))
        assertTrue(engine.isClientIpAllowed("::1", listOf("10.0.0.*")))
        assertTrue(engine.isClientIpAllowed("192.168.1.50", listOf("192.168.1.*")))
        assertTrue(engine.isClientIpAllowed("::ffff:192.168.1.10", listOf("192.168.1.10")))
        assertFalse(engine.isClientIpAllowed("192.168.2.10", listOf("192.168.1.*")))
    }

    @Test
    fun mcpEngine_rateLimiterBlocksAndRecoversAfterWindow() {
        val engine = fakeEngine()
        val t0 = 100_000L
        repeat(5) { i ->
            assertTrue(engine.allowRateLimit("10.0.0.5", limitPerMinute = 5, nowMs = t0 + i * 100))
        }
        assertFalse(engine.allowRateLimit("10.0.0.5", limitPerMinute = 5, nowMs = t0 + 1_000))
        // Recovers once the 60s sliding window advances
        assertTrue(engine.allowRateLimit("10.0.0.5", limitPerMinute = 5, nowMs = t0 + 61_000))
    }

    @Test
    fun mcpEngine_authenticatesPrimaryAndPerClientTokens() {
        val engine = fakeEngine()
        val config = McpServerConfig(
            bearerToken = "primary_secret_token_0001",
            clientTokens = listOf(
                McpClientToken(
                    id = "c1",
                    label = "Desktop Hub",
                    token = "desktop_client_token_0002",
                    createdAtMs = 1L
                )
            )
        )
        assertEquals("Primary", engine.authenticateToken("Bearer primary_secret_token_0001", config))
        assertEquals("Desktop Hub", engine.authenticateToken("Bearer desktop_client_token_0002", config))
        assertNull(engine.authenticateToken("Bearer wrong_token_00000000000", config))
        assertNull(engine.authenticateToken("Basic abcdef", config))
    }

    @Test
    fun mcpEngine_buildsValidSseFrame() {
        val frame = McpServerEngine.buildSseFrame("edge/telemetry", JSONObject().put("ram", 52))
        assertTrue(frame.startsWith("event: edge/telemetry\ndata: "))
        assertTrue(frame.endsWith("\n\n"))
        assertTrue(frame.contains("\"ram\":52"))
    }

    @Test
    fun intentReceiver_authorizesTokensSafely() {
        assertTrue(
            EdgeAutomationReceiver.isTokenAuthorized(
                provided = "primary_token_123456",
                primaryToken = "primary_token_123456",
                clientTokens = emptyList()
            )
        )
        assertTrue(
            EdgeAutomationReceiver.isTokenAuthorized(
                provided = "client_token_abcdefg",
                primaryToken = "primary_token_123456",
                clientTokens = listOf("client_token_abcdefg")
            )
        )
        assertFalse(
            EdgeAutomationReceiver.isTokenAuthorized(
                provided = "short",
                primaryToken = "short",
                clientTokens = emptyList()
            )
        )
        assertFalse(
            EdgeAutomationReceiver.isTokenAuthorized(
                provided = "wrong_token_12345678",
                primaryToken = "primary_token_123456",
                clientTokens = emptyList()
            )
        )
    }

    @Test
    fun workflowPipelineCodec_roundTripsJson() {
        val original = listOf(
            WorkflowPipeline(
                id = "p1",
                name = "Morning Boot",
                description = "Check env and start daemons",
                taskKeys = listOf("env_check", "sv_status"),
                stopOnError = true,
                rollbackOnFailure = false
            )
        )
        val encoded = WorkflowPipelineCodec.encodeList(original)
        val decoded = WorkflowPipelineCodec.decodeList(encoded)
        assertEquals(1, decoded.size)
        assertEquals("p1", decoded[0].id)
        assertEquals("Morning Boot", decoded[0].name)
        assertEquals(listOf("env_check", "sv_status"), decoded[0].taskKeys)
        assertTrue(decoded[0].stopOnError)
        assertFalse(decoded[0].rollbackOnFailure)
    }

    @Test
    fun llamaBenchParser_extractsTableAndKeyValueFormats() {
        val table = """
            | model | test | t/s |
            | pp128 | 142.5 ± 3.1 |
            | tg64 | 19.8 ± 0.4 |
        """.trimIndent()
        val parsedTable = LlamaModelHub.parseLlamaBenchOutput(table)
        assertNotNull(parsedTable)
        assertEquals(142.5f, parsedTable!!.first, 0.01f)
        assertEquals(19.8f, parsedTable.second, 0.01f)

        val loose = "pp=95.0 tg:12.4"
        val parsedLoose = LlamaModelHub.parseLlamaBenchOutput(loose)
        assertNotNull(parsedLoose)
        assertEquals(95.0f, parsedLoose!!.first, 0.01f)
        assertEquals(12.4f, parsedLoose.second, 0.01f)

        assertNull(LlamaModelHub.parseLlamaBenchOutput("no benchmark metrics here"))
    }

    @Test
    fun logViewer_stripsAnsiAndMergesSources() {
        val raw = "\u001B[32mOK\u001B[0m daemon ready\r\n"
        assertEquals("OK daemon ready\n", stripAnsi(raw))

        val tasks = listOf(
            IdempotentTaskEntity(
                idempotencyKey = "env_check",
                title = "Env Check",
                description = "Checks env",
                category = "RISH",
                commandScript = "true",
                verificationScript = "true",
                sha256Hash = "abc",
                status = "SUCCESS",
                outputLog = "\u001B[32mAll good\u001B[0m",
                executionCount = 1,
                lastExecutedAt = 2_000L
            )
        )
        val mcp = listOf(
            McpAuditEntry("a1", 3_000L, "edge_get_device_profile", "AUTO_ALLOWED", true, "Read profile")
        )
        val merged = buildUnifiedLogs(tasks, mcp, listOf("svlogd started"), listOf("Backend ready"))
        assertTrue(merged.size == 4)
        assertTrue(merged.none { it.message.contains("\u001B") })
    }

    @Test
    fun appDatabase_persistsBenchmarksAndSavedProfiles() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db.llamaBenchmarkDao().insert(
                LlamaBenchmarkEntity(
                    modelName = "qwen2.5-coder-1.5b",
                    tuningMode = "Perf",
                    threads = 6,
                    promptTokPerSec = 135.2f,
                    genTokPerSec = 18.7f,
                    batteryTempC = 34.5f,
                    deviceName = "Test Device"
                )
            )
            db.savedDeviceProfileDao().insert(
                SavedDeviceProfileEntity(
                    name = "Docked Desk",
                    fingerprint = "fp_test_123",
                    tuningMode = "PERFORMANCE",
                    autoDexPerformance = true,
                    autoLowBatteryEco = true,
                    lowBatteryThreshold = 20,
                    autoChargingPerformance = true
                )
            )
            val benches = db.llamaBenchmarkDao().getAllBenchmarks().first()
            val profiles = db.savedDeviceProfileDao().getAllProfiles().first()
            assertEquals(1, benches.size)
            assertEquals(18.7f, benches[0].genTokPerSec, 0.01f)
            assertEquals(1, profiles.size)
            assertEquals("Docked Desk", profiles[0].name)
        } finally {
            db.close()
        }
    }
}
