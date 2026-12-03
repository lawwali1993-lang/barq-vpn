package com.ali.barq.core

import android.util.Log
import com.ali.barq.data.ConfigBuilder
import com.ali.barq.data.Countries
import com.ali.barq.data.LinkParser
import com.ali.barq.data.Node
import com.ali.barq.data.ServerStore
import io.nekohasekai.libbox.Libbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Turns the user's selection (free country / WARP / own servers) into a validated sing-box config. */
object Connector {
    private const val TAG = "Connector"
    const val MAX_BATCHES = 5

    class Plan(val config: String, val tags: Map<String, Node>, val label: String, val hasMore: Boolean)

    fun selectionLabel(sel: String): String = when {
        sel == "warp" -> "Cloudflare WARP"
        sel == "free:auto" -> "أسرع سيرفر مجاني"
        sel.startsWith("free:") -> Countries.nameAr(sel.removePrefix("free:"))
        sel == "mine:auto" -> "أسرع سيرفراتي"
        sel.startsWith("mine:") -> ServerStore.mine.value.firstOrNull { it.key == sel.removePrefix("mine:") }?.name ?: "سيرفري"
        else -> sel
    }

    suspend fun prepare(batch: Int, carry: List<Node> = emptyList()): Plan {
        ServerStore.loaded.first { it }
        val sel = Prefs.s.selection
        val size = Prefs.s.groupSize.coerceIn(5, 50)
        val nodes: List<Node>
        var hasMore = false
        when {
            sel == "warp" -> {
                var w = ServerStore.warp.value
                if (w == null) {
                    Vpn.message.value = "تسجيل حساب WARP مجاني…"
                    ServerStore.setWarp(Warp.register())
                    w = ServerStore.warp.value ?: throw IllegalStateException("فشل إنشاء WARP")
                }
                val fixed = Prefs.s.warpEndpoint
                val endpoint = if (fixed != "auto") fixed else Warp.ENDPOINTS[batch % Warp.ENDPOINTS.size]
                val link = Warp.withEndpoint(w.link, endpoint)
                val n = LinkParser.parse(link)?.node ?: throw IllegalStateException("إعداد WARP تالف")
                nodes = listOf(n.copy(name = "Cloudflare WARP · $endpoint"))
                hasMore = fixed == "auto" && batch < Warp.ENDPOINTS.size - 1
            }
            sel.startsWith("free:") -> {
                if (ServerStore.free.value.isEmpty()) {
                    Vpn.message.value = "تحميل السيرفرات المجانية…"
                    ServerStore.refreshFree(force = true)
                }
                val cc = sel.removePrefix("free:")
                val pool = ServerStore.free.value.filter { cc == "auto" || it.country == cc }
                if (pool.isEmpty()) throw IllegalStateException("لا توجد سيرفرات لهذه الدولة حالياً. حدّث القائمة أو اختر دولة أخرى.")
                if (batch == 0) freshen(pool)
                val ordered = if (cc == "auto") diverse(pool) else order(pool)
                nodes = withCarry(carry, ordered.drop(batch * size).take(size))
                hasMore = ordered.size > (batch + 1) * size
            }
            sel.startsWith("mine:") -> {
                val key = sel.removePrefix("mine:")
                val mine = ServerStore.mine.value
                if (mine.isEmpty()) throw IllegalStateException("لم تضف أي سيرفر بعد. أضف رابطاً من تبويب «سيرفراتي».")
                if (key == "auto") {
                    if (batch == 0) freshen(mine)
                    val ordered = order(mine)
                    nodes = withCarry(carry, ordered.drop(batch * size).take(size))
                    hasMore = ordered.size > (batch + 1) * size
                } else {
                    val n = mine.firstOrNull { it.key == key } ?: throw IllegalStateException("السيرفر المختار غير موجود")
                    nodes = listOf(n)
                }
            }
            else -> throw IllegalStateException("اختيار غير معروف")
        }
        if (nodes.isEmpty()) throw IllegalStateException("لم يبق سيرفرات لتجربتها. حدّث القائمة واختر دولة أخرى.")
        return build(nodes, selectionLabel(sel), hasMore)
    }

