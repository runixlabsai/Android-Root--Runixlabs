package com.example.root

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.example.shizuku.ExecutionResult
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

enum class RebootTarget(val label: String, val shellCommand: String) {
    SYSTEM("Normal Reboot", "svc power reboot || reboot"),
    BOOTLOADER("Bootloader / Fastboot", "svc power reboot bootloader || reboot bootloader"),
    RECOVERY("Recovery Mode", "svc power reboot recovery || reboot recovery"),
    DOWNLOAD("Download Mode (Odin)", "svc power reboot download || reboot download")
}

data class MagiskDenyListEntry(
    val packageName: String,
    val processName: String
)

data class MagiskStatus(
    val isMagiskInstalled: Boolean = false,
    val isKernelSuInstalled: Boolean = false,
    val isAPatchInstalled: Boolean = false,
    val isSuBinaryPresent: Boolean = false,
    val isRootGranted: Boolean = false,
    val rootStateLabel: String = "NOT DETECTED",
    val magiskVersion: String = "",
    val magiskVersionCode: String = "",
    val magiskPath: String = "",
    val isZygiskAvailable: Boolean = false,
    val isZygiskEnabled: Boolean = false,
    val isDenyListEnforced: Boolean = false,
    val denyListCount: Int = 0,
    val moduleCount: Int = 0,
    val isSuiInstalled: Boolean = false,
    val isBootHookInstalled: Boolean = false,
    val isPostFsDataHookInstalled: Boolean = false,
    // Device root-readiness fields (also populated when unrooted!)
    val targetBootPartition: String = "boot",
    val hasInitBootPartition: Boolean = false,
    val abSlotSuffix: String = "",
    val isDynamicPartitions: Boolean = false,
    val isBootloaderUnlocked: Boolean? = null,
    val verifiedBootState: String = "unknown",
    val oemUnlockAllowed: Boolean? = null,
    val isUsbDebuggingEnabled: Boolean = false,
    val selinuxMode: String = "unknown"
) {
    val hasAnyRootManager: Boolean
        get() = isMagiskInstalled || isKernelSuInstalled || isAPatchInstalled || isSuBinaryPresent

    val managerName: String
        get() = rootManagerType.displayName

    val rootManagerType: RootManagerType
        get() = when {
            isMagiskInstalled -> RootManagerType.MAGISK
            isKernelSuInstalled -> RootManagerType.KERNEL_SU
            isAPatchInstalled -> RootManagerType.APATCH
            isSuBinaryPresent -> RootManagerType.GENERIC_SU
            else -> RootManagerType.NONE
        }

    val isAbDevice: Boolean
        get() = abSlotSuffix.isNotBlank()

    val slotSummary: String
        get() = if (abSlotSuffix.isNotBlank()) "A/B (active: $abSlotSuffix)" else "Non-A/B"
}

/**
 * Integrates full Magisk (and compatible KernelSU/APatch) functionality via
 * `com.github.topjohnwu.libsu:core` — never invokes raw `Runtime.exec("su")`.
 *
 * Includes root-readiness inspection (init_boot vs boot, A/B slot, bootloader state),
 * Zygisk & DenyList CLI management, `resetprop` overrides, read-only `magisk.db`
 * inspection, SELinux status, and confirmation-gated reboot helpers.
 */
class MagiskBridge(private val context: Context) : RootBackend {

    override fun checkStatus(): MagiskStatus {
        val pm = context.packageManager
        val magiskInstalled = isPackageInstalled(MAGISK_PACKAGE, pm)
        val ksuInstalled = isPackageInstalled(KERNELSU_PACKAGE, pm)
        val apatchInstalled = isPackageInstalled(APATCH_PACKAGE, pm)
        val suBinaryPresent = detectSuBinary()

        // Unprivileged hardware & bootloader readiness probing (always safe)
        val slotSuffix = readSystemProp("ro.boot.slot_suffix")
        val verifiedBoot = readSystemProp("ro.boot.verifiedbootstate").ifBlank { "unknown" }
        val flashLocked = readSystemProp("ro.boot.flash.locked")
        val vbmetaState = readSystemProp("ro.boot.vbmeta.device_state")
        val dynamicParts = readSystemProp("ro.boot.dynamic_partitions").equals("true", ignoreCase = true)
        val oemUnlockRaw = readSystemProp("sys.oem_unlock_allowed")
        val oemUnlockAllowed = when (oemUnlockRaw) {
            "1", "true" -> true
            "0", "false" -> false
            else -> null
        }
        val bootloaderUnlocked: Boolean? = when {
            verifiedBoot.equals("orange", ignoreCase = true) -> true
            vbmetaState.equals("unlocked", ignoreCase = true) -> true
            flashLocked == "0" -> true
            verifiedBoot.equals("green", ignoreCase = true) && flashLocked == "1" -> false
            else -> null
        }
        val usbDebugEnabled = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1 &&
                Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        }.getOrDefault(false)

