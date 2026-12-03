package com.ali.barq.core

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import com.ali.barq.App
import io.nekohasekai.libbox.InterfaceUpdateListener
import java.net.NetworkInterface

/** Tracks the underlying (non-VPN) default network and reports it to sing-box. */
object NetworkMonitor {
    @Volatile
    var defaultNetwork: Network? = null
        private set

    @Volatile
    private var listener: InterfaceUpdateListener? = null
    private var registered = false
    var onNetworkChanged: ((Network?) -> Unit)? = null

    private val thread by lazy { HandlerThread("barq-net").also { it.start() } }
    private val handler by lazy { Handler(thread.looper) }

    private val request: NetworkRequest = NetworkRequest.Builder()
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
        .build()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = update(network)
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (network == defaultNetwork) update(network)
        }
        override fun onLost(network: Network) {
            if (network == defaultNetwork) update(null)
        }
    }

    @Synchronized
    fun start() {
        if (registered) return
        val cm = App.connectivity
        defaultNetwork = cm.activeNetwork?.takeIf { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) != true
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                cm.registerBestMatchingNetworkCallback(request, callback, handler)
            } else {
                cm.requestNetwork(request, callback, handler)
            }
            registered = true
        } catch (e: Exception) {
            registered = false
        }
    }

    @Synchronized
    fun stop() {
        if (!registered) return
        try { App.connectivity.unregisterNetworkCallback(callback) } catch (_: Exception) {}
        registered = false
    }

    fun setListener(l: InterfaceUpdateListener?) {
        listener = l
        notifyListener(defaultNetwork)
    }

    private fun update(network: Network?) {
        defaultNetwork = network
        notifyListener(network)
        onNetworkChanged?.invoke(network)
    }

    private fun notifyListener(network: Network?) {
        val l = listener ?: return
        if (network == null) {
            l.updateDefaultInterface("", -1, false, false)
            return
        }
        for (i in 0 until 10) {
            val lp = App.connectivity.getLinkProperties(network)
            val name = lp?.interfaceName
            if (name == null) { Thread.sleep(100); continue }
            val index = try { NetworkInterface.getByName(name)?.index ?: -1 } catch (e: Exception) { -1 }
            if (index < 0) { Thread.sleep(100); continue }
            val caps = App.connectivity.getNetworkCapabilities(network)
            val expensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
            l.updateDefaultInterface(name, index, expensive, false)
            return
        }
    }
}
