package com.autobill.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BrandBlue = Color(0xFF2563EB)
val WeChatGreen = Color(0xFF07C160)
val AlipayBlue = Color(0xFF1677FF)
val CmbRed = Color(0xFFC81E2B)
val ManualOrange = Color(0xFFD97706)

private val Day = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFF),
    onPrimaryContainer = Color(0xFF184FC4),
    background = Color(0xFFF3F4F8),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF7F8FB),
    onBackground = Color(0xFF1B2231),
    onSurface = Color(0xFF1B2231),
    onSurfaceVariant = Color(0xFF687183),
    outline = Color(0xFFABB2C0),
    outlineVariant = Color(0xFFE4E7EF),
    error = Color(0xFFC34746)
)

private val Night = darkColorScheme(
    primary = Color(0xFFA8C7FF),
    onPrimary = Color(0xFF0C2857),
    primaryContainer = Color(0xFF1F3354),
    onPrimaryContainer = Color(0xFFB6D4FF),
    background = Color(0xFF111318),
    surface = Color(0xFF20242E),
    surfaceVariant = Color(0xFF181B22),
    onBackground = Color(0xFFF0F2F8),
    onSurface = Color(0xFFF0F2F8),
    onSurfaceVariant = Color(0xFFAAB2C2),
    outline = Color(0xFF727D91),
    outlineVariant = Color(0xFF343B49),
    error = Color(0xFFFFAAA6)
)

@Composable
fun tone(light: Long, dark: Long) = Color(if (isSystemInDarkTheme()) dark else light)

@Composable
fun CungenTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Night else Day, content = content)
}
