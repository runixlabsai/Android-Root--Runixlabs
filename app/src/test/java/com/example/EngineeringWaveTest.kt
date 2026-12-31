package com.example

import com.example.data.export.EncryptedBundleCodec
import com.example.data.local.IdempotentTaskEntity
import com.example.mcp.McpApprovalRequest
import com.example.mcp.McpClientToken
import com.example.mcp.McpServerConfig
import com.example.mcp.McpServerEngine
import com.example.mcp.McpToolCatalog
import com.example.mcp.McpToolExecutionResult
import com.example.mcp.McpToolExecutor
import com.example.mcp.McpToolSpec
import com.example.root.IntegrityAndPartitionTool
import com.example.root.IntegrityLevel
import com.example.root.MagiskModuleInfo
import com.example.root.MagiskSafetyGuard
import com.example.root.RootManagerType
import com.example.root.SelinuxAvcDecoder
import com.example.shizuku.ShellSafetyGuard
import com.example.workflow.WorkflowPipeline
import com.example.workflow.WorkflowPreflightAnalyzer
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
class EngineeringWaveTest {

    // 1. RootManagerType capability flags & moduleInstallCommand
    @Test
    fun rootManagerType_capabilitiesAndCommands() {
        assertTrue(RootManagerType.MAGISK.supportsZygisk)
        assertTrue(RootManagerType.MAGISK.supportsDenyList)
        assertTrue(RootManagerType.MAGISK.supportsResetProp)
        assertTrue(RootManagerType.MAGISK.supportsMagiskDb)
        assertTrue(RootManagerType.MAGISK.supportsModuleZipCli)
        assertEquals(
            "magisk --install-module '/data/local/tmp/mod.zip'",
            RootManagerType.MAGISK.moduleInstallCommand("'/data/local/tmp/mod.zip'")
        )

        assertFalse(RootManagerType.KERNEL_SU.supportsZygisk)
        assertFalse(RootManagerType.KERNEL_SU.supportsDenyList)
        assertTrue(RootManagerType.KERNEL_SU.supportsResetProp)
        assertTrue(RootManagerType.KERNEL_SU.supportsModuleZipCli)
        assertEquals(
            "ksud module install '/tmp/m.zip'",
            RootManagerType.KERNEL_SU.moduleInstallCommand("'/tmp/m.zip'")
        )

        assertFalse(RootManagerType.APATCH.supportsMagiskDb)
        assertTrue(RootManagerType.APATCH.supportsModuleZipCli)
        assertEquals(
            "apd module install '/tmp/a.zip'",
            RootManagerType.APATCH.moduleInstallCommand("'/tmp/a.zip'")
        )

        assertNull(RootManagerType.GENERIC_SU.moduleInstallCommand("'/tmp/g.zip'"))
        assertNull(RootManagerType.NONE.moduleInstallCommand("'/tmp/n.zip'"))
    }

    // 2. SelinuxAvcDecoder parsing, deduplication, rejection & sepolicy block
    @Test
    fun selinuxAvcDecoder_parsesDeduplicatesAndRejectsUnsafeLines() {
        val lines = listOf(
            """avc: denied { read } for scontext=u:r:untrusted_app:s0 tcontext=u:object_r:sysfs_battery:s0 tclass=file permissive=0""",
            """avc: denied { open read getattr } for scontext=u:r:untrusted_app:s0 tcontext=u:object_r:sysfs_battery:s0 tclass=file permissive=0""",
            """avc: denied { write } for scontext=u:r:shell:s0 tcontext=u:object_r:bad;token:s0 tclass=file permissive=0""",
            """avc: denied { exec;rm } for scontext=u:r:shell:s0 tcontext=u:object_r:tmpfs:s0 tclass=file permissive=0""",
            """unrelated kernel log line"""
        )

        val denials = SelinuxAvcDecoder.parseDenials(lines)
        assertEquals(1, denials.size)
        val first = denials.first()
        assertEquals("untrusted_app", first.sourceType)
        assertEquals("sysfs_battery", first.targetType)
        assertEquals("file", first.targetClass)
        assertEquals(setOf("read", "open", "getattr"), first.permissions)

        val block = SelinuxAvcDecoder.generateSepolicyBlock(lines)
        assertTrue(block.contains("allow untrusted_app sysfs_battery file { getattr open read }"))
        assertFalse(block.contains("bad;token"))
        assertFalse(block.contains("exec;rm"))

        val emptyBlock = SelinuxAvcDecoder.generateSepolicyBlock(listOf("clean log"))
        assertTrue(emptyBlock.startsWith("# No valid SELinux"))
    }

