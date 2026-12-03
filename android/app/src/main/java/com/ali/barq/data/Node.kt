package com.ali.barq.data

/** One proxy server. [link] is always a share link (vless://, vmess://, ss://, hy2://, tuic://, trojan://, wireguard://, socks://). */
data class Node(
    val link: String,
    val name: String,
    val proto: String,
    val host: String,
    val port: Int,
    val transport: String,
    val security: String,
    val key: String,
    var country: String = "",
    var source: String = "",
    var ping: Int = PING_UNTESTED,
    var pingAt: Long = 0L,
) {
    /** UDP-based protocols cannot be measured with a TCP connect; sing-box measures them after connecting. */
    val udpBased: Boolean get() = proto == "hysteria2" || proto == "tuic" || proto == "wireguard"

    val protoLabel: String
        get() = when (proto) {
            "vless" -> if (security == "reality") "VLESS Reality" else "VLESS"
            "vmess" -> "VMess"
            "trojan" -> "Trojan"
            "shadowsocks" -> "Shadowsocks"
            "hysteria2" -> "Hysteria2"
            "tuic" -> "TUIC"
            "wireguard" -> "WireGuard"
            "socks" -> "SOCKS"
            else -> proto
        }

    companion object {
        const val PING_UNTESTED = -1
        const val PING_FAILED = 0
    }
}
