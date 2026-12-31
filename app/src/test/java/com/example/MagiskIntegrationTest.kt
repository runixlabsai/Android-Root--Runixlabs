package com.example

import com.example.device.CpuTopology
import com.example.device.DesktopModeType
import com.example.device.DeviceProfile
import com.example.device.DisplayProfile
import com.example.device.MemoryProfile
import com.example.device.OemProfile
import com.example.device.ThermalPowerProfile
import com.example.root.MagiskBridge
import com.example.root.MagiskModuleManager
import com.example.root.MagiskRootGuide
import com.example.root.MagiskStatus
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
class MagiskIntegrationTest {

    @Test
    fun sanitizePackageName_validatesStrictFormat() {
        assertEquals("com.google.android.gms", MagiskBridge.sanitizePackageName(" com.google.android.gms "))
        assertEquals("com.example.bank_app", MagiskBridge.sanitizePackageName("com.example.bank_app"))
        assertNull(MagiskBridge.sanitizePackageName("invalid"))
        assertNull(MagiskBridge.sanitizePackageName("com.example.app; reboot"))
        assertNull(MagiskBridge.sanitizePackageName("../evil.pkg"))
    }

    @Test
    fun sanitizeProcessName_rejectsShellMetacharacters() {
        assertEquals("com.google.android.gms.unstable", MagiskBridge.sanitizeProcessName("com.google.android.gms.unstable"))
        assertEquals("com.example.app:isolated", MagiskBridge.sanitizeProcessName("com.example.app:isolated"))
        assertNull(MagiskBridge.sanitizeProcessName(""))
        assertNull(MagiskBridge.sanitizeProcessName("com.app$(id)"))
        assertNull(MagiskBridge.sanitizeProcessName("com.app | sh"))
    }

    @Test
    fun sanitizePropName_allowsOnlySafePropertyTokens() {
        assertEquals("ro.boot.verifiedbootstate", MagiskBridge.sanitizePropName("ro.boot.verifiedbootstate"))
        assertEquals("persist.sys.test_flag-1", MagiskBridge.sanitizePropName("persist.sys.test_flag-1"))
        assertNull(MagiskBridge.sanitizePropName("a"))
        assertNull(MagiskBridge.sanitizePropName("ro.debuggable;id"))
        assertNull(MagiskBridge.sanitizePropName("ro.bad prop"))
    }

    @Test
    fun isSafeReadOnlySql_allowsSelectAndBlocksMutationsAndChaining() {
        assertTrue(MagiskBridge.isSafeReadOnlySql("SELECT * FROM settings;"))
        assertTrue(MagiskBridge.isSafeReadOnlySql("select key, value from policies"))
        assertFalse(MagiskBridge.isSafeReadOnlySql("DROP TABLE policies"))
        assertFalse(MagiskBridge.isSafeReadOnlySql("INSERT INTO settings VALUES ('zygisk', 1)"))
        assertFalse(MagiskBridge.isSafeReadOnlySql("UPDATE settings SET value=1 WHERE key='zygisk'"))
        assertFalse(MagiskBridge.isSafeReadOnlySql("REPLACE INTO settings (key,value) VALUES ('zygisk',1)"))
        assertFalse(MagiskBridge.isSafeReadOnlySql("SELECT * FROM settings; SELECT * FROM policies"))
        assertFalse(MagiskBridge.isSafeReadOnlySql("DELETE FROM settings"))
    }

    @Test
    fun shellSingleQuote_escapesSingleQuotesSafely() {
        assertEquals("'hello world'", MagiskBridge.shellSingleQuote("hello world"))
        assertEquals("'it'\"'\"'s safe'", MagiskBridge.shellSingleQuote("it's safe"))
    }

