package com.ali.barq.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.util.Log
import com.ali.barq.BuildConfig
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.ali.barq.core.Prefs
import com.ali.barq.core.Vpn
import com.ali.barq.data.ServerStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (VpnService.prepare(this) == null) Vpn.start(this) else toast(this, "يجب السماح بإنشاء اتصال VPN")
    }
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val navTab = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        handleIntent(intent)
        lifecycleScope.launch {
            ServerStore.loaded.first { it }
            if (ServerStore.free.value.isEmpty() || ServerStore.freeAge() > 3L * 60 * 60 * 1000) {
                ServerStore.scope.launch { ServerStore.refreshFree() }
            }
        }
        setContent { BarqTheme { Root() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val cmd = intent?.getStringExtra("barq_e2e")
        if (BuildConfig.E2E && cmd != null) {
            Log.i("BARQ_E2E", "command $cmd")
            when {
                cmd.startsWith("connect:") -> { Prefs.setSelection(cmd.removePrefix("connect:")); if (Vpn.isActive) Vpn.reload(this) else connect() }
                cmd == "stop" -> Vpn.stop(this)
                cmd.startsWith("tab:") -> navTab.value = cmd.removePrefix("tab:").toIntOrNull() ?: 0
                cmd == "speed" -> ServerStore.scope.launch {
                    try {
                        val t0 = System.nanoTime()
                        val bytes = try {
                            com.ali.barq.core.Http.download("https://proof.ovh.net/files/10Mb.dat", 10_000_000)
                        } catch (e: Exception) {
                            com.ali.barq.core.Http.download("https://nbg1-speed.hetzner.com/100MB.bin", 10_000_000)
                        }
                        val sec = (System.nanoTime() - t0) / 1e9
                        Log.i("BARQ_E2E", "SPEED bytes=$bytes sec=${"%.2f".format(sec)} mbps=${"%.1f".format(bytes * 8 / sec / 1e6)}")
                    } catch (e: Exception) {
                        Log.i("BARQ_E2E", "SPEED failed ${e.message}")
                    }
                }
            }
            return
        }
        val text = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        }
        if (text.isNullOrBlank()) return
        lifecycleScope.launch {
            ServerStore.loaded.first { it }
            val n = ServerStore.addManual(text)
            toast(this@MainActivity, if (n > 0) "تمت إضافة $n سيرفر إلى «سيرفراتي»" else "لا توجد روابط جديدة صالحة")
        }
    }

    fun toggle() {
        when (Vpn.phase.value) {
            Vpn.Phase.IDLE -> connect()
            Vpn.Phase.STOPPING -> {}
            else -> Vpn.stop(this)
        }
    }

    fun connect() {
        val intent = VpnService.prepare(this)
        if (intent != null) vpnPermission.launch(intent) else Vpn.start(this)
    }

    /** Selects a location; reconnects if already connected, connects if not. */
    fun choose(sel: String) {
        Prefs.setSelection(sel)
        if (Vpn.isActive) Vpn.reload(this) else connect()
    }

    @Composable
    private fun Root() {
        val tab by navTab.collectAsState()
        var apps by remember { mutableStateOf(false) }

        BackHandler(enabled = apps || tab != 0) {
            if (apps) apps = false else navTab.value = 0
        }

        Box(Modifier.fillMaxSize().background(C.bgBrush)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Box(Modifier.weight(1f)) {
                    if (apps) {
                        AppsPicker { apps = false }
                    } else when (tab) {
                        0 -> HomeScreen(onToggle = { toggle() }, onPickLocation = { navTab.value = 1 })
                        1 -> LocationsScreen(onChoose = { choose(it); navTab.value = 0 })
                        2 -> MyServersScreen(onChoose = { choose(it); navTab.value = 0 })
                        else -> SettingsScreen(onOpenApps = { apps = true })
                    }
                }
                if (!apps) {
                    NavigationBar(containerColor = C.Card) {
                        NavItem(tab == 0, Icons.Filled.Home, "الرئيسية") { navTab.value = 0 }
                        NavItem(tab == 1, Icons.Filled.Place, "المواقع") { navTab.value = 1 }
                        NavItem(tab == 2, Icons.Filled.Star, "سيرفراتي") { navTab.value = 2 }
                        NavItem(tab == 3, Icons.Filled.Settings, "الإعدادات") { navTab.value = 3 }
                    }
                }
            }
        }
    }

    @Composable
    private fun androidx.compose.foundation.layout.RowScope.NavItem(selected: Boolean, icon: ImageVector, label: String, onClick: () -> Unit) {
        NavigationBarItem(
            selected = selected,
            onClick = onClick,
            icon = { Icon(icon, contentDescription = label) },
            label = { Text(label) },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = C.Amber,
                selectedTextColor = C.Amber,
                indicatorColor = C.Amber.copy(alpha = 0.15f),
                unselectedIconColor = C.Sub,
                unselectedTextColor = C.Sub,
            ),
        )
    }
}
