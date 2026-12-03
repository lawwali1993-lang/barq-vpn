package com.ali.barq.data

import java.util.Base64

/**
 * Turns share links / subscription text into [Node]s and Nodes into sing-box outbounds.
 * Supported: vless (tcp/ws/grpc/httpupgrade/h2/quic, tls/reality), vmess, trojan, shadowsocks (+obfs/v2ray-plugin),
 * hysteria2, tuic, wireguard (link or .conf), socks.
 */
object LinkParser {

    class Parsed(val node: Node, val outbound: Map<String, Any?>)

    private val SS_METHODS = setOf(
        "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305", "none",
        "aes-128-gcm", "aes-192-gcm", "aes-256-gcm", "chacha20-ietf-poly1305", "xchacha20-ietf-poly1305",
        "aes-128-ctr", "aes-192-ctr", "aes-256-ctr", "aes-128-cfb", "aes-192-cfb", "aes-256-cfb",
        "rc4-md5", "chacha20-ietf", "xchacha20",
    )
    private val FINGERPRINTS = setOf("chrome", "firefox", "edge", "safari", "360", "qq", "ios", "android", "random", "randomized")
    private val VMESS_SECURITY = setOf("auto", "none", "zero", "aes-128-gcm", "chacha20-poly1305", "aes-128-ctr")

    // ------------------------------------------------------------------ text → nodes

    /** Accepts a subscription body (base64 or plain), several links, or a WireGuard .conf. */
    fun parseMany(text: String, source: String = ""): List<Node> {
        val body = decodeSubscription(text)
        val out = ArrayList<Node>()
        val seen = HashSet<String>()
        if (body.contains("[Interface]", ignoreCase = true) && body.contains("[Peer]", ignoreCase = true)) {
            wireGuardConfToLink(body)?.let { link -> parse(link)?.let { out.add(it.node.copy(source = source)) } }
            return out
        }
        for (raw in body.split('\n', '\r', ' ')) {
            val line = raw.trim()
            if (line.isEmpty() || !line.contains("://")) continue
            val p = try { parse(line) } catch (e: Exception) { null } ?: continue
            if (seen.add(p.node.key)) out.add(p.node.copy(source = source))
        }
        return out
    }

    fun decodeSubscription(text: String): String {
        val t = text.trim()
        if (t.contains("://") || t.contains("[Interface]")) return t
        val compact = t.replace("\n", "").replace("\r", "").replace(" ", "")
        val decoded = b64(compact) ?: return t
        return if (decoded.contains("://")) decoded else t
    }

    fun parse(link: String): Parsed? {
        val scheme = link.substringBefore("://").lowercase()
        return when (scheme) {
            "vless" -> parseVless(link)
            "vmess" -> parseVmess(link)
            "trojan" -> parseTrojan(link)
            "ss" -> parseShadowsocks(link)
            "hysteria2", "hy2" -> parseHysteria2(link)
            "tuic" -> parseTuic(link)
            "wireguard", "wg" -> parseWireGuard(link)
            "socks", "socks5" -> parseSocks(link)
            else -> null
        }
    }

    // ------------------------------------------------------------------ URL helpers

    private class Url(val scheme: String, val user: String, val host: String, val port: Int, val params: Map<String, String>, val name: String)

