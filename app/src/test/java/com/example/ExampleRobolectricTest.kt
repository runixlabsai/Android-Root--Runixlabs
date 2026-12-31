package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.BundleExporter
import com.example.data.local.IdempotentTaskEntity
import com.example.device.AdaptiveConfigEngine
import com.example.device.CpuTopology
import com.example.device.DesktopModeType
import com.example.device.DeviceProfile
import com.example.device.DeviceTier
import com.example.device.DisplayProfile
import com.example.device.MemoryProfile
import com.example.device.OemProfile
import com.example.device.ProfileAutomationRules
import com.example.device.TelemetryHistoryStore
import com.example.device.ThermalPowerProfile
import com.example.device.TuningMode
import com.example.device.resolveAutomatedMode
import com.example.edge.LlamaModelHub
import com.example.edge.ModelFit
import com.example.mcp.McpApprovalRequest
import com.example.mcp.McpApprovalStatus
import com.example.mcp.McpAuthPolicy
import com.example.mcp.McpConfigGenerator
import com.example.mcp.McpPreferences
import com.example.mcp.McpServerConfig
import com.example.mcp.McpServerEngine
import com.example.mcp.McpToolCatalog
import com.example.mcp.McpToolExecutionResult
import com.example.mcp.McpToolExecutor
import com.example.mcp.McpToolSpec
import com.example.shizuku.ScriptTemplates
import com.example.shizuku.ShizukuBridge
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Android-Root--Runixlabs", appName)
  }

  @Test
  fun `verify sha256 idempotency calculation`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val bridge = ShizukuBridge(context)
    val hash1 = bridge.calculateSha256("chmod 400 /path/to/rish_shizuku.dex")
    val hash2 = bridge.calculateSha256("chmod 400 /path/to/rish_shizuku.dex")
    assertEquals(hash1, hash2)
    assertEquals(64, hash1.length)
  }

  @Test
  fun `verify system status check does not throw`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val bridge = ShizukuBridge(context)
    val status = bridge.checkSystemStatus()
    assertNotNull(status.cpuModel)
    assertNotNull(status.abi)
    assertNotNull(status.deviceProfile)
  }

  @Test
  fun `verify rish script uses RISH_APPLICATION_ID and not calling-package`() {
    assertTrue(ScriptTemplates.RISH_BOOTSTRAP_SCRIPT.contains("RISH_APPLICATION_ID=\"com.termux\""))
    assertFalse(ScriptTemplates.RISH_BOOTSTRAP_SCRIPT.contains("--calling-package"))
  }

  @Test
  fun `verify pairing commands include adb connect and libshizuku so with fallback`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val bridge = ShizukuBridge(context)
    val cmd = bridge.generateAdbPairingCommands("37492", "123456", "41234")
    assertTrue(cmd.contains("adb pair localhost:37492 123456"))
    assertTrue(cmd.contains("adb connect localhost:41234"))
    assertTrue(cmd.contains("libshizuku.so"))
  }

  @Test
  fun `verify magisk service d script waits for boot and checks sui`() {
    val profile = DeviceProfile(
      manufacturer = "Samsung",
      brand = "samsung",
      model = "SM-X710",
      deviceCodeName = "gts9wifi",
      androidVersion = "15",
      sdkInt = 35,
      oemProfile = OemProfile.SAMSUNG_ONE_UI,
      cpu = CpuTopology("SM8550", "qcom", "arm64-v8a", listOf("arm64-v8a"), 8, listOf(4, 5, 6, 7), listOf(0, 1, 2, 3), 3360, 2016, listOf("asimddp")),
      memory = MemoryProfile(12288, 6000, false, false, 120000, 256000),
      display = DisplayProfile(2560, 1600, 800, 274, 120f, 120f, 1, 0, DesktopModeType.SAMSUNG_DEX),
      thermalPower = ThermalPowerProfile(0, "Nominal", 85, true, 32f, false, true),
      isWirelessAdbEnabled = true
    )
    val plan = AdaptiveConfigEngine.computePlan(profile, TuningMode.AUTO)
    val script = ScriptTemplates.buildMagiskServiceDScript(profile, plan)
    assertTrue(script.contains("sys.boot_completed"))
    assertTrue(script.contains("/data/adb/modules/zygisk_sui"))
    assertTrue(script.contains("libshizuku.so"))
    assertTrue(script.contains("max_phantom_processes"))
  }

  @Test
  fun `auto tuning scales flagship DeX device to workstation performance`() {
    val profile = DeviceProfile(
      manufacturer = "Samsung",
      brand = "samsung",
      model = "SM-X710",
      deviceCodeName = "gts9wifi",
      androidVersion = "15",
      sdkInt = 35,
      oemProfile = OemProfile.SAMSUNG_ONE_UI,
      cpu = CpuTopology(
        socLabel = "SM8550",
        hardware = "qcom",
        abi = "arm64-v8a",
        supportedAbis = listOf("arm64-v8a"),
        totalCores = 8,
        performanceCores = listOf(3, 4, 5, 6, 7),
        efficiencyCores = listOf(0, 1, 2),
        maxFreqMhz = 3360,
        minClusterMaxFreqMhz = 2016,
        isaFlags = listOf("asimddp", "fphp", "i8mm")
      ),
      memory = MemoryProfile(12288, 6000, false, false, 120000, 256000),
      display = DisplayProfile(2560, 1600, 800, 274, 120f, 120f, 1, 0, DesktopModeType.SAMSUNG_DEX),
      thermalPower = ThermalPowerProfile(0, "Nominal", 85, true, 32f, false, true),
      isWirelessAdbEnabled = true
    )

    val plan = AdaptiveConfigEngine.computePlan(profile, TuningMode.AUTO)
    assertEquals(DeviceTier.ULTRA_FLAGSHIP, plan.deviceTier)
    assertEquals(TuningMode.PERFORMANCE, plan.activeMode)
    assertEquals("3-7", plan.cpuAffinityMask)
    assertEquals(256L, plan.sqliteMmapMb)
    assertEquals(120f, plan.targetRefreshRateHz, 0.1f)
    assertTrue(plan.enableWakeLock)
    assertTrue(plan.llamaUseMlock)
    assertTrue(plan.enablePhantomProcessFix)
    assertTrue(plan.recommendedOptimizations.any { it.key == "opt_samsung_dex_resizability" })
  }

  @Test
  fun `auto tuning scales low RAM and thermal throttling down safely`() {
    val lowRamProfile = DeviceProfile(
      manufacturer = "Generic",
      brand = "generic",
      model = "BudgetPhone",
      deviceCodeName = "budget",
      androidVersion = "13",
      sdkInt = 33,
      oemProfile = OemProfile.GENERIC_AOSP,
      cpu = CpuTopology(
        socLabel = "mt6765",
        hardware = "mt6765",
        abi = "arm64-v8a",
        supportedAbis = listOf("arm64-v8a"),
        totalCores = 4,
        performanceCores = listOf(0, 1, 2, 3),
        efficiencyCores = emptyList(),
        maxFreqMhz = 1800,
        minClusterMaxFreqMhz = 1800,
        isaFlags = emptyList()
      ),
      memory = MemoryProfile(3072, 900, true, true, 4000, 32000),
      display = DisplayProfile(720, 1600, 360, 280, 60f, 90f, 1, 0, DesktopModeType.STANDARD_HANDHELD),
      thermalPower = ThermalPowerProfile(3, "Severe", 15, false, 44f, true, false),
      isWirelessAdbEnabled = false
    )

    val plan = AdaptiveConfigEngine.computePlan(lowRamProfile, TuningMode.AUTO)
    assertEquals(DeviceTier.ENTRY_OR_LOW_RAM, plan.deviceTier)
    assertEquals(TuningMode.ECO, plan.activeMode)
    assertEquals(16L, plan.sqliteMmapMb)
    assertEquals(1024, plan.llamaContextSize)
    assertEquals(60f, plan.targetRefreshRateHz, 0.1f)
    assertFalse(plan.enableWakeLock)
    assertFalse(plan.llamaUseMlock)
    assertTrue(plan.recommendedOptimizations.any { it.key == "opt_phantom_process_limit" })
  }

  @Test
  fun `automation rules prioritize low battery eco over dex performance`() {
    val profile = DeviceProfile(
      manufacturer = "Samsung",
      brand = "samsung",
      model = "SM-X710",
      deviceCodeName = "gts9wifi",
      androidVersion = "15",
      sdkInt = 35,
      oemProfile = OemProfile.SAMSUNG_ONE_UI,
      cpu = CpuTopology("SM8550", "qcom", "arm64-v8a", listOf("arm64-v8a"), 8, listOf(4, 5, 6, 7), listOf(0, 1, 2, 3), 3360, 2016, listOf("asimddp")),
      memory = MemoryProfile(12288, 6000, false, false, 120000, 256000),
      display = DisplayProfile(2560, 1600, 800, 274, 120f, 120f, 1, 0, DesktopModeType.SAMSUNG_DEX),
      thermalPower = ThermalPowerProfile(0, "Nominal", 18, false, 30f, false, true),
      isWirelessAdbEnabled = true
    )
    val rules = ProfileAutomationRules(enabled = true, autoDexPerformance = true, autoLowBatteryEco = true, lowBatteryThresholdPercent = 25)
    val (mode, notice) = resolveAutomatedMode(profile, rules, TuningMode.BALANCED)
    assertEquals(TuningMode.ECO, mode)
    assertNotNull(notice)

    val chargingProfile = profile.copy(thermalPower = profile.thermalPower.copy(isCharging = true, batteryPercent = 80))
    val (dexMode, dexNotice) = resolveAutomatedMode(chargingProfile, rules, TuningMode.BALANCED)
    assertEquals(TuningMode.PERFORMANCE, dexMode)
    assertTrue(dexNotice!!.contains("Samsung DeX"))
  }

  @Test
  fun `llama model hub recommends optimal model and generates pinned benchmark`() {
    val flagship = DeviceProfile(
      manufacturer = "Samsung",
      brand = "samsung",
      model = "SM-X710",
      deviceCodeName = "gts9wifi",
      androidVersion = "15",
      sdkInt = 35,
      oemProfile = OemProfile.SAMSUNG_ONE_UI,
      cpu = CpuTopology("SM8550", "qcom", "arm64-v8a", listOf("arm64-v8a"), 8, listOf(4, 5, 6, 7), listOf(0, 1, 2, 3), 3360, 2016, listOf("asimddp")),
      memory = MemoryProfile(12288, 7000, false, false, 120000, 256000),
      display = DisplayProfile(2560, 1600, 800, 274, 120f, 120f, 1, 0, DesktopModeType.SAMSUNG_DEX),
      thermalPower = ThermalPowerProfile(0, "Nominal", 85, true, 31f, false, true),
      isWirelessAdbEnabled = true
    )
    val recs = LlamaModelHub.recommendModels(flagship)
    assertTrue(recs.any { it.filename.contains("0.5b") && it.fit == ModelFit.OPTIMAL })
    assertTrue(recs.any { it.filename.contains("7b") && it.fit == ModelFit.OVER_BUDGET })

    val plan = AdaptiveConfigEngine.computePlan(flagship, TuningMode.AUTO)
    val bench = LlamaModelHub.buildBenchmarkCommand(flagship, plan)
    assertTrue(bench.contains("llama-bench"))
    assertTrue(bench.contains("taskset -c ${plan.cpuAffinityMask}"))
  }

  @Test
  fun `bundle exporter round trips config with valid sha256 checksum`() {
    val customTask = IdempotentTaskEntity(
      idempotencyKey = "custom_health",
      title = "Check Battery",
      description = "Prints dumpsys battery",
      category = "AD_HOC",
      commandScript = "dumpsys battery",
      verificationScript = "dumpsys battery | grep -q level",
      sha256Hash = "abc",
      status = "PENDING"
    )
    val rules = ProfileAutomationRules(enabled = true, autoDexPerformance = true, autoLowBatteryEco = true, lowBatteryThresholdPercent = 30, autoChargingPerformance = true)
    val json = BundleExporter.exportConfigJson(
      tuningMode = TuningMode.PERFORMANCE,
      automationRules = rules,
      customTasks = listOf(customTask),
      optimizations = emptyList(),
      deviceProfile = null
    )
    val parsed = BundleExporter.parseConfigJson(json).getOrThrow()
    assertTrue(parsed.checksumValid)
    assertEquals(TuningMode.PERFORMANCE, parsed.bundle.tuningMode)
    assertEquals(30, parsed.bundle.automationRules.lowBatteryThresholdPercent)
    assertEquals(1, parsed.bundle.customTasks.size)
    assertEquals("custom_health", parsed.bundle.customTasks.first().idempotencyKey)

    val tampered = json.replace("dumpsys battery", "dumpsys cpuinfo")
    val badParsed = BundleExporter.parseConfigJson(tampered).getOrThrow()
    assertFalse(badParsed.checksumValid)
  }

  @Test
  fun `telemetry history store enforces bounded ring buffer`() {
    val store = TelemetryHistoryStore(maxSamples = 3)
    val base = DeviceProfile(
      manufacturer = "Google",
      brand = "google",
      model = "Pixel 9",
      deviceCodeName = "tokay",
      androidVersion = "15",
      sdkInt = 35,
      oemProfile = OemProfile.GOOGLE_PIXEL,
      cpu = CpuTopology("Tensor G4", "google", "arm64-v8a", listOf("arm64-v8a"), 8, listOf(4, 5, 6, 7), listOf(0, 1, 2, 3), 3100, 1950, emptyList()),
      memory = MemoryProfile(12288, 6000, false, false, 100000, 256000),
      display = DisplayProfile(1080, 2424, 411, 420, 120f, 120f, 1, 0, DesktopModeType.STANDARD_HANDHELD),
      thermalPower = ThermalPowerProfile(0, "Nominal", 50, false, 30f, false, true),
      isWirelessAdbEnabled = false
    )
    store.record(base.copy(thermalPower = base.thermalPower.copy(batteryPercent = 10)))
    store.record(base.copy(thermalPower = base.thermalPower.copy(batteryPercent = 20)))
    store.record(base.copy(thermalPower = base.thermalPower.copy(batteryPercent = 30)))
    val result = store.record(base.copy(thermalPower = base.thermalPower.copy(batteryPercent = 40)))
    assertEquals(3, result.size)
    assertEquals(20, result.first().batteryPercent)
    assertEquals(40, result.last().batteryPercent)
  }

  @Test
  fun `mcp preferences generates and rotates strong bearer tokens`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prefs = McpPreferences(context)
    val cfg1 = prefs.loadConfig()
    assertEquals(64, cfg1.bearerToken.length)
    val rotated = prefs.rotateToken()
    assertEquals(64, rotated.length)
    assertFalse(cfg1.bearerToken == rotated)
  }

  @Test
  fun `mcp config generator omits hardcoded tokens and validates urls`() {
    val cfg = McpServerConfig(port = 9100, allowLan = false, bearerToken = "a".repeat(64))
    val json = McpConfigGenerator.buildHubConfigJson(cfg, includeTokenInline = false)
    assertTrue(json.contains("\${SHIZUKU_EDGE_MCP_TOKEN}"))
    assertFalse(json.contains("a".repeat(64)))

    val bridge = McpConfigGenerator.buildStdioBridgeScript(cfg)
    assertTrue(bridge.contains("SHIZUKU_EDGE_MCP_TOKEN"))
    assertFalse(bridge.contains("a".repeat(64)))

    assertTrue(McpConfigGenerator.isValidHubUrl("http://127.0.0.1:8765/mcp"))
    assertTrue(McpConfigGenerator.isValidHubUrl("https://hub.example.local/mcp"))
    assertFalse(McpConfigGenerator.isValidHubUrl("javascript:alert(1)"))
  }

  @Test
  fun `mcp server enforces bearer auth, deny policy, approval queue, and auto execution`() = runBlocking {
    val token = McpPreferences.generateSecureToken()
    val config = McpServerConfig(
      port = 0, // ephemeral free port
      allowLan = false,
      bearerToken = token,
      toolPolicies = McpToolCatalog.defaultPolicies()
    )
    val queued = mutableListOf<McpApprovalRequest>()
    val fakeExecutor = object : McpToolExecutor {
      override suspend fun executeAuthorizedTool(toolName: String, arguments: JSONObject): McpToolExecutionResult {
        return McpToolExecutionResult(true, JSONObject().put("tool", toolName).put("ok", true), "Executed $toolName")
      }
      override fun findApprovalRequest(requestId: String): McpApprovalRequest? = queued.firstOrNull { it.id == requestId }
      override fun queueApprovalRequest(spec: McpToolSpec, arguments: JSONObject): McpApprovalRequest {
        val req = McpApprovalRequest(
          id = "req-1",
          toolName = spec.name,
          toolTitle = spec.title,
          argumentsJson = arguments.toString(),
          summary = "pending",
          createdAtMs = System.currentTimeMillis(),
          expiresAtMs = System.currentTimeMillis() + 60_000L,
          status = McpApprovalStatus.PENDING
        )
        queued += req
        return req
      }
      override fun recordAudit(toolName: String, decision: String, ok: Boolean, details: String) = Unit
      override fun currentConfig(): McpServerConfig = config
    }

    val engine = McpServerEngine(fakeExecutor)
    engine.start(config)
    try {
      val port = engine.state.value.port
      assertTrue(engine.state.value.isRunning)

      // 1. Unauthenticated /mcp must return 401
      val unauth = (URL("http://127.0.0.1:$port/mcp").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        doOutput = true
        setRequestProperty("Content-Type", "application/json")
        outputStream.use { it.write("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""".toByteArray()) }
      }
      assertEquals(401, unauth.responseCode)
      unauth.disconnect()

      // 2. Authenticated tools/list must succeed with 200
      val listResp = postMcp(port, token, """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
      assertEquals(200, listResp.first)
      assertTrue(listResp.second.contains(McpToolCatalog.TOOL_RUN_TASK))

      // 3. Default DENY policy blocks edge_run_shell
      val denyResp = postMcp(port, token, """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"edge_run_shell","arguments":{"command":"id"}}}""")
      assertEquals(200, denyResp.first)
      assertTrue(denyResp.second.contains("-32003"))

      // 4. Default REQUIRE_APPROVAL queues edge_run_task
      val askResp = postMcp(port, token, """{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"edge_run_task","arguments":{"idempotencyKey":"task_rish_bootstrap_v1_arm64"}}}""")
      assertEquals(200, askResp.first)
      assertTrue(askResp.second.contains("pending_approval"))
      assertEquals(1, queued.size)

      // 5. Default ALLOW_AUTO executes edge_get_device_profile immediately
      val autoResp = postMcp(port, token, """{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"edge_get_device_profile","arguments":{}}}""")
      assertEquals(200, autoResp.first)
      assertTrue(autoResp.second.contains("edge_get_device_profile"))
    } finally {
      engine.stop()
    }
  }

  private fun postMcp(port: Int, token: String, body: String): Pair<Int, String> {
    val conn = (URL("http://127.0.0.1:$port/mcp").openConnection() as HttpURLConnection).apply {
      requestMethod = "POST"
      doOutput = true
      setRequestProperty("Content-Type", "application/json")
      setRequestProperty("Authorization", "Bearer $token")
      outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
    }
    val code = conn.responseCode
    val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
    conn.disconnect()
    return code to text
  }
}
