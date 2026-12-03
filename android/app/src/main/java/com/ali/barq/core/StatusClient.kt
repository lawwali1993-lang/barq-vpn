package com.ali.barq.core

import android.util.Log
import com.ali.barq.data.ConfigBuilder
import io.nekohasekai.libbox.CommandClient
import io.nekohasekai.libbox.CommandClientHandler
import io.nekohasekai.libbox.CommandClientOptions
import io.nekohasekai.libbox.ConnectionEvents
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LogIterator
import io.nekohasekai.libbox.OutboundGroupIterator
import io.nekohasekai.libbox.StatusMessage
import io.nekohasekai.libbox.StringIterator

/** Subscribes to traffic and url-test results from the running core. */
class StatusClient : CommandClientHandler {
    private var client: CommandClient? = null

    fun connect() {
        disconnect()
        val options = CommandClientOptions()
        options.addCommand(Libbox.CommandStatus)
        options.addCommand(Libbox.CommandGroup)
        if (com.ali.barq.BuildConfig.E2E) options.addCommand(Libbox.CommandLog)
        options.statusInterval = 1_000_000_000L
        val c = CommandClient(this, options)
        try {
            c.connect()
            client = c
        } catch (e: Exception) {
            Log.w("StatusClient", "connect failed", e)
        }
    }

    fun disconnect() {
        client?.let { runCatching { it.disconnect() } }
        client = null
    }

    fun urlTest() {
        val c = client ?: return
        Thread { runCatching { c.urlTest(ConfigBuilder.GROUP_TAG) } }.start()
    }

    override fun connected() {}

    override fun disconnected(message: String?) {}

    override fun setDefaultLogLevel(level: Int) {}

    override fun clearLogs() {}

    override fun writeLogs(messageList: LogIterator?) {
        val it = messageList ?: return
        while (it.hasNext()) {
            val e = it.next() ?: continue
            Log.i("BARQ_CORE", e.message ?: "")
        }
    }

    override fun writeStatus(message: StatusMessage?) {
        val m = message ?: return
        Vpn.traffic.value = Vpn.Traffic(m.uplink, m.downlink, m.uplinkTotal, m.downlinkTotal, m.connectionsOut)
    }

    override fun writeGroups(message: OutboundGroupIterator?) {
        val it = message ?: return
        while (it.hasNext()) {
            val g = it.next() ?: continue
            if (g.tag != ConfigBuilder.GROUP_TAG) continue
            val list = ArrayList<Vpn.Item>()
            val items = g.items
            while (items.hasNext()) {
                val item = items.next() ?: continue
                if (item.tag == ConfigBuilder.GUARD_TAG) continue
                list.add(Vpn.Item(item.tag, Vpn.tagMap[item.tag], item.urlTestDelay, item.urlTestTime > 0))
            }
            Vpn.items.value = list
            Vpn.selected.value = g.selected ?: ""
        }
    }

    override fun initializeClashMode(modeList: StringIterator?, currentMode: String?) {}

    override fun updateClashMode(newMode: String?) {}

    override fun writeConnectionEvents(events: ConnectionEvents?) {}
}
