package com.aiassist.wechat.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF9D8CFF),
    onPrimary = Color.White,
    secondary = Color(0xFF55C7FF),
    tertiary = Color(0xFFFF76B8),
    background = Color(0xFF08080E),
    surface = Color(0xFF18152A),
    surfaceContainerHigh = Color(0xFF24203B),
    onSurface = Color(0xFFF7F5FF),
    onSurfaceVariant = Color(0xFFAAA5BD),
    outline = Color(0xFF58516F)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF007AFF),
    onPrimary = Color.White,
    secondary = Color(0xFF059669),
    tertiary = Color(0xFFB45309),
    background = Color.White,
    surface = Color.White,
    surfaceContainerHigh = Color(0xFFF7F8FA),
    onSurface = Color(0xFF111827),
    onSurfaceVariant = Color(0xFF62666D),
    outline = Color(0xFF9CA3AF)

    /* Other default colors to override
    background = Color(0xFFFFFBFE),
    surface = Color(0xFFFFFBFE),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onTertiary = Color.White,
    onBackground = Color(0xFF1C1B1F),
    onSurface = Color(0xFF1C1B1F),
    */
)

private val Soft3DColorScheme = lightColorScheme(
    primary = Color(0xFF7659D6),
    onPrimary = Color.White,
    secondary = Color(0xFF2F9C78),
    tertiary = Color(0xFFC87936),
    background = Color(0xFFF2ECFF),
    surface = Color(0xFFF8F5FF),
    surfaceContainerHigh = Color(0xFFECE5FF),
    onSurface = Color(0xFF252039),
    onSurfaceVariant = Color(0xFF726C84),
    outline = Color(0xFF9D93B8)
)

@Composable
fun WechatAIAssistTheme(
    darkTheme: Boolean = true,
    soft3dTheme: Boolean = false,
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        soft3dTheme -> Soft3DColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
