package com.example.mcp

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log

/**
 * Broadcasts `_shizuku-edge-mcp._tcp` via Android NsdManager (mDNS) so desktop
 * MCP hubs on the same LAN can auto-discover this device without typing IPs.
 *
 * Only active while the MCP server is running with LAN binding enabled.
 */
class McpMdnsAdvertiser(context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var activeListener: NsdManager.RegistrationListener? = null
    @Volatile
    var isAdvertising: Boolean = false
        private set

    fun startAdvertising(serviceName: String, port: Int) {
        stopAdvertising()
        val manager = nsdManager ?: return
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName.take(40)
            this.serviceType = SERVICE_TYPE
            this.port = port
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                isAdvertising = true
                Log.i(TAG, "Advertised ${serviceInfo.serviceName} on port $port")
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                isAdvertising = false
                Log.w(TAG, "mDNS registration failed: $errorCode")
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                isAdvertising = false
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                isAdvertising = false
            }
        }

        activeListener = listener
        runCatching {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            activeListener = null
            isAdvertising = false
            Log.w(TAG, "Unable to start mDNS advertisement", it)
        }
    }

    fun stopAdvertising() {
        val listener = activeListener ?: return
        activeListener = null
        isAdvertising = false
        runCatching { nsdManager?.unregisterService(listener) }
    }

    companion object {
        const val SERVICE_TYPE = "_shizuku-edge-mcp._tcp."
        private const val TAG = "McpMdnsAdvertiser"
    }
}