        var hasInitBoot = detectInitBootUnprivileged()
        var targetPartition = if (hasInitBoot || Build.VERSION.SDK_INT >= 33 && !hasBootRamdiskHint()) {
            "init_boot"
        } else {
            "boot"
        }
        var selinuxMode = "unknown"

        // Non-blocking libsu state probe (true = granted, false = denied, null = undetermined)
        val grantedFlag: Boolean? = try {
            Shell.isAppGrantedRoot()
        } catch (_: Throwable) {
            null
        }
        val isGranted = grantedFlag == true

        var magiskVer = ""
        var magiskVerCode = ""
        var magiskPath = ""
        var zygiskAvailable = false
        var zygiskEnabled = false
        var denyListEnforced = false
        var denyListCount = 0
        var moduleCount = 0
        var suiInstalled = false
        var bootHookInstalled = false
        var postFsDataHookInstalled = false

        if (isGranted) {
            try {
                val res = Shell.cmd(
                    "echo MAGVER:\$(magisk -v 2>/dev/null || su -v 2>/dev/null || echo '')",
                    "echo MAGCODE:\$(magisk -V 2>/dev/null || echo '')",
                    "echo MAGPATH:\$(magisk --path 2>/dev/null || echo '')",
                    "echo SELINUX:\$(getenforce 2>/dev/null || echo unknown)",
                    "([ -e /dev/block/by-name/init_boot ] || [ -e /dev/block/by-name/init_boot_a ] || [ -e /dev/block/by-name/init_boot_b ]) && echo INITBOOT:1 || echo INITBOOT:0",
                    "[ -d /data/adb/modules/zygisk_sui ] && echo SUI:1 || echo SUI:0",
                    "([ -f /data/adb/magisk/zygisk ] || ls /data/adb/modules/*/zygisk/*.so >/dev/null 2>&1) && echo ZYGAVAIL:1 || echo ZYGAVAIL:0",
                    "echo ZYGDB:\$(magisk --sqlite \"SELECT value FROM settings WHERE key='zygisk';\" 2>/dev/null | head -n1)",
                    "magisk --denylist status >/dev/null 2>&1 && echo DENYST:1 || echo DENYST:0",
                    "echo DENYCNT:\$(magisk --denylist ls 2>/dev/null | grep -c '|' || echo 0)",
                    "echo MODCNT:\$(find /data/adb/modules -mindepth 1 -maxdepth 1 -type d 2>/dev/null | wc -l || echo 0)",
                    "[ -x ${MagiskModuleManager.BOOT_HOOK_PATH} ] && echo HOOK:1 || echo HOOK:0",
                    "[ -x ${MagiskModuleManager.POST_FS_DATA_HOOK_PATH} ] && echo PFDHOOK:1 || echo PFDHOOK:0"
                ).exec()

                res.out.forEach { rawLine ->
                    val line = rawLine.trim()
                    when {
                        line.startsWith("MAGVER:") -> magiskVer = line.removePrefix("MAGVER:").trim()
                        line.startsWith("MAGCODE:") -> magiskVerCode = line.removePrefix("MAGCODE:").trim()
                        line.startsWith("MAGPATH:") -> magiskPath = line.removePrefix("MAGPATH:").trim()
                        line.startsWith("SELINUX:") -> selinuxMode = line.removePrefix("SELINUX:").trim()
                        line == "INITBOOT:1" -> {
                            hasInitBoot = true
                            targetPartition = "init_boot"
                        }
                        line == "INITBOOT:0" -> {
                            hasInitBoot = false
                            targetPartition = "boot"
                        }
                        line == "SUI:1" -> suiInstalled = true
                        line == "ZYGAVAIL:1" -> zygiskAvailable = true
                        line.startsWith("ZYGDB:") -> {
                            val valPart = line.removePrefix("ZYGDB:")
                            zygiskEnabled = valPart.endsWith("=1") || valPart.trim() == "1"
                        }
                        line == "DENYST:1" -> denyListEnforced = true
                        line.startsWith("DENYCNT:") -> denyListCount = line.removePrefix("DENYCNT:").trim().toIntOrNull() ?: 0
                        line.startsWith("MODCNT:") -> moduleCount = line.removePrefix("MODCNT:").trim().toIntOrNull() ?: 0
                        line == "HOOK:1" -> bootHookInstalled = true
                        line == "PFDHOOK:1" -> postFsDataHookInstalled = true
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Failed probing Magisk details", t)
            }
        }

        val stateLabel = when {
            isGranted && suiInstalled -> "ROOT + SUI (UID 0)"
            isGranted && magiskVer.isNotBlank() -> "ROOT ($magiskVer)"
            isGranted -> "ROOT GRANTED (UID 0)"
            grantedFlag == false -> "ROOT DENIED"
            magiskInstalled || ksuInstalled || apatchInstalled -> "INSTALLED (TAP TO AUTH)"
            suBinaryPresent -> "SU FOUND (TAP TO AUTH)"
            else -> "NOT DETECTED"
        }

        return MagiskStatus(
            isMagiskInstalled = magiskInstalled,
            isKernelSuInstalled = ksuInstalled,
            isAPatchInstalled = apatchInstalled,
            isSuBinaryPresent = suBinaryPresent,
            isRootGranted = isGranted,
            rootStateLabel = stateLabel,
            magiskVersion = magiskVer,
            magiskVersionCode = magiskVerCode,
            magiskPath = magiskPath,
            isZygiskAvailable = zygiskAvailable || zygiskEnabled,
            isZygiskEnabled = zygiskEnabled,
            isDenyListEnforced = denyListEnforced,
            denyListCount = denyListCount,
            moduleCount = moduleCount,
            isSuiInstalled = suiInstalled,
            isBootHookInstalled = bootHookInstalled,
            isPostFsDataHookInstalled = postFsDataHookInstalled,
            targetBootPartition = targetPartition,
            hasInitBootPartition = hasInitBoot,
            abSlotSuffix = slotSuffix,
            isDynamicPartitions = dynamicParts,
            isBootloaderUnlocked = bootloaderUnlocked,
            verifiedBootState = verifiedBoot,
            oemUnlockAllowed = oemUnlockAllowed,
            isUsbDebuggingEnabled = usbDebugEnabled,
            selinuxMode = selinuxMode
        )
    }

    override suspend fun requestRootAccess(): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            val shell = Shell.getShell()
            shell.isRoot
        } catch (t: Throwable) {
            Log.w(TAG, "Root request failed", t)
            false
        }
    }

    override suspend fun setZygiskEnabled(enable: Boolean): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requireRoot()
            val v = if (enable) 1 else 0
            val res = Shell.cmd(
                "magisk --sqlite \"REPLACE INTO settings (key,value) VALUES ('zygisk',$v);\""
            ).exec()
            if (!res.isSuccess) error(res.err.joinToString("\n").ifBlank { "Failed to update Zygisk setting in magisk.db" })
            "Zygisk set to ${if (enable) "enabled" else "disabled"} (reboot to apply)."
        }
    }

    override suspend fun setDenyListEnforced(enable: Boolean): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requireRoot()
            val flag = if (enable) "enable" else "disable"
            val res = Shell.cmd("magisk --denylist $flag").exec()
            if (!res.isSuccess) error(res.err.joinToString("\n").ifBlank { "Failed to $flag DenyList." })
            "DenyList enforcement ${if (enable) "enabled" else "disabled"}."
        }
    }

    override suspend fun listDenyList(): List<MagiskDenyListEntry> = withContext(Dispatchers.IO) {
        if (runCatching { Shell.isAppGrantedRoot() }.getOrNull() != true) return@withContext emptyList()
        runCatching {
            val res = Shell.cmd("magisk --denylist ls 2>/dev/null").exec()
            parseDenyListOutput(res.out)
        }.getOrDefault(emptyList())
    }

    override suspend fun addToDenyList(packageName: String, processName: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireRoot()
                val safePkg = sanitizePackageName(packageName)
                    ?: error("Invalid package name.")
                val safeProc = if (processName.isBlank()) "" else sanitizeProcessName(processName)
                    ?: error("Invalid process name.")
                val cmd = if (safeProc.isBlank()) {
                    "magisk --denylist add $safePkg"
                } else {
                    "magisk --denylist add $safePkg $safeProc"
                }
                val res = Shell.cmd(cmd).exec()
                if (!res.isSuccess) error(res.err.joinToString("\n").ifBlank { "Failed to add $safePkg to DenyList." })
                "Added $safePkg${if (safeProc.isNotBlank()) ":$safeProc" else ""} to DenyList."
            }
        }

    override suspend fun removeFromDenyList(packageName: String, processName: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireRoot()
                val safePkg = sanitizePackageName(packageName)
                    ?: error("Invalid package name.")
                val safeProc = if (processName.isBlank()) "" else sanitizeProcessName(processName)
                    ?: error("Invalid process name.")
                val cmd = if (safeProc.isBlank()) {
                    "magisk --denylist rm $safePkg"
                } else {
                    "magisk --denylist rm $safePkg $safeProc"
                }
                val res = Shell.cmd(cmd).exec()
                if (!res.isSuccess) error(res.err.joinToString("\n").ifBlank { "Failed to remove $safePkg from DenyList." })
                "Removed $safePkg from DenyList."
            }
        }

    override suspend fun readResetProp(propName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requireRoot()
            val safeProp = sanitizePropName(propName) ?: error("Invalid property name.")
            val res = Shell.cmd("resetprop '$safeProp'").exec()
            res.out.joinToString("\n").trim().ifBlank { "(unset)" }
        }
    }

    override suspend fun setResetProp(
        propName: String,
        propValue: String,
        noTrigger: Boolean,
        persistent: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requireRoot()
            val safeProp = sanitizePropName(propName) ?: error("Invalid property name.")
            val safeVal = shellSingleQuote(propValue.trim())
            val flags = buildString {
                if (noTrigger) append(" -n")
                if (persistent) append(" -p")
            }
            val res = Shell.cmd("resetprop$flags '$safeProp' $safeVal").exec()
            if (!res.isSuccess) error(res.err.joinToString("\n").ifBlank { "resetprop failed for $safeProp." })
            "Set $safeProp = ${propValue.trim()}"
        }
    }

    override suspend fun deleteResetProp(propName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requireRoot()
            val safeProp = sanitizePropName(propName) ?: error("Invalid property name.")
            val res = Shell.cmd("resetprop --delete '$safeProp'").exec()
            if (!res.isSuccess) error(res.err.joinToString("\n").ifBlank { "Failed to delete $safeProp." })
            "Deleted property $safeProp."
        }
    }

    /**
     * Executes strictly read-only SELECT queries against `/data/adb/magisk.db`.
     */
    override suspend fun queryMagiskDbReadOnly(sql: String): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            requireRoot()
            val clean = sql.trim()
            require(isSafeReadOnlySql(clean)) { "Only read-only SELECT queries are permitted in this inspector." }
            val res = Shell.cmd("magisk --sqlite ${shellSingleQuote(clean)}").exec()
            if (!res.isSuccess) error(res.err.joinToString("\n").ifBlank { "magisk --sqlite query failed." })
            res.out.filter { it.isNotBlank() }
        }
    }

    override suspend fun rebootDevice(target: RebootTarget): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requireRoot()
            val res = Shell.cmd(target.shellCommand).exec()
            if (!res.isSuccess) error(res.err.joinToString("\n").ifBlank { "Reboot command failed." })
            "Rebooting into ${target.label}…"
        }
    }

    override suspend fun executeCommand(
        command: String,
        idempotencyKey: String
    ): ExecutionResult = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        val sha256 = sha256(command)
        return@withContext try {
            val outLines = ArrayList<String>()
            val errLines = ArrayList<String>()
            val result = Shell.cmd(command).to(outLines, errLines).exec()
            val duration = System.currentTimeMillis() - startTime
            ExecutionResult(
                exitCode = result.code,
                stdout = outLines.joinToString("\n").ifEmpty { "[No stdout output]" },
                stderr = errLines.joinToString("\n"),
                executionDurationMs = duration,
                idempotencyKey = idempotencyKey,
                sha256 = sha256,
                executionMode = ExecutionResult.MODE_MAGISK_ROOT
            )
        } catch (t: Throwable) {
            val duration = System.currentTimeMillis() - startTime
            ExecutionResult(
                exitCode = -1,
                stdout = "",
                stderr = "libsu execution error: ${t.localizedMessage}",
                executionDurationMs = duration,
                idempotencyKey = idempotencyKey,
                sha256 = sha256,
                executionMode = ExecutionResult.MODE_MAGISK_ROOT
            )
        }
    }

    /**
     * Zero-permission alternative to `QUERY_ALL_PACKAGES`: when root is granted,
     * queries installed user packages directly via `pm list packages -3`.
     */
    override suspend fun listInstalledPackagesViaRoot(): List<String> = withContext(Dispatchers.IO) {
        if (runCatching { Shell.isAppGrantedRoot() }.getOrNull() != true) return@withContext emptyList()
        runCatching {
            val res = Shell.cmd("pm list packages -3 2>/dev/null | sed 's/^package://' | sort").exec()
            val pkgs = res.out.mapNotNull { sanitizePackageName(it) }.toMutableList()
            if (!pkgs.contains("com.google.android.gms")) pkgs.add(0, "com.google.android.gms")
            pkgs.distinct()
        }.getOrDefault(emptyList())
    }

    override suspend fun readMagiskLogAndAvc(): Pair<List<String>, List<String>> = withContext(Dispatchers.IO) {
        if (runCatching { Shell.isAppGrantedRoot() }.getOrNull() != true) {
            return@withContext emptyList<String>() to emptyList()
        }
        val magiskLog = runCatching {
            val res = Shell.cmd(
                "tail -n 100 /cache/magisk.log 2>/dev/null || tail -n 100 /data/adb/magisk.log 2>/dev/null"
            ).exec()
            res.out.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
        val avcLines = runCatching {
            val res = Shell.cmd(
                "dmesg 2>/dev/null | grep 'avc: denied' | tail -n 80"
            ).exec()
            res.out.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
        magiskLog to avcLines
    }

    fun readIntegrityChecks(): List<IntegrityCheckItem> {
        val keys = listOf(
            "ro.boot.verifiedbootstate",
            "ro.build.tags",
            "ro.build.type",
            "ro.debuggable",
            "ro.secure",
            "ro.boot.vbmeta.digest"
        )
        val map = keys.associateWith { readSystemProp(it) }
        return IntegrityAndPartitionTool.evaluateReadOnlyProps(map)
    }

    suspend fun backupPartition(partition: String, slotSuffix: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireRoot()
                val (outPath, script) = IntegrityAndPartitionTool.buildSafeBackupCommand(
                    partition = partition,
                    slotSuffix = slotSuffix
                ).getOrThrow()
                val res = Shell.cmd(script).exec()
                val output = (res.out + res.err).joinToString("\n").trim()
                if (!res.isSuccess) error(output.ifBlank { "Partition backup failed." })
                "Saved to $outPath\n$output"
            }
        }

    suspend fun scanModuleConflicts(): List<ModuleConflict> = withContext(Dispatchers.IO) {
        if (runCatching { Shell.isAppGrantedRoot() }.getOrNull() != true) return@withContext emptyList()
        runCatching {
            val script = """
                for d in /data/adb/modules/*; do
                  [ -d "${'$'}d" ] || continue
                  [ -f "${'$'}d/disable" ] && continue
                  [ -f "${'$'}d/remove" ] && continue
                  id="${'$'}(basename "${'$'}d")"
                  if [ -d "${'$'}d/system" ]; then
                    find "${'$'}d/system" -type f 2>/dev/null | sed "s|^${'$'}d/|MOD:${'$'}id|FILE:|"
                  fi
                  if [ -f "${'$'}d/system.prop" ]; then
                    grep -v '^[[:space:]]*#' "${'$'}d/system.prop" 2>/dev/null | grep '=' | sed "s|^|MOD:${'$'}id|PROP:|"
                  fi
                done
            """.trimIndent()
            val res = Shell.cmd(script).exec()
            ModuleConflictDetector.parseConflictDump(res.out)
        }.getOrDefault(emptyList())
    }

    override fun launchManager(): Boolean {
        val candidates = listOf(MAGISK_PACKAGE, KERNELSU_PACKAGE, APATCH_PACKAGE)
        for (pkg in candidates) {
            try {
                val intent = context.packageManager.getLaunchIntentForPackage(pkg)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    return true
                }
            } catch (_: Throwable) {
            }
        }
        return false
    }

    private fun requireRoot() {
        check(runCatching { Shell.isAppGrantedRoot() }.getOrNull() == true) {
            "Root access not granted. Authorize Magisk first."
        }
    }

    private fun readSystemProp(key: String): String {
        val safeKey = sanitizePropName(key) ?: return ""
        return try {
            val spClass = Class.forName("android.os.SystemProperties")
            val getMethod = spClass.getMethod("get", String::class.java, String::class.java)
            (getMethod.invoke(null, safeKey, "") as? String).orEmpty().trim()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun detectInitBootUnprivileged(): Boolean {
        val candidates = listOf(
            "/dev/block/by-name/init_boot",
            "/dev/block/by-name/init_boot_a",
            "/dev/block/by-name/init_boot_b",
            "/dev/block/bootdevice/by-name/init_boot",
            "/dev/block/bootdevice/by-name/init_boot_a"
        )
        return candidates.any { runCatching { File(it).exists() }.getOrDefault(false) }
    }

    private fun hasBootRamdiskHint(): Boolean {
        // Pre-API 33 almost universally ships ramdisk inside boot.img
        return Build.VERSION.SDK_INT < 33
    }

    private fun isPackageInstalled(packageName: String, pm: PackageManager): Boolean {
        return try {
            pm.getPackageInfo(packageName, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun detectSuBinary(): Boolean {
        val commonPaths = listOf(
            "/sbin/su",
            "/system/bin/su",
            "/system/xbin/su",
            "/data/adb/magisk/magisk",
            "/data/adb/ksu/bin/ksud",
            "/debug_ramdisk/su"
        )
        return commonPaths.any { path ->
            runCatching { File(path).exists() }.getOrDefault(false)
        }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(input.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "MagiskBridge"
        const val MAGISK_PACKAGE = "com.topjohnwu.magisk"
        const val KERNELSU_PACKAGE = "me.weishu.kernelsu"
        const val APATCH_PACKAGE = "me.bmax.apatch"

        private val PKG_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")
        private val PROC_REGEX = Regex("^[a-zA-Z0-9_.:-]+$")
        private val PROP_REGEX = Regex("^[a-zA-Z0-9_.-]+$")
        private val UNSAFE_SQL_REGEX = Regex(
            """\b(INSERT|UPDATE|DELETE|REPLACE|DROP|ALTER|ATTACH|DETACH|VACUUM|PRAGMA|CREATE)\b|;""",
            RegexOption.IGNORE_CASE
        )

        fun sanitizePackageName(raw: String): String? {
            val clean = raw.trim()
            return clean.takeIf { it.length in 3..180 && PKG_REGEX.matches(it) }
        }

        fun sanitizeProcessName(raw: String): String? {
            val clean = raw.trim()
            return clean.takeIf { it.length in 1..200 && PROC_REGEX.matches(it) }
        }

        fun sanitizePropName(raw: String): String? {
            val clean = raw.trim()
            return clean.takeIf { it.length in 2..120 && PROP_REGEX.matches(it) }
        }

        fun isSafeReadOnlySql(raw: String): Boolean {
            val trimmed = raw.trim().removeSuffix(";").trim()
            if (!trimmed.uppercase().startsWith("SELECT ")) return false
            return !UNSAFE_SQL_REGEX.containsMatchIn(trimmed)
        }

        fun shellSingleQuote(raw: String): String =
            "'" + raw.replace("'", "'\"'\"'") + "'"

        fun parseDenyListOutput(lines: List<String>): List<MagiskDenyListEntry> {
            return lines.mapNotNull { line ->
                val clean = line.trim()
                if (!clean.contains("|")) return@mapNotNull null
                val parts = clean.split("|", limit = 2)
                val pkg = parts[0].trim()
                val proc = parts.getOrNull(1)?.trim().orEmpty()
                if (pkg.isBlank()) null else MagiskDenyListEntry(pkg, proc)
            }
        }
    }
}
