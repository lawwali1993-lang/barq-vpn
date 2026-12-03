package com.ali.barq.core

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.ali.barq.data.Node
import kotlinx.coroutines.flow.MutableStateFlow

/** Shared VPN state observed by the UI, the tile and the notification. */
object Vpn {
    enum class Phase { IDLE, CONNECTING, CONNECTED, STOPPING }

    data class Traffic(val up: Long = 0, val down: Long = 0, val upTotal: Long = 0, val downTotal: Long = 0, val connections: Int = 0)
    data class Item(val tag: String, val node: Node?, val delay: Int, val tested: Boolean)
    data class Exit(val ip: String, val cc: String)

    val phase = MutableStateFlow(Phase.IDLE)
    val message = MutableStateFlow("")
    val error = MutableStateFlow("")
    val startedAt = MutableStateFlow(0L)
    val traffic = MutableStateFlow(Traffic())
    val items = MutableStateFlow<List<Item>>(emptyList())
    val selected = MutableStateFlow("")
    val exit = MutableStateFlow<Exit?>(null)
    val label = MutableStateFlow("")

    @Volatile
    var tagMap: Map<String, Node> = emptyMap()

    /** The server the url-test group is using; falls back to the fastest working one while selection catches up. */
    fun currentItem(): Item? {
        val list = items.value
        return list.firstOrNull { it.tag == selected.value && it.delay > 0 }
            ?: list.filter { it.delay > 0 }.minByOrNull { it.delay }
            ?: list.firstOrNull { it.tag == selected.value }
    }

    fun start(ctx: Context) {
        error.value = ""
        ContextCompat.startForegroundService(ctx, Intent(ctx, BoxVpnService::class.java).setAction(BoxVpnService.ACTION_START))
    }

    fun stop(ctx: Context) {
        if (phase.value == Phase.IDLE) return
        ctx.startService(Intent(ctx, BoxVpnService::class.java).setAction(BoxVpnService.ACTION_STOP))
    }

    /** Re-reads the selection/settings and reloads the core without dropping the VPN interface. */
    fun reload(ctx: Context) {
        if (phase.value == Phase.IDLE || phase.value == Phase.STOPPING) return
        ctx.startService(Intent(ctx, BoxVpnService::class.java).setAction(BoxVpnService.ACTION_RELOAD))
    }

    val isActive: Boolean get() = phase.value == Phase.CONNECTED || phase.value == Phase.CONNECTING
}
