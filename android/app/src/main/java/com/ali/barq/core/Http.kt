package com.ali.barq.core

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

object Http {
    private const val UA = "Mozilla/5.0 (Linux; Android 14) BarqVPN/1.0"

    fun get(url: String, timeoutMs: Int = 20000, headers: Map<String, String> = emptyMap(), maxBytes: Int = 16 * 1024 * 1024): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", UA)
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return readAll(c, maxBytes)
        } finally {
            c.disconnect()
        }
    }

    fun post(url: String, body: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 20000): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val text = try { readAll(c, 2 * 1024 * 1024) } catch (e: Exception) {
                c.errorStream?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""
            }
            return code to text
        } finally {
            c.disconnect()
        }
    }

    private fun readAll(c: HttpURLConnection, maxBytes: Int): String {
        c.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > maxBytes) break
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        }
    }

    /** Downloads up to [maxBytes] and returns the number of bytes received (for speed tests). */
    fun download(url: String, maxBytes: Long, timeoutMs: Int = 60000): Long {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", UA)
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            var total = 0L
            c.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                while (total < maxBytes) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                }
            }
            return total
        } finally {
            c.disconnect()
        }
    }

    /** raw.githubusercontent.com → jsDelivr mirror, used when GitHub is unreachable. */
    fun mirrorOf(url: String): String? {
        val prefix = "https://raw.githubusercontent.com/"
        if (!url.startsWith(prefix)) return null
        val parts = url.removePrefix(prefix).split('/')
        if (parts.size < 4) return null
        return "https://cdn.jsdelivr.net/gh/${parts[0]}/${parts[1]}@${parts[2]}/" + parts.drop(3).joinToString("/")
    }

    fun getWithMirror(url: String, timeoutMs: Int = 20000): String = try {
        get(url, timeoutMs)
    } catch (e: Exception) {
        val m = mirrorOf(url) ?: throw e
        get(m, timeoutMs)
    }
}
