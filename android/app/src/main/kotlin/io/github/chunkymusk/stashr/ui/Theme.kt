package io.github.chunkymusk.stashr.ui

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.compose.ui.platform.LocalContext
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.chunkymusk.stashr.Settings

/** The same looks as on the desktop: background, bar, card, raised card, highest. */
private class Look(val name: String, val dark: List<Long>, val light: List<Long>)

private val looks = linkedMapOf(
    "stashr" to Look("Stashr", listOf(0xFF0E0F13, 0xFF0B0C0F, 0xFF15161B, 0xFF1B1D23, 0xFF23252D), listOf(0xFFF7F7F9, 0xFFEFEFF3, 0xFFFFFFFF, 0xFFF6F6F8, 0xFFECECF0)),
    "oled" to Look("Pure black", listOf(0xFF000000, 0xFF000000, 0xFF0C0C0E, 0xFF141416, 0xFF1E1E22), listOf(0xFFF7F7F9, 0xFFEFEFF3, 0xFFFFFFFF, 0xFFF6F6F8, 0xFFECECF0)),
    "midnight" to Look("Midnight", listOf(0xFF0B1020, 0xFF080C19, 0xFF121932, 0xFF182142, 0xFF222D55), listOf(0xFFF4F6FD, 0xFFE9EDF9, 0xFFFFFFFF, 0xFFF1F4FC, 0xFFE3E8F7)),
    "forest" to Look("Forest", listOf(0xFF0C1410, 0xFF09100C, 0xFF142019, 0xFF1A2A21, 0xFF24382D), listOf(0xFFF4F8F4, 0xFFE8F0E9, 0xFFFFFFFF, 0xFFF1F6F1, 0xFFE1EAE2)),
    "rose" to Look("Rose", listOf(0xFF160D13, 0xFF110A0F, 0xFF21141C, 0xFF2C1A25, 0xFF3A2432), listOf(0xFFFDF5F8, 0xFFF8E9EF, 0xFFFFFFFF, 0xFFFBF1F5, 0xFFF3E0E8)),
    "sand" to Look("Sand", listOf(0xFF15120D, 0xFF110E0A, 0xFF201B14, 0xFF2A241A, 0xFF383024), listOf(0xFFFAF7F1, 0xFFF2ECDF, 0xFFFFFEFB, 0xFFF7F2E8, 0xFFEBE3D2)),
    "slate" to Look("Slate", listOf(0xFF12161C, 0xFF0E1217, 0xFF1A2029, 0xFF212936, 0xFF2D3747), listOf(0xFFF4F7FA, 0xFFE8EDF3, 0xFFFFFFFF, 0xFFF0F4F8, 0xFFE1E8EF)),
)

val paletteNames: Map<String, String> = looks.mapValues { it.value.name }
val accents = listOf("#10b981", "#3b82f6", "#8b5cf6", "#ec4899", "#ef4444", "#f97316", "#eab308", "#06b6d4")

fun hex(value: String, fallback: Color = Color(0xFF10B981)): Color =
    runCatching { Color(android.graphics.Color.parseColor(value)) }.getOrDefault(fallback)

@Composable
fun StashrTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val look = looks[settings.palette] ?: looks.getValue("stashr")
    val (bg, bar, card, raised, top) = (if (dark) look.dark else look.light).map { Color(it) }
    val accent = hex(settings.accent)
    val onAccent = if (accent.luminance() > 0.45f) Color(0xFF101114) else Color.White
    val text = if (dark) Color(0xFFECECF1) else Color(0xFF16171C)
    val muted = if (dark) Color(0xFFA3A5AE) else Color(0xFF5B5D67)
    val line = if (dark) Color(0x1FFFFFFF) else Color(0x240F121E)
    val soft = accent.copy(alpha = if (dark) 0.22f else 0.16f).compositeOver(card)
    // On light backgrounds the accent is darkened a little where it is used for text and icons.
    val ink = if (dark || accent.luminance() < 0.3f) accent else Color(accent.red * 0.72f, accent.green * 0.72f, accent.blue * 0.72f)

    val base = if (dark) darkColorScheme() else lightColorScheme()
    val colors = base.copy(
        primary = if (dark) accent else ink, onPrimary = if (dark) onAccent else Color.White,
        primaryContainer = soft, onPrimaryContainer = text,
        secondary = ink, onSecondary = onAccent, secondaryContainer = soft, onSecondaryContainer = text,
        tertiary = ink, tertiaryContainer = soft, onTertiaryContainer = text,
        background = bg, onBackground = text, surface = bg, onSurface = text,
        surfaceVariant = raised, onSurfaceVariant = muted, surfaceTint = Color.Transparent,
        surfaceContainerLowest = bg, surfaceContainerLow = card, surfaceContainer = bar,
        surfaceContainerHigh = card, surfaceContainerHighest = top,
        outline = line.compositeOver(top), outlineVariant = line.compositeOver(card),
    )
    val r = when (settings.corners) {
        "sharp" -> 2
        "soft" -> 20
        else -> 12
    }
    val shapes = Shapes(
        extraSmall = RoundedCornerShape((r / 2).dp), small = RoundedCornerShape((r * 2 / 3).dp), medium = RoundedCornerShape(r.dp),
        large = RoundedCornerShape((r * 4 / 3).dp), extraLarge = RoundedCornerShape((r * 2).coerceAtMost(28).dp),
    )

    val activity = LocalContext.current as? ComponentActivity
    LaunchedEffect(dark) {
        val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, 0x40000000)
        // Older versions can't be trusted to draw dark buttons, so theirs stay white on a gray strip.
        val buttons = if (Build.VERSION.SDK_INT < 29) SystemBarStyle.dark(0x801B1B1B.toInt()) else style
        activity?.enableEdgeToEdge(style, buttons)
    }
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * settings.textScale / 100f)) {
        MaterialTheme(colorScheme = colors, shapes = shapes, content = content)
    }
}
