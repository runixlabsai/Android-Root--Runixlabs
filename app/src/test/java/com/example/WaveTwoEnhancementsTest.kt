package com.example

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.EncryptedBundleCodec
import com.example.data.local.AppDatabase
import com.example.data.local.LlamaBenchmarkEntity
import com.example.device.CpuTopology
import com.example.device.DesktopModeType
import com.example.device.DeviceProfile
import com.example.device.DisplayProfile
import com.example.device.MemoryProfile
import com.example.device.OemProfile
import com.example.device.TelemetrySample
import com.example.device.ThermalPowerProfile
import com.example.device.TuningMode
import com.example.edge.BenchmarkAutoTuner
import com.example.edge.LocalLlamaClient
import com.example.mcp.McpTlsHelper
import com.example.shizuku.ShellSafetyGuard
import com.example.system.DiagnosticsRingBuffer
import com.example.workflow.RecipeActionType
import com.example.workflow.RecipeTrigger
import com.example.workflow.TriggerRecipe
import com.example.workflow.TriggerRecipeCodec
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
class WaveTwoEnhancementsTest {

    private fun fakeProfile(
        displayCount: Int = 1,
        desktopMode: DesktopModeType = DesktopModeType.STANDARD_HANDHELD,
        batteryPercent: Int = 80,
        isCharging: Boolean = false,
        batteryTempC: Float = 32f
    ): DeviceProfile = DeviceProfile(
        manufacturer = "Samsung",
        brand = "samsung",
        model = "SM-X710",
        deviceCodeName = "gts9wifi",
        androidVersion = "14",
        sdkInt = 34,
        oemProfile = OemProfile.SAMSUNG_ONE_UI,
        cpu = CpuTopology("Snapdragon 8 Gen 2", "qcom", "arm64-v8a", listOf("arm64-v8a"), 8, listOf(4, 5, 6, 7), listOf(0, 1, 2, 3), 3360, 2000, listOf("asimddp")),
        memory = MemoryProfile(8192, 4096, false, false, 64000, 128000),
        display = DisplayProfile(2560, 1600, 800, 274, 120f, 120f, displayCount, 0, desktopMode),
        thermalPower = ThermalPowerProfile(0, "NONE", batteryPercent, isCharging, batteryTempC, false, true),
        isWirelessAdbEnabled = true
    )

    @Test
    fun triggerRecipeCodec_roundTripAndEvaluate() {
        val recipes = listOf(
            TriggerRecipe(
                id = "r1",
                name = "DeX Boost",
                enabled = true,
                trigger = RecipeTrigger.DEX_CONNECTED,
                actionType = RecipeActionType.SET_MODE,
                targetValue = TuningMode.PERFORMANCE.name
            ),
            TriggerRecipe(
                id = "r2",
                name = "Low Battery Eco",
                enabled = true,
                trigger = RecipeTrigger.LOW_BATTERY,
                thresholdValue = 25,
                actionType = RecipeActionType.SET_MODE,
                targetValue = TuningMode.ECO.name
            ),
            TriggerRecipe(
                id = "r3",
                name = "Disabled Charging",
                enabled = false,
                trigger = RecipeTrigger.CHARGING,
                actionType = RecipeActionType.SET_MODE,
                targetValue = TuningMode.PERFORMANCE.name
            )
        )

        val encoded = TriggerRecipeCodec.encodeList(recipes)
        val decoded = TriggerRecipeCodec.decodeList(encoded)
        assertEquals(3, decoded.size)
        assertEquals("DeX Boost", decoded[0].name)

        // Handheld, charging, 80%: disabled recipe must not match
        assertNull(TriggerRecipeCodec.evaluateFirstMatch(decoded, fakeProfile(isCharging = true)))

        // External display triggers r1
        val dexMatch = TriggerRecipeCodec.evaluateFirstMatch(decoded, fakeProfile(displayCount = 2))
        assertEquals("r1", dexMatch?.id)

        // Low battery triggers r2
        val ecoMatch = TriggerRecipeCodec.evaluateFirstMatch(decoded, fakeProfile(batteryPercent = 18, isCharging = false))
        assertEquals("r2", ecoMatch?.id)

        // Thermal warm check
        val warmRecipe = TriggerRecipe(id = "r4", name = "Cool", trigger = RecipeTrigger.THERMAL_WARM)
        assertTrue(TriggerRecipeCodec.matches(warmRecipe, fakeProfile(batteryTempC = 41.5f)))
        assertFalse(TriggerRecipeCodec.matches(warmRecipe, fakeProfile(batteryTempC = 36f)))
    }

