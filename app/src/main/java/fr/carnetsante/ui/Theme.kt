package fr.carnetsante.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(primary = Color(0xFF146D61), onPrimary = Color.White,
    primaryContainer = Color(0xFFD9EDE6), onPrimaryContainer = Color(0xFF123C33), secondary = Color(0xFF6A6656),
    secondaryContainer = Color(0xFFF1EBD9), surface = Color(0xFFF9FAF6), background = Color(0xFFF9FAF6),
    surfaceVariant = Color(0xFFE8EDE7), outline = Color(0xFF76857B))
private val Dark = darkColorScheme(primary = Color(0xFF8CD5C0), primaryContainer = Color(0xFF1A5046),
    background = Color(0xFF101B17), surface = Color(0xFF101B17), surfaceVariant = Color(0xFF26362F))
@Composable fun CarnetTheme(content: @Composable () -> Unit) { MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content) }
