package com.example.device

/**
 * User-configurable automation rules that dynamically override the active
 * [TuningMode] when device conditions change (e.g. DeX docked, low battery, charging).
 */
data class ProfileAutomationRules(
    val enabled: Boolean = false,
    val autoDexPerformance: Boolean = true,
    val autoLowBatteryEco: Boolean = true,
    val lowBatteryThresholdPercent: Int = 25,
    val autoChargingPerformance: Boolean = false
)

/**
 * Evaluates [rules] against the current [profile].
 * Returns a resolved [TuningMode] if a rule fires, or [fallbackMode] otherwise.
 */
fun resolveAutomatedMode(
    profile: DeviceProfile,
    rules: ProfileAutomationRules,
    fallbackMode: TuningMode
): Pair<TuningMode, String?> {
    if (!rules.enabled) return fallbackMode to null

    // Thermal / low battery safety takes precedence over performance boosts.
    if (rules.autoLowBatteryEco &&
        !profile.thermalPower.isCharging &&
        profile.thermalPower.batteryPercent in 0..rules.lowBatteryThresholdPercent
    ) {
        return TuningMode.ECO to "Rule: Battery ≤ ${rules.lowBatteryThresholdPercent}% → Power Saver"
    }

    if (rules.autoDexPerformance &&
        (profile.display.desktopMode == DesktopModeType.SAMSUNG_DEX ||
            profile.display.desktopMode == DesktopModeType.ANDROID_DESKTOP_MODE ||
            profile.display.desktopMode == DesktopModeType.EXTERNAL_DISPLAY_MODE)
    ) {
        return TuningMode.PERFORMANCE to "Rule: ${profile.display.desktopMode.displayName} → Performance"
    }

    if (rules.autoChargingPerformance && profile.thermalPower.isCharging) {
        return TuningMode.PERFORMANCE to "Rule: Charging → Performance"
    }

    return fallbackMode to null
}
