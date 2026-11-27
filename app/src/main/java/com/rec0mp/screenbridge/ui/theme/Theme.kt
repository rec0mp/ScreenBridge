package com.rec0mp.screenbridge.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ScreenBridgeDarkColorScheme = darkColorScheme(
  primary = ElectricCyan,
  onPrimary = OnElectricCyan,
  primaryContainer = ElectricCyanContainer,
  onPrimaryContainer = OnElectricCyanContainer,
  secondary = BridgeIndigo,
  onSecondary = OnBridgeIndigo,
  secondaryContainer = BridgeIndigoContainer,
  onSecondaryContainer = OnBridgeIndigoContainer,
  tertiary = SignalEmerald,
  onTertiary = OnElectricCyan,
  tertiaryContainer = SignalEmeraldContainer,
  onTertiaryContainer = SignalEmerald,
  background = ObsidianBg,
  onBackground = TextPrimary,
  surface = SlateSurface,
  onSurface = TextPrimary,
  surfaceVariant = SlateSurfaceHigh,
  onSurfaceVariant = TextSecondary,
  surfaceContainerLowest = ObsidianBg,
  surfaceContainerLow = SlateSurfaceLow,
  surfaceContainer = SlateSurface,
  surfaceContainerHigh = SlateSurfaceHigh,
  surfaceContainerHighest = SlateSurfaceHighest,
  outline = SlateOutline,
  outlineVariant = SlateOutlineVariant,
  error = SignalCoral,
  onError = OnElectricCyan,
  errorContainer = SignalCoralContainer,
  onErrorContainer = SignalCoral,
)

val ScreenBridgeShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp),
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(20.dp),
  extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ScreenBridgeTheme(
  content: @Composable () -> Unit,
) {
  MaterialTheme(
    colorScheme = ScreenBridgeDarkColorScheme,
    typography = ScreenBridgeTypography,
    shapes = ScreenBridgeShapes,
    content = content,
  )
}