    @Test
    fun encryptedBundleCodec_roundTripAndWrongPassphraseFails() {
        val secretPayload = """{"tasks":["t1"],"token":"super_secret_value"}"""
        val encrypted = EncryptedBundleCodec.encrypt(secretPayload, "correct-horse-9")
        assertTrue(encrypted.isSuccess)
        val envelope = encrypted.getOrThrow()
        assertTrue(EncryptedBundleCodec.isEncryptedEnvelope(envelope))
        assertFalse(envelope.contains("super_secret_value"))

        val decrypted = EncryptedBundleCodec.decrypt(envelope, "correct-horse-9")
        assertTrue(decrypted.isSuccess)
        assertEquals(secretPayload, decrypted.getOrThrow())

        val wrongPass = EncryptedBundleCodec.decrypt(envelope, "wrong-passphrase")
        assertTrue(wrongPass.isFailure)

        val shortPass = EncryptedBundleCodec.encrypt(secretPayload, "123")
        assertTrue(shortPass.isFailure)
    }

    @Test
    fun diagnosticsRingBuffer_redactsSecrets() {
        DiagnosticsRingBuffer.clear()
        val raw = "Authorization: Bearer abcdef1234567890 and token=xyz9876543210123"
        val redacted = DiagnosticsRingBuffer.redactSecrets(raw)
        assertFalse(redacted.contains("abcdef1234567890"))
        assertFalse(redacted.contains("xyz9876543210123"))
        assertTrue(redacted.contains("Bearer [REDACTED]"))
        assertTrue(redacted.contains("[REDACTED]"))

        DiagnosticsRingBuffer.record("MCP", raw)
        val report = DiagnosticsRingBuffer.buildReport(
            deviceSummary = "Tab S9",
            activeBackend = "SHIZUKU",
            tuningMode = "Auto",
            extraLines = listOf("token: super_long_secret_token_999")
        )
        assertFalse(report.contains("super_long_secret_token_999"))
        assertTrue(report.contains("ANDROID-ROOT--RUNIXLABS DIAGNOSTICS REPORT"))
    }

    @Test
    fun shellSafetyGuard_flagsDestructiveAndAllowsSafe() {
        assertNotNull(ShellSafetyGuard.inspectCommand("rm -rf /data/local/tmp/foo"))
        assertNotNull(ShellSafetyGuard.inspectCommand("mkfs.ext4 /dev/block/sda"))
        assertNotNull(ShellSafetyGuard.inspectCommand("dd if=/dev/zero of=/dev/block/boot"))
        assertNotNull(ShellSafetyGuard.inspectCommand("pm uninstall com.example.app"))
        assertNotNull(ShellSafetyGuard.inspectCommand("reboot bootloader"))
        assertNotNull(ShellSafetyGuard.inspectCommand("chmod 777 /system"))

        assertNull(ShellSafetyGuard.inspectCommand("dumpsys battery"))
        assertNull(ShellSafetyGuard.inspectCommand("getprop ro.build.version.release"))
        assertNull(ShellSafetyGuard.inspectCommand("ls -la ~/models"))
    }