    private fun pctDecode(s: String): String {
        if (!s.contains('%')) return s
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val h = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (h != null) {
                    bytes.write(h); i += 3; continue
                }
            }
            bytes.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private fun parseUrl(link: String): Url? {
        val scheme = link.substringBefore("://").lowercase()
        var rest = link.substringAfter("://")
        var name = ""
        val hashAt = rest.indexOf('#')
        if (hashAt >= 0) {
            name = pctDecode(rest.substring(hashAt + 1)).trim()
            rest = rest.substring(0, hashAt)
        }
        val params = LinkedHashMap<String, String>()
        val qAt = rest.indexOf('?')
        if (qAt >= 0) {
            for (kv in rest.substring(qAt + 1).split('&')) {
                if (kv.isEmpty()) continue
                val k = kv.substringBefore('=')
                val v = if (kv.contains('=')) kv.substringAfter('=') else ""
                params[pctDecode(k).lowercase()] = pctDecode(v)
            }
            rest = rest.substring(0, qAt)
        }
        rest = rest.trimEnd('/')
        val slash = rest.indexOf('/', rest.lastIndexOf('@') + 1)
        if (slash >= 0) rest = rest.substring(0, slash)
        val at = rest.lastIndexOf('@')
        val user = if (at >= 0) pctDecode(rest.substring(0, at)) else ""
        val hostPort = if (at >= 0) rest.substring(at + 1) else rest
        val host: String
        val portStr: String
        if (hostPort.startsWith("[")) {
            host = hostPort.substring(1, hostPort.indexOf(']'))
            portStr = hostPort.substringAfter("]:", "")
        } else {
            host = hostPort.substringBeforeLast(':')
            portStr = hostPort.substringAfterLast(':', "")
        }
        val port = portStr.toIntOrNull() ?: return null
        if (host.isBlank() || port !in 1..65535) return null
        return Url(scheme, user, host.trim(), port, params, name)
    }

