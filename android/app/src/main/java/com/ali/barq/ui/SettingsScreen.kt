package com.ali.barq.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ali.barq.core.Prefs
import com.ali.barq.core.Vpn
import com.ali.barq.core.Warp
import com.ali.barq.data.ServerStore
import io.nekohasekai.libbox.Libbox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(onOpenApps: () -> Unit) {
    val ctx = LocalContext.current
    val p by Prefs.state.collectAsState()

    fun change(block: android.content.SharedPreferences.Editor.() -> Unit) {
        Prefs.edit(block)
        Vpn.reload(ctx)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("الإعدادات", color = C.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(4.dp))

        SectionTitle("التطبيقات التي تمر عبر الـVPN")
        Panel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ChoiceRow(listOf("off" to "كل التطبيقات", "include" to "المحددة فقط", "exclude" to "الكل عدا المحددة"), p.perAppMode) { v ->
                    change { putString("perAppMode", v) }
                }
                if (p.perAppMode != "off") {
                    SmallButton("اختيار التطبيقات (${p.perAppList.size})", Modifier.fillMaxWidth(), onClick = onOpenApps)
                }
            }
        }

        SectionTitle("فتح المحجوب والخصوصية")
        Panel(Modifier.fillMaxWidth()) {
            Column {
                Text("خادم DNS المشفّر (عبر الـVPN)", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
                ChoiceRow(listOf("cloudflare" to "Cloudflare", "google" to "Google", "quad9" to "Quad9", "adguard" to "AdGuard"), p.remoteDns) { v ->
                    change { putString("remoteDns", v) }
                }
                Spacer(Modifier.height(6.dp))
                SettingSwitch("تقسيم TLS لتجاوز الفلترة", "يجزّئ رسالة TLS الأولى لتفادي حجب الـSNI. فعّله إذا كانت السيرفرات لا تتصل.", p.tlsFragment) { v -> change { putBoolean("tlsFragment", v) } }
                SettingSwitch("حظر الإعلانات", "يمنع أشهر خوادم الإعلانات والتتبع", p.blockAds) { v -> change { putBoolean("blockAds", v) } }
                SettingSwitch("حظر QUIC", "يجبر يوتيوب والمتصفح على TCP — أثبت مع سيرفرات لا تدعم UDP جيداً", p.blockQuic) { v -> change { putBoolean("blockQuic", v) } }
                SettingSwitch("دعم IPv6", "اتركه مطفأً إن لم تكن شبكتك تدعمه", p.ipv6) { v -> change { putBoolean("ipv6", v) } }
            }
        }

        SectionTitle("التوجيه")
        Panel(Modifier.fillMaxWidth()) {
            Column {
                SettingSwitch("الشبكة المحلية مباشرة", "الراوتر والطابعات والأجهزة المنزلية بدون VPN", p.bypassLan) { v -> change { putBoolean("bypassLan", v) } }
                SettingSwitch("المواقع العراقية مباشرة", "نطاقات ‎.iq‎ تعمل بدون VPN (أسرع للمواقع المحلية)", p.bypassIraq) { v -> change { putBoolean("bypassIraq", v) } }
            }
        }

        SectionTitle("الاتصال التلقائي")
        Panel(Modifier.fillMaxWidth()) {
            Column {
                Text("عدد السيرفرات التي تُختبر معاً", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text("أكثر = فرصة أعلى لإيجاد سيرفر ممتاز، أقل = اتصال أخف", color = C.Sub, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                ChoiceRow(listOf("10" to "10", "25" to "25", "35" to "35", "50" to "50"), p.groupSize.toString()) { v ->
                    change { putInt("groupSize", v.toInt()) }
                }
                Spacer(Modifier.height(6.dp))
                SettingSwitch("الاتصال عند تشغيل الهاتف", null, p.autoBoot) { v -> Prefs.edit { putBoolean("autoBoot", v) } }
                Spacer(Modifier.height(6.dp))
                Text("منفذ WARP", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                val eps = listOf("auto") + Warp.ENDPOINTS
                ChoiceRow(listOf("auto" to "تلقائي", eps[2] to "بديل 1", eps[4] to "بديل 2", eps[5] to "بديل 3"), p.warpEndpoint) { v ->
                    change { putString("warpEndpoint", v) }
                }
                Spacer(Modifier.height(8.dp))
                SmallButton("إعادة إنشاء حساب WARP", Modifier.fillMaxWidth(), color = C.Cyan) {
                    ServerStore.setWarp(null)
                    toast(ctx, "سيُنشأ حساب جديد عند الاتصال بـWARP")
                }
            }
        }

        SectionTitle("الحماية")
        Panel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "لمنع أي تسريب عند انقطاع الـVPN: افتح إعدادات الـVPN في النظام ← برق ← فعّل «VPN دائم التشغيل» و«حظر الاتصالات بدون VPN».",
                    color = C.Sub, fontSize = 13.sp, lineHeight = 19.sp,
                )
                SmallButton("فتح إعدادات VPN في النظام", Modifier.fillMaxWidth()) {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                }
                SmallButton("استثناء برق من توفير البطارية", Modifier.fillMaxWidth(), color = C.Cyan) {
                    requestIgnoreBattery(ctx)
                }
            }
        }

        SectionTitle("حول")
        Panel(Modifier.fillMaxWidth()) {
            Column {
                Text("برق VPN ⚡", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                val core = remember { runCatching { Libbox.version() }.getOrDefault("?") }
                Text("المحرك: sing-box $core", color = C.Sub, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@SuppressLint("BatteryLife")
private fun requestIgnoreBattery(ctx: android.content.Context) {
    val pm = ctx.getSystemService(PowerManager::class.java)
    if (pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
        toast(ctx, "برق مستثنى بالفعل من توفير البطارية")
        return
    }
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))
    }
}

data class AppEntry(val pkg: String, val label: String, val system: Boolean)

@Composable
fun AppsPicker(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val p by Prefs.state.collectAsState()
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(p.perAppList) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { it.packageName != ctx.packageName }
                .map { AppEntry(it.packageName, pm.getApplicationLabel(it).toString(), (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0) }
                .sortedBy { it.label.lowercase() }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("اختيار التطبيقات", color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                Text(if (p.perAppMode == "include") "المحددة فقط تمر عبر الـVPN" else "المحددة لا تمر عبر الـVPN", color = C.Sub, fontSize = 12.sp)
            }
            SmallButton("حفظ (${chosen.size})") {
                Prefs.edit { putStringSet("perAppList", chosen) }
                Vpn.reload(ctx)
                onDone()
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Field(query, { query = it }, "بحث…")
            SettingSwitch("إظهار تطبيقات النظام", null, showSystem) { showSystem = it }
        }
        val list = apps
        if (list == null) {
            Row(Modifier.fillMaxWidth().padding(30.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(color = C.Amber) }
        } else {
            val shown = list.filter { (showSystem || !it.system || it.pkg in chosen) && (query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true)) }
                .sortedByDescending { it.pkg in chosen }
            LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                items(shown, key = { it.pkg }) { a ->
                    val on = a.pkg in chosen
                    Row(
                        Modifier.fillMaxWidth().clickable { chosen = if (on) chosen - a.pkg else chosen + a.pkg }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, onCheckedChange = { chosen = if (on) chosen - a.pkg else chosen + a.pkg }, colors = CheckboxDefaults.colors(checkedColor = C.Amber, uncheckedColor = C.Sub))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.label, color = C.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(a.pkg, color = C.Sub, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    HorizontalDivider(color = C.Line.copy(alpha = 0.4f))
                }
            }
        }
    }
}
