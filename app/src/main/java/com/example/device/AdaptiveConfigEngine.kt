package com.example.device

import kotlin.math.max
import kotlin.math.min

/**
 * Pure deterministic self-adjustment engine.
 * Translates any live [DeviceProfile] into an optimal [AdaptiveTuningPlan]
 * covering CPU affinity, llama.cpp sizing, SQLite WAL/mmap limits, refresh rate,
 * wake-locks, and OEM-specific Shizuku/ADB optimizations.
 */
object AdaptiveConfigEngine {

    fun classifyTier(profile: DeviceProfile): DeviceTier {
        val ramMb = profile.memory.totalRamMb
        val cores = profile.cpu.totalCores
        val peakMhz = profile.cpu.maxFreqMhz
        val isLowRam = profile.memory.isLowRamDevice

        return when {
            isLowRam || ramMb in 1..3400 || cores <= 4 && peakMhz < 2000 -> DeviceTier.ENTRY_OR_LOW_RAM
            ramMb >= 11000 && (peakMhz >= 2900 || cores >= 8) -> DeviceTier.ULTRA_FLAGSHIP
            ramMb >= 7500 && (peakMhz >= 2600 || cores >= 8) -> DeviceTier.FLAGSHIP
            ramMb >= 5500 && cores >= 6 -> DeviceTier.UPPER_MIDRANGE
            else -> DeviceTier.MIDRANGE
        }
    }

