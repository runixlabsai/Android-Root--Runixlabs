package com.example.shizuku

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.example.device.DesktopModeType
import com.example.device.DeviceDetector
import com.example.device.DeviceProfile
import com.example.root.MagiskBridge
import com.example.root.MagiskStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.security.MessageDigest

enum class ShizukuAuthOutcome {
    GRANTED,
    PROMPTED,
    DENIED_OPEN_SHIZUKU,
    NOT_RUNNING
}

data class SystemStatus(
    val isShizukuInstalled: Boolean,
    val isShizukuRunning: Boolean,
    val isShizukuPermissionGranted: Boolean = false,
    val shizukuUid: Int = -1,
    val shizukuVersion: Int = -1,
    val isTermuxInstalled: Boolean,
    val isTermuxBootInstalled: Boolean,
    val isTermuxApiInstalled: Boolean,
    val isSamsungDeXActive: Boolean,
    val cpuModel: String,
    val abi: String,
    val androidVersion: String,
    val deviceProfile: DeviceProfile? = null,
    val magiskStatus: MagiskStatus = MagiskStatus()
) {
    val activeExecutionBackend: String
        get() = when {
            magiskStatus.isRootGranted -> "Magisk Root (UID 0)"
            isShizukuRunning && isShizukuPermissionGranted -> "Shizuku UserService (UID $shizukuUid)"
            else -> "Local Sandbox"
        }
}

data class ExecutionResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val executionDurationMs: Long,
    val idempotencyKey: String,
    val sha256: String,
    val executionMode: String = MODE_LOCAL_SANDBOX
) {
    companion object {
        const val MODE_MAGISK_ROOT = "MAGISK_ROOT"
        const val MODE_SHIZUKU_PRIVILEGED = "SHIZUKU_UID_2000"
        const val MODE_SHIZUKU_ROOT = "SHIZUKU_UID_0"
        const val MODE_LOCAL_SANDBOX = "LOCAL_SANDBOX"
    }
}

/**
 * Unified privileged execution bridge supporting:
 * 1. Magisk / KernelSU / APatch root via `topjohnwu/libsu` (UID 0)
 * 2. Official Shizuku `UserService` AIDL IPC (replaces deprecated `Shizuku#newProcess`)
 * 3. Safe sandboxed `sh -c` fallback with concurrent stream draining & timeout
 */
