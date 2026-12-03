package com.ali.barq.core

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.IpPrefix
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.OsConstants
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.ali.barq.App
import com.ali.barq.R
import com.ali.barq.data.Countries
import com.ali.barq.data.ServerStore
import com.ali.barq.ui.MainActivity
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.RoutePrefix
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.security.KeyStore
import java.util.Base64
import io.nekohasekai.libbox.Notification as BoxNotification
import io.nekohasekai.libbox.NetworkInterface as BoxNetworkInterface

class BoxVpnService : VpnService(), PlatformInterface, CommandServerHandler {

    companion object {
        const val ACTION_START = "com.ali.barq.START"
        const val ACTION_STOP = "com.ali.barq.STOP"
        const val ACTION_RELOAD = "com.ali.barq.RELOAD"
        private const val TAG = "BarqVpn"
        private const val NOTIFY_ID = 1

        @Volatile
        var instance: BoxVpnService? = null
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var commandServer: CommandServer? = null
    private var tunFd: ParcelFileDescriptor? = null
    private val status = StatusClient()
    private var watchJob: Job? = null
    private var notifyJob: Job? = null
    private var batch = 0

    // ------------------------------------------------------------------ lifecycle

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> scope.launch { stopVpn() }
            ACTION_RELOAD -> scope.launch { reload() }
            else -> {
                showForeground("جاري الاتصال…")
                scope.launch { startVpn() }
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        scope.launch { stopVpn() }
    }

    override fun onDestroy() {
        instance = null
        ServerStore.protector = null
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun startVpn() = lock.withLock {
        if (commandServer != null && Vpn.phase.value == Vpn.Phase.CONNECTED) return@withLock
        Vpn.phase.value = Vpn.Phase.CONNECTING
        Vpn.error.value = ""
        Vpn.exit.value = null
        Vpn.items.value = emptyList()
        Vpn.traffic.value = Vpn.Traffic()
        try {
            if (prepare(this) != null) throw IllegalStateException("لم تُمنح صلاحية الـVPN")
            instance = this
            ServerStore.protector = { s -> protect(s) }
            NetworkMonitor.start()
            NetworkMonitor.onNetworkChanged = { if (verified) scope.launch { delay(2000); checkExit() } }
            batch = 0
            val plan = Connector.prepare(batch)
            val server = CommandServer(this, this)
            server.start()
            commandServer = server
            apply(plan)
            Vpn.phase.value = Vpn.Phase.CONNECTED
            Vpn.startedAt.value = System.currentTimeMillis()
            Log.i("BARQ_E2E", "STARTED sel=${Prefs.s.selection} servers=${plan.tags.size}")
            status.connect()
            startWatch()
            startNotifyLoop()
        } catch (e: Throwable) {
            Log.e(TAG, "start failed", e)
            Log.i("BARQ_E2E", "FAIL ${e.message}")
            fail(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun apply(plan: Connector.Plan) {
        Vpn.tagMap = plan.tags
        Vpn.label.value = plan.label
        Vpn.message.value = "تجربة ${plan.tags.size} سيرفر واختيار الأسرع…"
        currentHasMore = plan.hasMore
        commandServer!!.startOrReloadService(plan.config, overrideOptions())
    }

    @Volatile
    private var currentHasMore = false

    private suspend fun reload() = lock.withLock {
        if (commandServer == null) return@withLock
        try {
            Vpn.phase.value = Vpn.Phase.CONNECTING
            Vpn.error.value = ""
            Vpn.exit.value = null
            Vpn.items.value = emptyList()
            batch = 0
            apply(Connector.prepare(batch))
            Vpn.phase.value = Vpn.Phase.CONNECTED
            Vpn.startedAt.value = System.currentTimeMillis()
            status.connect()
            startWatch()
        } catch (e: Throwable) {
            Log.e(TAG, "reload failed", e)
            Vpn.error.value = e.message ?: "تعذّر تبديل السيرفر"
            Vpn.phase.value = Vpn.Phase.CONNECTED
        }
    }

    /**
     * Self-healing loop: waits for the core's url test, verifies real traffic through the tunnel,
     * and if nothing in the batch works moves to the next batch (keeping any working server found so far).
     */
    private fun startWatch() {
        watchJob?.cancel()
        verified = false
        watchJob = scope.launch {
            delay(1500)
            status.urlTest()
            var waited = 0
            var recorded = false
            while (isActive) {
                delay(1000)
                waited++
                // re-test every 6s: a fresh WARP key or a waking server often answers on the second try
                if (waited % 6 == 0) status.urlTest()
                val items = Vpn.items.value
                val working = items.filter { it.delay > 0 }
                val allTested = items.isNotEmpty() && items.all { it.tested }
                if (allTested && !recorded) {
                    recorded = true
                    ServerStore.recordResults(items.mapNotNull { i -> i.node?.let { it to i.delay } })
                }
                val good = working.any { it.delay in 1..2500 }
                val acceptSlow = working.isNotEmpty() && (allTested || waited >= 12) && !(currentHasMore && batch < Connector.MAX_BATCHES - 1)
                if (good || acceptSlow) {
                    Vpn.message.value = "التحقق من الاتصال…"
                    Log.i("BARQ_E2E", "OK after ${waited}s batch=$batch delays=" + working.joinToString(",") { it.delay.toString() })
                    if (checkExit()) {
                        verified = true
                        Vpn.message.value = ""
                        if (!recorded) {
                            recorded = true
                            ServerStore.recordResults(working.mapNotNull { i -> i.node?.let { it to i.delay } })
                        }
                        break
                    }
                    Log.i("BARQ_E2E", "VERIFY failed batch=$batch")
                    // url test passed but real traffic does not flow: drop these servers and try the next batch
                    ServerStore.recordResults(working.mapNotNull { i -> i.node?.let { it to 0 } })
                    if (!rotate(emptyList())) break
                    waited = 0; recorded = false
                    continue
                }
                if ((allTested && waited >= 6) || waited >= 25) {
                    val carry = working.sortedBy { it.delay }.take(3).mapNotNull { it.node }
                    if (!rotate(carry)) break
                    waited = 0; recorded = false
                }
            }
        }
    }

    @Volatile
    private var verified = false

    /** Loads the next batch of servers; returns false when there is nothing left to try. */
    private suspend fun rotate(carry: List<com.ali.barq.data.Node>): Boolean {
        if (!(currentHasMore && batch < Connector.MAX_BATCHES - 1)) {
            Vpn.message.value = ""
            Vpn.error.value = "لم يستجب أي سيرفر في هذا الموقع، فقطعتُ الاتصال حتى لا يتعطل الإنترنت. جرّب دولة أخرى أو WARP أو حدّث القائمة."
            Log.i("BARQ_E2E", "NOSERVER batch=$batch")
            scope.launch { stopVpn() }
            return false
        }
        batch++
        Log.i("BARQ_E2E", "ROTATE to batch $batch carry=${carry.size}")
        Vpn.message.value = "تجربة مجموعة سيرفرات أخرى (${batch + 1})…"
        val switched = lock.withLock {
            try { apply(Connector.prepare(batch, carry)); true } catch (e: Throwable) {
                Vpn.error.value = e.message ?: "تعذّر تبديل المجموعة"; false
            }
        }
        if (!switched) return false
        delay(1500)
        status.urlTest()
        return true
    }

    private val traceUrls = listOf("https://www.cloudflare.com/cdn-cgi/trace", "https://1.1.1.1/cdn-cgi/trace", "https://cloudflare.com/cdn-cgi/trace")

    /** Fetches the public IP/country through the tunnel. Returns false if no traffic gets through. */
    private suspend fun checkExit(): Boolean {
        if (commandServer == null) return false
        for (attempt in 0 until 3) {
            try {
                val text = Http.get(traceUrls[attempt % traceUrls.size], 8000)
                val map = text.lines().filter { it.contains('=') }.associate { it.substringBefore('=') to it.substringAfter('=') }
                val ip = map["ip"] ?: ""
                val cc = map["loc"] ?: ""
                if (ip.isNotEmpty()) {
                    Vpn.exit.value = Vpn.Exit(ip, if (cc == "XX" || cc == "T1") "" else cc)
                    val node = Vpn.currentItem()?.node
                    if (node != null && cc.length == 2 && cc != "XX" && cc != "T1") ServerStore.recordExitCountry(node, cc)
                    Log.i("BARQ_E2E", "EXIT ip=$ip cc=$cc sel=${Prefs.s.selection} via=${node?.protoLabel}/${node?.transport} name=${node?.name} working=${Vpn.items.value.count { it.delay > 0 }}/${Vpn.items.value.size}")
                    return true
                }
            } catch (e: Exception) {
                Log.w(TAG, "exit check failed: ${e.message}")
                delay(1500)
            }
        }
        return false
    }

    private suspend fun stopVpn() = lock.withLock {
        if (Vpn.phase.value == Vpn.Phase.IDLE && commandServer == null) {
            stopSelfCompletely(); return@withLock
        }
        Vpn.phase.value = Vpn.Phase.STOPPING
        watchJob?.cancel()
        notifyJob?.cancel()
        status.disconnect()
        commandServer?.let { s ->
            runCatching { s.closeService() }
            runCatching { s.close() }
        }
        commandServer = null
        runCatching { tunFd?.close() }
        tunFd = null
        NetworkMonitor.onNetworkChanged = null
        NetworkMonitor.stop()
        ServerStore.protector = null
        instance = null
        Vpn.items.value = emptyList()
        Vpn.exit.value = null
        Vpn.message.value = ""
        Vpn.startedAt.value = 0L
        Vpn.phase.value = Vpn.Phase.IDLE
        stopSelfCompletely()
    }

    private suspend fun fail(message: String) {
        Vpn.error.value = message
        Vpn.message.value = ""
        commandServer?.let { s -> runCatching { s.closeService() }; runCatching { s.close() } }
        commandServer = null
        runCatching { tunFd?.close() }
        tunFd = null
        NetworkMonitor.stop()
        ServerStore.protector = null
        instance = null
        Vpn.phase.value = Vpn.Phase.IDLE
        stopSelfCompletely()
    }

    private fun stopSelfCompletely() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun overrideOptions(): OverrideOptions {
        val o = OverrideOptions()
        val p = Prefs.s
        val list = p.perAppList.filter { it != packageName }
        when (p.perAppMode) {
            "include" -> if (list.isNotEmpty()) o.includePackage = StringArray((list + packageName).iterator())
            "exclude" -> if (list.isNotEmpty()) o.excludePackage = StringArray(list.iterator())
        }
        return o
    }

    // ------------------------------------------------------------------ notification

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, BoxVpnService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, App.CHANNEL_VPN)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle("برق VPN")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .addAction(0, "قطع الاتصال", stop)
            .build()
    }

    private fun showForeground(text: String) {
        startForeground(NOTIFY_ID, buildNotification(text))
    }

    private fun startNotifyLoop() {
        notifyJob?.cancel()
        notifyJob = scope.launch {
            val nm = getSystemService(NotificationManager::class.java)
            while (isActive) {
                val t = Vpn.traffic.value
                val exit = Vpn.exit.value
                val where = exit?.let { "${Countries.flag(it.cc)} ${it.ip}" } ?: Vpn.label.value
                val text = "$where  ↓${Format.speed(t.down)}  ↑${Format.speed(t.up)}"
                runCatching { nm.notify(NOTIFY_ID, buildNotification(text)) }
                delay(2000)
            }
        }
    }

    // ------------------------------------------------------------------ CommandServerHandler

    override fun serviceStop() {
        scope.launch { stopVpn() }
    }

    override fun serviceReload() {
        scope.launch { reload() }
    }

    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus()

    override fun setSystemProxyEnabled(isEnabled: Boolean) {}

    override fun writeDebugMessage(message: String?) {
        Log.d(TAG, message ?: "")
    }

    // ------------------------------------------------------------------ PlatformInterface

    override fun localDNSTransport(): LocalDNSTransport = LocalDns

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        protect(fd)
    }

    override fun openTun(options: TunOptions): Int {
        if (prepare(this) != null) error("android: missing vpn permission")
        val builder = Builder().setSession("Barq VPN").setMtu(options.mtu)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)

        val v4 = options.inet4Address
        while (v4.hasNext()) v4.next().let { builder.addAddress(it.address(), it.prefix()) }
        val v6 = options.inet6Address
        while (v6.hasNext()) v6.next().let { builder.addAddress(it.address(), it.prefix()) }

        if (options.autoRoute) {
            builder.addDnsServer(options.dnsServerAddress.value)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val r4 = options.inet4RouteAddress
                if (r4.hasNext()) {
                    while (r4.hasNext()) builder.addRoute(r4.next().toIpPrefix())
                } else if (options.inet4Address.hasNext()) {
                    builder.addRoute("0.0.0.0", 0)
                }
                val r6 = options.inet6RouteAddress
                if (r6.hasNext()) {
                    while (r6.hasNext()) builder.addRoute(r6.next().toIpPrefix())
                } else if (options.inet6Address.hasNext()) {
                    builder.addRoute("::", 0)
                }
                val e4 = options.inet4RouteExcludeAddress
                while (e4.hasNext()) builder.excludeRoute(e4.next().toIpPrefix())
                val e6 = options.inet6RouteExcludeAddress
                while (e6.hasNext()) builder.excludeRoute(e6.next().toIpPrefix())
            } else {
                val r4 = options.inet4RouteRange
                while (r4.hasNext()) r4.next().let { builder.addRoute(it.address(), it.prefix()) }
                val r6 = options.inet6RouteRange
                while (r6.hasNext()) r6.next().let { builder.addRoute(it.address(), it.prefix()) }
            }

            val include = options.includePackage
            while (include.hasNext()) {
                val pkg = include.next()
                try { builder.addAllowedApplication(pkg) } catch (e: PackageManager.NameNotFoundException) { Log.w(TAG, "skip $pkg") }
            }
            val exclude = options.excludePackage
            while (exclude.hasNext()) {
                val pkg = exclude.next()
                try { builder.addDisallowedApplication(pkg) } catch (e: PackageManager.NameNotFoundException) { Log.w(TAG, "skip $pkg") }
            }
        }

        val pfd = builder.establish() ?: error("android: the application is not prepared or is revoked")
        val old = tunFd
        tunFd = pfd
        if (old != null) runCatching { old.close() }
        return pfd.fd
    }

