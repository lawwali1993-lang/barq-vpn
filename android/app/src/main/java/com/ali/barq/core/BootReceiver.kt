package com.ali.barq.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Prefs.s.autoBoot) return
        if (VpnService.prepare(context) != null) return
        if (Vpn.isActive) return
        try {
            Vpn.start(context)
        } catch (_: Exception) {
        }
    }
}