    @Test
    fun parseDenyListOutput_parsesPipeSeparatedEntries() {
        val parsed = MagiskBridge.parseDenyListOutput(
            listOf(
                "com.google.android.gms|com.google.android.gms.unstable",
                "com.example.bank|com.example.bank",
                "malformed-line",
                "   "
            )
        )
        assertEquals(2, parsed.size)
        assertEquals("com.google.android.gms", parsed[0].packageName)
        assertEquals("com.google.android.gms.unstable", parsed[0].processName)
        assertEquals("com.example.bank", parsed[1].packageName)
    }

    @Test
    fun sanitizeModuleId_rejectsTraversalAndSlashes() {
        assertEquals("zygisk_sui", MagiskModuleManager.sanitizeModuleId("zygisk_sui"))
        assertEquals("play-integrity.v1", MagiskModuleManager.sanitizeModuleId("play-integrity.v1"))
        // Dots forming ".." are rejected
        assertNull(MagiskModuleManager.sanitizeModuleId(".."))
        assertNull(MagiskModuleManager.sanitizeModuleId("../system"))
        // Slashes stripped safely
        assertEquals("etcpasswd", MagiskModuleManager.sanitizeModuleId("etc/passwd"))
        assertNull(MagiskModuleManager.sanitizeModuleId("///"))
    }

    @Test
    fun parseModuleLines_parsesFullTenColumnMetadata() {
        val modules = MagiskModuleManager.parseModuleLines(
            listOf(
                "zygisk_sui|1|0|0|1|1|Sui|v13.5|Rikka|Modern superuser interface",
                "old_mod|0|1|1|0|0||v1.0|dev|Pending removal|extra|pipe",
                "incomplete|1|0"
            )
        )
        assertEquals(2, modules.size)

        val sui = modules[0]
        assertEquals("zygisk_sui", sui.id)
        assertTrue(sui.isEnabled)
        assertFalse(sui.isPendingRemove)
        assertFalse(sui.isPendingUpdate)
        assertTrue(sui.hasZygisk)
        assertTrue(sui.hasWebUi)
        assertEquals("Sui", sui.name)
        assertEquals("v13.5", sui.version)
        assertEquals("Rikka", sui.author)
        assertEquals("Modern superuser interface", sui.description)

        val oldMod = modules[1]
        assertEquals("old_mod", oldMod.id)
        assertFalse(oldMod.isEnabled)
        assertTrue(oldMod.isPendingRemove)
        assertTrue(oldMod.isPendingUpdate)
        assertFalse(oldMod.hasZygisk)
        assertFalse(oldMod.hasWebUi)
        assertEquals("old_mod", oldMod.name)
        assertEquals("Pending removal|extra|pipe", oldMod.description)
    }

    @Test
    fun rootGuide_samsungPlanUsesOdinApTarAndKnoxWarning() {
        val samsungProfile = sampleProfile(
            manufacturer = "samsung",
            model = "SM-X710",
            oemProfile = OemProfile.SAMSUNG_ONE_UI
        )
        val status = MagiskStatus(
            isMagiskInstalled = true,
            isUsbDebuggingEnabled = true,
            isBootloaderUnlocked = false,
            isRootGranted = false
        )
        val plan = MagiskRootGuide.buildPlan(samsungProfile, status)

        assertEquals(8, plan.steps.size)
        assertTrue(plan.flashMethodLabel.contains("Odin"))
        assertTrue(plan.flashMethodLabel.contains("AP_*.tar"))
        assertNotNull(plan.oemWarning)
        assertTrue(plan.oemWarning!!.contains("Knox", ignoreCase = true))

        val patchStep = plan.steps.first { it.id == "patch_ap_tar" }
        assertTrue(patchStep.summary.contains("AP_*.tar"))
        val odinStep = plan.steps.first { it.id == "flash_odin" }
        assertTrue(odinStep.commands.any { it.second == "adb reboot download" })
        assertTrue(odinStep.summary.contains("CSC"))

        // Auto-detection checks
        assertTrue(plan.steps.first { it.id == "dev_opts_oem" }.autoDetectedDone)
        assertTrue(plan.steps.first { it.id == "install_magisk_apk" }.autoDetectedDone)
        assertFalse(plan.steps.first { it.id == "verify_grant_root" }.autoDetectedDone)
    }