    fun b64(s: String): String? {
        val t = s.trim().replace("\n", "").replace("\r", "")
        if (t.isEmpty()) return null
        val padded = t + "=".repeat((4 - t.length % 4) % 4)
        return try {
            String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
        } catch (e: Exception) {
            try {
                String(Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
            } catch (e2: Exception) {
                null
            }
        }
    }

    private val UUID_RE = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    private fun keyLen(b64: String): Int = try {
        val t = b64.trim()
        Base64.getDecoder().decode(t + "=".repeat((4 - t.length % 4) % 4)).size
    } catch (e: Exception) {
        try { Base64.getUrlDecoder().decode(b64.trim()).size } catch (e2: Exception) { -1 }
    }

    /** REALITY needs a 32-byte X25519 public key (base64url) and a hex short id of at most 16 chars. */
    private fun validReality(pbk: String?, sid: String?): Boolean {
        if (pbk.isNullOrBlank()) return false
        val len = try { Base64.getUrlDecoder().decode(pbk.trim().trimEnd('=')).size } catch (e: Exception) { -1 }
        if (len != 32) return false
        val s = sid?.trim() ?: ""
        return s.length <= 16 && s.length % 2 == 0 && s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }

    private fun isIp(host: String): Boolean =
        host.contains(':') || host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))

    private fun truthy(v: String?): Boolean = v != null && (v == "1" || v.equals("true", true))

    private fun fpOf(fp: String?): String? {
        val f = fp?.lowercase()?.trim()
        if (f.isNullOrEmpty() || f == "none") return null
        return if (f in FINGERPRINTS) f else "chrome"
    }

    private fun alpnOf(a: String?): List<String>? =
        a?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }

    // ------------------------------------------------------------------ TLS / transport builders

    private fun tlsBlock(security: String, server: String, sni: String?, hostHeader: String?, insecure: Boolean, alpn: List<String>?, fp: String?, pbk: String?, sid: String?): Map<String, Any?>? {
        if (security != "tls" && security != "reality" && security != "xtls") return null
        val serverName = sni?.takeIf { it.isNotBlank() }
            ?: hostHeader?.takeIf { it.isNotBlank() }?.substringBefore(',')
            ?: server.takeIf { !isIp(it) }
        val m = LinkedHashMap<String, Any?>()
        m["enabled"] = true
        if (!serverName.isNullOrBlank()) m["server_name"] = serverName
        if (insecure && security != "reality") m["insecure"] = true
        if (alpn != null && security != "reality") m["alpn"] = alpn
        if (security == "reality") {
            m["utls"] = mapOf("enabled" to true, "fingerprint" to (fpOf(fp) ?: "chrome"))
            m["reality"] = linkedMapOf<String, Any?>("enabled" to true, "public_key" to (pbk ?: ""), "short_id" to (sid ?: ""))
        } else {
            val f = fpOf(fp)
            if (f != null) m["utls"] = mapOf("enabled" to true, "fingerprint" to f)
        }
        return m
    }

    /** Returns null for transports sing-box cannot speak (xhttp, kcp, tcp+http-obfs). Empty map = plain TCP. */
    private fun transportBlock(type: String, host: String?, path: String?, serviceName: String?, headerType: String?): Map<String, Any?>? {
        return when (type.lowercase()) {
            "", "tcp", "raw" -> if (headerType == "http") null else emptyMap()
            "ws", "websocket" -> {
                var p = path?.takeIf { it.isNotEmpty() } ?: "/"
                if (!p.startsWith("/")) p = "/$p"
                val m = linkedMapOf<String, Any?>("type" to "ws")
                val ed = Regex("[?&]ed=(\\d+)").find(p)?.groupValues?.get(1)?.toIntOrNull()
                if (ed != null) {
                    p = p.replace(Regex("[?&]ed=\\d+"), "").let { if (it.isEmpty()) "/" else it }
                    m["max_early_data"] = ed
                    m["early_data_header_name"] = "Sec-WebSocket-Protocol"
                }
                m["path"] = p
                if (!host.isNullOrBlank()) m["headers"] = mapOf("Host" to host.substringBefore(','))
                m
            }
            "grpc", "gun" -> linkedMapOf("type" to "grpc", "service_name" to (serviceName ?: path ?: "").trim('/'))
            "httpupgrade" -> linkedMapOf<String, Any?>("type" to "httpupgrade", "path" to (path?.takeIf { it.isNotEmpty() } ?: "/")).apply {
                if (!host.isNullOrBlank()) put("host", host.substringBefore(','))
            }
            "h2", "http" -> linkedMapOf<String, Any?>("type" to "http", "path" to (path?.takeIf { it.isNotEmpty() } ?: "/")).apply {
                if (!host.isNullOrBlank()) put("host", host.split(',').map { it.trim() }.filter { it.isNotEmpty() })
            }
            "quic" -> mapOf("type" to "quic")
            else -> null
        }
    }

    private fun makeNode(link: String, name: String, proto: String, host: String, port: Int, transport: String, security: String, outbound: Map<String, Any?>): Parsed {
        val key = Json.write(outbound).hashCode().toString(16) + ":" + proto + ":" + host + ":" + port
        val display = name.ifBlank { "$host:$port" }
        return Parsed(Node(link, display.take(80), proto, host, port, transport, security, key), outbound)
    }

    // ------------------------------------------------------------------ protocols

    private fun parseVless(link: String): Parsed? {
        val u = parseUrl(link) ?: return null
        val p = u.params
        val enc = p["encryption"]
        if (!enc.isNullOrEmpty() && enc != "none") return null
        if (u.user.isBlank()) return null
        val type = p["type"] ?: "tcp"
        val security = (p["security"] ?: "none").lowercase()
        val transport = transportBlock(type, p["host"], p["path"], p["servicename"], p["headertype"]) ?: return null
        val ob = linkedMapOf<String, Any?>("type" to "vless", "server" to u.host, "server_port" to u.port, "uuid" to u.user)
        val flow = p["flow"]?.lowercase()
        if (!flow.isNullOrEmpty() && flow.startsWith("xtls-rprx-vision")) ob["flow"] = "xtls-rprx-vision"
        if (security == "reality" && !validReality(p["pbk"], p["sid"])) return null
        tlsBlock(security, u.host, p["sni"] ?: p["peer"], p["host"], truthy(p["allowinsecure"]) || truthy(p["insecure"]), alpnOf(p["alpn"]), p["fp"], p["pbk"], p["sid"])?.let { ob["tls"] = it }
        if (transport.isNotEmpty()) ob["transport"] = transport
        ob["packet_encoding"] = "xudp"
        return makeNode(link, u.name, "vless", u.host, u.port, type, security, ob)
    }

    private fun parseVmess(link: String): Parsed? {
        val body = link.substringAfter("://").substringBefore('#')
        val text = b64(body) ?: return null
        val j = Json.parseObject(text) ?: return null
        val host = j.str("add").trim()
        val port = j.int("port")
        val id = j.str("id").trim()
        if (host.isEmpty() || port !in 1..65535 || id.isEmpty()) return null
        val net = j.str("net").ifEmpty { "tcp" }
        val headerType = j.str("type")
        val transport = transportBlock(net, j.str("host"), j.str("path"), j.str("path"), headerType) ?: return null
        val security = j.str("tls").lowercase().let { if (it == "tls" || it == "reality") it else "none" }
        if (security == "reality" && !validReality(j.str("pbk"), j.str("sid"))) return null
        val scy = j.str("scy").lowercase().let { if (it in VMESS_SECURITY) it else "auto" }
        val ob = linkedMapOf<String, Any?>("type" to "vmess", "server" to host, "server_port" to port, "uuid" to id, "security" to scy, "alter_id" to j.int("aid"))
        tlsBlock(security, host, j.str("sni"), j.str("host"), truthy(j.str("allowInsecure")) || truthy(j.str("insecure")), alpnOf(j.str("alpn")), j.str("fp"), j.str("pbk"), j.str("sid"))?.let { ob["tls"] = it }
        if (transport.isNotEmpty()) ob["transport"] = transport
        ob["packet_encoding"] = "xudp"
        return makeNode(link, j.str("ps"), "vmess", host, port, net, security, ob)
    }

    private fun parseTrojan(link: String): Parsed? {
        val u = parseUrl(link) ?: return null
        val p = u.params
        if (u.user.isBlank()) return null
        val type = p["type"] ?: "tcp"
        val security = (p["security"] ?: "tls").lowercase().ifEmpty { "tls" }
        if (security == "reality" && !validReality(p["pbk"], p["sid"])) return null
        val transport = transportBlock(type, p["host"], p["path"], p["servicename"], p["headertype"]) ?: return null
        val ob = linkedMapOf<String, Any?>("type" to "trojan", "server" to u.host, "server_port" to u.port, "password" to u.user)
        tlsBlock(security, u.host, p["sni"] ?: p["peer"], p["host"], truthy(p["allowinsecure"]) || truthy(p["insecure"]), alpnOf(p["alpn"]), p["fp"], p["pbk"], p["sid"])?.let { ob["tls"] = it }
        if (transport.isNotEmpty()) ob["transport"] = transport
        return makeNode(link, u.name, "trojan", u.host, u.port, type, security, ob)
    }

    private fun parseShadowsocks(link: String): Parsed? {
        var body = link.substringAfter("://")
        var name = ""
        if (body.contains('#')) {
            name = pctDecode(body.substringAfter('#')).trim()
            body = body.substringBefore('#')
        }
        var query = ""
        if (body.contains('?')) {
            query = body.substringAfter('?')
            body = body.substringBefore('?')
        }
        body = body.trimEnd('/')
        if (!body.contains('@')) {
            // legacy: base64(method:password@host:port)
            body = b64(body) ?: return null
        }
        val at = body.lastIndexOf('@')
        if (at < 0) return null
        var userInfo = pctDecode(body.substring(0, at))
        val hostPort = body.substring(at + 1).trimEnd('/')
        if (!userInfo.contains(':')) userInfo = b64(userInfo) ?: return null
        val method = userInfo.substringBefore(':').lowercase().let { if (it == "chacha20-poly1305") "chacha20-ietf-poly1305" else it }
        val password = userInfo.substringAfter(':')
        if (method !in SS_METHODS) return null
        if (method.startsWith("2022-")) {
            val need = if (method.contains("128")) 16 else 32
            val ok = password.split(':').all { part -> keyLen(part) == need }
            if (!ok) return null
        }
        val host = if (hostPort.startsWith("[")) hostPort.substring(1, hostPort.indexOf(']')) else hostPort.substringBeforeLast(':')
        val port = hostPort.substringAfterLast(':').toIntOrNull() ?: return null
        if (host.isBlank() || port !in 1..65535) return null
        val ob = linkedMapOf<String, Any?>("type" to "shadowsocks", "server" to host, "server_port" to port, "method" to method, "password" to password)
        val params = query.split('&').filter { it.contains('=') }.associate { pctDecode(it.substringBefore('=')).lowercase() to pctDecode(it.substringAfter('=')) }
        val plugin = params["plugin"]
        if (!plugin.isNullOrBlank()) {
            val pname = plugin.substringBefore(';').trim()
            val opts = plugin.substringAfter(';', "")
            when (pname) {
                "obfs-local", "simple-obfs" -> { ob["plugin"] = "obfs-local"; ob["plugin_opts"] = opts }
                "v2ray-plugin" -> { ob["plugin"] = "v2ray-plugin"; ob["plugin_opts"] = opts }
                else -> return null
            }
        }
        return makeNode(link, name, "shadowsocks", host, port, "tcp", method, ob)
    }

    private fun parseHysteria2(link: String): Parsed? {
        val u = parseUrl(link) ?: return null
        val p = u.params
        if (u.user.isBlank()) return null
        val ob = linkedMapOf<String, Any?>("type" to "hysteria2", "server" to u.host, "server_port" to u.port, "password" to u.user)
        val mport = p["mport"]
        if (!mport.isNullOrBlank()) {
            val ranges = mport.split(',').map { it.trim().replace('-', ':') }.filter { Regex("^\\d+(:\\d+)?$").matches(it) }
                .map { if (it.contains(':')) it else "$it:$it" }
            if (ranges.isNotEmpty()) ob["server_ports"] = ranges
        }
        val obfs = p["obfs"]
        if (!obfs.isNullOrBlank() && obfs != "none") {
            if (obfs != "salamander") return null
            ob["obfs"] = linkedMapOf("type" to "salamander", "password" to (p["obfs-password"] ?: ""))
        }
        val tls = linkedMapOf<String, Any?>("enabled" to true)
        val sni = p["sni"]?.takeIf { it.isNotBlank() } ?: u.host.takeIf { !isIp(it) }
        if (sni != null) tls["server_name"] = sni
        if (truthy(p["insecure"]) || truthy(p["allowinsecure"])) tls["insecure"] = true
        tls["alpn"] = alpnOf(p["alpn"]) ?: listOf("h3")
        ob["tls"] = tls
        return makeNode(link, u.name, "hysteria2", u.host, u.port, "quic", "tls", ob)
    }

    private fun parseTuic(link: String): Parsed? {
        val u = parseUrl(link) ?: return null
        val p = u.params
        val uuid = u.user.substringBefore(':')
        val password = u.user.substringAfter(':', "")
        if (!UUID_RE.matches(uuid)) return null
        val ob = linkedMapOf<String, Any?>("type" to "tuic", "server" to u.host, "server_port" to u.port, "uuid" to uuid, "password" to password)
        val cc = (p["congestion_control"] ?: p["congestion-control"])?.lowercase()
        ob["congestion_control"] = if (cc in setOf("cubic", "new_reno", "bbr")) cc else "bbr"
        val relay = (p["udp_relay_mode"] ?: p["udp-relay-mode"])?.lowercase()
        if (relay == "native" || relay == "quic") ob["udp_relay_mode"] = relay
        val tls = linkedMapOf<String, Any?>("enabled" to true)
        val sni = p["sni"]?.takeIf { it.isNotBlank() } ?: u.host.takeIf { !isIp(it) }
        if (sni != null) tls["server_name"] = sni
        if (truthy(p["allow_insecure"]) || truthy(p["insecure"]) || truthy(p["allowinsecure"])) tls["insecure"] = true
        tls["alpn"] = alpnOf(p["alpn"]) ?: listOf("h3")
        ob["tls"] = tls
        return makeNode(link, u.name, "tuic", u.host, u.port, "quic", "tls", ob)
    }

    private fun parseSocks(link: String): Parsed? {
        val u = parseUrl(link) ?: return null
        val ob = linkedMapOf<String, Any?>("type" to "socks", "server" to u.host, "server_port" to u.port)
        if (u.user.isNotBlank()) {
            val creds = if (u.user.contains(':')) u.user else (b64(u.user) ?: u.user)
            ob["username"] = creds.substringBefore(':')
            ob["password"] = creds.substringAfter(':', "")
        }
        return makeNode(link, u.name, "socks", u.host, u.port, "tcp", "none", ob)
    }

    /** wireguard://<privateKey>@host:port?publickey=..&address=..&reserved=1,2,3&mtu=..&psk=..&keepalive=..#name — becomes a sing-box endpoint. */
    private fun parseWireGuard(link: String): Parsed? {
        val u = parseUrl(link) ?: return null
        val p = u.params
        val priv = u.user.trim()
        val pub = p["publickey"] ?: p["public_key"] ?: p["peer_public_key"] ?: return null
        if (priv.isEmpty()) return null
        val addresses = (p["address"] ?: p["ip"] ?: "172.16.0.2/32").split(',').map { it.trim() }.filter { it.isNotEmpty() }
            .map { if (it.contains('/')) it else if (it.contains(':')) "$it/128" else "$it/32" }
        val peer = linkedMapOf<String, Any?>("address" to u.host, "port" to u.port, "public_key" to pub, "allowed_ips" to listOf("0.0.0.0/0", "::/0"))
        p["psk"]?.takeIf { it.isNotBlank() }?.let { peer["pre_shared_key"] = it }
        p["keepalive"]?.toIntOrNull()?.let { if (it > 0) peer["persistent_keepalive_interval"] = it }
        p["reserved"]?.let { r ->
            val bytes = r.split(',').mapNotNull { it.trim().toIntOrNull() }
            if (bytes.size == 3) peer["reserved"] = bytes
        }
        val ob = linkedMapOf<String, Any?>(
            "type" to "wireguard",
            "mtu" to (p["mtu"]?.toIntOrNull() ?: 1280),
            "address" to addresses,
            "private_key" to priv,
            "peers" to listOf(peer),
        )
        return makeNode(link, u.name, "wireguard", u.host, u.port, "udp", "wireguard", ob)
    }

    fun wireGuardConfToLink(conf: String, name: String = "WireGuard"): String? {
        var section = ""
        val iface = HashMap<String, String>()
        val peer = HashMap<String, String>()
        for (raw in conf.lines()) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            if (line.startsWith("[")) { section = line.lowercase(); continue }
            if (!line.contains('=')) continue
            val k = line.substringBefore('=').trim().lowercase()
            val v = line.substringAfter('=').trim()
            if (section == "[interface]") iface[k] = v else if (section == "[peer]" && !peer.containsKey(k)) peer[k] = v
        }
        val priv = iface["privatekey"] ?: return null
        val pub = peer["publickey"] ?: return null
        val endpoint = peer["endpoint"] ?: return null
        val host = if (endpoint.startsWith("[")) endpoint.substring(0, endpoint.indexOf(']') + 1) else endpoint.substringBeforeLast(':')
        val port = endpoint.substringAfterLast(':')
        val sb = StringBuilder("wireguard://").append(enc(priv)).append('@').append(host).append(':').append(port)
        sb.append("?publickey=").append(enc(pub))
        iface["address"]?.let { sb.append("&address=").append(enc(it.replace(" ", ""))) }
        iface["mtu"]?.let { sb.append("&mtu=").append(it) }
        peer["presharedkey"]?.let { sb.append("&psk=").append(enc(it)) }
        peer["persistentkeepalive"]?.let { sb.append("&keepalive=").append(it) }
        sb.append('#').append(enc(name))
        return sb.toString()
    }

    fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
