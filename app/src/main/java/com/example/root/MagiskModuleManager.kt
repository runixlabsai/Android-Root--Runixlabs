package com.example.root

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class MagiskModuleInfo(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val isEnabled: Boolean,
    val isPendingRemove: Boolean = false,
    val isPendingUpdate: Boolean = false,
    val hasZygisk: Boolean = false,
    val hasWebUi: Boolean = false
)

/**
 * Manages Magisk / KernelSU / APatch modules, CLI `.zip` installs, emergency
 * removal, and both `service.d` & `post-fs-data.d` boot hooks directly via `libsu`.
 */
class MagiskModuleManager {

    suspend fun listInstalledModules(): List<MagiskModuleInfo> = withContext(Dispatchers.IO) {
        if (runCatching { Shell.isAppGrantedRoot() }.getOrNull() != true) return@withContext emptyList()
        return@withContext try {
            val res = Shell.cmd(
                "for d in /data/adb/modules/*; do " +
                    "[ -d \"\$d\" ] || continue; " +
                    "id=\$(basename \"\$d\"); " +
                    "en=1; [ -f \"\$d/disable\" ] && en=0; " +
                    "rmf=0; [ -f \"\$d/remove\" ] && rmf=1; " +
                    "upd=0; [ -f \"\$d/update\" ] && upd=1; " +
                    "zyg=0; [ -d \"\$d/zygisk\" ] && zyg=1; " +
                    "web=0; [ -d \"\$d/webroot\" ] && web=1; " +
                    "name=\$(grep '^name=' \"\$d/module.prop\" 2>/dev/null | head -n1 | cut -d= -f2-); " +
                    "ver=\$(grep '^version=' \"\$d/module.prop\" 2>/dev/null | head -n1 | cut -d= -f2-); " +
                    "auth=\$(grep '^author=' \"\$d/module.prop\" 2>/dev/null | head -n1 | cut -d= -f2-); " +
                    "desc=\$(grep '^description=' \"\$d/module.prop\" 2>/dev/null | head -n1 | cut -d= -f2-); " +
                    "echo \"\$id|\$en|\$rmf|\$upd|\$zyg|\$web|\${name:-\$id}|\${ver:-?}|\${auth:-unknown}|\${desc:-}\"; " +
                    "done"
            ).exec()
            parseModuleLines(res.out)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun toggleModuleEnabled(moduleId: String, enable: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (runCatching { Shell.isAppGrantedRoot() }.getOrNull() != true) return@withContext false
        val safeId = sanitizeModuleId(moduleId) ?: return@withContext false
        val cmd = if (enable) {
            "rm -f /data/adb/modules/$safeId/disable"
        } else {
            "touch /data/adb/modules/$safeId/disable"
        }
        return@withContext runCatching { Shell.cmd(cmd).exec().isSuccess }.getOrDefault(false)
    }

    suspend fun setModulePendingRemove(moduleId: String, remove: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (runCatching { Shell.isAppGrantedRoot() }.getOrNull() != true) return@withContext false
        val safeId = sanitizeModuleId(moduleId) ?: return@withContext false
        val cmd = if (remove) {
            "touch /data/adb/modules/$safeId/remove"
        } else {
            "rm -f /data/adb/modules/$safeId/remove"
        }
        return@withContext runCatching { Shell.cmd(cmd).exec().isSuccess }.getOrDefault(false)
    }

    /**
     * Installs a module ZIP directly using `magisk --install-module <path>`.
     * Always copies or validates a real local `.zip` file first.
     */
    suspend fun installModuleZip(
        zipFile: File,
        managerType: RootManagerType = RootManagerType.MAGISK
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            check(runCatching { Shell.isAppGrantedRoot() }.getOrNull() == true) {
                "Root access not granted."
            }
            require(zipFile.exists() && zipFile.isFile && zipFile.length() > 0L) {
                "Selected module ZIP is missing or empty."
            }
            val quotedPath = MagiskBridge.shellSingleQuote(zipFile.absolutePath)
            val cliCmd = managerType.moduleInstallCommand(quotedPath)
                ?: "magisk --install-module $quotedPath"
            val res = Shell.cmd(cliCmd).exec()
            val log = (res.out + res.err).joinToString("\n").trim()
            if (!res.isSuccess) {
                error(log.ifBlank { "Module install failed (exit ${res.code})." })
            }
            log.ifBlank { "Module installed via ${managerType.displayName}. Reboot to activate." }
        }
    }

    /**
     * Marks all modules for removal without forcing an immediate reboot.
     */
    suspend fun removeAllModulesNoReboot(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            check(runCatching { Shell.isAppGrantedRoot() }.getOrNull() == true) {
                "Root access not granted."
            }
            val res = Shell.cmd("magisk --remove-modules -n").exec()
            val output = (res.out + res.err).joinToString("\n").trim()
            if (!res.isSuccess) {
                error(output.ifBlank { "Failed to stage module removal." })
            }
            output.ifBlank { "All modules queued for removal on next reboot." }
        }
    }

