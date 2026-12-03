package com.ali.barq.data

import android.content.Context
import android.util.Log
import com.ali.barq.core.Http
import com.ali.barq.core.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

object ServerStore {
    private const val TAG = "ServerStore"
    private const val FREE_MAX = 9000
    private const val FREE_TTL = 3L * 60 * 60 * 1000

    data class Sub(val id: String, val name: String, val url: String, val updatedAt: Long, val count: Int)
    data class Progress(val active: Boolean = false, val label: String = "", val done: Int = 0, val total: Int = 0)

    val free = MutableStateFlow<List<Node>>(emptyList())
    val mine = MutableStateFlow<List<Node>>(emptyList())
    val subs = MutableStateFlow<List<Sub>>(emptyList())
    val warp = MutableStateFlow<Node?>(null)
    val progress = MutableStateFlow(Progress())
    val loaded = MutableStateFlow(false)
    val lastError = MutableStateFlow("")

    /** Set by the VPN service so ping sockets bypass the tunnel while connected. */
    @Volatile
    var protector: ((Socket) -> Unit)? = null

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ioMutex = Mutex()
    private lateinit var dir: File
    private val resolved = ConcurrentHashMap<String, String>()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val pingDispatcher = Dispatchers.IO.limitedParallelism(96)

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "servers").also { it.mkdirs() }
        scope.launch {
            ioMutex.withLock {
                free.value = loadFile("free.txt")
                mine.value = loadFile("mine.txt")
                subs.value = loadSubs()
                warp.value = Prefs.getString("warpLink").takeIf { it.isNotBlank() }?.let { LinkParser.parse(it)?.node?.copy(source = "warp", country = "") }
                loaded.value = true
            }
        }
    }

    // ------------------------------------------------------------------ persistence

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    private fun loadFile(name: String): List<Node> {
        val f = File(dir, name)
        if (!f.exists()) return emptyList()
        val out = ArrayList<Node>()
        f.forEachLine { line ->
            val p = line.split('\t')
            if (p.size < 12) return@forEachLine
            out.add(
                Node(
                    link = p[11], name = p[10], proto = p[4], host = p[5], port = p[6].toIntOrNull() ?: 0,
                    transport = p[7], security = p[8], key = p[9], country = p[0], source = p[3],
                    ping = p[1].toIntOrNull() ?: Node.PING_UNTESTED, pingAt = p[2].toLongOrNull() ?: 0L,
                    okAt = p.getOrNull(12)?.toLongOrNull() ?: 0L, okDelay = p.getOrNull(13)?.toIntOrNull() ?: 0,
                    badAt = p.getOrNull(14)?.toLongOrNull() ?: 0L, cdn = p.getOrNull(15) == "1",
                )
            )
        }
        return out
    }

    private fun saveFile(name: String, nodes: List<Node>) {
        val tmp = File(dir, "$name.tmp")
        tmp.bufferedWriter().use { w ->
            for (n in nodes) {
                w.append(n.country).append('\t').append(n.ping.toString()).append('\t').append(n.pingAt.toString()).append('\t')
                    .append(clean(n.source)).append('\t').append(n.proto).append('\t').append(clean(n.host)).append('\t')
                    .append(n.port.toString()).append('\t').append(clean(n.transport)).append('\t').append(clean(n.security)).append('\t')
                    .append(n.key).append('\t').append(clean(n.name)).append('\t').append(clean(n.link)).append('\t')
                    .append(n.okAt.toString()).append('\t').append(n.okDelay.toString()).append('\t').append(n.badAt.toString()).append('\t').append(if (n.cdn) "1" else "0").append('\n')
            }
        }
        tmp.renameTo(File(dir, name))
    }

    private fun loadSubs(): List<Sub> {
        val arr = try { Json.parse(Prefs.getString("subs", "[]")) as? List<*> } catch (e: Exception) { null } ?: return emptyList()
        return arr.mapNotNull { o ->
            @Suppress("UNCHECKED_CAST")
            val m = o as? Map<String, Any?> ?: return@mapNotNull null
            Sub(m.str("id"), m.str("name"), m.str("url"), (m["updatedAt"] as? Number)?.toLong() ?: 0L, m.int("count"))
        }
    }

    private fun saveSubs(list: List<Sub>) {
        subs.value = list
        Prefs.putString("subs", Json.write(list.map { mapOf("id" to it.id, "name" to it.name, "url" to it.url, "updatedAt" to it.updatedAt, "count" to it.count) }))
    }

    suspend fun saveFree() = ioMutex.withLock { saveFile("free.txt", free.value) }
    suspend fun saveMine() = ioMutex.withLock { saveFile("mine.txt", mine.value) }

    private fun touch() {
        free.value = free.value.toList()
        mine.value = mine.value.toList()
        warp.value = warp.value?.copy()
    }

    // ------------------------------------------------------------------ free servers

    fun freeAge(): Long = System.currentTimeMillis() - Prefs.getLong("freeUpdatedAt")

    private val refreshMutex = Mutex()

    @Volatile
    private var downloaded = false

    /** Downloads the free lists; the speed sample then runs in the background. */
    suspend fun refreshFree(force: Boolean = false): Int {
        val n = refreshMutex.withLock {
            downloaded = false
            refreshFreeLocked(force)
        }
        if (downloaded) {
            downloaded = false
            scope.launch { pingSample() }
        }
        return n
    }

    private suspend fun refreshFreeLocked(force: Boolean): Int = withContext(Dispatchers.IO) {
        if (!force && free.value.isNotEmpty() && freeAge() < FREE_TTL) return@withContext free.value.size
        // a refresh that just finished (e.g. started by the app launch) is good enough
        if (force && free.value.isNotEmpty() && freeAge() < 60_000) return@withContext free.value.size
        progress.value = Progress(true, "تحميل السيرفرات المجانية…", 0, FreeSources.ALL.size)
        val done = AtomicInteger(0)
        val results = coroutineScope {
            FreeSources.ALL.map { src ->
                async {
                    val text = try { Http.getWithMirror(src.url, 25000) } catch (e: Exception) {
                        Log.w(TAG, "source ${src.id} failed: ${e.message}"); ""
                    }
                    val nodes = if (text.isEmpty()) emptyList() else LinkParser.parseMany(text, "free:${src.id}")
                    progress.value = Progress(true, "تحميل السيرفرات المجانية…", done.incrementAndGet(), FreeSources.ALL.size)
                    nodes
                }
            }.awaitAll()
        }
        val previous = free.value.associateBy { it.key }
        val merged = LinkedHashMap<String, Node>()
        // round-robin across sources so one huge list does not crowd out the others
        val iters = results.map { it.iterator() }
        var any = true
        while (any && merged.size < FREE_MAX) {
            any = false
            for (it in iters) {
                if (it.hasNext()) {
                    any = true
                    val n = it.next()
                    if (merged.containsKey(n.key)) continue
                    val old = previous[n.key]
                    n.country = Countries.fromName(n.name).ifEmpty { old?.country ?: "" }
                    if (old != null) { n.ping = old.ping; n.pingAt = old.pingAt; n.okAt = old.okAt; n.okDelay = old.okDelay; n.badAt = old.badAt; n.cdn = old.cdn; if (old.okAt > 0) n.country = old.country }
                    merged[n.key] = n
                }
            }
        }
        if (merged.isEmpty()) {
            progress.value = Progress()
            lastError.value = "تعذّر تحميل السيرفرات المجانية. تحقق من الإنترنت ثم أعد المحاولة."
            return@withContext free.value.size
        }
        lastError.value = ""
        Log.i("BARQ_E2E", "FREE loaded=${merged.size} perSource=" + results.joinToString(",") { it.size.toString() })
        free.value = merged.values.toList()
        Prefs.putLong("freeUpdatedAt", System.currentTimeMillis())
        saveFree()
        progress.value = Progress()
        downloaded = true
        free.value.size
    }

    /** Pings a representative sample: up to 25 per country (best transports first) plus unknown-country nodes. */
    suspend fun pingSample() {
        val byCc = free.value.filter { !it.udpBased }.groupBy { it.country }
        val pick = ArrayList<Node>()
        for ((cc, list) in byCc) {
            val sorted = list.shuffled().sortedBy { rank(it) }
            pick.addAll(sorted.take(if (cc.isEmpty()) 300 else 25))
        }
        pingNodes(pick.take(1500), "قياس سرعة السيرفرات…")
        geoLookup(free.value)
        saveFree()
        Log.i("BARQ_E2E", "PING alive=${free.value.count { it.ping > 0 }} pinged=${pick.size.coerceAtMost(1500)} countries=${free.value.filter { it.ping > 0 }.groupBy { it.country }.size}")
    }

    private fun rank(n: Node): Int = when {
        n.security == "reality" -> 0
        n.security == "tls" -> 1
        n.proto == "shadowsocks" -> 2
        else -> 3
    }

    // ------------------------------------------------------------------ ping

    private fun tcpPing(n: Node, timeout: Int): Int {
        return try {
            val addr = InetAddress.getByName(n.host)
            addr.hostAddress?.let { resolved[n.host] = it; n.cdn = Countries.isCdnIp(it) }
            Socket().use { s ->
                protector?.invoke(s)
                val t0 = System.nanoTime()
                s.connect(InetSocketAddress(addr, n.port), timeout)
                ((System.nanoTime() - t0) / 1_000_000).toInt().coerceAtLeast(1)
            }
        } catch (e: Exception) {
            Node.PING_FAILED
        }
    }

    suspend fun pingNodes(nodes: List<Node>, label: String = "قياس السرعة…", timeout: Int = 2500, concurrency: Int = 80) {
        val list = nodes.filter { !it.udpBased }.distinctBy { it.key }
        if (list.isEmpty()) return
        val done = AtomicInteger(0)
        progress.value = Progress(true, label, 0, list.size)
        val sem = Semaphore(concurrency)
        coroutineScope {
            list.map { n ->
                async(pingDispatcher) {
                    sem.withPermit {
                        n.ping = tcpPing(n, timeout)
                        n.pingAt = System.currentTimeMillis()
                        val d = done.incrementAndGet()
                        if (d % 20 == 0 || d == list.size) {
                            progress.value = Progress(true, label, d, list.size)
                            touch()
                        }
                    }
                }
            }.awaitAll()
        }
        progress.value = Progress()
        touch()
    }

    // ------------------------------------------------------------------ geo

    /** Country for servers that did not declare one: CDN ranges → ZZ, others via ip-api.com batch. */
    suspend fun geoLookup(nodes: List<Node>) = withContext(Dispatchers.IO) {
        val unknown = nodes.filter { it.country.isEmpty() && it.ping > 0 }
        if (unknown.isEmpty()) return@withContext
        val ipOf = HashMap<String, String>()
        for (n in unknown) {
            val ip = resolved[n.host] ?: if (n.host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) n.host else null
            if (ip == null) continue
            if (Countries.isCdnIp(ip)) n.country = Countries.CDN else ipOf[n.key] = ip
        }
        val ips = ipOf.values.distinct().filter { !it.contains(':') }.take(400)
        val ccOf = HashMap<String, String>()
        for (chunk in ips.chunked(100)) {
            try {
                val (code, body) = Http.post("http://ip-api.com/batch?fields=status,countryCode,query", Json.write(chunk), timeoutMs = 15000)
                if (code != 200) break
                (Json.parse(body) as? List<*>)?.forEach { o ->
                    @Suppress("UNCHECKED_CAST")
                    val m = o as? Map<String, Any?> ?: return@forEach
                    if (m.str("status") == "success") ccOf[m.str("query")] = m.str("countryCode")
                }
            } catch (e: Exception) {
                Log.w(TAG, "geo lookup failed: ${e.message}")
                break
            }
        }
        for (n in unknown) {
            val ip = ipOf[n.key] ?: continue
            ccOf[ip]?.takeIf { it.length == 2 }?.let { n.country = it }
        }
        touch()
    }

    // ------------------------------------------------------------------ my servers

    /** Adds share links / WireGuard conf / subscription text. Returns how many new servers were added. */
    suspend fun addManual(text: String): Int = withContext(Dispatchers.IO) {
        val parsed = LinkParser.parseMany(text, "manual")
        addMine(parsed)
    }

    private suspend fun addMine(nodes: List<Node>): Int {
        val existing = mine.value.map { it.key }.toHashSet()
        val fresh = nodes.filter { existing.add(it.key) }
        fresh.forEach { it.country = Countries.fromName(it.name) }
        if (fresh.isEmpty()) return 0
        mine.value = mine.value + fresh
        saveMine()
        scope.launch { pingNodes(fresh, "قياس سرعة سيرفراتك…"); geoLookup(fresh); saveMine() }
        return fresh.size
    }

    suspend fun addSubscription(url: String, name: String): Result<Int> = withContext(Dispatchers.IO) {
        val id = System.currentTimeMillis().toString(36)
        val sub = Sub(id, name.ifBlank { url.substringAfter("://").substringBefore('/') }, url.trim(), 0L, 0)
        saveSubs(subs.value + sub)
        updateSubscription(id)
    }

    suspend fun updateSubscription(id: String): Result<Int> = withContext(Dispatchers.IO) {
        val sub = subs.value.firstOrNull { it.id == id } ?: return@withContext Result.failure(IllegalArgumentException("not found"))
        try {
            progress.value = Progress(true, "تحديث الاشتراك ${sub.name}…", 0, 1)
            val text = Http.getWithMirror(sub.url, 25000)
            val nodes = LinkParser.parseMany(text, "sub:$id")
            if (nodes.isEmpty()) throw IllegalStateException("لا توجد سيرفرات صالحة في الرابط")
            val prev = mine.value.filter { it.source == "sub:$id" }.associateBy { it.key }
            nodes.forEach { n ->
                n.country = Countries.fromName(n.name).ifEmpty { prev[n.key]?.country ?: "" }
                prev[n.key]?.let { n.ping = it.ping; n.pingAt = it.pingAt; n.okAt = it.okAt; n.okDelay = it.okDelay; n.badAt = it.badAt }
            }
            mine.value = mine.value.filter { it.source != "sub:$id" } + nodes
            saveMine()
            saveSubs(subs.value.map { if (it.id == id) it.copy(updatedAt = System.currentTimeMillis(), count = nodes.size) else it })
            progress.value = Progress()
            scope.launch { pingNodes(nodes, "قياس سرعة الاشتراك…"); geoLookup(nodes); saveMine() }
            Result.success(nodes.size)
        } catch (e: Exception) {
            progress.value = Progress()
            Result.failure(e)
        }
    }

    suspend fun deleteSubscription(id: String) {
        saveSubs(subs.value.filter { it.id != id })
        mine.value = mine.value.filter { it.source != "sub:$id" }
        saveMine()
    }

    suspend fun deleteNode(key: String) {
        mine.value = mine.value.filter { it.key != key }
        saveMine()
    }

    /** Remembers which servers the core verified (or failed) so the next connection tries good ones first. */
    fun recordResults(results: List<Pair<Node, Int>>) {
        val now = System.currentTimeMillis()
        for ((n, delay) in results) {
            if (delay > 0) { n.okAt = now; n.okDelay = delay } else n.badAt = now
        }
        touch()
        scope.launch { saveFree(); saveMine() }
    }

    /** The exit country measured through a server is the truth; it overrides what the server name claimed. */
    fun recordExitCountry(n: Node, cc: String) {
        if (cc.length != 2 || n.source == "warp" || n.country == cc) return
        n.country = cc
        touch()
        scope.launch { saveFree(); saveMine() }
    }

    fun setWarp(link: String?) {
        Prefs.putString("warpLink", link ?: "")
        warp.value = link?.let { LinkParser.parse(it)?.node?.copy(source = "warp") }
    }

    // ------------------------------------------------------------------ queries

    data class CountryRow(val cc: String, val count: Int, val alive: Int, val best: Int)

    fun countries(nodes: List<Node>): List<CountryRow> =
        nodes.groupBy { it.country }.map { (cc, l) ->
            val alive = l.filter { it.ping > 0 }
            CountryRow(cc, l.size, alive.size, alive.minOfOrNull { it.ping } ?: 0)
        }.sortedWith(compareBy<CountryRow> { if (it.cc.isEmpty() || it.cc == Countries.CDN) 1 else 0 }.thenByDescending { it.alive }.thenByDescending { it.count })
}
