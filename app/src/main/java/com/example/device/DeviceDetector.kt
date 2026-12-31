package com.example.device

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.Surface
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.io.File

/**
 * Probes real device hardware, display topology, OEM skin, memory/storage,
 * thermal headroom, and power state using standard Android SDK APIs.
 * Contains zero hardcoded device specs and safely handles emulators / test environments.
 */
class DeviceDetector(private val context: Context) {

    fun detect(): DeviceProfile {
        val manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Android" }
        val brand = Build.BRAND.orEmpty().ifBlank { manufacturer }
        val model = Build.MODEL.orEmpty().ifBlank { "Device" }
        val deviceCode = Build.DEVICE.orEmpty().ifBlank { "generic" }
        val sdkInt = Build.VERSION.SDK_INT
        val androidVersion = Build.VERSION.RELEASE.orEmpty().ifBlank { "$sdkInt" }

        val oem = detectOem(manufacturer, brand)
        val cpu = detectCpuTopology()
        val memory = detectMemoryProfile()
        val display = detectDisplayProfile(oem)
        val thermalPower = detectThermalPowerProfile()
        val wirelessAdb = isWirelessAdbEnabled()

        return DeviceProfile(
            manufacturer = manufacturer,
            brand = brand,
            model = model,
            deviceCodeName = deviceCode,
            androidVersion = androidVersion,
            sdkInt = sdkInt,
            oemProfile = oem,
            cpu = cpu,
            memory = memory,
            display = display,
            thermalPower = thermalPower,
            isWirelessAdbEnabled = wirelessAdb,
            detectedAtMs = System.currentTimeMillis()
        )
    }