    // 3. MagiskSafetyGuard snapshot capture/diff/encode/decode & bootloop guard script
    @Test
    fun magiskSafetyGuard_snapshotRoundTripDiffAndScript() {
        val initial = listOf(
            MagiskModuleInfo("mod_a", "Mod A", "1.0", "auth", "desc", isEnabled = true, isPendingRemove = false, isPendingUpdate = false),
            MagiskModuleInfo("mod_b", "Mod B", "1.0", "auth", "desc", isEnabled = false, isPendingRemove = false, isPendingUpdate = false)
        )
        val snap = MagiskSafetyGuard.captureSnapshot(initial, "Before update")
        val encoded = MagiskSafetyGuard.encodeSnapshotList(listOf(snap))
        val decoded = MagiskSafetyGuard.decodeSnapshotList(encoded)
        assertEquals(1, decoded.size)
        assertEquals(snap.id, decoded.first().id)
        assertEquals(mapOf("mod_a" to true, "mod_b" to false), decoded.first().moduleEnabledStates)

        val after = listOf(
            initial[0].copy(isEnabled = false),
            MagiskModuleInfo("mod_c", "Mod C", "1.0", "auth", "desc", isEnabled = true, isPendingRemove = false, isPendingUpdate = false)
        )
        val diff = MagiskSafetyGuard.diffSnapshots(snap, after)
        assertTrue(diff.hasChanges)
        assertEquals(listOf("mod_c"), diff.added)
        assertEquals(listOf("mod_b"), diff.removed)
        assertEquals(listOf("mod_a"), diff.disabledNow)
        assertTrue(diff.enabledNow.isEmpty())

        val clampedLow = MagiskSafetyGuard.buildBootloopGuardScript(0)
        assertTrue(clampedLow.contains("LIMIT=2"))
        assertTrue(clampedLow.contains("COUNTER=\"${MagiskSafetyGuard.BOOT_COUNTER_FILE}\""))
        val clampedHigh = MagiskSafetyGuard.buildBootloopGuardScript(99)
        assertTrue(clampedHigh.contains("LIMIT=5"))
    }

    // 4. IntegrityAndPartitionTool read-only checks & backup allowlist
    @Test
    fun integrityAndPartitionTool_checksAndAllowlist() {
        val passItems = IntegrityAndPartitionTool.evaluateReadOnlyProps(
            mapOf(
                "ro.boot.verifiedbootstate" to "green",
                "ro.build.tags" to "release-keys",
                "ro.build.type" to "user",
                "ro.debuggable" to "0",
                "ro.secure" to "1",
                "ro.boot.vbmeta.digest" to "abcdef1234567890abcdef1234567890"
            )
        )
        assertEquals(IntegrityLevel.PASS, passItems.first { it.key == "verified_boot" }.level)
        assertEquals(IntegrityLevel.PASS, passItems.first { it.key == "build_tags" }.level)
        assertEquals(IntegrityLevel.PASS, passItems.first { it.key == "build_type" }.level)
        assertEquals(IntegrityLevel.PASS, passItems.first { it.key == "debuggable" }.level)
        assertEquals(IntegrityLevel.PASS, passItems.first { it.key == "ro_secure" }.level)
        assertEquals(IntegrityLevel.INFO, passItems.first { it.key == "vbmeta_digest" }.level)

        val warnItems = IntegrityAndPartitionTool.evaluateReadOnlyProps(
            mapOf(
                "ro.boot.verifiedbootstate" to "orange",
                "ro.build.tags" to "test-keys",
                "ro.build.type" to "userdebug",
                "ro.debuggable" to "1",
                "ro.secure" to "0"
            )
        )
        assertTrue(warnItems.filter { it.key != "vbmeta_digest" }.all { it.level == IntegrityLevel.WARN })

        val okBackup = IntegrityAndPartitionTool.buildSafeBackupCommand("init_boot", "_a", 1_700_000_000_000L)
        assertTrue(okBackup.isSuccess)
        val (outPath, script) = okBackup.getOrThrow()
        assertTrue(outPath.startsWith(IntegrityAndPartitionTool.BACKUP_DIR))
        assertTrue(outPath.contains("init_boot_a_"))
        assertTrue(script.contains("sha256sum"))

        assertTrue(IntegrityAndPartitionTool.buildSafeBackupCommand("system", "_a").isFailure)
        assertTrue(IntegrityAndPartitionTool.buildSafeBackupCommand("userdata", "_b").isFailure)
        assertTrue(IntegrityAndPartitionTool.buildSafeBackupCommand("boot; rm -rf /", "").isFailure)
    }

