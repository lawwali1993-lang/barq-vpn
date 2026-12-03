package com.ali.barq.data

/** Builds the sing-box (1.13) JSON configuration. Pure Kotlin so it can be checked off-device. */
object ConfigBuilder {

    const val GROUP_TAG = "proxy"
    const val TEST_URL = "https://www.gstatic.com/generate_204"
    const val GUARD_TAG = "guard"

    data class Options(
        val remoteDns: String = "cloudflare",   // cloudflare | google | quad9 | adguard
        val ipv6: Boolean = false,
        val bypassLan: Boolean = true,
        val bypassIraq: Boolean = false,
        val tlsFragment: Boolean = false,
        val blockQuic: Boolean = false,
        val blockAds: Boolean = false,
        val logLevel: String = "warn",
    )

    /** [proxies]: tag → outbound map (without tag). WireGuard entries become endpoints. */
    fun build(proxies: List<Pair<String, Map<String, Any?>>>, o: Options): String {
        require(proxies.isNotEmpty()) { "no servers" }
        val outbounds = ArrayList<Any?>()
        val endpoints = ArrayList<Any?>()
        for ((tag, ob) in proxies) {
            val m = LinkedHashMap<String, Any?>()
            m["type"] = ob["type"]
            m["tag"] = tag
            for ((k, v) in ob) if (k != "type" && k != "tag") m[k] = v
            if (o.tlsFragment) applyFragment(m)
            if (m["type"] == "wireguard") endpoints.add(m) else outbounds.add(m)
        }
        val tags = ArrayList(proxies.map { it.first })
        if (tags.size == 1) {
            // sing-box only reports groups with 2+ members; this unreachable guard is never selected
            outbounds.add(linkedMapOf("type" to "socks", "tag" to GUARD_TAG, "server" to "127.0.0.1", "server_port" to 9))
            tags.add(GUARD_TAG)
        }
        outbounds.add(
            linkedMapOf(
                "type" to "urltest",
                "tag" to GROUP_TAG,
                "outbounds" to tags,
                "url" to TEST_URL,
                "interval" to "3m",
                "tolerance" to 80,
                "idle_timeout" to "30m",
                "interrupt_exist_connections" to true,
            )
        )
        outbounds.add(linkedMapOf("type" to "direct", "tag" to "direct"))

        val dnsServer = when (o.remoteDns) {
            "google" -> "8.8.8.8"
            "quad9" -> "9.9.9.9"
            "adguard" -> "94.140.14.14"
            else -> "1.1.1.1"
        }
        val dnsRules = ArrayList<Any?>()
        if (o.bypassIraq) dnsRules.add(linkedMapOf("domain_suffix" to listOf("iq"), "server" to "local"))
        val dns = linkedMapOf<String, Any?>(
            "servers" to listOf(
                linkedMapOf("type" to "https", "tag" to "remote", "server" to dnsServer, "detour" to GROUP_TAG),
                linkedMapOf("type" to "local", "tag" to "local"),
            ),
            "rules" to dnsRules,
            "final" to "remote",
            "strategy" to if (o.ipv6) "prefer_ipv4" else "ipv4_only",
            "independent_cache" to true,
        )

        val rules = ArrayList<Any?>()
        rules.add(linkedMapOf("action" to "sniff"))
        rules.add(linkedMapOf("protocol" to "dns", "action" to "hijack-dns"))
        if (o.bypassLan) rules.add(linkedMapOf("ip_is_private" to true, "outbound" to "direct"))
        if (o.bypassIraq) rules.add(linkedMapOf("domain_suffix" to listOf("iq"), "outbound" to "direct"))
        if (o.blockAds) rules.add(
            linkedMapOf(
                "domain_keyword" to listOf("doubleclick", "googlesyndication", "googleadservices", "adservice", "admob", "adnxs", "taboola", "outbrain", "applovin", "unityads", "adcolony", "chartboost", "appsflyer"),
                "action" to "reject",
            )
        )
        if (o.blockQuic) rules.add(linkedMapOf("network" to "udp", "port" to 443, "action" to "reject"))

        val route = linkedMapOf<String, Any?>(
            "rules" to rules,
            "final" to GROUP_TAG,
            "auto_detect_interface" to true,
            "default_domain_resolver" to "local",
        )

        val tun = linkedMapOf<String, Any?>(
            "type" to "tun",
            "tag" to "tun-in",
            "address" to listOf("172.19.0.1/30", "fdfe:dcba:9876::1/126"),
            "mtu" to 9000,
            "auto_route" to true,
            "strict_route" to true,
            "stack" to "mixed",
        )

        val root = linkedMapOf<String, Any?>(
            "log" to linkedMapOf("level" to o.logLevel, "timestamp" to true),
            "dns" to dns,
            "inbounds" to listOf(tun),
            "outbounds" to outbounds,
        )
        if (endpoints.isNotEmpty()) root["endpoints"] = endpoints
        root["route"] = route
        return Json.write(root, indent = true)
    }

    @Suppress("UNCHECKED_CAST")
    private fun applyFragment(m: MutableMap<String, Any?>) {
        val tls = m["tls"] as? Map<String, Any?> ?: return
        if (tls["enabled"] != true || tls.containsKey("reality")) return
        val type = m["type"]
        if (type == "hysteria2" || type == "tuic") return
        val copy = LinkedHashMap(tls)
        copy["record_fragment"] = true
        m["tls"] = copy
    }
}