    fun computePlan(
        profile: DeviceProfile,
        requestedMode: TuningMode = TuningMode.AUTO
    ): AdaptiveTuningPlan {
        val tier = classifyTier(profile)
        val reasons = mutableListOf<String>()

        val effectiveMode = when (requestedMode) {
            TuningMode.AUTO -> resolveAutoMode(profile, tier, reasons)
            else -> {
                reasons += "Manual override active: ${requestedMode.displayName}."
                requestedMode
            }
        }

        // 1. CPU Affinity & Thread Count (always derived from live topology)
        val perfCores = profile.cpu.performanceCores.ifEmpty {
            if (profile.cpu.totalCores >= 8) {
                (profile.cpu.totalCores / 2 until profile.cpu.totalCores).toList()
            } else {
                (0 until profile.cpu.totalCores.coerceAtLeast(1)).toList()
            }
        }
        val affinityMask = CpuTopology.compressCoreRanges(perfCores)
        val baseThreads = when (effectiveMode) {
            TuningMode.PERFORMANCE -> perfCores.size.coerceIn(2, 6)
            TuningMode.BALANCED -> min(perfCores.size, max(2, profile.cpu.totalCores / 2)).coerceIn(1, 4)
            TuningMode.ECO -> min(2, max(1, perfCores.size / 2))
            TuningMode.AUTO -> perfCores.size.coerceIn(2, 4)
        }
        val llamaThreads = if (profile.thermalPower.isThermalThrottling && effectiveMode != TuningMode.ECO) {
            max(1, baseThreads - 1).also {
                reasons += "Thermal status '${profile.thermalPower.thermalStatusLabel}' → threads throttled to $it."
            }
        } else {
            baseThreads
        }
        reasons += "CPU topology (${profile.cpu.totalCores} cores, perf CPUs $affinityMask @ ${profile.cpu.maxFreqMhz} MHz) → taskset -c $affinityMask, $llamaThreads threads."

        // 2. LLM Context / Batch / Mlock / Model Hint based on real RAM & Thermal state
        val ramMb = profile.memory.totalRamMb
        val availMb = profile.memory.availableRamMb
        var ctxSize = when {
            effectiveMode == TuningMode.ECO || tier == DeviceTier.ENTRY_OR_LOW_RAM -> 1024
            effectiveMode == TuningMode.PERFORMANCE && ramMb >= 10000 && availMb >= 3500 -> 8192
            ramMb >= 7500 && availMb >= 2500 -> 4096
            ramMb >= 5000 -> 2048
            else -> 1024
        }
        if (profile.thermalPower.isThermalThrottling && ctxSize > 2048) {
            ctxSize = 2048
        }

        val batchSize = when {
            effectiveMode == TuningMode.ECO || tier == DeviceTier.ENTRY_OR_LOW_RAM -> 128
            ctxSize >= 4096 && effectiveMode == TuningMode.PERFORMANCE -> 512
            ctxSize >= 2048 -> 256
            else -> 128
        }
        val useMmap = true
        val useMlock = effectiveMode == TuningMode.PERFORMANCE && ramMb >= 11000 && availMb >= 4000 && !profile.memory.isLowMemory
        val recommendedModel = when {
            tier == DeviceTier.ULTRA_FLAGSHIP && ramMb >= 11000 -> "qwen2.5-coder-3b-instruct-q4_k_m.gguf"
            tier == DeviceTier.FLAGSHIP || tier == DeviceTier.UPPER_MIDRANGE -> "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf"
            else -> "qwen2.5-0.5b-instruct-q4_k_m.gguf"
        }

        if (profile.cpu.hasDotProd || profile.cpu.hasI8mm) {
            val isaList = buildList {
                if (profile.cpu.hasDotProd) add("DOTPROD")
                if (profile.cpu.hasI8mm) add("I8MM")
                if (profile.cpu.hasFp16) add("FP16")
            }.joinToString("/")
            reasons += "ARM64 SIMD extensions detected ($isaList) → optimal quantized Q4_K_M path."
        }
        reasons += "Memory (${availMb}MB free / ${ramMb}MB total) → ctx=$ctxSize, batch=$batchSize${if (useMlock) ", mlock=on" else ""}."

        // 3. SQLite WAL + MMAP Auto-Scaling (never over-allocates on low-RAM phones)
        val sqliteMmapBytes: Long
        val sqliteCacheKb: Int
        when {
            profile.memory.isLowRamDevice || ramMb in 1..3400 -> {
                sqliteMmapBytes = 16L * 1024L * 1024L // 16MB
                sqliteCacheKb = -8000
            }
            ramMb < 5500 -> {
                sqliteMmapBytes = 64L * 1024L * 1024L // 64MB
                sqliteCacheKb = -16000
            }
            ramMb < 8000 -> {
                sqliteMmapBytes = 128L * 1024L * 1024L // 128MB
                sqliteCacheKb = -32000
            }
            else -> {
                sqliteMmapBytes = 256L * 1024L * 1024L // 256MB
                sqliteCacheKb = -64000
            }
        }
        reasons += "SQLite WAL auto-tuned to ${sqliteMmapBytes / (1024 * 1024)}MB mmap & ${-sqliteCacheKb / 1000}MB page cache."

        // 4. Display Refresh Rate Auto-Adjustment
        val peakHz = profile.display.peakSupportedRefreshRateHz.coerceAtLeast(60f)
        val targetHz = when {
            effectiveMode == TuningMode.ECO || profile.thermalPower.isPowerSaveMode || profile.thermalPower.isThermalThrottling -> 60f
            effectiveMode == TuningMode.PERFORMANCE -> peakHz
            profile.display.isTabletOrDesktop && !profile.thermalPower.isBatteryLow -> peakHz
            profile.display.currentRefreshRateHz >= 89f -> profile.display.currentRefreshRateHz
            else -> 60f
        }
        if (profile.display.isHighRefreshSupported) {
            reasons += "Display peaks at ${peakHz.toInt()}Hz (${profile.display.desktopMode.displayName}) → target governor ${targetHz.toInt()}Hz."
        } else {
            reasons += "Display standard ${peakHz.toInt()}Hz (${profile.display.desktopMode.displayName})."
        }

        // 5. Wake-Lock & Phantom Process Killer Rules
        val enableWakeLock = effectiveMode != TuningMode.ECO && !profile.thermalPower.isBatteryLow
        if (!enableWakeLock) {
            reasons += "Battery/Eco safeguard active (${profile.thermalPower.batteryPercent}%, charging=${profile.thermalPower.isCharging}) → wake-lock deferred."
        }

        val enablePhantomFix = profile.sdkInt >= 31 // Android 12+ introduced PhantomProcessKiller
        val profileName = buildProfileName(profile, effectiveMode, tier)

        val recommendations = buildRecommendedOptimizations(
            profile = profile,
            targetRefreshRateHz = targetHz,
            enableWakeLock = enableWakeLock,
            enablePhantomFix = enablePhantomFix
        )

        return AdaptiveTuningPlan(
            deviceTier = tier,
            activeMode = effectiveMode,
            profileName = profileName,
            cpuAffinityMask = affinityMask,
            llamaThreads = llamaThreads,
            llamaContextSize = ctxSize,
            llamaBatchSize = batchSize,
            llamaUseMmap = useMmap,
            llamaUseMlock = useMlock,
            recommendedModelHint = recommendedModel,
            sqliteMmapBytes = sqliteMmapBytes,
            sqliteCacheSizeKb = sqliteCacheKb,
            targetRefreshRateHz = targetHz,
            enableWakeLock = enableWakeLock,
            enablePhantomProcessFix = enablePhantomFix,
            adaptiveReasons = reasons,
            recommendedOptimizations = recommendations
        )
    }

