package com.example.root

import com.example.shizuku.ExecutionResult

enum class RootManagerType(
    val displayName: String,
    val supportsZygisk: Boolean,
    val supportsDenyList: Boolean,
    val supportsResetProp: Boolean,
    val supportsMagiskDb: Boolean,
    val supportsModuleZipCli: Boolean
) {
    MAGISK(
        displayName = "Magisk",
        supportsZygisk = true,
        supportsDenyList = true,
        supportsResetProp = true,
        supportsMagiskDb = true,
        supportsModuleZipCli = true
    ),
    KERNEL_SU(
        displayName = "KernelSU",
        supportsZygisk = false,
        supportsDenyList = false,
        supportsResetProp = true,
        supportsMagiskDb = false,
        supportsModuleZipCli = true
    ),
    APATCH(
        displayName = "APatch",
        supportsZygisk = false,
        supportsDenyList = false,
        supportsResetProp = true,
        supportsMagiskDb = false,
        supportsModuleZipCli = true
    ),
    GENERIC_SU(
        displayName = "su",
        supportsZygisk = false,
        supportsDenyList = false,
        supportsResetProp = false,
        supportsMagiskDb = false,
        supportsModuleZipCli = false
    ),
    NONE(
        displayName = "None",
        supportsZygisk = false,
        supportsDenyList = false,
        supportsResetProp = false,
        supportsMagiskDb = false,
        supportsModuleZipCli = false
    );

    fun moduleInstallCommand(quotedZipPath: String): String? = when (this) {
        MAGISK -> "magisk --install-module $quotedZipPath"
        KERNEL_SU -> "ksud module install $quotedZipPath"
        APATCH -> "apd module install $quotedZipPath"
        else -> null
    }
}

/**
 * Backend abstraction decoupling ViewModel, MCP tools, and tests from
 * concrete Magisk/KernelSU/APatch `libsu` shell calls.
 */
interface RootBackend {
    fun checkStatus(): MagiskStatus
    suspend fun requestRootAccess(): Boolean
    suspend fun setZygiskEnabled(enable: Boolean): Result<String>
    suspend fun setDenyListEnforced(enable: Boolean): Result<String>
    suspend fun listDenyList(): List<MagiskDenyListEntry>
    suspend fun addToDenyList(packageName: String, processName: String = ""): Result<String>
    suspend fun removeFromDenyList(packageName: String, processName: String = ""): Result<String>
    suspend fun readResetProp(propName: String): Result<String>
    suspend fun setResetProp(
        propName: String,
        propValue: String,
        noTrigger: Boolean = true,
        persistent: Boolean = false
    ): Result<String>
    suspend fun deleteResetProp(propName: String): Result<String>
    suspend fun queryMagiskDbReadOnly(sql: String): Result<List<String>>
    suspend fun rebootDevice(target: RebootTarget): Result<String>
    suspend fun executeCommand(command: String, idempotencyKey: String): ExecutionResult
    suspend fun listInstalledPackagesViaRoot(): List<String>
    suspend fun readMagiskLogAndAvc(): Pair<List<String>, List<String>>
    fun launchManager(): Boolean
}
