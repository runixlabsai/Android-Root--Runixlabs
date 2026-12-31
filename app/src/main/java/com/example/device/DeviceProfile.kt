package com.example.device

enum class DeviceTier(val displayName: String) {
    ULTRA_FLAGSHIP("Ultra Flagship"),
    FLAGSHIP("Flagship"),
    UPPER_MIDRANGE("Upper Midrange"),
    MIDRANGE("Midrange"),
    ENTRY_OR_LOW_RAM("Entry / Low-RAM")
}

enum class OemProfile(val displayName: String, val backgroundNote: String) {
    SAMSUNG_ONE_UI(
        "Samsung One UI",
        "One UI aggressively freezes unfocused apps in DeX and Deep Sleep. Whitelist Termux in deviceidle and allow WAKE_LOCK to keep runit daemons alive."
    ),
    GOOGLE_PIXEL(
        "Google Pixel / AOSP",
        "Pixel adaptive battery can defer background daemons after idle periods. Exempt Termux from battery optimization and pin wake-locks for persistent jobs."
    ),
    ONEPLUS_OXYGEN(
        "OnePlus OxygenOS",
        "OxygenOS battery control can stop background shells even with wake-locks. Set Termux to Don't Optimize and enable deviceidle whitelisting."
    ),
    XIAOMI_HYPER_OS(
        "Xiaomi HyperOS / MIUI",
        "HyperOS applies aggressive phantom-process and background killer rules. Whitelist Termux and raise max_phantom_processes when using Shizuku."
    ),
    ASUS_ROG(
        "ASUS ROG / ZenUI",
        "ROG Armoury/PowerMaster profiles can throttle non-game tasks. Keep Termux whitelisted so sustained ARM64 workloads remain responsive."
    ),
    MOTOROLA_READY_FOR(
        "Motorola Smart Connect",
        "Ready For / Smart Connect desktop sessions benefit from display wake-lock and deviceidle exemption to avoid background shell suspension."
    ),
    GENERIC_AOSP(
        "Android (AOSP / OEM)",
        "Standard Doze and Phantom Process Killer can pause background Termux services. Apply deviceidle whitelisting and persistent wake-lock grants."
    )
}

enum class DesktopModeType(val displayName: String) {
    SAMSUNG_DEX("Samsung DeX"),
    ANDROID_DESKTOP_MODE("Desktop / Multi-Window"),
    EXTERNAL_DISPLAY_MODE("External Display"),
    LARGE_TABLET("Large Tablet"),
    STANDARD_HANDHELD("Handheld")
}

enum class TuningMode(val displayName: String, val shortLabel: String) {
    AUTO("Auto-Adjust", "Auto"),
    PERFORMANCE("Performance", "Perf"),
    BALANCED("Balanced", "Balanced"),
    ECO("Power Saver", "Eco")
}

data class CpuTopology(
    val socLabel: String,
    val hardware: String,
    val abi: String,
    val supportedAbis: List<String>,
    val totalCores: Int,
    val performanceCores: List<Int>,
    val efficiencyCores: List<Int>,
    val maxFreqMhz: Int,
    val minClusterMaxFreqMhz: Int,
    val isaFlags: List<String>
) {
    val affinityRange: String
        get() {
            val target = performanceCores.ifEmpty { (0 until totalCores.coerceAtLeast(1)).toList() }
            return compressCoreRanges(target)
        }

    val hasDotProd: Boolean
        get() = isaFlags.any { it.equals("asimddp", ignoreCase = true) }

    val hasFp16: Boolean
        get() = isaFlags.any { it.equals("fphp", ignoreCase = true) || it.equals("asimdhp", ignoreCase = true) }

    val hasI8mm: Boolean
        get() = isaFlags.any { it.equals("i8mm", ignoreCase = true) }

    val hasArm64: Boolean
        get() = supportedAbis.any { it.contains("arm64") }

    companion object {
        fun compressCoreRanges(cores: List<Int>): String {
            val sorted = cores.distinct().sorted()
            if (sorted.isEmpty()) return "0"
            val parts = mutableListOf<String>()
            var start = sorted.first()
            var prev = sorted.first()
            for (i in 1 until sorted.size) {
                val cur = sorted[i]
                if (cur == prev + 1) {
                    prev = cur
                } else {
                    parts += if (start == prev) "$start" else "$start-$prev"
                    start = cur
                    prev = cur
                }
            }
            parts += if (start == prev) "$start" else "$start-$prev"
            return parts.joinToString(",")
        }
    }
}