class ShizukuBridge(
    private val context: Context,
    private val deviceDetector: DeviceDetector = DeviceDetector(context),
    val magiskBridge: MagiskBridge = MagiskBridge(context)
) {
    private val userServiceClient = ShizukuUserServiceClient(context.packageName)

    private val _binderEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val binderEvents: SharedFlow<Unit> = _binderEvents.asSharedFlow()

    private var listenersRegistered = false

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        _binderEvents.tryEmit(Unit)
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        userServiceClient.unbind()
        _binderEvents.tryEmit(Unit)
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        _binderEvents.tryEmit(Unit)
    }

    fun registerListeners() {
        if (listenersRegistered) return
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
            listenersRegistered = true
        } catch (_: Throwable) {
            // Safe on test runners / devices without Shizuku binder
        }
    }

    fun unregisterListeners() {
        userServiceClient.unbind()
        if (!listenersRegistered) return
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        } catch (_: Throwable) {
        } finally {
            listenersRegistered = false
        }
    }

    fun checkSystemStatus(profile: DeviceProfile = deviceDetector.detect()): SystemStatus {
        val pm = context.packageManager

        val isShizukuInstalled = isPackageInstalled(SHIZUKU_PACKAGE, pm)
        val isTermuxInstalled = isPackageInstalled("com.termux", pm)
        val isTermuxBootInstalled = isPackageInstalled("com.termux.boot", pm)
        val isTermuxApiInstalled = isPackageInstalled("com.termux.api", pm)

        val isShizukuRunning = pingShizukuBinder()
        val isPermissionGranted = if (isShizukuRunning) checkShizukuPermission() else false
        val shizukuUid = if (isShizukuRunning) safeGetShizukuUid() else -1
        val shizukuVersion = if (isShizukuRunning) safeGetShizukuVersion() else -1

        val magiskStatus = magiskBridge.checkStatus()
        val isDeX = profile.display.desktopMode == DesktopModeType.SAMSUNG_DEX

        return SystemStatus(
            isShizukuInstalled = isShizukuInstalled,
            isShizukuRunning = isShizukuRunning,
            isShizukuPermissionGranted = isPermissionGranted,
            shizukuUid = shizukuUid,
            shizukuVersion = shizukuVersion,
            isTermuxInstalled = isTermuxInstalled,
            isTermuxBootInstalled = isTermuxBootInstalled,
            isTermuxApiInstalled = isTermuxApiInstalled,
            isSamsungDeXActive = isDeX,
            cpuModel = profile.cpu.socLabel,
            abi = profile.cpu.abi,
            androidVersion = "Android ${profile.androidVersion} (API ${profile.sdkInt})",
            deviceProfile = profile,
            magiskStatus = magiskStatus
        )
    }

    fun requestShizukuPermission(): ShizukuAuthOutcome {
        return try {
            if (!Shizuku.pingBinder()) return ShizukuAuthOutcome.NOT_RUNNING
            if (Shizuku.isPreV11()) return ShizukuAuthOutcome.DENIED_OPEN_SHIZUKU
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                return ShizukuAuthOutcome.GRANTED
            }
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                return ShizukuAuthOutcome.DENIED_OPEN_SHIZUKU
            }
            Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
            ShizukuAuthOutcome.PROMPTED
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to request Shizuku permission", t)
            ShizukuAuthOutcome.NOT_RUNNING
        }
    }

    private fun isPackageInstalled(packageName: String, pm: PackageManager): Boolean {
        return try {
            pm.getPackageInfo(packageName, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun pingShizukuBinder(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    private fun checkShizukuPermission(): Boolean = try {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    private fun safeGetShizukuUid(): Int = try { Shizuku.getUid() } catch (_: Throwable) { -1 }

    private fun safeGetShizukuVersion(): Int = try { Shizuku.getVersion() } catch (_: Throwable) { -1 }

    fun calculateSha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Routes execution cleanly by privilege hierarchy:
     * 1. Magisk / libsu Root (UID 0) when already granted
     * 2. Official Shizuku UserService AIDL binder (UID 2000 or 0)
     * 3. Local sandbox fallback with concurrent stream draining
     */
    suspend fun executeCommand(
        command: String,
        idempotencyKey: String,
        timeoutMs: Long = DEFAULT_COMMAND_TIMEOUT_MS
    ): ExecutionResult = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        val sha256 = calculateSha256(command)

        // 1. Prefer Magisk / libsu Root if already granted
        val magiskGranted = try {
            com.topjohnwu.superuser.Shell.isAppGrantedRoot() == true
        } catch (_: Throwable) {
            false
        }
        if (magiskGranted) {
            return@withContext magiskBridge.executeCommand(command, idempotencyKey)
        }

        // 2. Official Shizuku UserService IPC (no deprecated Shizuku.newProcess reflection)
        if (pingShizukuBinder() && checkShizukuPermission()) {
            val svc = userServiceClient.ensureConnected()
            if (svc != null) {
                try {
                    val uid = runCatching { svc.uid }.getOrDefault(safeGetShizukuUid())
                    val resultArray = svc.exec(command, timeoutMs)
                    val duration = System.currentTimeMillis() - startTime
                    val exitCode = resultArray.getOrNull(0)?.toIntOrNull() ?: -1
                    val stdout = resultArray.getOrNull(1).orEmpty().ifEmpty { "[No stdout output]" }
                    val stderr = resultArray.getOrNull(2).orEmpty()
                    return@withContext ExecutionResult(
                        exitCode = exitCode,
                        stdout = stdout,
                        stderr = stderr,
                        executionDurationMs = duration,
                        idempotencyKey = idempotencyKey,
                        sha256 = sha256,
                        executionMode = if (uid == 0) {
                            ExecutionResult.MODE_SHIZUKU_ROOT
                        } else {
                            ExecutionResult.MODE_SHIZUKU_PRIVILEGED
                        }
                    )
                } catch (t: Throwable) {
                    Log.w(TAG, "UserService exec failed, falling back to local sandbox", t)
                }
            }
        }

        // 3. Safe local sandbox fallback
        var process: Process? = null
        return@withContext try {
            process = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val proc = process
            val outputTriple = withTimeoutOrNull(timeoutMs) {
                coroutineScope {
                    val stdoutDeferred = async(Dispatchers.IO) {
                        proc.inputStream.bufferedReader().use { it.readText() }
                    }
                    val stderrDeferred = async(Dispatchers.IO) {
                        proc.errorStream.bufferedReader().use { it.readText() }
                    }
                    val exitCode = proc.waitFor()
                    Triple(exitCode, stdoutDeferred.await(), stderrDeferred.await())
                }
            }

            val duration = System.currentTimeMillis() - startTime
            if (outputTriple == null) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    runCatching { proc.destroyForcibly() }
                } else {
                    runCatching { proc.destroy() }
                }
                ExecutionResult(
                    exitCode = 124,
                    stdout = "",
                    stderr = "Command timed out after ${timeoutMs}ms.",
                    executionDurationMs = duration,
                    idempotencyKey = idempotencyKey,
                    sha256 = sha256,
                    executionMode = ExecutionResult.MODE_LOCAL_SANDBOX
                )
            } else {
                val (exitCode, stdout, stderr) = outputTriple
                ExecutionResult(
                    exitCode = exitCode,
                    stdout = stdout.ifEmpty { "[No stdout output]" },
                    stderr = stderr,
                    executionDurationMs = duration,
                    idempotencyKey = idempotencyKey,
                    sha256 = sha256,
                    executionMode = ExecutionResult.MODE_LOCAL_SANDBOX
                )
            }
        } catch (e: Exception) {
            runCatching { process?.destroy() }
            val duration = System.currentTimeMillis() - startTime
            ExecutionResult(
                exitCode = -1,
                stdout = "",
                stderr = "Execution error: ${e.localizedMessage}",
                executionDurationMs = duration,
                idempotencyKey = idempotencyKey,
                sha256 = sha256,
                executionMode = ExecutionResult.MODE_LOCAL_SANDBOX
            )
        }
    }

    fun copyToClipboard(label: String, text: String): Boolean {
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText(label, text)
            clipboard.setPrimaryClip(clip)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Clipboard copy error", e)
            false
        }
    }

    fun launchTermux(initialScript: String? = null): Boolean {
        return try {
            if (!initialScript.isNullOrBlank()) {
                copyToClipboard("termux_command", initialScript)
            }
            val intent = context.packageManager.getLaunchIntentForPackage("com.termux")
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Launch Termux error", e)
            false
        }
    }

    fun launchShizuku(): Boolean {
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Launch Shizuku error", e)
            false
        }
    }

    /**
     * Generates accurate Wireless Debugging commands for Android 14–16:
     * 1. `adb pair` using the pairing dialog port/code
     * 2. `adb connect` using the main Wireless Debugging port (distinct from pairing port!)
     * 3. Launches `libshizuku.so` (Shizuku v13.6+) with fallback to legacy `start.sh`.
     */
    fun generateAdbPairingCommands(
        port: String,
        pairingCode: String,
        connectPort: String = ""
    ): String {
        val safePort = port.trim().ifEmpty { "PAIR_PORT" }
        val safeCode = pairingCode.trim().ifEmpty { "CODE" }
        val safeConnectPort = connectPort.trim().ifEmpty { "CONNECT_PORT" }
        val detectedAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        val libDirAbi = when {
            detectedAbi.contains("arm64") -> "arm64"
            detectedAbi.contains("armeabi") -> "arm"
            detectedAbi.contains("x86_64") -> "x86_64"
            else -> "x86"
        }
        return """# 1. Pair Wireless Debugging (use port & code from pairing dialog)
adb pair localhost:$safePort $safeCode

# 2. Connect using the MAIN Wireless Debugging port (different from pair port)
adb connect localhost:$safeConnectPort

# 3. Start Shizuku via libshizuku.so (v13.6+ / Android 15-16), fallback to start.sh
APK_DIR=$(adb shell pm path $SHIZUKU_PACKAGE | sed 's/package://; s/base.apk//' | tr -d '\r')
if adb shell "[ -x '${'$'}{APK_DIR}lib/$libDirAbi/libshizuku.so' ]"; then
    adb shell "${'$'}{APK_DIR}lib/$libDirAbi/libshizuku.so" --apk="${'$'}{APK_DIR}base.apk"
else
    adb shell sh /sdcard/Android/data/$SHIZUKU_PACKAGE/start.sh
fi"""
    }

    companion object {
        private const val TAG = "ShizukuBridge"
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val SHIZUKU_PERMISSION_REQUEST_CODE = 1001
        private const val DEFAULT_COMMAND_TIMEOUT_MS = 15_000L
    }
}
