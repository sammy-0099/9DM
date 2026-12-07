package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AccentPreset

private fun darkSchemeFor(accent: AccentPreset) = when (accent) {
    AccentPreset.CYAN -> darkColorScheme(
        primary = ElectricCyan,
        onPrimary = OnCyanDark,
        primaryContainer = CyanContainerDark,
        onPrimaryContainer = ElectricCyan,
        secondary = CoralAccent,
        onSecondary = Color.White,
        secondaryContainer = CoralContainerDark,
        onSecondaryContainer = Color(0xFFFFB59D),
        tertiary = EmeraldSuccess,
        onTertiary = Color(0xFF002116),
        background = ObsidianBg,
        onBackground = TextPrimaryDark,
        surface = ObsidianSurface,
        onSurface = TextPrimaryDark,
        surfaceVariant = ObsidianSurfaceVariant,
        onSurfaceVariant = TextSecondaryDark,
        surfaceContainer = ObsidianSurface,
        surfaceContainerHigh = ObsidianSurfaceVariant,
        surfaceContainerHighest = ObsidianSurfaceElevated,
        outline = ObsidianOutline,
        outlineVariant = Color(0xFF232C3D),
        error = CrimsonError,
        onError = Color.White
    )

    AccentPreset.EMERALD -> darkColorScheme(
        primary = Color(0xFF10B981),
        onPrimary = Color(0xFF002116),
        primaryContainer = Color(0xFF064E3B),
        onPrimaryContainer = Color(0xFF6EE7B7),
        secondary = ElectricCyan,
        onSecondary = OnCyanDark,
        secondaryContainer = CyanContainerDark,
        onSecondaryContainer = ElectricCyan,
        tertiary = AmberWarning,
        onTertiary = Color.Black,
        background = ObsidianBg,
        onBackground = TextPrimaryDark,
        surface = ObsidianSurface,
        onSurface = TextPrimaryDark,
        surfaceVariant = ObsidianSurfaceVariant,
        onSurfaceVariant = TextSecondaryDark,
        surfaceContainer = ObsidianSurface,
        surfaceContainerHigh = ObsidianSurfaceVariant,
        surfaceContainerHighest = ObsidianSurfaceElevated,
        outline = ObsidianOutline,
        outlineVariant = Color(0xFF232C3D),
        error = CrimsonError,
        onError = Color.White
    )

    AccentPreset.CORAL -> darkColorScheme(
        primary = CoralAccent,
        onPrimary = Color.White,
        primaryContainer = CoralContainerDark,
        onPrimaryContainer = Color(0xFFFFB59D),
        secondary = ElectricCyan,
        onSecondary = OnCyanDark,
        secondaryContainer = CyanContainerDark,
        onSecondaryContainer = ElectricCyan,
        tertiary = EmeraldSuccess,
        onTertiary = Color(0xFF002116),
        background = ObsidianBg,
        onBackground = TextPrimaryDark,
        surface = ObsidianSurface,
        onSurface = TextPrimaryDark,
        surfaceVariant = ObsidianSurfaceVariant,
        onSurfaceVariant = TextSecondaryDark,
        surfaceContainer = ObsidianSurface,
        surfaceContainerHigh = ObsidianSurfaceVariant,
        surfaceContainerHighest = ObsidianSurfaceElevated,
        outline = ObsidianOutline,
        outlineVariant = Color(0xFF232C3D),
        error = CrimsonError,
        onError = Color.White
    )

    AccentPreset.VIOLET -> darkColorScheme(
        primary = Color(0xFFA855F7),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF3B0764),
        onPrimaryContainer = Color(0xFFE9D5FF),
        secondary = ElectricCyan,
        onSecondary = OnCyanDark,
        secondaryContainer = CyanContainerDark,
        onSecondaryContainer = ElectricCyan,
        tertiary = EmeraldSuccess,
        onTertiary = Color(0xFF002116),
        background = ObsidianBg,
        onBackground = TextPrimaryDark,
        surface = ObsidianSurface,
        onSurface = TextPrimaryDark,
        surfaceVariant = ObsidianSurfaceVariant,
        onSurfaceVariant = TextSecondaryDark,
        surfaceContainer = ObsidianSurface,
        surfaceContainerHigh = ObsidianSurfaceVariant,
        surfaceContainerHighest = ObsidianSurfaceElevated,
        outline = ObsidianOutline,
        outlineVariant = Color(0xFF232C3D),
        error = CrimsonError,
        onError = Color.White
    )

    AccentPreset.AMBER -> darkColorScheme(
        primary = AmberWarning,
        onPrimary = Color(0xFF261700),
        primaryContainer = Color(0xFF451A03),
        onPrimaryContainer = Color(0xFFFDE68A),
        secondary = ElectricCyan,
        onSecondary = OnCyanDark,
        secondaryContainer = CyanContainerDark,
        onSecondaryContainer = ElectricCyan,
        tertiary = EmeraldSuccess,
        onTertiary = Color(0xFF002116),
        background = ObsidianBg,
        onBackground = TextPrimaryDark,
        surface = ObsidianSurface,
        onSurface = TextPrimaryDark,
        surfaceVariant = ObsidianSurfaceVariant,
        onSurfaceVariant = TextSecondaryDark,
        surfaceContainer = ObsidianSurface,
        surfaceContainerHigh = ObsidianSurfaceVariant,
        surfaceContainerHighest = ObsidianSurfaceElevated,
        outline = ObsidianOutline,
        outlineVariant = Color(0xFF232C3D),
        error = CrimsonError,
        onError = Color.White
    )
}

