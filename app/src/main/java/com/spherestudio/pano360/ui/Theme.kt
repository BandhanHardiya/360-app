package com.spherestudio.pano360.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val StudioBackground = Color(0xFF0D0F12)
val StudioSurface = Color(0xFF151921)
val StudioBorder = Color(0xFF232A36)
val StudioAmber = Color(0xFFF59E0B)
val StudioTextPrimary = Color(0xFFF3F5F8)
val StudioTextSecondary = Color(0xFF9AA4B2)
val StudioEmerald = Color(0xFF10B981)
val StudioError = Color(0xFFEF4444)

private val SphereForgeColorScheme = darkColorScheme(
    primary = StudioAmber,
    onPrimary = Color(0xFF111317),
    background = StudioBackground,
    onBackground = StudioTextPrimary,
    surface = StudioSurface,
    onSurface = StudioTextPrimary,
    surfaceVariant = Color(0xFF1B212C),
    onSurfaceVariant = StudioTextSecondary,
    outline = StudioBorder,
    error = StudioError
)

@Composable
fun SphereForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SphereForgeColorScheme,
        content = content
    )
}
