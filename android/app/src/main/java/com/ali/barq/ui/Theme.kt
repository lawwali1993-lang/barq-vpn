package com.ali.barq.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

object C {
    val Bg = Color(0xFF0B0F2A)
    val Bg2 = Color(0xFF151036)
    val Card = Color(0xFF161C42)
    val Card2 = Color(0xFF1F2756)
    val Line = Color(0xFF2B3470)
    val Text = Color(0xFFF2F4FF)
    val Sub = Color(0xFF9BA3D0)
    val Amber = Color(0xFFFFD54F)
    val Orange = Color(0xFFFF9F1C)
    val Cyan = Color(0xFF4DD0E1)
    val Green = Color(0xFF4ADE80)
    val Red = Color(0xFFFF6B6B)
    val Violet = Color(0xFF8B7CFF)

    val bgBrush = Brush.verticalGradient(listOf(Bg2, Bg, Bg))
    val boltBrush = Brush.linearGradient(listOf(Amber, Orange))
}

@Composable
fun BarqTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = C.Amber,
        onPrimary = Color(0xFF231A00),
        secondary = C.Cyan,
        background = C.Bg,
        surface = C.Card,
        onSurface = C.Text,
        onBackground = C.Text,
        surfaceVariant = C.Card2,
        onSurfaceVariant = C.Sub,
        outline = C.Line,
        error = C.Red,
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
