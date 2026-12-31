package com.example.shizuku

import android.content.Context
import com.example.mcp.McpForegroundService
import com.example.root.MagiskBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WatchdogStatus(
    val enabled: Boolean = false,
    val lastEventMessage: String = "Watchdog paused",
    val healAttempts: Int = 0,
    val lastCheckMs: Long = 0L
)

/**
 * Monitors Shizuku binder transitions and performs safe self-healing:
 * - If Magisk/KernelSU/APatch root is granted, attempts automatic `libshizuku.so` restart.
 * - If unrooted, posts a helpful local notification to re-enable Wireless Debugging / Shizuku.
 */
class ShizukuWatchdog(
    private val context: Context,
    private val magiskBridge: MagiskBridge
) {
    private var lastKnownRunning: Boolean? = null

    private val _status = MutableStateFlow(WatchdogStatus())
    val status: StateFlow<WatchdogStatus> = _status.asStateFlow()

    fun setEnabled(enabled: Boolean) {
        _status.value = _status.value.copy(
            enabled = enabled,
            lastEventMessage = if (enabled) "Monitoring Shizuku binder health" else "Watchdog paused"
        )
    }

    suspend fun evaluate(
        isShizukuInstalled: Boolean,
        isShizukuRunning: Boolean,
        isRootGranted: Boolean,
        bootstrapScript: String
    ): String? {
        val prev = lastKnownRunning
        lastKnownRunning = isShizukuRunning
        val now = System.currentTimeMillis()

        if (!_status.value.enabled) return null
        if (!isShizukuInstalled) return null

        val dropped = prev == true && !isShizukuRunning
        if (!dropped && isShizukuRunning) {
            _status.value = _status.value.copy(
                lastEventMessage = "Shizuku binder healthy",
                lastCheckMs = now
            )
            return null
        }

        if (!dropped) return null

        return if (isRootGranted && bootstrapScript.isNotBlank()) {
            val res = magiskBridge.executeCommand(
                command = bootstrapScript,
                idempotencyKey = "watchdog_heal_$now"
            )
            val msg = if (res.exitCode == 0) {
                "Watchdog restarted Shizuku via root"
            } else {
                "Watchdog heal exited ${res.exitCode}"
            }
            _status.value = _status.value.copy(
                lastEventMessage = msg,
                healAttempts = _status.value.healAttempts + 1,
                lastCheckMs = now
            )
            McpForegroundService.postWatchdogNotification(context, msg)
            msg
        } else {
            val msg = "Shizuku disconnected. Open Android-Root--Runixlabs to reconnect Wireless Debugging."
            _status.value = _status.value.copy(
                lastEventMessage = msg,
                healAttempts = _status.value.healAttempts + 1,
                lastCheckMs = now
            )
            McpForegroundService.postWatchdogNotification(context, msg)
            msg
        }
    }
}
