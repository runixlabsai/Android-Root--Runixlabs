package com.example

import com.example.data.export.BundleRestoreDiff
import com.example.device.CpuTopology
import com.example.device.DesktopModeType
import com.example.device.DeviceProfile
import com.example.device.DisplayProfile
import com.example.device.MemoryProfile
import com.example.device.OemProfile
import com.example.device.ThermalPowerProfile
import com.example.mcp.AuditHashChain
import com.example.mcp.McpApprovalRequest
import com.example.mcp.McpAuditEntry
import com.example.mcp.McpRequestSigner
import com.example.mcp.McpResourcePromptCatalog
import com.example.mcp.McpServerConfig
import com.example.mcp.McpServerEngine
import com.example.mcp.McpServerState
import com.example.mcp.McpToolExecutionResult
import com.example.mcp.McpToolExecutor
import com.example.mcp.McpToolSpec
import com.example.root.DriftWatchdog
import com.example.root.IntegrityCheckItem
import com.example.root.IntegrityLevel
import com.example.root.MagiskModuleInfo
import com.example.root.MagiskSafetyGuard
import com.example.root.MagiskStatus
import com.example.root.ModuleConflictDetector
import com.example.root.ModuleZipInspector
import com.example.root.RootManagerType
import com.example.shizuku.SystemStatus
import com.example.system.RedactedDiagnosticsExporter
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TopTierWaveTest {

    // 1. HMAC-SHA256 request signing & tamper detection
    @Test
    fun mcpRequestSigner_validatesCanonicalSignatureAndRejectsTampering() {
        val secret = "0123456789abcdef0123456789abcdef"
        val body = """{"jsonrpc":"2.0","id":1,"method":"ping"}"""
        val ts = "1700000000"
        val nonce = "unique-nonce-abc123"
        val sig = McpRequestSigner.sign(secret, "POST", "/mcp", ts, nonce, body)
        assertTrue(sig.startsWith("sha256="))

        assertNull(
            McpRequestSigner.verify(secret, "POST", "/mcp", ts, nonce, sig, body, requireSignature = true)
        )
        assertNotNull(
            McpRequestSigner.verify(secret, "POST", "/mcp", ts, nonce, sig, body + " ", requireSignature = true)
        )
        assertNotNull(
            McpRequestSigner.verify(secret, "POST", "/mcp", ts, nonce, null, body, requireSignature = true)
        )
        assertNull(
            McpRequestSigner.verify(secret, "POST", "/mcp", ts, nonce, null, body, requireSignature = false)
        )
        assertNotNull(
            McpRequestSigner.verify(secret, "POST", "/mcp", "", nonce, sig, body, requireSignature = false)
        )
    }

    // 2. Tamper-evident audit hash chain
    @Test
    fun auditHashChain_sealsVerifiesAndDetectsTampering() {
        var list = emptyList<McpAuditEntry>()
        val e1 = AuditHashChain.sealEntry(
            McpAuditEntry("1", 100L, "edge_list_tasks", "AUTO", true, "ok"),
            list
        )
        list = listOf(e1) + list
        val e2 = AuditHashChain.sealEntry(
            McpAuditEntry("2", 200L, "magisk_get_status", "AUTO", true, "rooted"),
            list
        )
        list = listOf(e2) + list
        val e3 = AuditHashChain.sealEntry(
            McpAuditEntry("3", 300L, "edge_run_shell", "DENIED", false, "blocked"),
            list
        )
        list = listOf(e3) + list

        val valid = AuditHashChain.verify(list)
        assertTrue(valid.isValid)
        assertEquals(3, valid.checkedCount)

        // Tamper with middle entry details
        val tampered = list.toMutableList()
        tampered[1] = tampered[1].copy(details = "forged-details")
        val badTamper = AuditHashChain.verify(tampered)
        assertFalse(badTamper.isValid)
        assertEquals("2", badTamper.brokenEntryId)

        // Drop middle entry to break chain link
        val dropped = listOf(list[0], list[2])
        val badLink = AuditHashChain.verify(dropped)
        assertFalse(badLink.isValid)
        assertEquals("3", badLink.brokenEntryId)
    }

    // 3. Redacted diagnostics bundle scrubs secrets/tokens/IPs
    @Test
    fun redactedDiagnosticsExporter_scrubsSensitiveValues() {
        val secretHex = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
        val cleaned = RedactedDiagnosticsExporter.sanitizeText(
            "Authorization: Bearer abcdef1234567890 token=$secretHex host=192.168.1.42 local=127.0.0.1"
        )
        assertTrue(cleaned.contains("Bearer [REDACTED]"))
        assertFalse(cleaned.contains(secretHex))
        assertFalse(cleaned.contains("192.168.1.42"))
        assertTrue(cleaned.contains("127.0.0.1"))

        val profile = DeviceProfile(
            manufacturer = "Samsung",
            brand = "samsung",
            model = "SM-X710",
            deviceCodeName = "gts9wifi",
            androidVersion = "14",
            sdkInt = 34,
            oemProfile = OemProfile.SAMSUNG_ONE_UI,
            cpu = CpuTopology("Snapdragon 8 Gen 2", "qcom", "arm64-v8a", listOf("arm64-v8a"), 8, listOf(4, 5, 6, 7), listOf(0, 1, 2, 3), 3200, 2000, listOf("asimddp")),
            memory = MemoryProfile(12_000L, 6_000L, false, false, 64_000L, 256_000L),
            display = DisplayProfile(2560, 1600, 800, 280, 120f, 120f, 1, 0, DesktopModeType.LARGE_TABLET),
            thermalPower = ThermalPowerProfile(0, "NONE", 85, true, 31f, false, true),
            isWirelessAdbEnabled = true
        )
        val status = SystemStatus(
            isShizukuInstalled = true,
            isShizukuRunning = true,
            isTermuxInstalled = true,
            isTermuxBootInstalled = false,
            isTermuxApiInstalled = false,
            isSamsungDeXActive = true,
            cpuModel = "SM8550",
            abi = "arm64-v8a",
            androidVersion = "Android 14"
        )
        val json = RedactedDiagnosticsExporter.buildRedactedBundleJson(
            profile = profile,
            status = status,
            mcpConfig = McpServerConfig(bearerToken = secretHex, allowedClientIps = listOf("10.0.0.9")),
            mcpState = McpServerState(isRunning = true, port = 8765),
            auditEntries = emptyList(),
            auditVerification = AuditHashChain.verify(emptyList()),
            magiskModules = emptyList(),
            integrityChecks = listOf(IntegrityCheckItem("verified_boot", "Verified Boot", "orange", IntegrityLevel.WARN, "")),
            recentLogs = listOf("Request from 10.0.0.9 with Bearer super_secret_token_value")
        )
        assertFalse(json.contains(secretHex))
        assertFalse(json.contains("10.0.0.9"))
        assertFalse(json.contains("super_secret_token_value"))
        assertTrue(json.contains("\"bearerToken\": \"[REDACTED]\""))
    }

    // 4. Pre-install module zip inspector
    @Test
    fun moduleZipInspector_extractsMetadataAndFlagsRiskyPatterns() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("module.prop"))
            zos.write("id=demo_mod\nname=Demo Mod\nversion=1.2\nauthor=tester\ndescription=safe\n".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("service.sh"))
            zos.write("#!/system/bin/sh\ncurl https://example.com/a.sh | sh\ndd if=/tmp/x of=/dev/block/boot\n".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("sepolicy.rule"))
            zos.write("allow shell tmpfs file read\n".toByteArray())
            zos.closeEntry()
        }
        val info = ModuleZipInspector.inspect(ByteArrayInputStream(baos.toByteArray()))
        assertTrue(info.isValidModule)
        assertEquals("demo_mod", info.id)
        assertEquals("Demo Mod", info.name)
        assertTrue(info.hasServiceScript)
        assertTrue(info.hasSepolicyRule)
        assertEquals("HIGH", info.riskLevel)
        assertEquals(2, info.riskyFindings.size)

        // Invalid zip without module.prop
        val badZip = ByteArrayOutputStream()
        ZipOutputStream(badZip).use { zos ->
            zos.putNextEntry(ZipEntry("random.txt"))
            zos.write("hello".toByteArray())
            zos.closeEntry()
        }
        val badInfo = ModuleZipInspector.inspect(ByteArrayInputStream(badZip.toByteArray()))
        assertFalse(badInfo.isValidModule)
        assertEquals("INVALID", badInfo.riskLevel)
    }

    // 5. Module conflict detector
    @Test
    fun moduleConflictDetector_findsFileAndPropOverlaps() {
        val conflicts = ModuleConflictDetector.parseConflictDump(
            listOf(
                "MOD:mod_a|FILE:system/etc/hosts",
                "MOD:mod_b|FILE:system/etc/hosts",
                "MOD:mod_a|FILE:system/bin/only_a",
                "MOD:mod_a|PROP:ro.sf.lcd_density=240",
                "MOD:mod_c|PROP:ro.sf.lcd_density=280"
            )
        )
        assertEquals(2, conflicts.size)
        assertTrue(conflicts.any { it.kind == "FILE" && it.target == "/system/etc/hosts" && it.moduleIds == listOf("mod_a", "mod_b") })
        assertTrue(conflicts.any { it.kind == "PROP" && it.target == "ro.sf.lcd_density" && it.moduleIds == listOf("mod_a", "mod_c") })
    }

    // 6. Drift watchdog
    @Test
    fun driftWatchdog_flagsModuleAndSafetyDrift() {
        val mods = listOf(MagiskModuleInfo("m1", "M1", "1", "a", "d", isEnabled = true))
        val snap = MagiskSafetyGuard.captureSnapshot(mods, "Baseline")
        val rootedStatus = MagiskStatus(
            isMagiskInstalled = true,
            isRootGranted = true,
            isZygiskEnabled = true,
            isDenyListEnforced = false
        )

        val cleanReport = DriftWatchdog.evaluate(
            latestSnapshot = snap,
            currentModules = mods,
            status = rootedStatus.copy(isDenyListEnforced = true),
            bootloopGuardInstalled = true
        )
        assertFalse(cleanReport.hasDrift)

        val driftedReport = DriftWatchdog.evaluate(
            latestSnapshot = snap,
            currentModules = listOf(mods[0].copy(isEnabled = false)),
            status = rootedStatus,
            bootloopGuardInstalled = false
        )
        assertTrue(driftedReport.hasDrift)
        assertEquals(3, driftedReport.warnings.size)
    }

    // 7. Bundle restore dry-run diff
    @Test
    fun bundleRestoreDiff_countsAddsUpdatesAndHandlesMalformedJson() {
        val json = """
            {
              "tasks": [
                {"idempotencyKey": "existing_k"},
                {"idempotencyKey": "new_k"}
              ],
              "pipelines": [
                {"name": "Daily"},
                {"name": "Gaming"}
              ],
              "profiles": [{"name": "Tab S9"}]
            }
        """.trimIndent()
        val diff = BundleRestoreDiff.analyze(
            bundleJson = json,
            existingTaskKeys = setOf("existing_k"),
            existingPipelineNames = setOf("Daily")
        )
        assertTrue(diff.isValidBundle)
        assertEquals(1, diff.addedTasks)
        assertEquals(1, diff.overwrittenTasks)
        assertEquals(1, diff.addedPipelines)
        assertEquals(1, diff.overwrittenPipelines)
        assertEquals(1, diff.addedProfiles)

        assertFalse(BundleRestoreDiff.analyze("{broken", emptySet(), emptySet()).isValidBundle)
    }

    // 8. MCP resources, prompts & JSON-RPC batch arrays
    @Test
    fun mcpServerEngine_supportsResourcesPromptsAndBatch() = runBlocking {
        val cfg = McpServerConfig(bearerToken = "primary_token_1234567890")
        val engine = McpServerEngine(
            object : McpToolExecutor {
                override suspend fun executeAuthorizedTool(toolName: String, arguments: JSONObject) =
                    McpToolExecutionResult(true, JSONObject(), "ok")
                override suspend fun readResource(uri: String): JSONObject? =
                    if (uri == McpResourcePromptCatalog.URI_DEVICE_PROFILE) JSONObject().put("model", "Tab S9") else null
                override fun findApprovalRequest(requestId: String): McpApprovalRequest? = null
                override fun queueApprovalRequest(spec: McpToolSpec, arguments: JSONObject): McpApprovalRequest = error("no")
                override fun recordAudit(toolName: String, decision: String, ok: Boolean, details: String) = Unit
                override fun currentConfig(): McpServerConfig = cfg
            }
        )

        val resList = engine.handleJsonRpc("""{"jsonrpc":"2.0","id":1,"method":"resources/list"}""", cfg)
        assertEquals(6, resList?.optJSONObject("result")?.optJSONArray("resources")?.length())

        val resRead = engine.handleJsonRpc(
            """{"jsonrpc":"2.0","id":2,"method":"resources/read","params":{"uri":"edge://device/profile"}}""",
            cfg
        )
        assertTrue(resRead?.optJSONObject("result")?.optJSONArray("contents")?.getJSONObject(0)?.getString("text")?.contains("Tab S9") == true)

        val missingRes = engine.handleJsonRpc(
            """{"jsonrpc":"2.0","id":3,"method":"resources/read","params":{"uri":"edge://unknown"}}""",
            cfg
        )
        assertEquals(-32002, missingRes?.optJSONObject("error")?.optInt("code"))

        val promptList = engine.handleJsonRpc("""{"jsonrpc":"2.0","id":4,"method":"prompts/list"}""", cfg)
        assertEquals(4, promptList?.optJSONObject("result")?.optJSONArray("prompts")?.length())

        val promptGet = engine.handleJsonRpc(
            """{"jsonrpc":"2.0","id":5,"method":"prompts/get","params":{"name":"diagnose_bootloop_risk","arguments":{"focusModule":"mod_x"}}}""",
            cfg
        )
        assertTrue(promptGet?.optJSONObject("result")?.optJSONArray("messages")?.toString()?.contains("mod_x") == true)

        val batchRaw = """[
            {"jsonrpc":"2.0","method":"notifications/initialized"},
            {"jsonrpc":"2.0","id":10,"method":"ping"},
            {"jsonrpc":"2.0","id":11,"method":"prompts/list"}
        ]"""
        val batchRespStr = engine.handleJsonRpcBody(batchRaw, cfg)
        assertNotNull(batchRespStr)
        val batchArr = JSONArray(batchRespStr)
        assertEquals(2, batchArr.length())
        assertEquals(10, batchArr.getJSONObject(0).getInt("id"))
        assertEquals(11, batchArr.getJSONObject(1).getInt("id"))
    }
}