    override fun useProcFS(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    override fun findConnectionOwner(ipProtocol: Int, sourceAddress: String, sourcePort: Int, destinationAddress: String, destinationPort: Int): ConnectionOwner {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) error("unsupported")
        val uid = App.connectivity.getConnectionOwnerUid(
            ipProtocol,
            InetSocketAddress(sourceAddress, sourcePort),
            InetSocketAddress(destinationAddress, destinationPort),
        )
        if (uid == Process.INVALID_UID) error("android: connection owner not found")
        val packages = packageManager.getPackagesForUid(uid)
        val owner = ConnectionOwner()
        owner.userId = uid
        owner.userName = packages?.firstOrNull() ?: ""
        owner.setAndroidPackageNames(StringArray((packages?.toList() ?: emptyList()).iterator()))
        return owner
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        NetworkMonitor.setListener(listener)
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        NetworkMonitor.setListener(null)
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val cm = App.connectivity
        val all = NetworkInterface.getNetworkInterfaces()?.toList() ?: emptyList()
        val out = ArrayList<BoxNetworkInterface>()
        @Suppress("DEPRECATION")
        for (network in cm.allNetworks) {
            val lp = cm.getLinkProperties(network) ?: continue
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val ni = all.find { it.name == lp.interfaceName } ?: continue
            val bi = BoxNetworkInterface()
            bi.name = lp.interfaceName
            bi.dnsServer = StringArray(lp.dnsServers.mapNotNull { it.hostAddress }.iterator())
            bi.type = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                else -> Libbox.InterfaceTypeOther
            }
            bi.index = ni.index
            runCatching { bi.mtu = ni.mtu }
            bi.addresses = StringArray(ni.interfaceAddresses.map { a ->
                val addr = a.address
                if (addr is Inet6Address) "${Inet6Address.getByAddress(addr.address).hostAddress}/${a.networkPrefixLength}"
                else "${addr.hostAddress}/${a.networkPrefixLength}"
            }.iterator())
            var flags = 0
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) flags = OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            if (ni.isLoopback) flags = flags or OsConstants.IFF_LOOPBACK
            if (ni.isPointToPoint) flags = flags or OsConstants.IFF_POINTOPOINT
            if (ni.supportsMulticast()) flags = flags or OsConstants.IFF_MULTICAST
            bi.flags = flags
            bi.metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            out.add(bi)
        }
        return InterfaceArray(out.iterator())
    }

    override fun underNetworkExtension(): Boolean = false

    override fun includeAllNetworks(): Boolean = false

    override fun readWIFIState(): WIFIState = WIFIState("", "")

    override fun systemCertificates(): StringIterator {
        val certs = ArrayList<String>()
        try {
            val ks = KeyStore.getInstance("AndroidCAStore")
            ks.load(null, null)
            val aliases = ks.aliases()
            val enc = Base64.getMimeEncoder(64, "\n".toByteArray())
            while (aliases.hasMoreElements()) {
                val cert = ks.getCertificate(aliases.nextElement()) ?: continue
                certs.add("-----BEGIN CERTIFICATE-----\n" + enc.encodeToString(cert.encoded) + "\n-----END CERTIFICATE-----")
            }
        } catch (e: Exception) {
            Log.w(TAG, "system certificates", e)
        }
        return StringArray(certs.iterator())
    }

    override fun clearDNSCache() {}

    @SuppressLint("MissingPermission")
    override fun sendNotification(notification: BoxNotification) {
        val n = NotificationCompat.Builder(this, App.CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(notification.title ?: "برق VPN")
            .setContentText(notification.body ?: "")
            .setAutoCancel(true)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(1000 + (notification.typeID % 1000), n) }
    }

    // ------------------------------------------------------------------ helpers

    private fun RoutePrefix.toIpPrefix(): IpPrefix = IpPrefix(InetAddress.getByName(address()), prefix())

    private class InterfaceArray(private val it: Iterator<BoxNetworkInterface>) : NetworkInterfaceIterator {
        override fun hasNext(): Boolean = it.hasNext()
        override fun next(): BoxNetworkInterface = it.next()
    }
}

class StringArray(private val it: Iterator<String>) : StringIterator {
    override fun len(): Int = 0
    override fun hasNext(): Boolean = it.hasNext()
    override fun next(): String = it.next()
}

object Format {
    fun speed(bps: Long): String = bytes(bps) + "/ث"

    fun bytes(b: Long): String = when {
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", b / 1024.0)
        b < 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", b / 1024.0 / 1024.0)
        else -> String.format(java.util.Locale.US, "%.2f GB", b / 1024.0 / 1024.0 / 1024.0)
    }

    fun duration(ms: Long): String {
        val s = ms / 1000
        return String.format(java.util.Locale.US, "%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    }
}
