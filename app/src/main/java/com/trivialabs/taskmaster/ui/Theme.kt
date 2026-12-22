package com.trivialabs.taskmaster.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Dark = darkColorScheme(
    primary = Color(0xFF8AB4F8), onPrimary = Color(0xFF00305F),
    primaryContainer = Color(0xFF1B3A66), onPrimaryContainer = Color(0xFFD6E4FF),
    secondaryContainer = Color(0xFF2B4A73), onSecondaryContainer = Color(0xFFD6E4FF),
    tertiary = Color(0xFFCDA9FF),
    background = Color(0xFF0F1115), surface = Color(0xFF0F1115),
    surfaceContainerLow = Color(0xFF171A20), surfaceContainerHigh = Color(0xFF21252D),
)
private val Light = lightColorScheme(
    primary = Color(0xFF1B6EF3), onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E5FF), onPrimaryContainer = Color(0xFF001B3F),
    secondaryContainer = Color(0xFFCFDFFF), onSecondaryContainer = Color(0xFF001B3F),
    tertiary = Color(0xFF7A4DD8),
    background = Color(0xFFF6F8FC), surface = Color(0xFFF6F8FC),
    surfaceContainerLow = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFE9EDF5),
)

@Composable
fun TaskMasterTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