    private fun resolveAutoMode(
        profile: DeviceProfile,
        tier: DeviceTier,
        reasons: MutableList<String>
    ): TuningMode {
        return when {
            profile.thermalPower.isPowerSaveMode || profile.thermalPower.isBatteryLow || tier == DeviceTier.ENTRY_OR_LOW_RAM -> {
                reasons += "Auto-selected Power Saver mode due to battery saver, low charge, or low-RAM tier."
                TuningMode.ECO
            }
            profile.thermalPower.isThermalThrottling -> {
                reasons += "Auto-selected Balanced mode to prevent sustained thermal throttling."
                TuningMode.BALANCED
            }
            profile.display.desktopMode == DesktopModeType.SAMSUNG_DEX ||
                profile.display.desktopMode == DesktopModeType.EXTERNAL_DISPLAY_MODE ||
                (profile.thermalPower.isCharging && (tier == DeviceTier.ULTRA_FLAGSHIP || tier == DeviceTier.FLAGSHIP)) -> {
                reasons += "Auto-selected Performance mode (${profile.display.desktopMode.displayName}, charging=${profile.thermalPower.isCharging})."
                TuningMode.PERFORMANCE
            }
            else -> {
                reasons += "Auto-selected Balanced mode for ${tier.displayName} hardware."
                TuningMode.BALANCED
            }
        }
    }

    private fun buildProfileName(
        profile: DeviceProfile,
        mode: TuningMode,
        tier: DeviceTier
    ): String {
        return when {
            profile.display.desktopMode == DesktopModeType.SAMSUNG_DEX && mode == TuningMode.PERFORMANCE ->
                "DeX Workstation Max"
            profile.display.hasExternalDisplay && mode == TuningMode.PERFORMANCE ->
                "Desktop Dock Performance"
            profile.thermalPower.isThermalThrottling ->
                "Thermal-Safe Balanced"
            tier == DeviceTier.ENTRY_OR_LOW_RAM ->
                "Low-RAM Edge Lean"
            mode == TuningMode.PERFORMANCE ->
                "${tier.displayName} Performance"
            mode == TuningMode.ECO ->
                "Eco Battery Guard"
            else ->
                "${tier.displayName} Balanced"
        }
    }

