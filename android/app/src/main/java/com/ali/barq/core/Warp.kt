package com.ali.barq.core

import com.ali.barq.data.Json
import com.ali.barq.data.LinkParser
import com.ali.barq.data.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** Free Cloudflare WARP account (WireGuard) — registered once on the device. */
object Warp {
    private const val PEER_PUBLIC_KEY = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="

    /** Endpoints tried in order when one is filtered. */
    val ENDPOINTS = listOf(
        "engage.cloudflareclient.com:2408",
        "162.159.192.1:2408",
        "162.159.193.10:2408",
        "162.159.195.1:500",
        "188.114.97.1:4500",
        "162.159.192.7:1701",
        "188.114.96.3:854",
        "162.159.204.1:8854",
    )

    private val API = listOf(
        Triple("https://api.cloudflareclient.com/v0a5641/reg", "a-6.38.9-5641", "1.1.1.1/6.38.9-5641 (Android 16.0.0)"),
        Triple("https://api.cloudflareclient.com/v0a2158/reg", "a-6.11-2158", "okhttp/3.12.1"),
        Triple("https://api.cloudflareclient.com/v0a1922/reg", "a-6.3-1922", "okhttp/3.12.1"),
    )

    /** Registers a new device and returns a wireguard:// link (endpoint is substituted later). */
    suspend fun register(): String = withContext(Dispatchers.IO) {
        val (priv, pub) = X25519.generateKeyPair().let { it[0] to it[1] }
        val tos = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        val body = Json.write(
            mapOf(
                "key" to pub,
                "install_id" to "",
                "fcm_token" to "",
                "tos" to tos,
                "model" to "PC",
                "type" to "Android",
                "locale" to "en_US",
                "serial_number" to "",
                "os_version" to "16.0.0",
                "key_type" to "curve25519",
                "tunnel_type" to "wireguard",
            )
        )
        var lastErr = "unknown"
        for ((url, ver, ua) in API) {
            try {
                val (code, text) = Http.post(url, body, mapOf("CF-Client-Version" to ver, "User-Agent" to ua), 20000)
                if (code !in 200..299) {
                    lastErr = "HTTP $code"
                    if (com.ali.barq.BuildConfig.E2E) android.util.Log.i("BARQ_E2E", "WARP api=$url http=$code body=${text.take(300)}")
                    continue
                }
                val root = Json.parseObject(text) ?: run { lastErr = "bad response"; null } ?: continue
                @Suppress("UNCHECKED_CAST")
                val config = root["config"] as? Map<String, Any?> ?: run { lastErr = "no config"; null } ?: continue
                @Suppress("UNCHECKED_CAST")
                val iface = (config["interface"] as? Map<String, Any?>)?.get("addresses") as? Map<String, Any?>
                val v4 = iface?.str("v4")?.ifBlank { null } ?: "172.16.0.2"
                val v6 = iface?.str("v6")?.ifBlank { null }
                @Suppress("UNCHECKED_CAST")
                val peer = (config["peers"] as? List<Any?>)?.firstOrNull() as? Map<String, Any?>
                val peerKey = peer?.str("public_key")?.ifBlank { null } ?: PEER_PUBLIC_KEY
                val clientId = config.str("client_id")
                val reserved = try {
                    Base64.getDecoder().decode(clientId).take(3).map { it.toInt() and 0xFF }
                } catch (e: Exception) { emptyList() }
                val address = if (v6 != null) "$v4/32,$v6/128" else "$v4/32"
                val sb = StringBuilder("wireguard://").append(LinkParser.enc(priv)).append("@engage.cloudflareclient.com:2408")
                sb.append("?publickey=").append(LinkParser.enc(peerKey))
                sb.append("&address=").append(LinkParser.enc(address))
                sb.append("&mtu=1280")
                if (reserved.size == 3) sb.append("&reserved=").append(reserved.joinToString(","))
                sb.append("#").append(LinkParser.enc("Cloudflare WARP"))
                if (com.ali.barq.BuildConfig.E2E) android.util.Log.i("BARQ_E2E", "WARP registered api=$url v4=$v4 v6=$v6 reserved=$reserved peer=$peerKey")
                return@withContext sb.toString()
            } catch (e: Exception) {
                lastErr = e.message ?: e.javaClass.simpleName
            }
        }
        throw IllegalStateException("تعذّر تسجيل WARP: $lastErr")
    }

    /** Same account, different endpoint. */
    fun withEndpoint(link: String, endpoint: String): String {
        val before = link.substringBefore('@')
        val after = link.substringAfter('@')
        val query = after.substring(after.indexOf('?').coerceAtLeast(0))
        return "$before@$endpoint$query"
    }
}
