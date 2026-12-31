package com.example.shizuku

import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

/**
 * Manages binding and lifecycle of [EdgeShellUserService] via Shizuku's
 * official `bindUserService` API (v13.1.5+ safe across Android 14–16).
 */
class ShizukuUserServiceClient(private val packageName: String) {

    @Volatile
    private var service: IEdgeShellService? = null

    @Volatile
    private var isBound: Boolean = false

    @Volatile
    private var pendingBind: CompletableDeferred<IEdgeShellService?>? = null

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(packageName, EdgeShellUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("edge_shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val stub = if (binder != null && binder.pingBinder()) {
                IEdgeShellService.Stub.asInterface(binder)
            } else {
                null
            }
            service = stub
            isBound = stub != null
            pendingBind?.complete(stub)
            pendingBind = null
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            isBound = false
            pendingBind?.complete(null)
            pendingBind = null
        }
    }

    fun isServiceAlive(): Boolean {
        val current = service ?: return false
        return try {
            current.asBinder().pingBinder()
        } catch (_: Throwable) {
            service = null
            isBound = false
            false
        }
    }

    suspend fun ensureConnected(timeoutMs: Long = 4_000L): IEdgeShellService? {
        if (isServiceAlive()) return service
        return try {
            if (!Shizuku.pingBinder()) return null
            val deferred = pendingBind ?: CompletableDeferred<IEdgeShellService?>().also {
                pendingBind = it
                Shizuku.bindUserService(userServiceArgs, connection)
            }
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        } catch (t: Throwable) {
            Log.w(TAG, "bindUserService failed", t)
            pendingBind = null
            null
        }
    }

    fun unbind() {
        try {
            if (isBound || service != null) {
                runCatching { service?.destroy() }
                Shizuku.unbindUserService(userServiceArgs, connection, true)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "unbindUserService error", t)
        } finally {
            service = null
            isBound = false
            pendingBind = null
        }
    }

    companion object {
        private const val TAG = "ShizukuUserSvcClient"
    }
}