data class MemoryProfile(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isLowRamDevice: Boolean,
    val isLowMemory: Boolean,
    val freeStorageMb: Long,
    val totalStorageMb: Long
) {
    val usedRamPercent: Int
        get() = if (totalRamMb <= 0L) 0 else (((totalRamMb - availableRamMb).coerceAtLeast(0L) * 100L) / totalRamMb).toInt()
}

data class DisplayProfile(
    val widthPx: Int,
    val heightPx: Int,
    val smallestScreenWidthDp: Int,
    val densityDpi: Int,
    val currentRefreshRateHz: Float,
    val peakSupportedRefreshRateHz: Float,
    val displayCount: Int,
    val rotationDegrees: Int,
    val desktopMode: DesktopModeType
) {
    val hasExternalDisplay: Boolean get() = displayCount > 1
    val isHighRefreshSupported: Boolean get() = peakSupportedRefreshRateHz >= 89.0f
    val isTabletOrDesktop: Boolean get() = smallestScreenWidthDp >= 600 || desktopMode != DesktopModeType.STANDARD_HANDHELD
}

data class ThermalPowerProfile(
    val thermalStatusCode: Int,
    val thermalStatusLabel: String,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val batteryTempCelsius: Float,
    val isPowerSaveMode: Boolean,
    val isIgnoringBatteryOptimizations: Boolean
) {
    val isThermalThrottling: Boolean get() = thermalStatusCode >= 2 // MODERATE or higher
    val isThermalElevated: Boolean get() = thermalStatusCode == 1   // LIGHT
    val isBatteryLow: Boolean get() = !isCharging && batteryPercent in 0..20
}

data class DeviceProfile(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val deviceCodeName: String,
    val androidVersion: String,
    val sdkInt: Int,
    val oemProfile: OemProfile,
    val cpu: CpuTopology,
    val memory: MemoryProfile,
    val display: DisplayProfile,
    val thermalPower: ThermalPowerProfile,
    val isWirelessAdbEnabled: Boolean,
    val detectedAtMs: Long = System.currentTimeMillis()
) {
    val displayName: String
        get() {
            val cleanModel = model.trim()
            val cleanMfg = manufacturer.trim().replaceFirstChar { it.uppercase() }
            return if (cleanModel.startsWith(cleanMfg, ignoreCase = true)) {
                cleanModel
            } else {
                "$cleanMfg $cleanModel".trim()
            }
        }

    val fingerprint: String
        get() = "${manufacturer}_${model}_${cpu.abi}_${cpu.totalCores}c_${memory.totalRamMb}mb_api${sdkInt}".lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
}

data class RecommendedOptimization(
    val key: String,
    val title: String,
    val description: String,
    val adbCommand: String,
    val verificationCommand: String,
    val category: String
)

data class AdaptiveTuningPlan(
    val deviceTier: DeviceTier,
    val activeMode: TuningMode,
    val profileName: String,
    val cpuAffinityMask: String,
    val llamaThreads: Int,
    val llamaContextSize: Int,
    val llamaBatchSize: Int,
    val llamaUseMmap: Boolean,
    val llamaUseMlock: Boolean,
    val recommendedModelHint: String,
    val sqliteMmapBytes: Long,
    val sqliteCacheSizeKb: Int,
    val targetRefreshRateHz: Float,
    val enableWakeLock: Boolean,
    val enablePhantomProcessFix: Boolean,
    val adaptiveReasons: List<String>,
    val recommendedOptimizations: List<RecommendedOptimization>
) {
    val sqliteMmapMb: Long get() = sqliteMmapBytes / (1024L * 1024L)
}
