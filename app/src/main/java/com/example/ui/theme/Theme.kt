package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorMixHighest = androidx.compose.ui.graphics.Color(0xFF253552)

private val V2DarkColorScheme = darkColorScheme(
    primary = SignalEmerald,
    onPrimary = DeepInk,
    primaryContainer = SignalEmeraldDeep,
    onPrimaryContainer = SignalEmeraldLight,
    secondary = RouteCyan,
    onSecondary = DeepCyanInk,
    secondaryContainer = RouteCyanDeep,
    onSecondaryContainer = RouteCyanLight,
    tertiary = WarnAmber,
    onTertiary = DeepAmberInk,
    tertiaryContainer = WarnAmberDeep,
    onTertiaryContainer = WarnAmberLight,
    error = FaultCoral,
    onError = PureWhite,
    errorContainer = FaultCoralDeep,
    onErrorContainer = FaultCoralLight,
    background = ObsidianVoid,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateElevated,
    surfaceContainerHigh = SlateHighest,
    surfaceContainerHighest = ColorMixHighest,
    outline = BorderCrisp,
    outlineVariant = BorderSubtle
)

private val V2LightColorScheme = lightColorScheme(
    primary = LightEmerald,
    onPrimary = PureWhite,
    primaryContainer = androidx.compose.ui.graphics.Color(0xFFD1FAE5),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF064E3B),
    secondary = LightCyan,
    onSecondary = PureWhite,
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFFCFFAFE),
    onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFF164E63),
    tertiary = WarnAmber,
    onTertiary = DeepAmberInk,
    error = androidx.compose.ui.graphics.Color(0xFFBE123C),
    onError = PureWhite,
    background = LightBg,
    onBackground = LightText,
    surface = LightSurface,
    onSurface = LightText,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = LightTextVariant,
    outline = LightOutline,
    outlineVariant = androidx.compose.ui.graphics.Color(0xFFE2E8F0)
)

val V2FailoverShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun V2FailoverTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) V2DarkColorScheme else V2LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = V2FailoverTypography,
        shapes = V2FailoverShapes,
        content = content
    )
}
