/*
 * GAGE — 主题。
 * SPDX-License-Identifier: Apache-2.0
 */
package com.gage.assistant.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val GageBlue = Color(0xFF3B6FF0)
private val GageBlueDark = Color(0xFF8FAAFF)

private val DarkScheme = darkColorScheme(
    primary = GageBlueDark,
    background = Color(0xFF101216),
    surface = Color(0xFF171A20),
    surfaceVariant = Color(0xFF1E222B),
)

private val LightScheme = lightColorScheme(
    primary = GageBlue,
)

@Composable
fun GageTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkScheme else LightScheme,
        content = content,
    )
}
