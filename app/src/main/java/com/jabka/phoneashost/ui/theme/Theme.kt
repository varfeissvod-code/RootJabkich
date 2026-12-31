package com.jabka.phoneashost.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Яркая, насыщенная палитра в духе аниме-UI: сакура-розовый + бирюзовый неон.
val SakuraPink = Color(0xFFFF7FB0)
val SakuraPinkDark = Color(0xFFB0366A)
val NeonTeal = Color(0xFF3FD6C9)
val DeepNight = Color(0xFF14101C)
val NightSurface = Color(0xFF1F1830)
val MoonWhite = Color(0xFFFFF6FA)

private val AnimeDarkScheme = darkColorScheme(
    primary = SakuraPink,
    onPrimary = Color(0xFF3A0A20),
    secondary = NeonTeal,
    onSecondary = Color(0xFF002A26),
    background = DeepNight,
    onBackground = MoonWhite,
    surface = NightSurface,
    onSurface = MoonWhite,
    error = Color(0xFFFF6B6B),
)

private val AnimeLightScheme = lightColorScheme(
    primary = SakuraPinkDark,
    onPrimary = Color.White,
    secondary = Color(0xFF1F9E92),
    onSecondary = Color.White,
    background = Color(0xFFFFF6FA),
    onBackground = Color(0xFF221426),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF221426),
    error = Color(0xFFD1314B),
)

@Composable
fun PhoneAsHostTheme(useDark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (useDark) AnimeDarkScheme else AnimeLightScheme,
        content = content,
    )
}
