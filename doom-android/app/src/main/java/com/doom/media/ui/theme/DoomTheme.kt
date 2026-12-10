package com.doom.media.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.doom.media.model.AccentPaletteOption
import com.doom.media.model.ThemeMode

object DoomColors {
    val LightBg = Color(0xFFFFFFFF)
    val LightSurface = Color(0xFFF8FAFC)
    val LightSurfaceAlt = Color(0xFFF1F5F9)
    val LightInk = Color(0xFF0F172A)
    val LightMutedInk = Color(0xFF475569)
    val LightBorder = Color(0xFFCBD5E1)

    val DarkBg = Color(0xFF07090F)
    val DarkSurface = Color(0xFF0F141F)
    val DarkSurfaceAlt = Color(0xFF1A2233)
    val DarkInk = Color(0xFFF8FAFC)
    val DarkMutedInk = Color(0xFF94A3B8)
    val DarkBorder = Color(0xFF334155)

    // BlueVision Theme: Deep blue-toned darkness + crisp light water-blue partner color
    val BlueVisionBg = Color(0xFF040B1A)
    val BlueVisionSurface = Color(0xFF08142B)
    val BlueVisionSurfaceAlt = Color(0xFF0E2042)
    val BlueVisionInk = Color(0xFFE0F2FE)
    val BlueVisionMutedInk = Color(0xFF7DD3FC)
    val BlueVisionBorder = Color(0xFF1E3A8A)
    val BlueVisionWaterAccent = Color(0xFF67E8F9) // Light water-blue partner color

    val VideoScrubberBlue = Color(0xFF38BDF8)
    val DocHighlightBlue = Color(0x5538BDF8)

    // Group-consistent transparent outline + solid active fill palette for List Mode folder badges
    val PrimaryGroupBadgeColor = Color(0xFF0284C7) // All Primary folders share this consistent color
    val LocalGroupBadgePalette: List<Color> = listOf(
        Color(0xFFEAB308), // Cyberpunk Yellow
        Color(0xFF22C55E), // Green
        Color(0xFFEF4444), // Red
        Color(0xFF8B5CF6), // Violet
        Color(0xFF1D4ED8), // Dark Blue
        Color(0xFFEC4899), // Pink
        Color(0xFFF97316)  // Orange
    )
    val TrashBadgeBg = Color(0xFF0F172A)
    val TrashBadgeFg = Color(0xFFFFFFFF)
}

private val DoomTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun DoomTheme(
    themeMode: ThemeMode = ThemeMode.LIGHT,
    accentColor: AccentPaletteOption = AccentPaletteOption.LIGHT_BLUE,
    content: @Composable () -> Unit
) {
    val rawAccent = if (themeMode == ThemeMode.BLUEVISION) {
        DoomColors.BlueVisionWaterAccent
    } else {
        val c = Color(accentColor.colorHex)
        // Avoid invisible white-on-white controls in Light mode
        if (themeMode == ThemeMode.LIGHT && accentColor == AccentPaletteOption.WHITE) {
            Color(0xFF2563EB)
        } else {
            c
        }
    }

    val onAccent = if (rawAccent.luminance() > 0.52f) Color(0xFF0F172A) else Color.White

    val colorScheme = when (themeMode) {
        ThemeMode.LIGHT -> lightColorScheme(
            primary = rawAccent,
            onPrimary = onAccent,
            primaryContainer = rawAccent.copy(alpha = 0.16f),
            onPrimaryContainer = DoomColors.LightInk,
            secondary = rawAccent,
            onSecondary = onAccent,
            background = DoomColors.LightBg,
            onBackground = DoomColors.LightInk,
            surface = DoomColors.LightBg,
            onSurface = DoomColors.LightInk,
            surfaceVariant = DoomColors.LightSurfaceAlt,
            onSurfaceVariant = DoomColors.LightMutedInk,
            outline = DoomColors.LightBorder,
            error = Color(0xFFDC2626),
            onError = Color.White
        )

        ThemeMode.DARK -> darkColorScheme(
            primary = rawAccent,
            onPrimary = onAccent,
            primaryContainer = rawAccent.copy(alpha = 0.22f),
            onPrimaryContainer = DoomColors.DarkInk,
            secondary = rawAccent,
            onSecondary = onAccent,
            background = DoomColors.DarkBg,
            onBackground = DoomColors.DarkInk,
            surface = DoomColors.DarkSurface,
            onSurface = DoomColors.DarkInk,
            surfaceVariant = DoomColors.DarkSurfaceAlt,
            onSurfaceVariant = DoomColors.DarkMutedInk,
            outline = DoomColors.DarkBorder,
            error = Color(0xFFF87171),
            onError = Color(0xFF450A0A)
        )

        ThemeMode.BLUEVISION -> darkColorScheme(
            primary = DoomColors.BlueVisionWaterAccent,
            onPrimary = Color(0xFF040B1A),
            primaryContainer = Color(0xFF0E2A5C),
            onPrimaryContainer = DoomColors.BlueVisionInk,
            secondary = Color(0xFF38BDF8),
            onSecondary = Color(0xFF040B1A),
            background = DoomColors.BlueVisionBg,
            onBackground = DoomColors.BlueVisionInk,
            surface = DoomColors.BlueVisionSurface,
            onSurface = DoomColors.BlueVisionInk,
            surfaceVariant = DoomColors.BlueVisionSurfaceAlt,
            onSurfaceVariant = DoomColors.BlueVisionMutedInk,
            outline = DoomColors.BlueVisionBorder,
            error = Color(0xFFF87171),
            onError = Color(0xFF450A0A)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = DoomTypography,
        content = content
    )
}