    // 5. McpServerEngine scopes, expiration, replay headers & Magisk catalog
    @Test
    fun mcpServerEngine_scopesExpiryReplayAndCatalog() = runBlocking {
        val primaryToken = "primary_token_1234567890"
        val scopedToken = McpClientToken(
            id = "tok_scope",
            label = "Magisk Reader",
            token = "scoped_token_1234567890",
            createdAtMs = 1_000L,
            allowedTools = setOf(McpToolCatalog.TOOL_MAGISK_STATUS),
            expiresAtMs = 10_000L
        )
        val expiredToken = McpClientToken(
            id = "tok_exp",
            label = "Old CI",
            token = "expired_token_1234567890",
            createdAtMs = 1_000L,
            expiresAtMs = 5_000L
        )
        val config = McpServerConfig(
            bearerToken = primaryToken,
            clientTokens = listOf(scopedToken, expiredToken)
        )

        val engine = McpServerEngine(
            object : McpToolExecutor {
                override suspend fun executeAuthorizedTool(toolName: String, arguments: JSONObject) =
                    McpToolExecutionResult(true, JSONObject().put("tool", toolName), "ok")
                override fun findApprovalRequest(requestId: String): McpApprovalRequest? = null
                override fun queueApprovalRequest(spec: McpToolSpec, arguments: JSONObject): McpApprovalRequest =
                    error("not expected")
                override fun recordAudit(toolName: String, decision: String, ok: Boolean, details: String) = Unit
                override fun currentConfig(): McpServerConfig = config
            }
        )

        // All 6 Magisk tools present in catalog
        val names = McpToolCatalog.ALL.map { it.name }.toSet()
        assertTrue(McpToolCatalog.TOOL_MAGISK_STATUS in names)
        assertTrue(McpToolCatalog.TOOL_MAGISK_LIST_MODULES in names)
        assertTrue(McpToolCatalog.TOOL_MAGISK_LIST_DENYLIST in names)
        assertTrue(McpToolCatalog.TOOL_MAGISK_GET_PROP in names)
        assertTrue(McpToolCatalog.TOOL_MAGISK_DENYLIST_ADD in names)
        assertTrue(McpToolCatalog.TOOL_MAGISK_TOGGLE_MODULE in names)

        // Auth checks: valid scoped vs expired
        val authed = engine.authenticateClient("Bearer ${scopedToken.token}", config, nowMs = 8_000L)
        assertNotNull(authed)
        assertEquals("Magisk Reader", authed?.label)
        assertNull(engine.authenticateClient("Bearer ${expiredToken.token}", config, nowMs = 8_000L))
        assertNull(engine.authenticateClient("Bearer ${scopedToken.token}", config, nowMs = 20_000L))

        // Scope enforcement returns JSON-RPC -32003 for disallowed tool
        val deniedBody = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 7)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", McpToolCatalog.TOOL_RUN_SHELL))
            .toString()
        val deniedResp = engine.handleJsonRpc(deniedBody, config, "Magisk Reader", scopedToken.allowedTools)
        assertEquals(-32003, deniedResp?.optJSONObject("error")?.optInt("code"))