    @Test
    fun benchmarkAutoTuner_recommendsFastestAndDetectsThermalWarning() {
        val history = listOf(
            LlamaBenchmarkEntity(modelName = "Qwen2.5-3B", tuningMode = "ECO", threads = 4, promptTokPerSec = 50f, genTokPerSec = 9.5f, batteryTempC = 33f, deviceName = "Tab S9"),
            LlamaBenchmarkEntity(modelName = "Qwen2.5-3B", tuningMode = "PERFORMANCE", threads = 6, promptTokPerSec = 140f, genTokPerSec = 22.4f, batteryTempC = 42.5f, deviceName = "Tab S9")
        )
        val rec = BenchmarkAutoTuner.recommendFromHistory(history)
        assertNotNull(rec)
        assertEquals(TuningMode.PERFORMANCE, rec!!.bestMode)
        assertEquals(6, rec.bestThreads)
        assertTrue(rec.summary.contains("22.4"))

        val coolSamples = listOf(
            TelemetrySample(timestampMs = 1L, ramUsedPercent = 50, batteryTempCelsius = 31f, batteryPercent = 80, thermalStatusCode = 0, peakCurrentCpuMhz = 2400),
            TelemetrySample(timestampMs = 2L, ramUsedPercent = 52, batteryTempCelsius = 32f, batteryPercent = 79, thermalStatusCode = 0, peakCurrentCpuMhz = 2400)
        )
        val coolInsight = BenchmarkAutoTuner.analyzeThermalTrend(coolSamples)
        assertNotNull(coolInsight)
        assertFalse(coolInsight!!.isWarning)

        val hotSamples = listOf(
            TelemetrySample(timestampMs = 1L, ramUsedPercent = 65, batteryTempCelsius = 36f, batteryPercent = 70, thermalStatusCode = 0, peakCurrentCpuMhz = 3000),
            TelemetrySample(timestampMs = 2L, ramUsedPercent = 70, batteryTempCelsius = 41.2f, batteryPercent = 68, thermalStatusCode = 2, peakCurrentCpuMhz = 3000)
        )
        val hotInsight = BenchmarkAutoTuner.analyzeThermalTrend(hotSamples)
        assertNotNull(hotInsight)
        assertTrue(hotInsight!!.isWarning)
    }

    @Test
    fun localLlamaClient_permitsOnlyLoopbackUrls() {
        assertTrue(LocalLlamaClient.isLoopbackUrl("http://127.0.0.1:8080/v1/chat/completions"))
        assertTrue(LocalLlamaClient.isLoopbackUrl("http://localhost:8080/v1/chat/completions"))
        assertTrue(LocalLlamaClient.isLoopbackUrl("http://[::1]:8080/v1/chat/completions"))

        assertFalse(LocalLlamaClient.isLoopbackUrl("https://api.openai.com/v1/chat/completions"))
        assertFalse(LocalLlamaClient.isLoopbackUrl("http://192.168.1.50:8080/v1/chat/completions"))
        assertFalse(LocalLlamaClient.isLoopbackUrl("not-a-url"))
    }

    @Test
    fun mcpTlsHelper_buildsCaddySnippetAndFingerprint() {
        val snippet = McpTlsHelper.buildCaddyTlsSnippet(upstreamPort = 8765)
        assertTrue(snippet.contains("reverse_proxy 127.0.0.1:8765"))
        assertTrue(snippet.contains(":8766"))
        assertTrue(snippet.contains("tls internal"))

        val fp = McpTlsHelper.computeFingerprintSha256("test-cert".toByteArray())
        assertEquals(32 * 2 + 31, fp.length) // 32 hex pairs separated by 31 colons
        assertTrue(fp.matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
    }

    @Test
    fun appDatabase_migration1To2_createsExpectedTables() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null) // in-memory SQLite
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `idempotent_tasks` (`idempotencyKey` TEXT PRIMARY KEY NOT NULL)")
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val db = helper.writableDatabase
        AppDatabase.MIGRATION_1_2.migrate(db)

        val tables = mutableSetOf<String>()
        db.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
            while (cursor.moveToNext()) {
                tables.add(cursor.getString(0))
            }
        }
        assertTrue(tables.contains("llama_benchmarks"))
        assertTrue(tables.contains("saved_device_profiles"))

        val indexes = mutableSetOf<String>()
        db.query("SELECT name FROM sqlite_master WHERE type='index'").use { cursor ->
            while (cursor.moveToNext()) {
                indexes.add(cursor.getString(0))
            }
        }
        assertTrue(indexes.contains("index_saved_device_profiles_fingerprint"))
        helper.close()
    }
}
