package com.example.shizuku

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WirelessAdbDiscoveryState(
    val isScanning: Boolean = false,
    val pairingPort: String = "",
    val connectPort: String = "",
    val statusMessage: String = "Tap Auto-Discover to scan local mDNS for Wireless Debugging."
)

/**
 * Discovers Android 11+ Wireless Debugging `_adb-tls-pairing._tcp` and
 * `_adb-tls-connect._tcp` endpoints on localhost/LAN via standard [NsdManager].
 */
class AdbMdnsDiscovery(context: Context) {

    private val nsdManager: NsdManager? = context.getSystemService(NsdManager::class.java)
    private val _state = MutableStateFlow(WirelessAdbDiscoveryState())
    val state: StateFlow<WirelessAdbDiscoveryState> = _state.asStateFlow()

    private var pairingListener: NsdManager.DiscoveryListener? = null
    private var connectListener: NsdManager.DiscoveryListener? = null

    fun startDiscovery() {
        val manager = nsdManager ?: run {
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "NsdManager unavailable on this device."
            )
            return
        }
        stopDiscovery()

        _state.value = WirelessAdbDiscoveryState(
            isScanning = true,
            statusMessage = "Scanning mDNS for Wireless Debugging ports…"
        )

        pairingListener = createDiscoveryListener(TYPE_PAIRING, isPairing = true)
        connectListener = createDiscoveryListener(TYPE_CONNECT, isPairing = false)

        try {
            manager.discoverServices(TYPE_PAIRING, NsdManager.PROTOCOL_DNS_SD, pairingListener)
        } catch (t: Throwable) {
            Log.w(TAG, "Pairing mDNS start failed", t)
        }
        try {
            manager.discoverServices(TYPE_CONNECT, NsdManager.PROTOCOL_DNS_SD, connectListener)
        } catch (t: Throwable) {
            Log.w(TAG, "Connect mDNS start failed", t)
        }
    }

    fun stopDiscovery() {
        val manager = nsdManager ?: return
        pairingListener?.let {
            runCatching { manager.stopServiceDiscovery(it) }
        }
        connectListener?.let {
            runCatching { manager.stopServiceDiscovery(it) }
        }
        pairingListener = null
        connectListener = null
        if (_state.value.isScanning) {
            _state.value = _state.value.copy(isScanning = false)
        }
    }

    private fun createDiscoveryListener(
        serviceType: String,
        isPairing: Boolean
    ): NsdManager.DiscoveryListener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(regType: String?) = Unit
        override fun onDiscoveryStopped(serviceType: String?) = Unit
        override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "mDNS discovery failed (code $errorCode). Ensure Wi-Fi & Wireless Debugging are on."
            )
        }
        override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
        override fun onServiceLost(serviceInfo: NsdServiceInfo?) = Unit

        override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
            if (serviceInfo == null) return
            resolveEndpoint(serviceInfo, isPairing)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveEndpoint(info: NsdServiceInfo, isPairing: Boolean) {
        val manager = nsdManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                manager.registerServiceInfoCallback(
                    info,
                    { it.run() },
                    object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit
                        override fun onServiceUpdated(updated: NsdServiceInfo) {
                            onPortDiscovered(updated.port, isPairing)
                            runCatching { manager.unregisterServiceInfoCallback(this) }
                        }
                        override fun onServiceLost() = Unit
                        override fun onServiceInfoCallbackUnregistered() = Unit
                    }
                )
            } else {
                manager.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) = Unit
                    override fun onServiceResolved(resolved: NsdServiceInfo?) {
                        if (resolved != null) onPortDiscovered(resolved.port, isPairing)
                    }
                })
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Resolve failed for $info", t)
        }
    }

    private fun onPortDiscovered(port: Int, isPairing: Boolean) {
        if (port <= 0) return
        val cur = _state.value
        val nextPair = if (isPairing) port.toString() else cur.pairingPort
        val nextConnect = if (!isPairing) port.toString() else cur.connectPort
        val summary = buildString {
            append("Found ")
            if (nextPair.isNotBlank()) append("pair:$nextPair ")
            if (nextConnect.isNotBlank()) append("connect:$nextConnect")
        }.trim()
        _state.value = cur.copy(
            pairingPort = nextPair,
            connectPort = nextConnect,
            statusMessage = summary
        )
    }

    companion object {
        private const val TAG = "AdbMdnsDiscovery"
        const val TYPE_PAIRING = "_adb-tls-pairing._tcp."
        const val TYPE_CONNECT = "_adb-tls-connect._tcp."
    }
}