    /** For "fastest overall": verified servers first, then the best of every country in turn, so one bad region cannot fill a batch. */
    private fun diverse(pool: List<Node>): List<Node> {
        val now = System.currentTimeMillis()
        val verified = order(pool).filter { it.okAt > 0 && now - it.okAt < 24 * HOUR && it.badAt <= it.okAt }
        val vkeys = verified.map { it.key }.toHashSet()
        val groups = pool.filter { it.key !in vkeys }.groupBy { it.country }
            .map { (_, l) -> order(l) }
            .sortedByDescending { l -> l.count { it.ping > 0 && !it.cdn } }
        val out = ArrayList<Node>(pool.size)
        out.addAll(verified)
        val iters = groups.map { it.iterator() }
        var any = true
        while (any) {
            any = false
            for (it in iters) if (it.hasNext()) { out.add(it.next()); any = true }
        }
        return out
    }

    private fun withCarry(carry: List<Node>, batchNodes: List<Node>): List<Node> {
        val keys = carry.map { it.key }.toHashSet()
        return carry + batchNodes.filter { it.key !in keys }
    }

    private const val HOUR = 60L * 60 * 1000

    /**
     * Servers verified working recently first (lowest delay), then TCP-reachable (fastest first),
     * then untested with UDP-based protocols interleaved, then unreachable; recently failed ones last.
     */
    private fun order(pool: List<Node>): List<Node> {
        val now = System.currentTimeMillis()
        fun recentBad(n: Node) = n.badAt > n.okAt && now - n.badAt < 6 * HOUR
        val bad = pool.filter { recentBad(it) }
        val rest = pool.filter { !recentBad(it) }
        val verified = rest.filter { it.okAt > 0 && now - it.okAt < 24 * HOUR }.sortedBy { it.okDelay }
        val vkeys = verified.map { it.key }.toHashSet()
        val others = rest.filter { it.key !in vkeys }
        // direct servers first: a CDN edge always answers TCP quickly even when the server behind it is dead
        val alive = others.filter { it.ping > 0 && !it.cdn }.sortedBy { it.ping } + others.filter { it.ping > 0 && it.cdn }.shuffled()
        val untested = others.filter { it.ping == Node.PING_UNTESTED && !it.udpBased }.shuffled()
        val udp = others.filter { it.udpBased && it.ping == Node.PING_UNTESTED }.shuffled()
        val out = ArrayList<Node>(pool.size)
        out.addAll(verified)
        out.addAll(alive)
        // mix a few UDP-based servers (hysteria2/tuic/wireguard) into each batch
        val ui = udp.iterator()
        for ((i, n) in untested.withIndex()) {
            out.add(n)
            if (i % 5 == 4 && ui.hasNext()) out.add(ui.next())
        }
        while (ui.hasNext()) out.add(ui.next())
        out.addAll(others.filter { it.ping == Node.PING_FAILED && !it.udpBased })
        out.addAll(bad.sortedByDescending { it.okAt })
        return out
    }

    /** Re-measures the best candidates if their measurements are older than 20 minutes. */
    private suspend fun freshen(pool: List<Node>) {
        val now = System.currentTimeMillis()
        val top = order(pool).filter { !it.udpBased }.take(80)
        val stale = top.filter { now - it.pingAt > 20 * 60 * 1000 }
        if (stale.size >= 10 || top.count { it.ping > 0 } < 5) {
            Vpn.message.value = "فحص أسرع السيرفرات…"
            ServerStore.pingNodes(top, "فحص أسرع السيرفرات…", timeout = 1800, concurrency = 80)
            ServerStore.scope.launch { ServerStore.saveFree(); ServerStore.saveMine() }
        }
    }

    fun build(nodes: List<Node>, label: String, hasMore: Boolean): Plan {
        val opts = Prefs.coreOptions()
        val parsed = nodes.mapIndexedNotNull { i, n -> LinkParser.parse(n.link)?.let { "s$i" to (n to it.outbound) } }
        if (parsed.isEmpty()) throw IllegalStateException("روابط السيرفرات غير صالحة")
        var list = parsed
        var config = ConfigBuilder.build(list.map { it.first to it.second.second }, opts)
        val err = check(config)
        if (err != null) {
            Log.w(TAG, "config rejected, filtering: $err")
            list = parsed.filter { (tag, pair) -> check(ConfigBuilder.build(listOf(tag to pair.second), opts)) == null }
            if (list.isEmpty()) throw IllegalStateException("المحرك رفض كل السيرفرات: $err")
            config = ConfigBuilder.build(list.map { it.first to it.second.second }, opts)
            check(config)?.let { throw IllegalStateException("إعداد غير صالح: $it") }
        }
        return Plan(config, list.associate { it.first to it.second.first }, label, hasMore)
    }

    private fun check(config: String): String? = try {
        Libbox.checkConfig(config)
        null
    } catch (e: Exception) {
        e.message ?: "invalid"
    }
}
