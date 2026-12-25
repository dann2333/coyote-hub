package com.coyotehub.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object HubColors {
    val Bg = Color(0xFF090B10)
    val Surface = Color(0xFF121722)
    val SurfaceElevated = Color(0xFF1A2232)
    val Border = Color(0xFF253046)
    val Cyan = Color(0xFF00E5FF)
    val Teal = Color(0xFF26E0B8)
    val Violet = Color(0xFF9C7CFF)
    val Amber = Color(0xFFFFB74D)
    val Crimson = Color(0xFFFF455B)
    val TextPrimary = Color(0xFFEAF0FA)
    val TextSecondary = Color(0xFF94A3B8)
}

private val DarkPalette = darkColorScheme(
    primary = HubColors.Cyan,
    onPrimary = Color(0xFF031821),
    secondary = HubColors.Teal,
    onSecondary = Color(0xFF041A15),
    tertiary = HubColors.Violet,
    background = HubColors.Bg,
    onBackground = HubColors.TextPrimary,
    surface = HubColors.Surface,
    onSurface = HubColors.TextPrimary,
    surfaceVariant = HubColors.SurfaceElevated,
    onSurfaceVariant = HubColors.TextSecondary,
    error = HubColors.Crimson,
    onError = Color.White,
    outline = HubColors.Border
)

@Composable
fun CoyoteHubTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        content = content
    )
}
