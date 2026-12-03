package com.ali.barq.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ali.barq.core.Vpn

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, highlight: Boolean = false, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    var m = modifier
        .clip(shape)
        .background(if (highlight) C.Card2 else C.Card)
        .border(1.dp, if (highlight) C.Amber.copy(alpha = 0.6f) else C.Line.copy(alpha = 0.6f), shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Box(m.padding(14.dp)) { content() }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, color = C.Sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = modifier.padding(horizontal = 6.dp, vertical = 6.dp))
}

@Composable
fun PingChip(ms: Int, udp: Boolean = false) {
    val (label, color) = when {
        ms > 0 && ms < 300 -> "$ms ms" to C.Green
        ms >= 300 && ms < 800 -> "$ms ms" to C.Amber
        ms >= 800 -> "$ms ms" to C.Orange
        ms == 0 -> "لا يستجيب" to C.Red
        udp -> "UDP" to C.Violet
        else -> "—" to C.Sub
    }
    Text(
        label,
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun Pill(text: String, color: Color) {
    Text(
        text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun SmallButton(text: String, modifier: Modifier = Modifier, color: Color = C.Amber, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SettingSwitch(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, color = C.Sub, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF231A00), checkedTrackColor = C.Amber, uncheckedTrackColor = C.Card2, uncheckedBorderColor = C.Line),
        )
    }
}

@Composable
fun ChoiceRow(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in options) {
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) C.Amber.copy(alpha = 0.18f) else C.Card2)
                    .border(1.dp, if (on) C.Amber else C.Line, RoundedCornerShape(12.dp))
                    .clickable { onSelect(value) }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) C.Amber else C.Sub, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center, lineHeight = 15.sp)
            }
        }
    }
}

@Composable
fun RowScope.StatBox(title: String, value: String, sub: String, color: Color) {
    Panel(Modifier.weight(1f)) {
        Column {
            Text(title, color = C.Sub, fontSize = 12.sp)
            Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(sub, color = C.Sub, fontSize = 11.sp, maxLines = 1)
        }
    }
}

fun DrawScope.drawBolt(center: Offset, size: Float, brush: Brush) {
    // custom lightning bolt on a 24x24 grid
    val s = size / 24f
    val ox = center.x - 12f * s
    val oy = center.y - 12f * s
    val p = Path().apply {
        moveTo(ox + 13.5f * s, oy + 2f * s)
        lineTo(ox + 4.5f * s, oy + 13.5f * s)
        lineTo(ox + 11f * s, oy + 13.5f * s)
        lineTo(ox + 9.5f * s, oy + 22f * s)
        lineTo(ox + 19.5f * s, oy + 9.5f * s)
        lineTo(ox + 13f * s, oy + 9.5f * s)
        close()
    }
    drawPath(p, brush)
}

@Composable
fun BoltIcon(size: Dp, brush: Brush = C.boltBrush) {
    Canvas(Modifier.size(size)) { drawBolt(Offset(this.size.width / 2, this.size.height / 2), this.size.minDimension, brush) }
}

/** The big round connect button. */
@Composable
fun ConnectOrb(phase: Vpn.Phase, onClick: () -> Unit, size: Dp = 210.dp) {
    val anim = rememberInfiniteTransition(label = "orb")
    val spin by anim.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "spin")
    val pulse by anim.animateFloat(0.92f, 1.08f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "pulse")
    val connected = phase == Vpn.Phase.CONNECTED
    val busy = phase == Vpn.Phase.CONNECTING || phase == Vpn.Phase.STOPPING
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size)) {
            val r = this.size.minDimension / 2
            val c = Offset(r, r)
            if (connected) {
                drawCircle(Brush.radialGradient(listOf(C.Amber.copy(alpha = 0.35f), Color.Transparent), center = c, radius = r * pulse), radius = r * pulse, center = c)
            }
            drawCircle(C.Line.copy(alpha = 0.7f), radius = r * 0.86f, center = c, style = Stroke(width = 3.dp.toPx()))
            val inner = if (connected) Brush.linearGradient(listOf(Color(0xFF3B2A00), Color(0xFF5A3A00)), Offset(0f, 0f), Offset(r * 2, r * 2))
            else Brush.linearGradient(listOf(C.Card2, C.Card), Offset(0f, 0f), Offset(r * 2, r * 2))
            drawCircle(inner, radius = r * 0.74f, center = c)
            drawCircle(if (connected) C.Amber else C.Line, radius = r * 0.74f, center = c, style = Stroke(width = 2.dp.toPx()))
            if (busy) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(Color.Transparent, C.Amber, C.Orange), center = c),
                    startAngle = spin, sweepAngle = 110f, useCenter = false,
                    topLeft = Offset(c.x - r * 0.86f, c.y - r * 0.86f), size = Size(r * 1.72f, r * 1.72f),
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            if (connected) {
                drawArc(
                    color = C.Amber, startAngle = 0f, sweepAngle = 360f, useCenter = false,
                    topLeft = Offset(c.x - r * 0.86f, c.y - r * 0.86f), size = Size(r * 1.72f, r * 1.72f),
                    style = Stroke(width = 4.dp.toPx()),
                )
            }
            val boltBrush = if (connected || busy) C.boltBrush else Brush.linearGradient(listOf(C.Sub, C.Sub.copy(alpha = 0.7f)))
            drawBolt(c, r * 0.8f, boltBrush)
        }
    }
}