        // Allowed tool succeeds
        val allowedBody = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 8)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", McpToolCatalog.TOOL_MAGISK_STATUS))
            .toString()
        val allowedResp = engine.handleJsonRpc(allowedBody, config, "Magisk Reader", scopedToken.allowedTools)
        assertNotNull(allowedResp?.optJSONObject("result"))

        // Replay guard: timestamp window & duplicate nonce
        val now = 1_700_000_000_000L
        assertNull(engine.validateReplayHeaders(now.toString(), "nonce_unique_1234", now))
        assertNotNull(engine.validateReplayHeaders(now.toString(), "nonce_unique_1234", now))
        val staleTs = (now - 10 * 60 * 1000L).toString()
        assertNotNull(engine.validateReplayHeaders(staleTs, "nonce_fresh_98765", now))
        assertNotNull(engine.validateReplayHeaders("not_a_timestamp", null, now))
    }

    // 6. ShellSafetyGuard
    @Test
    fun shellSafetyGuard_flagsDestructiveCommandsAndAllowsSafeOnes() {
        assertNotNull(ShellSafetyGuard.inspectCommand("rm -rf /data/local/tmp/test"))
        assertNotNull(ShellSafetyGuard.inspectCommand("mkfs.ext4 /dev/block/sda1"))
        assertNotNull(ShellSafetyGuard.inspectCommand("dd if=/tmp/a.img of=/dev/block/by-name/boot"))
        assertNotNull(ShellSafetyGuard.inspectCommand("reboot recovery"))
        assertNotNull(ShellSafetyGuard.inspectCommand("pm clear com.example.app"))
        assertNull(ShellSafetyGuard.inspectCommand("dumpsys battery"))
        assertNull(ShellSafetyGuard.inspectCommand("getprop ro.build.version.release"))
    }

    // 7. WorkflowPreflightAnalyzer
    @Test
    fun workflowPreflightAnalyzer_extractsMutationsAndDestructiveHint() {
        val task = IdempotentTaskEntity(
            id = 1,
            idempotencyKey = "k_tune",
            title = "Tune",
            description = "desc",
            category = "CUSTOM",
            commandScript = """
                settings put global animator_duration_scale 0.5
                resetprop -n persist.sys.test 1
                cp /data/local/tmp/foo /data/adb/modules/demo/system.prop
                rm -rf /data/local/tmp/old_cache
            """.trimIndent(),
            verificationScript = "true",
            sha256Hash = "abc",
            status = "PENDING"
        )
        val pipeline = WorkflowPipeline(name = "Daily Tune", taskKeys = listOf("k_tune"))
        val summary = WorkflowPreflightAnalyzer.analyze(pipeline, listOf(task))

        assertEquals(1, summary.stepCount)
        assertEquals(listOf("global.animator_duration_scale"), summary.settingsKeysTouched)
        assertEquals(listOf("persist.sys.test"), summary.systemPropsTouched)
        assertTrue(summary.pathsTouched.contains("/data/local/tmp/foo"))
        assertTrue(summary.pathsTouched.contains("/data/adb/modules/demo/system.prop"))
        assertTrue(summary.hasPotentiallyDestructiveStep)
        assertTrue(summary.totalMutations >= 4)
    }

    // 8. EncryptedBundleCodec
    @Test
    fun encryptedBundleCodec_roundTripWrongPassphraseAndTamper() {
        val payload = """{"profile":"tab_s9","tasks":[1,2,3]}"""
        val encResult = EncryptedBundleCodec.encrypt(payload, "StrongPass#123")
        assertTrue(encResult.isSuccess)
        val envelope = encResult.getOrThrow()
        assertTrue(EncryptedBundleCodec.isEncryptedEnvelope(envelope))

        val decOk = EncryptedBundleCodec.decrypt(envelope, "StrongPass#123")
        assertTrue(decOk.isSuccess)
        assertEquals(payload, decOk.getOrThrow())

        val decWrong = EncryptedBundleCodec.decrypt(envelope, "WrongPass#999")
        assertTrue(decWrong.isFailure)

        val obj = JSONObject(envelope)
        val cipherChars = obj.getString("ciphertext").toCharArray()
        cipherChars[0] = if (cipherChars[0] == 'A') 'B' else 'A'
        obj.put("ciphertext", String(cipherChars))
        val decTampered = EncryptedBundleCodec.decrypt(obj.toString(), "StrongPass#123")
        assertTrue(decTampered.isFailure)
    }
}
