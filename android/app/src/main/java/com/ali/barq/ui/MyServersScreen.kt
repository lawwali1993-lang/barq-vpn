package com.ali.barq.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ali.barq.core.Prefs
import com.ali.barq.data.Countries
import com.ali.barq.data.Node
import com.ali.barq.data.ServerStore
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MyServersScreen(onChoose: (String) -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val mine by ServerStore.mine.collectAsState()
    val subs by ServerStore.subs.collectAsState()
    val progress by ServerStore.progress.collectAsState()
    val prefs by Prefs.state.collectAsState()

    var showSub by remember { mutableStateOf(false) }
    var showText by remember { mutableStateOf(false) }
    var deleteNode by remember { mutableStateOf<Node?>(null) }
    var menuNode by remember { mutableStateOf<Node?>(null) }

    fun doImport(text: String) {
        scope.launch {
            val trimmed = text.trim()
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                val r = ServerStore.addSubscription(trimmed, "")
                toast(ctx, r.fold({ "تمت إضافة الاشتراك: $it سيرفر" }, { "فشل الاشتراك: ${it.message}" }))
            } else {
                val n = ServerStore.addManual(trimmed)
                toast(ctx, if (n > 0) "تمت إضافة $n سيرفر" else "لم يتم العثور على روابط صالحة (أو موجودة مسبقاً)")
            }
        }
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val text = result.contents
        if (!text.isNullOrBlank()) doImport(text)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("سيرفراتي", color = C.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(4.dp))
            Text("VLESS · Reality · VMess · Trojan · Shadowsocks · Hysteria2 · TUIC · WireGuard", color = C.Sub, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("📋 لصق", Modifier.weight(1f)) {
                    val t = clipboard.getText()?.text
                    if (t.isNullOrBlank()) toast(ctx, "الحافظة فارغة") else doImport(t)
                }
                SmallButton("🔗 اشتراك", Modifier.weight(1f)) { showSub = true }
                SmallButton("📷 QR", Modifier.weight(1f)) {
                    scanner.launch(ScanOptions().setPrompt("وجّه الكاميرا نحو رمز QR").setBeepEnabled(false).setOrientationLocked(false))
                }
                SmallButton("✍️ نص", Modifier.weight(1f)) { showText = true }
            }
            if (progress.active) {
                Text("${progress.label} ${progress.done}/${progress.total}", color = C.Cyan, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }

        if (mine.isEmpty()) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Text(
                        "لم تضف سيرفرات بعد.\nانسخ رابط vless:// أو vmess:// أو رابط اشتراك ثم اضغط «لصق»، أو امسح رمز QR، أو الصق ملف WireGuard في «نص».",
                        color = C.Sub, fontSize = 14.sp, lineHeight = 21.sp,
                    )
                }
            }
        } else {
            item {
                LocRow("⭐", "الأسرع من سيرفراتي", "${mine.size} سيرفر — اختيار وتبديل تلقائي", prefs.selection == "mine:auto", null) { onChoose("mine:auto") }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    SmallButton("📶 فحص سرعة الكل", Modifier.weight(1f), color = C.Cyan) {
                        scope.launch { ServerStore.pingNodes(mine, "فحص سيرفراتك…"); ServerStore.saveMine() }
                    }
                }
            }
        }

        if (subs.isNotEmpty()) {
            item { SectionTitle("الاشتراكات") }
            items(subs, key = { "sub_" + it.id }) { s ->
                Panel(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("🔗 " + s.name, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val date = if (s.updatedAt > 0) SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(s.updatedAt)) else "—"
                            Text("${s.count} سيرفر · آخر تحديث $date", color = C.Sub, fontSize = 12.sp)
                        }
                        SmallButton("تحديث") {
                            scope.launch {
                                val r = ServerStore.updateSubscription(s.id)
                                toast(ctx, r.fold({ "تم التحديث: $it سيرفر" }, { "فشل التحديث: ${it.message}" }))
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        SmallButton("حذف", color = C.Red) { scope.launch { ServerStore.deleteSubscription(s.id) } }
                    }
                }
            }
        }

        if (mine.isNotEmpty()) {
            item { SectionTitle("السيرفرات") }
            items(mine, key = { "n_" + it.key }) { n ->
                val selected = prefs.selection == "mine:${n.key}"
                Panel(Modifier.fillMaxWidth(), onClick = { onChoose("mine:${n.key}") }, highlight = selected) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (n.country.isNotEmpty()) Countries.flag(n.country) else "🖥️", fontSize = 24.sp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(n.name, color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${n.protoLabel} · ${n.transport}", color = C.Sub, fontSize = 12.sp, maxLines = 1)
                        }
                        PingChip(n.ping, n.udpBased)
                        Spacer(Modifier.width(6.dp))
                        Text("⋮", color = C.Sub, fontSize = 22.sp, modifier = Modifier.clickable { menuNode = n }.padding(horizontal = 8.dp))
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (showSub) {
        var url by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSub = false },
            containerColor = C.Card,
            title = { Text("إضافة اشتراك", color = C.Text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(url, { url = it }, "رابط الاشتراك https://…")
                    Field(name, { name = it }, "اسم (اختياري)")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showSub = false
                    scope.launch {
                        val r = ServerStore.addSubscription(url, name)
                        toast(ctx, r.fold({ "تمت إضافة الاشتراك: $it سيرفر" }, { "فشل الاشتراك: ${it.message}" }))
                    }
                }) { Text("إضافة", color = C.Amber) }
            },
            dismissButton = { TextButton(onClick = { showSub = false }) { Text("إلغاء", color = C.Sub) } },
        )
    }

    if (showText) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showText = false },
            containerColor = C.Card,
            title = { Text("إضافة من نص", color = C.Text) },
            text = { Field(text, { text = it }, "روابط (كل رابط بسطر) أو محتوى ملف WireGuard", single = false) },
            confirmButton = { TextButton(onClick = { showText = false; doImport(text) }) { Text("إضافة", color = C.Amber) } },
            dismissButton = { TextButton(onClick = { showText = false }) { Text("إلغاء", color = C.Sub) } },
        )
    }

    menuNode?.let { n ->
        AlertDialog(
            onDismissRequest = { menuNode = null },
            containerColor = C.Card,
            title = { Text(n.name, color = C.Text, maxLines = 2) },
            text = { Text("${n.protoLabel} · ${n.host}:${n.port}", color = C.Sub) },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(n.link)); toast(ctx, "تم نسخ الرابط"); menuNode = null
                }) { Text("نسخ الرابط", color = C.Amber) }
            },
            dismissButton = {
                TextButton(onClick = { deleteNode = n; menuNode = null }) { Text("حذف", color = C.Red) }
            },
        )
    }

    deleteNode?.let { n ->
        AlertDialog(
            onDismissRequest = { deleteNode = null },
            containerColor = C.Card,
            title = { Text("حذف السيرفر؟", color = C.Text) },
            text = { Text(n.name, color = C.Sub) },
            confirmButton = { TextButton(onClick = { scope.launch { ServerStore.deleteNode(n.key) }; deleteNode = null }) { Text("حذف", color = C.Red) } },
            dismissButton = { TextButton(onClick = { deleteNode = null }) { Text("إلغاء", color = C.Sub) } },
        )
    }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, single: Boolean = true) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = single,
        placeholder = { Text(hint, color = C.Sub, fontSize = 13.sp) },
        modifier = Modifier.fillMaxWidth().then(if (single) Modifier else Modifier.heightIn(min = 140.dp)),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Amber, unfocusedBorderColor = C.Line, focusedTextColor = C.Text, unfocusedTextColor = C.Text, cursorColor = C.Amber),
    )
}

fun toast(ctx: android.content.Context, msg: String) {
    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
}