    suspend fun installBootHook(scriptContent: String): Boolean = withContext(Dispatchers.IO) {
        installHookAtPath(BOOT_HOOK_PATH, scriptContent)
    }

    suspend fun removeBootHook(): Boolean = withContext(Dispatchers.IO) {
        removeHookAtPath(BOOT_HOOK_PATH)
    }

    suspend fun installPostFsDataHook(scriptContent: String): Boolean = withContext(Dispatchers.IO) {
        installHookAtPath(POST_FS_DATA_HOOK_PATH, scriptContent)
    }

    suspend fun removePostFsDataHook(): Boolean = withContext(Dispatchers.IO) {
        removeHookAtPath(POST_FS_DATA_HOOK_PATH)
    }

    suspend fun isBootloopGuardInstalled(): Boolean = withContext(Dispatchers.IO) {
        if (runCatching { Shell.isAppGrantedRoot() }.getOrNull() != true) return@withContext false
        runCatching {
            Shell.cmd("[ -x ${MagiskSafetyGuard.BOOTLOOP_GUARD_PATH} ]").exec().isSuccess
        }.getOrDefault(false)
    }

    suspend fun installBootloopGuard(maxFailedBoots: Int = 3): Boolean = withContext(Dispatchers.IO) {
        installHookAtPath(
            MagiskSafetyGuard.BOOTLOOP_GUARD_PATH,
            MagiskSafetyGuard.buildBootloopGuardScript(maxFailedBoots)
        )
    }

    suspend fun removeBootloopGuard(): Boolean = withContext(Dispatchers.IO) {
        removeHookAtPath(MagiskSafetyGuard.BOOTLOOP_GUARD_PATH)
    }

    suspend fun applyModuleSnapshot(snapshot: ModuleSnapshot): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            check(runCatching { Shell.isAppGrantedRoot() }.getOrNull() == true) {
                "Root access not granted."
            }
            var changed = 0
            snapshot.moduleEnabledStates.forEach { (id, shouldEnable) ->
                val ok = toggleModuleEnabled(id, shouldEnable)
                if (ok) changed++
            }
            "Restored state for $changed module(s) from '${snapshot.label}'. Reboot to apply."
        }
    }

    private fun installHookAtPath(targetPath: String, scriptContent: String): Boolean {
        if (runCatching { Shell.isAppGrantedRoot() }.getOrNull() != true) return false
        val parentDir = File(targetPath).parent ?: return false
        val cmd = """
mkdir -p $parentDir
cat <<'SHIZUKU_EDGE_EOF' > $targetPath
$scriptContent
SHIZUKU_EDGE_EOF
chmod 755 $targetPath
[ -x $targetPath ]
""".trimIndent()
        return runCatching { Shell.cmd(cmd).exec().isSuccess }.getOrDefault(false)
    }

    private fun removeHookAtPath(targetPath: String): Boolean {
        if (runCatching { Shell.isAppGrantedRoot() }.getOrNull() != true) return false
        return runCatching { Shell.cmd("rm -f $targetPath").exec().isSuccess }.getOrDefault(false)
    }

    companion object {
        const val BOOT_HOOK_PATH = "/data/adb/service.d/01-shizuku-edge.sh"
        const val POST_FS_DATA_HOOK_PATH = "/data/adb/post-fs-data.d/01-shizuku-edge-props.sh"

        fun sanitizeModuleId(raw: String): String? {
            val safe = raw.replace(Regex("[^a-zA-Z0-9._-]"), "")
            return safe.takeIf { it.isNotBlank() && !it.contains("..") }
        }

        fun parseModuleLines(lines: List<String>): List<MagiskModuleInfo> {
            return lines.mapNotNull { line ->
                val parts = line.split("|", limit = 10)
                if (parts.size < 10) {
                    null
                } else {
                    MagiskModuleInfo(
                        id = parts[0],
                        isEnabled = parts[1] == "1",
                        isPendingRemove = parts[2] == "1",
                        isPendingUpdate = parts[3] == "1",
                        hasZygisk = parts[4] == "1",
                        hasWebUi = parts[5] == "1",
                        name = parts[6].ifBlank { parts[0] },
                        version = parts[7],
                        author = parts[8],
                        description = parts[9]
                    )
                }
            }
        }
    }
}