private fun lightSchemeFor(accent: AccentPreset) = when (accent) {
    AccentPreset.CYAN -> lightColorScheme(
        primary = PrimaryLight,
        onPrimary = Color.White,
        primaryContainer = PrimaryContainerLight,
        onPrimaryContainer = Color(0xFF002933),
        secondary = SecondaryLight,
        onSecondary = Color.White,
        secondaryContainer = SecondaryContainerLight,
        onSecondaryContainer = Color(0xFF421204),
        tertiary = EmeraldSuccess,
        onTertiary = Color.White,
        background = LightBg,
        onBackground = TextPrimaryLight,
        surface = LightSurface,
        onSurface = TextPrimaryLight,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = TextSecondaryLight,
        surfaceContainer = LightSurface,
        surfaceContainerHigh = LightSurfaceVariant,
        surfaceContainerHighest = Color(0xFFDDE6F2),
        outline = LightOutline,
        outlineVariant = Color(0xFFE2E8F0),
        error = CrimsonError,
        onError = Color.White
    )

    AccentPreset.EMERALD -> lightColorScheme(
        primary = Color(0xFF059669),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD1FAE5),
        onPrimaryContainer = Color(0xFF064E3B),
        secondary = PrimaryLight,
        onSecondary = Color.White,
        background = LightBg,
        onBackground = TextPrimaryLight,
        surface = LightSurface,
        onSurface = TextPrimaryLight,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = TextSecondaryLight,
        surfaceContainer = LightSurface,
        surfaceContainerHigh = LightSurfaceVariant,
        surfaceContainerHighest = Color(0xFFDDE6F2),
        outline = LightOutline,
        outlineVariant = Color(0xFFE2E8F0),
        error = CrimsonError,
        onError = Color.White
    )

    AccentPreset.CORAL -> lightColorScheme(
        primary = SecondaryLight,
        onPrimary = Color.White,
        primaryContainer = SecondaryContainerLight,
        onPrimaryContainer = Color(0xFF421204),
        secondary = PrimaryLight,
        onSecondary = Color.White,
        background = LightBg,
        onBackground = TextPrimaryLight,
        surface = LightSurface,
        onSurface = TextPrimaryLight,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = TextSecondaryLight,
        surfaceContainer = LightSurface,
        surfaceContainerHigh = LightSurfaceVariant,
        surfaceContainerHighest = Color(0xFFDDE6F2),
        outline = LightOutline,
        outlineVariant = Color(0xFFE2E8F0),
        error = CrimsonError,
        onError = Color.White
    )

    AccentPreset.VIOLET -> lightColorScheme(
        primary = Color(0xFF7C3AED),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFEDE9FE),
        onPrimaryContainer = Color(0xFF2E1065),
        secondary = PrimaryLight,
        onSecondary = Color.White,
        background = LightBg,
        onBackground = TextPrimaryLight,
        surface = LightSurface,
        onSurface = TextPrimaryLight,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = TextSecondaryLight,
        surfaceContainer = LightSurface,
        surfaceContainerHigh = LightSurfaceVariant,
        surfaceContainerHighest = Color(0xFFDDE6F2),
        outline = LightOutline,
        outlineVariant = Color(0xFFE2E8F0),
        error = CrimsonError,
        onError = Color.White
    )

    AccentPreset.AMBER -> lightColorScheme(
        primary = Color(0xFFD97706),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFEF3C7),
        onPrimaryContainer = Color(0xFF451A03),
        secondary = PrimaryLight,
        onSecondary = Color.White,
        background = LightBg,
        onBackground = TextPrimaryLight,
        surface = LightSurface,
        onSurface = TextPrimaryLight,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = TextSecondaryLight,
        surfaceContainer = LightSurface,
        surfaceContainerHigh = LightSurfaceVariant,
        surfaceContainerHighest = Color(0xFFDDE6F2),
        outline = LightOutline,
        outlineVariant = Color(0xFFE2E8F0),
        error = CrimsonError,
        onError = Color.White
    )
}

val NineDmShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun NineDmTheme(
    darkTheme: Boolean = true,
    accentPreset: AccentPreset = AccentPreset.CYAN,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) darkSchemeFor(accentPreset) else lightSchemeFor(accentPreset)

    MaterialTheme(
        colorScheme = colorScheme,
        typography = NineDmTypography,
        shapes = NineDmShapes,
        content = content
    )
}