    @Test
    fun rootGuide_pixelInitBootAbPlanWarnsAgainstBootFlash() {
        val pixelProfile = sampleProfile(
            manufacturer = "Google",
            model = "Pixel 9",
            oemProfile = OemProfile.GOOGLE_PIXEL
        )
        val status = MagiskStatus(
            targetBootPartition = "init_boot",
            hasInitBootPartition = true,
            abSlotSuffix = "_a",
            isBootloaderUnlocked = true,
            isMagiskInstalled = true,
            isRootGranted = true,
            isZygiskEnabled = true,
            isBootHookInstalled = true
        )
        val plan = MagiskRootGuide.buildPlan(pixelProfile, status)

        assertEquals(8, plan.steps.size)
        assertEquals("init_boot", plan.partitionTarget)
        assertTrue(plan.slotNote.contains("_a"))
        val flashStep = plan.steps.first { it.id == "flash_fastboot" }
        assertTrue(flashStep.commands.any { it.second.contains("fastboot flash init_boot") })
        assertTrue(flashStep.warningNote!!.contains("do NOT flash init_boot", ignoreCase = true))

        // Every step auto-completes when rooted + zygisk + boot hook are active
        assertTrue(plan.steps.all { it.autoDetectedDone })
    }

    @Test
    fun rootGuide_templatesContainValidHeadersAndContent() {
        val pfd = MagiskRootGuide.buildPostFsDataHookTemplate()
        assertTrue(pfd.startsWith("#!/system/bin/sh"))
        assertTrue(pfd.contains("post-fs-data"))
        assertTrue(pfd.contains("\$LOG"))

        val sepolicy = MagiskRootGuide.buildSepolicyTemplate()
        assertTrue(sepolicy.contains("sepolicy.rule"))
        assertTrue(sepolicy.contains("allow "))
    }

    private fun sampleProfile(
        manufacturer: String,
        model: String,
        oemProfile: OemProfile
    ): DeviceProfile = DeviceProfile(
        manufacturer = manufacturer,
        brand = manufacturer,
        model = model,
        deviceCodeName = "test_codename",
        androidVersion = "15",
        sdkInt = 35,
        oemProfile = oemProfile,
        cpu = CpuTopology(
            socLabel = "Test SoC",
            hardware = "test_hw",
            abi = "arm64-v8a",
            supportedAbis = listOf("arm64-v8a"),
            totalCores = 8,
            performanceCores = listOf(4, 5, 6, 7),
            efficiencyCores = listOf(0, 1, 2, 3),
            maxFreqMhz = 3200,
            minClusterMaxFreqMhz = 2000,
            isaFlags = listOf("asimddp", "fphp")
        ),
        memory = MemoryProfile(
            totalRamMb = 12288L,
            availableRamMb = 6144L,
            isLowRamDevice = false,
            isLowMemory = false,
            freeStorageMb = 65536L,
            totalStorageMb = 131072L
        ),
        display = DisplayProfile(
            widthPx = 1080,
            heightPx = 2400,
            smallestScreenWidthDp = 411,
            densityDpi = 420,
            currentRefreshRateHz = 120f,
            peakSupportedRefreshRateHz = 120f,
            displayCount = 1,
            rotationDegrees = 0,
            desktopMode = DesktopModeType.STANDARD_HANDHELD
        ),
        thermalPower = ThermalPowerProfile(
            thermalStatusCode = 0,
            thermalStatusLabel = "NONE",
            batteryPercent = 80,
            isCharging = false,
            batteryTempCelsius = 30.0f,
            isPowerSaveMode = false,
            isIgnoringBatteryOptimizations = true
        ),
        isWirelessAdbEnabled = false
    )
}
