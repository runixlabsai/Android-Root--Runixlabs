package com.example.mcp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Shared process-local holder letting [McpForegroundService] notification actions
 * (Approve / Deny / Stop) reach the live [McpEdgeController].
 */
object McpServiceHolder {
    @Volatile
    var controller: McpEdgeController? = null

    @Volatile
    var onSetMode: ((String) -> Boolean)? = null

    @Volatile
    var onRunTaskByKey: ((String) -> Boolean)? = null
}

/**
 * Foreground service keeping the embedded MCP Hub HTTP/SSE bridge alive reliably
 * across Doze and app switching, with actionable Approve/Deny notifications.
 */
class McpForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannels(this)
        when (intent?.action) {
            ACTION_STOP_SERVER -> {
                McpServiceHolder.controller?.stopServer()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_APPROVE_REQUEST -> {
                val reqId = intent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()
                if (reqId.isNotBlank()) {
                    dismissApprovalNotification(this, reqId)
                    scope.launch { McpServiceHolder.controller?.approveRequest(reqId) }
                }
                return START_STICKY
            }
            ACTION_DENY_REQUEST -> {
                val reqId = intent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()
                if (reqId.isNotBlank()) {
                    dismissApprovalNotification(this, reqId)
                    McpServiceHolder.controller?.denyRequest(reqId)
                }
                return START_STICKY
            }
            else -> {
                val endpoint = intent?.getStringExtra(EXTRA_ENDPOINT) ?: "127.0.0.1:8765/mcp"
                val notification = buildServerNotification(this, endpoint)
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        startForeground(
                            SERVER_NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                        )
                    } else {
                        startForeground(SERVER_NOTIFICATION_ID, notification)
                    }
                }
                return START_STICKY
            }
        }
    }

    companion object {
        const val CHANNEL_SERVER = "mcp_server_status"
        const val CHANNEL_APPROVALS = "mcp_approvals"
        const val CHANNEL_WATCHDOG = "shizuku_watchdog"

        private const val SERVER_NOTIFICATION_ID = 4101
        private const val ACTION_START = "com.aistudio.shizukuedge.action.START_MCP_FGS"
        private const val ACTION_STOP_SERVER = "com.aistudio.shizukuedge.action.STOP_MCP_FGS"
        private const val ACTION_APPROVE_REQUEST = "com.aistudio.shizukuedge.action.MCP_APPROVE"
        private const val ACTION_DENY_REQUEST = "com.aistudio.shizukuedge.action.MCP_DENY"
        private const val EXTRA_ENDPOINT = "endpoint"
        private const val EXTRA_REQUEST_ID = "request_id"

        fun start(context: Context, endpoint: String) {
            runCatching {
                ensureChannels(context)
                val intent = Intent(context, McpForegroundService::class.java).apply {
                    action = ACTION_START
                    putExtra(EXTRA_ENDPOINT, endpoint)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, McpForegroundService::class.java))
            }
        }

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_SERVER,
                    "MCP Hub Server",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows when the local MCP Hub server is listening."
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_APPROVALS,
                    "MCP Tool Approvals",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Actionable Approve/Deny prompts for MCP hub requests."
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_WATCHDOG,
                    "Shizuku Watchdog",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Alerts when Shizuku disconnects and offers quick recovery."
                }
            )
        }

        fun postApprovalNotification(context: Context, req: McpApprovalRequest) {
            runCatching {
                ensureChannels(context)
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                val notifId = approvalNotificationId(req.id)

                val openAppIntent = PendingIntent.getActivity(
                    context,
                    notifId,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val approveIntent = PendingIntent.getService(
                    context,
                    notifId + 1,
                    Intent(context, McpForegroundService::class.java).apply {
                        action = ACTION_APPROVE_REQUEST
                        putExtra(EXTRA_REQUEST_ID, req.id)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val denyIntent = PendingIntent.getService(
                    context,
                    notifId + 2,
                    Intent(context, McpForegroundService::class.java).apply {
                        action = ACTION_DENY_REQUEST
                        putExtra(EXTRA_REQUEST_ID, req.id)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val notification = NotificationCompat.Builder(context, CHANNEL_APPROVALS)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Approve MCP action: ${req.toolTitle}")
                    .setContentText(req.argumentsJson.replace('\n', ' ').take(120))
                    .setStyle(
                        NotificationCompat.BigTextStyle()
                            .bigText("${req.toolName}\n${req.argumentsJson.take(400)}")
                    )
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .setContentIntent(openAppIntent)
                    .addAction(0, "Approve", approveIntent)
                    .addAction(0, "Deny", denyIntent)
                    .build()

                nm.notify(notifId, notification)
            }
        }

        fun dismissApprovalNotification(context: Context, requestId: String) {
            runCatching {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                nm.cancel(approvalNotificationId(requestId))
            }
        }

        fun postWatchdogNotification(context: Context, message: String) {
            runCatching {
                ensureChannels(context)
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                val openAppIntent = PendingIntent.getActivity(
                    context,
                    4200,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notification = NotificationCompat.Builder(context, CHANNEL_WATCHDOG)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Shizuku Watchdog")
                    .setContentText(message)
                    .setAutoCancel(true)
                    .setContentIntent(openAppIntent)
                    .build()
                nm.notify(4200, notification)
            }
        }

        private fun buildServerNotification(context: Context, endpoint: String): Notification {
            val openAppIntent = PendingIntent.getActivity(
                context,
                SERVER_NOTIFICATION_ID,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val stopIntent = PendingIntent.getService(
                context,
                SERVER_NOTIFICATION_ID + 1,
                Intent(context, McpForegroundService::class.java).apply {
                    action = ACTION_STOP_SERVER
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return NotificationCompat.Builder(context, CHANNEL_SERVER)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Android-Root--Runixlabs MCP Server Active")
                .setContentText("Listening on $endpoint")
                .setOngoing(true)
                .setContentIntent(openAppIntent)
                .addAction(0, "Stop", stopIntent)
                .build()
        }

        private fun approvalNotificationId(requestId: String): Int =
            5000 + (requestId.hashCode() and 0x0FFF)
    }
}
