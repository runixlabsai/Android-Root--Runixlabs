package com.example.root

data class SystemDriftReport(
    val hasDrift: Boolean,
    val referenceSnapshotLabel: String?,
    val moduleDiff: ModuleSnapshotDiff?,
    val warnings: List<String>
) {
    fun summary(): String {
        if (!hasDrift) return "No configuration drift detected."
        return warnings.joinToString(" • ")
    }
}

/**
 * Evaluates current root/module/safety state against the latest saved [ModuleSnapshot]
 * to flag silent post-boot or update-induced drift.
 */
object DriftWatchdog {

    fun evaluate(
        latestSnapshot: ModuleSnapshot?,
        currentModules: List<MagiskModuleInfo>,
        status: MagiskStatus,
        bootloopGuardInstalled: Boolean
    ): SystemDriftReport {
        val warnings = mutableListOf<String>()
        var diff: ModuleSnapshotDiff? = null

        if (latestSnapshot != null) {
            val computed = MagiskSafetyGuard.diffSnapshots(latestSnapshot, currentModules)
            diff = computed
            if (computed.hasChanges) {
                warnings += "Modules changed vs '${latestSnapshot.label}': ${computed.summary()}"
            }
        }

        if (status.isRootGranted && currentModules.isNotEmpty() && !bootloopGuardInstalled) {
            warnings += "Bootloop recovery guard is not installed"
        }

        if (status.isRootGranted && status.rootManagerType.supportsDenyList && status.isZygiskEnabled && !status.isDenyListEnforced) {
            warnings += "Zygisk is active while DenyList enforcement is off"
        }

        return SystemDriftReport(
            hasDrift = warnings.isNotEmpty(),
            referenceSnapshotLabel = latestSnapshot?.label,
            moduleDiff = diff,
            warnings = warnings
        )
    }
}
