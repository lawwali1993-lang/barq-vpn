package com.ali.barq.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ali.barq.core.Connector
import com.ali.barq.core.Format
import com.ali.barq.core.Prefs
import com.ali.barq.core.Vpn
import com.ali.barq.data.Countries
import com.ali.barq.data.ServerStore
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(onToggle: () -> Unit, onPickLocation: () -> Unit) {
    val phase by Vpn.phase.collectAsState()
    val message by Vpn.message.collectAsState()
    val error by Vpn.error.collectAsState()
    val startedAt by Vpn.startedAt.collectAsState()
    val traffic by Vpn.traffic.collectAsState()
    val items by Vpn.items.collectAsState()
    val selectedTag by Vpn.selected.collectAsState()
    val exit by Vpn.exit.collectAsState()
    val prefs by Prefs.state.collectAsState()
    val progress by ServerStore.progress.collectAsState()

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(phase) {
        while (phase == Vpn.Phase.CONNECTED) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BoltIcon(26.dp)
            Spacer(Modifier.width(6.dp))
            Text("برق VPN", color = C.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.weight(1f))
            when (phase) {
                Vpn.Phase.CONNECTED -> Pill("● متصل", C.Green)
                Vpn.Phase.CONNECTING -> Pill("● جاري الاتصال", C.Amber)
                Vpn.Phase.STOPPING -> Pill("● جاري الإيقاف", C.Orange)
                Vpn.Phase.IDLE -> Pill("● غير متصل", C.Sub)
            }
        }

        Spacer(Modifier.height(18.dp))
        ConnectOrb(phase, onToggle)
        Spacer(Modifier.height(10.dp))

        val title = when (phase) {
            Vpn.Phase.IDLE -> "اضغط للاتصال"
            Vpn.Phase.CONNECTING -> "جاري الاتصال…"
            Vpn.Phase.CONNECTED -> "متصل بأمان"
            Vpn.Phase.STOPPING -> "جاري قطع الاتصال…"
        }
        Text(title, color = if (phase == Vpn.Phase.CONNECTED) C.Amber else C.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (phase == Vpn.Phase.CONNECTED && startedAt > 0) {
            Text(Format.duration(now - startedAt), color = C.Sub, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        val info = message.ifBlank { if (progress.active) "${progress.label} ${progress.done}/${progress.total}" else "" }
        if (info.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(info, color = C.Cyan, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        if (error.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(error, color = C.Red, fontSize = 13.sp, textAlign = TextAlign.Center)
        }

        Spacer(Modifier.height(16.dp))

        // location selector
        Panel(Modifier.fillMaxWidth(), onClick = onPickLocation) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val sel = prefs.selection
                val big = when {
                    sel == "warp" -> "☁️"
                    sel == "free:auto" -> "⚡"
                    sel.startsWith("free:") -> Countries.flag(sel.removePrefix("free:"))
                    else -> "⭐"
                }
                Text(big, fontSize = 30.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("الموقع", color = C.Sub, fontSize = 12.sp)
                    Text(Connector.selectionLabel(sel), color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Pill("تغيير", C.Amber)
            }
        }

        if (phase == Vpn.Phase.CONNECTED || phase == Vpn.Phase.CONNECTING) {
            Spacer(Modifier.height(10.dp))
            val sel = items.firstOrNull { it.tag == selectedTag && it.delay > 0 }
                ?: items.filter { it.delay > 0 }.minByOrNull { it.delay }
                ?: items.firstOrNull { it.tag == selectedTag }
            val working = items.count { it.delay > 0 }
            Panel(Modifier.fillMaxWidth()) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("السيرفر الحالي", color = C.Sub, fontSize = 12.sp)
                            Text(
                                sel?.node?.let { (if (it.country.isNotEmpty()) Countries.flag(it.country) + " " else "") + it.name } ?: "…",
                                color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                (sel?.node?.protoLabel ?: "") + if (items.isNotEmpty()) "  ·  يعمل $working من ${items.size}" else "",
                                color = C.Sub, fontSize = 12.sp,
                            )
                        }
                        if (sel != null) PingChip(sel.delay)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("عنوانك الظاهر", color = C.Sub, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        val e = exit
                        if (e != null) {
                            Text("${Countries.flag(e.cc)} ${Countries.nameAr(e.cc)}  ${e.ip}", color = C.Cyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        } else {
                            Text("جاري التحقق…", color = C.Sub, fontSize = 13.sp)
                        }
                    }
                    val wanted = prefs.selection.removePrefix("free:")
                    val e2 = exit
                    if (prefs.selection.startsWith("free:") && wanted != "auto" && wanted.length == 2 && wanted != Countries.CDN && e2 != null && e2.cc.isNotEmpty() && e2.cc != wanted) {
                        Text(
                            "ℹ️ السيرفر أعلن أنه في ${Countries.nameAr(wanted)} لكن خروجك الفعلي من ${Countries.nameAr(e2.cc)}. صحّح برق تصنيفه، وجرّب «تغيير» لاختيار غيره.",
                            color = C.Sub, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBox("⬇ التحميل", Format.speed(traffic.down), "المجموع ${Format.bytes(traffic.downTotal)}", C.Cyan)
                StatBox("⬆ الرفع", Format.speed(traffic.up), "المجموع ${Format.bytes(traffic.upTotal)}", C.Amber)
            }
        } else {
            Spacer(Modifier.height(14.dp))
            Text(
                "⚡ يختبر برق عدة سيرفرات معاً ويتصل بالأسرع تلقائياً، وإذا تعطل سيرفر ينتقل لغيره دون أن تشعر.",
                color = C.Sub, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 20.sp,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