    private fun buildRecommendedOptimizations(
        profile: DeviceProfile,
        targetRefreshRateHz: Float,
        enableWakeLock: Boolean,
        enablePhantomFix: Boolean
    ): List<RecommendedOptimization> {
        val list = mutableListOf<RecommendedOptimization>()

        // 1. Always: Battery / Doze whitelist tailored to OEM
        list += RecommendedOptimization(
            key = "opt_battery_whitelist",
            title = "Termux Deep Sleep Exclusion",
            description = profile.oemProfile.backgroundNote,
            adbCommand = "dumpsys deviceidle whitelist +com.termux && cmd appops set com.termux RUN_IN_BACKGROUND allow",
            verificationCommand = "dumpsys deviceidle whitelist | grep com.termux",
            category = "BATTERY_SAVER"
        )

        // 2. Display refresh rate tuned to actual device peak/target Hz
        if (profile.display.isHighRefreshSupported) {
            val hzFormatted = "%.1f".format(java.util.Locale.US, targetRefreshRateHz)
            list += RecommendedOptimization(
                key = "opt_refresh_rate_120",
                title = "${targetRefreshRateHz.toInt()}Hz Adaptive Refresh Lock",
                description = "Detected ${profile.display.peakSupportedRefreshRateHz.toInt()}Hz panel (${profile.display.desktopMode.displayName}). Applies ${targetRefreshRateHz.toInt()}Hz governor target.",
                adbCommand = "settings put system min_refresh_rate $hzFormatted && settings put system peak_refresh_rate $hzFormatted",
                verificationCommand = "settings get system min_refresh_rate",
                category = "DISPLAY_${profile.display.desktopMode.name}"
            )
        }

        // 3. Privileged telemetry permissions
        list += RecommendedOptimization(
            key = "opt_dump_permission",
            title = "Privileged Telemetry Permission",
            description = "Grants android.permission.DUMP and PACKAGE_USAGE_STATS so Termux daemons can inspect system health.",
            adbCommand = "pm grant com.termux android.permission.DUMP && pm grant com.termux android.permission.PACKAGE_USAGE_STATS",
            verificationCommand = "dumpsys package com.termux | grep DUMP",
            category = "SYSTEM_PERMS"
        )

        // 4. Wake-lock grant (explicitly notes when deferred by Eco/Battery mode)
        list += RecommendedOptimization(
            key = "opt_wake_lock_allow",
            title = "Persistent WakeLock Grant",
            description = if (enableWakeLock) {
                "Allows com.termux to acquire wake-locks for supervised runit daemons."
            } else {
                "Currently deferred by Eco/Low-Battery safeguard (${profile.thermalPower.batteryPercent}%). Enable when plugged in."
            },
            adbCommand = if (enableWakeLock) {
                "cmd appops set com.termux WAKE_LOCK allow"
            } else {
                "cmd appops set com.termux WAKE_LOCK default"
            },
            verificationCommand = "cmd appops get com.termux WAKE_LOCK",
            category = "BATTERY_SAVER"
        )

        // 5. Android 12+ Phantom Process Killer fix (only emitted when SDK >= 31!)
        if (enablePhantomFix) {
            list += RecommendedOptimization(
                key = "opt_phantom_process_limit",
                title = "Android ${profile.androidVersion} Child-Process Guard",
                description = "Disables the Android 12+ Phantom Process Killer ceiling (default 32) so runit daemons and builds are never SIGKILL'd.",
                adbCommand = "device_config put activity_manager max_phantom_processes 2147483647 && device_config set_sync_disabled_for_tests persistent",
                verificationCommand = "device_config get activity_manager max_phantom_processes",
                category = "BACKGROUND_SURVIVABILITY"
            )
        }

        // 6. Samsung DeX specific multi-window / developer stability tweak
        if (profile.oemProfile == OemProfile.SAMSUNG_ONE_UI) {
            list += RecommendedOptimization(
                key = "opt_samsung_dex_resizability",
                title = "One UI / DeX Force Resizable Windows",
                description = "Allows Termux and companion developer tools to resize freely inside Samsung DeX and multi-window layouts.",
                adbCommand = "settings put global force_resizable_activities 1 && settings put global enable_freeform_support 1",
                verificationCommand = "settings get global force_resizable_activities",
                category = "SAMSUNG_DEX"
            )
        }

        return list
    }
}
