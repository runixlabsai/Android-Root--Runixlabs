package com.example.termux

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.shizuku.ShizukuBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class DaemonHealthSnapshot(
    val serviceName: String,
    val isRunning: Boolean,
    val statusLabel: String,
    val details: String,
    val checkedAtMs: Long = System.currentTimeMillis()
)

enum class TermuxDispatchResult {
    SENT_RUN_COMMAND,
    OPENED_WITH_CLIPBOARD,
    NOT_INSTALLED
}

/**
 * Provides direct Termux `RUN_COMMAND` execution (with graceful clipboard fallback)
 * and real live health probes for supervised runit services and `llama-server`.
 */
class TermuxBridge(
    private val context: Context,
    private val shizukuBridge: ShizukuBridge
) {
    fun hasRunCommandPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            PERMISSION_RUN_COMMAND
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Dispatches a shell command directly to Termux's RunCommandService when permitted;
     * otherwise copies to clipboard and launches Termux cleanly.
     */
    fun dispatchScript(
        scriptContent: String,
        background: Boolean = false
    ): TermuxDispatchResult {
        if (!isTermuxInstalled()) return TermuxDispatchResult.NOT_INSTALLED

        if (hasRunCommandPermission()) {
            try {
                val intent = Intent(ACTION_RUN_COMMAND).apply {
                    setClassName(TERMUX_PACKAGE, TERMUX_RUN_COMMAND_SERVICE)
                    putExtra(EXTRA_COMMAND_PATH, TERMUX_BASH_PATH)
                    putExtra(EXTRA_ARGUMENTS, arrayOf("-lc", scriptContent))
                    putExtra(EXTRA_WORKDIR, TERMUX_HOME_PATH)
                    putExtra(EXTRA_BACKGROUND, background)
                }
                context.startService(intent)
                return TermuxDispatchResult.SENT_RUN_COMMAND
            } catch (t: Throwable) {
                Log.w(TAG, "Direct RUN_COMMAND dispatch failed, falling back to clipboard", t)
            }
        }

        val launched = shizukuBridge.launchTermux(scriptContent)
        return if (launched) TermuxDispatchResult.OPENED_WITH_CLIPBOARD else TermuxDispatchResult.NOT_INSTALLED
    }

    suspend fun probeDaemonsHealth(): Map<String, DaemonHealthSnapshot> = withContext(Dispatchers.IO) {
        val results = mutableMapOf<String, DaemonHealthSnapshot>()

        // 1. Real HTTP health check for llama-server on localhost:8080
        results["llama-edge-server"] = probeLlamaHttpHealth()

        // 2. Privileged check for runit / Unix Domain Socket bridge (only meaningful when privileged)
        results["shizuku-bridge"] = probeRunitBridgeHealth()

        results
    }

    private fun probeLlamaHttpHealth(): DaemonHealthSnapshot {
        return try {
            val conn = (URL("http://127.0.0.1:8080/health").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 1_200
                readTimeout = 1_200
            }
            val code = conn.responseCode
            val body = runCatching {
                (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText().take(120) }.orEmpty()
            }.getOrDefault("")
            conn.disconnect()
            if (code in 200..299) {
                DaemonHealthSnapshot(
                    serviceName = "llama-edge-server",
                    isRunning = true,
                    statusLabel = "UP",
                    details = "HTTP $code • ${body.ifBlank { "Healthy" }}"
                )
            } else {
                DaemonHealthSnapshot(
                    serviceName = "llama-edge-server",
                    isRunning = false,
                    statusLabel = "DEGRADED",
                    details = "HTTP $code"
                )
            }
        } catch (_: Throwable) {
            DaemonHealthSnapshot(
                serviceName = "llama-edge-server",
                isRunning = false,
                statusLabel = "OFFLINE",
                details = "127.0.0.1:8080 unreachable"
            )
        }
    }

    private suspend fun probeRunitBridgeHealth(): DaemonHealthSnapshot {
        val checkCmd = buildString {
            append("SOCK=\"/data/data/com.termux/files/usr/var/run/shizuku_bridge.sock\"; ")
            append("if [ -S \"\$SOCK\" ]; then echo 'SOCK_OK'; else echo 'SOCK_MISSING'; fi; ")
            append("if command -v sv >/dev/null 2>&1; then sv status /data/data/com.termux/files/usr/var/service/shizuku-bridge 2>&1 | head -n1; fi")
        }
        val res = shizukuBridge.executeCommand(checkCmd, "health_shizuku_bridge", timeoutMs = 4_000L)
        val out = res.stdout.trim()
        val hasSocket = out.contains("SOCK_OK")
        val isRunUp = out.contains("run:", ignoreCase = true)

        return when {
            res.executionMode == com.example.shizuku.ExecutionResult.MODE_LOCAL_SANDBOX -> {
                DaemonHealthSnapshot(
                    serviceName = "shizuku-bridge",
                    isRunning = false,
                    statusLabel = "SUPERVISED",
                    details = "Authorize Magisk or Shizuku to probe Termux runit socket"
                )
            }
            hasSocket || isRunUp -> {
                DaemonHealthSnapshot(
                    serviceName = "shizuku-bridge",
                    isRunning = true,
                    statusLabel = "UP",
                    details = out.replace("SOCK_OK", "UDS Socket Live").take(140)
                )
            }
            else -> {
                DaemonHealthSnapshot(
                    serviceName = "shizuku-bridge",
                    isRunning = false,
                    statusLabel = "DOWN",
                    details = out.replace("SOCK_MISSING", "UDS socket not found").take(140)
                )
            }
        }
    }

    private fun isTermuxInstalled(): Boolean = try {
        context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
        true
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val TAG = "TermuxBridge"
        const val TERMUX_PACKAGE = "com.termux"
        const val PERMISSION_RUN_COMMAND = "com.termux.permission.RUN_COMMAND"
        private const val TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
        private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
        private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        private const val TERMUX_BASH_PATH = "/data/data/com.termux/files/usr/bin/bash"
        private const val TERMUX_HOME_PATH = "/data/data/com.termux/files/home"
    }
}
