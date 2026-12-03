package com.ali.barq.core

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.net.VpnService
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.ali.barq.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class QsTileService : TileService() {
    private var job: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        job = CoroutineScope(Dispatchers.Main).launch {
            Vpn.phase.collect { update(it) }
        }
    }

    override fun onStopListening() {
        job?.cancel()
        job = null
        super.onStopListening()
    }

    private fun update(phase: Vpn.Phase) {
        val tile = qsTile ?: return
        tile.state = when (phase) {
            Vpn.Phase.CONNECTED -> Tile.STATE_ACTIVE
            Vpn.Phase.CONNECTING, Vpn.Phase.STOPPING -> Tile.STATE_ACTIVE
            Vpn.Phase.IDLE -> Tile.STATE_INACTIVE
        }
        tile.label = "برق VPN"
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (Vpn.isActive) {
            Vpn.stop(this)
        } else if (VpnService.prepare(this) != null) {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(i)
            }
        } else {
            Vpn.start(this)
        }
    }
}
