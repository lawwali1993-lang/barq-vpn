package com.ali.barq.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ali.barq.core.Prefs
import com.ali.barq.data.Countries
import com.ali.barq.data.ServerStore
import kotlinx.coroutines.launch

@Composable
fun LocationsScreen(onChoose: (String) -> Unit) {
    val free by ServerStore.free.collectAsState()
    val progress by ServerStore.progress.collectAsState()
    val lastError by ServerStore.lastError.collectAsState()
    val warp by ServerStore.warp.collectAsState()
    val prefs by Prefs.state.collectAsState()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }

    val rows = remember(free) { ServerStore.countries(free) }
    val filtered = rows.filter { r ->
        query.isBlank() || Countries.nameAr(r.cc).contains(query.trim()) || r.cc.equals(query.trim(), true)
    }
    val totalAlive = free.count { it.ping > 0 }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("اختر الموقع", color = C.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(4.dp))
            Text("${free.size} سيرفر مجاني · $totalAlive يستجيب الآن", color = C.Sub, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("⟳ تحديث القائمة", Modifier.weight(1f)) { scope.launch { ServerStore.refreshFree(force = true) } }
                SmallButton("📶 فحص السرعة", Modifier.weight(1f), color = C.Cyan) { scope.launch { ServerStore.pingSample() } }
            }
            if (progress.active) {
                Spacer(Modifier.height(8.dp))
                Text("${progress.label} ${progress.done}/${progress.total}", color = C.Cyan, fontSize = 12.sp)
                LinearProgressIndicator(
                    progress = { if (progress.total > 0) progress.done.toFloat() / progress.total else 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = C.Amber, trackColor = C.Card2,
                )
            }
            if (lastError.isNotBlank()) Text(lastError, color = C.Red, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }

        item {
            LocRow(
                emoji = "⚡", title = "الأسرع تلقائياً", subtitle = "كل الدول — يختار برق أسرع سيرفر يعمل",
                selected = prefs.selection == "free:auto", trailing = null,
            ) { onChoose("free:auto") }
        }
        item {
            LocRow(
                emoji = "☁️", title = "Cloudflare WARP",
                subtitle = if (warp == null) "فتح المحجوب بسرعة وثبات (لا يغيّر الدولة) — يُنشأ حساب مجاني تلقائياً" else "فتح المحجوب بسرعة وثبات (لا يغيّر الدولة)",
                selected = prefs.selection == "warp", trailing = null,
            ) { onChoose("warp") }
        }

        item {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("ابحث عن دولة…", color = C.Sub) },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Amber, unfocusedBorderColor = C.Line, focusedTextColor = C.Text, unfocusedTextColor = C.Text, cursorColor = C.Amber),
            )
            SectionTitle("الدول")
        }

        if (free.isEmpty() && !progress.active) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Text("لا توجد قائمة بعد. اضغط «تحديث القائمة» لتحميل السيرفرات المجانية.", color = C.Sub, fontSize = 14.sp)
                }
            }
        }

        items(filtered, key = { "cc_" + it.cc }) { r ->
            val sub = buildString {
                append("${r.count} سيرفر")
                if (r.alive > 0) append(" · ${r.alive} يستجيب")
                if (r.cc == Countries.CDN) append(" · الموقع الفعلي يظهر بعد الاتصال")
            }
            LocRow(
                emoji = Countries.flag(r.cc), title = Countries.nameAr(r.cc), subtitle = sub,
                selected = prefs.selection == "free:${r.cc}",
                trailing = { if (r.best > 0) PingChip(r.best) },
            ) { onChoose("free:${r.cc}") }
        }

        item {
            Spacer(Modifier.height(10.dp))
            Text(
                "⚠️ السيرفرات المجانية عامة يديرها متطوعون مجهولون: ممتازة لفتح المحجوب وتغيير الموقع، لكن لا تستخدمها لتسجيل الدخول للحسابات الحساسة أو البنوك. لأقصى أمان استخدم سيرفرك الخاص من تبويب «سيرفراتي».",
                color = C.Sub, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(4.dp),
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
fun LocRow(emoji: String, title: String, subtitle: String, selected: Boolean, trailing: (@Composable () -> Unit)?, onClick: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), onClick = onClick, highlight = selected) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, fontSize = 28.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(subtitle, color = C.Sub, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2)
            }
            if (trailing != null) trailing()
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Text("✓", color = C.Amber, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