    /**
     * Emits a Unit signal whenever display topology (e.g. DeX dock / external monitor),
     * battery level/charging state, power-save mode, or thermal status changes.
     */
    fun observeEnvironmentChanges(): Flow<Unit> = callbackFlow {
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val powerManager = context.getSystemService(PowerManager::class.java)

        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) { trySend(Unit) }
            override fun onDisplayRemoved(displayId: Int) { trySend(Unit) }
            override fun onDisplayChanged(displayId: Int) { trySend(Unit) }
        }
        try {
            displayManager?.registerDisplayListener(
                displayListener,
                android.os.Handler(android.os.Looper.getMainLooper())
            )
        } catch (_: Throwable) {
            // Safe fallback on restricted test contexts
        }

        val powerReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                trySend(Unit)
            }
        }
        val filter = IntentFilter().apply {
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(Intent.ACTION_BATTERY_OKAY)
        }
        try {
            ContextCompat.registerReceiver(
                context,
                powerReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Throwable) {
            // Safe fallback on restricted test contexts
        }

        val thermalListener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
            val listener = PowerManager.OnThermalStatusChangedListener { trySend(Unit) }
            try {
                powerManager.addThermalStatusListener(listener)
                listener
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }

        awaitClose {
            displayManager?.unregisterDisplayListener(displayListener)
            try {
                context.unregisterReceiver(powerReceiver)
            } catch (_: Throwable) {
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalListener != null) {
                try {
                    powerManager?.removeThermalStatusListener(thermalListener)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun detectOem(manufacturer: String, brand: String): OemProfile {
        val id = "$manufacturer $brand".lowercase()
        return when {
            id.contains("samsung") -> OemProfile.SAMSUNG_ONE_UI
            id.contains("google") -> OemProfile.GOOGLE_PIXEL
            id.contains("oneplus") -> OemProfile.ONEPLUS_OXYGEN
            id.contains("xiaomi") || id.contains("redmi") || id.contains("poco") -> OemProfile.XIAOMI_HYPER_OS
            id.contains("asus") -> OemProfile.ASUS_ROG
            id.contains("motorola") || id.contains("moto") -> OemProfile.MOTOROLA_READY_FOR
            else -> OemProfile.GENERIC_AOSP
        }
    }

    private fun detectCpuTopology(): CpuTopology {
        val totalCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty().ifEmpty { listOf("arm64-v8a") }
        val primaryAbi = supportedAbis.first()
        val hardware = Build.HARDWARE.orEmpty().ifBlank { "unknown" }

        val socLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.orEmpty().takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                ?: hardware
        } else {
            hardware
        }

        // Probe real per-core max frequencies from sysfs
        val coreMaxFreqMhz = (0 until totalCores).map { coreIdx ->
            readSysfsLong("/sys/devices/system/cpu/cpu$coreIdx/cpufreq/cpuinfo_max_freq")
                ?.let { khz -> (khz / 1000L).toInt() }
                ?: 0
        }

        val knownFreqs = coreMaxFreqMhz.filter { it > 0 }
        val maxFreqMhz: Int
        val minClusterMaxFreqMhz: Int
        val perfCores: List<Int>
        val effCores: List<Int>

        if (knownFreqs.isNotEmpty()) {
            maxFreqMhz = knownFreqs.max()
            minClusterMaxFreqMhz = knownFreqs.min()
            if (maxFreqMhz > minClusterMaxFreqMhz) {
                // Any core running above 10% over the smallest cluster's max freq is considered a performance/prime core
                val threshold = minClusterMaxFreqMhz + ((maxFreqMhz - minClusterMaxFreqMhz) * 0.2f).toInt()
                perfCores = coreMaxFreqMhz.mapIndexedNotNull { idx, freq -> if (freq >= threshold) idx else null }
                effCores = coreMaxFreqMhz.mapIndexedNotNull { idx, freq -> if (freq in 1 until threshold) idx else null }
            } else {
                // Uniform cluster (e.g. emulator or homogeneous SoC)
                perfCores = (0 until totalCores).toList()
                effCores = emptyList()
            }
        } else {
            maxFreqMhz = 0
            minClusterMaxFreqMhz = 0
            if (totalCores >= 8) {
                perfCores = (totalCores / 2 until totalCores).toList()
                effCores = (0 until totalCores / 2).toList()
            } else {
                perfCores = (0 until totalCores).toList()
                effCores = emptyList()
            }
        }

        val isaFlags = readCpuIsaFlags()

        return CpuTopology(
            socLabel = socLabel,
            hardware = hardware,
            abi = primaryAbi,
            supportedAbis = supportedAbis,
            totalCores = totalCores,
            performanceCores = perfCores,
            efficiencyCores = effCores,
            maxFreqMhz = maxFreqMhz,
            minClusterMaxFreqMhz = minClusterMaxFreqMhz,
            isaFlags = isaFlags
        )
    }

    private fun readSysfsLong(path: String): Long? {
        return try {
            val file = File(path)
            if (file.canRead()) {
                file.readText().trim().toLongOrNull()
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun readCpuIsaFlags(): List<String> {
        return try {
            val cpuInfo = File("/proc/cpuinfo")
            if (!cpuInfo.canRead()) return emptyList()
            val flagsLine = cpuInfo.useLines { lines ->
                lines.firstOrNull { line ->
                    line.startsWith("Features", ignoreCase = true) ||
                        line.startsWith("flags", ignoreCase = true)
                }
            } ?: return emptyList()
            flagsLine.substringAfter(':', "")
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .distinct()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun detectMemoryProfile(): MemoryProfile {
        val am = context.getSystemService(ActivityManager::class.java)
        val memInfo = ActivityManager.MemoryInfo()
        val (totalRamMb, availRamMb, isLowMem, isLowRamDevice) = if (am != null) {
            am.getMemoryInfo(memInfo)
            Quad(
                memInfo.totalMem / (1024L * 1024L),
                memInfo.availMem / (1024L * 1024L),
                memInfo.lowMemory,
                am.isLowRamDevice
            )
        } else {
            Quad(0L, 0L, false, false)
        }

        val (freeStorageMb, totalStorageMb) = try {
            val stat = StatFs(context.filesDir.absolutePath)
            val free = (stat.availableBlocksLong * stat.blockSizeLong) / (1024L * 1024L)
            val total = (stat.blockCountLong * stat.blockSizeLong) / (1024L * 1024L)
            free to total
        } catch (_: Throwable) {
            0L to 0L
        }

        return MemoryProfile(
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            isLowRamDevice = isLowRamDevice,
            isLowMemory = isLowMem,
            freeStorageMb = freeStorageMb,
            totalStorageMb = totalStorageMb
        )
    }

    private fun detectDisplayProfile(oem: OemProfile): DisplayProfile {
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val displays = displayManager?.displays.orEmpty()
        val defaultDisplay = displayManager?.getDisplay(Display.DEFAULT_DISPLAY) ?: displays.firstOrNull()

        val displayCount = displays.size.coerceAtLeast(1)
        val rotationDegrees = when (defaultDisplay?.rotation ?: Surface.ROTATION_0) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }

        val currentHz = defaultDisplay?.refreshRate ?: 60f
        val peakHz = defaultDisplay?.supportedModes?.maxOfOrNull { it.refreshRate } ?: currentHz

        val res = context.resources
        val config = res.configuration
        val metrics: DisplayMetrics = res.displayMetrics
        val widthPx = if (defaultDisplay != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            defaultDisplay.mode?.physicalWidth ?: metrics.widthPixels
        } else {
            metrics.widthPixels
        }
        val heightPx = if (defaultDisplay != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            defaultDisplay.mode?.physicalHeight ?: metrics.heightPixels
        } else {
            metrics.heightPixels
        }

        val desktopMode = detectDesktopMode(
            oem = oem,
            displayCount = displayCount,
            smallestWidthDp = config.smallestScreenWidthDp
        )

        return DisplayProfile(
            widthPx = widthPx,
            heightPx = heightPx,
            smallestScreenWidthDp = config.smallestScreenWidthDp,
            densityDpi = metrics.densityDpi,
            currentRefreshRateHz = currentHz,
            peakSupportedRefreshRateHz = peakHz.coerceAtLeast(currentHz),
            displayCount = displayCount,
            rotationDegrees = rotationDegrees,
            desktopMode = desktopMode
        )
    }

    private fun detectDesktopMode(
        oem: OemProfile,
        displayCount: Int,
        smallestWidthDp: Int
    ): DesktopModeType {
        // 1. Samsung DeX check via Configuration reflection
        if (oem == OemProfile.SAMSUNG_ONE_UI) {
            val isDeX = try {
                val config = context.resources.configuration
                val dexEnabledConst = config.javaClass.getField("SEM_DESKTOP_MODE_ENABLED").getInt(null)
                val dexState = config.javaClass.getField("semDesktopModeEnabled").getInt(config)
                dexState == dexEnabledConst
            } catch (_: Throwable) {
                false
            }
            if (isDeX) return DesktopModeType.SAMSUNG_DEX
        }

        // 2. External monitor / dock detection
        if (displayCount > 1) return DesktopModeType.EXTERNAL_DISPLAY_MODE

        // 3. Generic desktop / freeform windowing configuration check
        val isDesktopUi = try {
            val uiModeType = context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK
            uiModeType == android.content.res.Configuration.UI_MODE_TYPE_DESK
        } catch (_: Throwable) {
            false
        }
        if (isDesktopUi) return DesktopModeType.ANDROID_DESKTOP_MODE

        // 4. Tablet vs Handheld
        return if (smallestWidthDp >= 600) DesktopModeType.LARGE_TABLET else DesktopModeType.STANDARD_HANDHELD
    }

    private fun detectThermalPowerProfile(): ThermalPowerProfile {
        val powerManager = context.getSystemService(PowerManager::class.java)
        val isPowerSave = powerManager?.isPowerSaveMode ?: false
        val isIgnoringOpt = try {
            powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } catch (_: Throwable) {
            false
        }

        val thermalCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
            try {
                powerManager.currentThermalStatus
            } catch (_: Throwable) {
                0
            }
        } else {
            0
        }

        val thermalLabel = when (thermalCode) {
            0 -> "Nominal"
            1 -> "Light"
            2 -> "Moderate"
            3 -> "Severe"
            4 -> "Critical"
            5 -> "Emergency"
            6 -> "Shutdown"
            else -> "Nominal"
        }

        val batteryIntent = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: Throwable) {
            null
        }

        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempCelsius = tempTenths / 10f

        return ThermalPowerProfile(
            thermalStatusCode = thermalCode,
            thermalStatusLabel = thermalLabel,
            batteryPercent = percent,
            isCharging = isCharging,
            batteryTempCelsius = tempCelsius,
            isPowerSaveMode = isPowerSave,
            isIgnoringBatteryOptimizations = isIgnoringOpt
        )
    }

    private fun isWirelessAdbEnabled(): Boolean {
        return try {
            Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1
        } catch (_: Throwable) {
            false
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
