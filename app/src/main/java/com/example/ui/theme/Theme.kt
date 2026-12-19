package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.data.BrightnessMode

@Immutable
data class RidePalette(
    val tarmac: Color,
    val kerb: Color,
    val kerbElevated: Color,
    val laneWhite: Color,
    val sodium: Color,
    val brake: Color,
    val reflector: Color,
    val dust: Color,
    val hairline: Color,
    val isDayMode: Boolean
)

val NightRidePalette = RidePalette(
    tarmac = RideColors.Tarmac,
    kerb = RideColors.Kerb,
    kerbElevated = RideColors.KerbElevated,
    laneWhite = RideColors.LaneWhite,
    sodium = RideColors.Sodium,
    brake = RideColors.Brake,
    reflector = RideColors.Reflector,
    dust = RideColors.Dust,
    hairline = RideColors.Hairline,
    isDayMode = false
)

val DayRidePalette = RidePalette(
    tarmac = RideColors.DayTarmac,
    kerb = RideColors.DayKerb,
    kerbElevated = RideColors.DayKerbElevated,
    laneWhite = RideColors.DayInk,
    sodium = RideColors.DaySodium,
    brake = RideColors.DayBrake,
    reflector = RideColors.DayReflector,
    dust = RideColors.DayDust,
    hairline = RideColors.DayHairline,
    isDayMode = true
)

val LocalRidePalette = staticCompositionLocalOf { NightRidePalette }

private val NightColorScheme = darkColorScheme(
    primary = RideColors.Sodium,
    onPrimary = RideColors.Tarmac,
    secondary = RideColors.Reflector,
    onSecondary = RideColors.Tarmac,
    error = RideColors.Brake,
    onError = RideColors.LaneWhite,
    background = RideColors.Tarmac,
    onBackground = RideColors.LaneWhite,
    surface = RideColors.Kerb,
    onSurface = RideColors.LaneWhite,
    surfaceVariant = RideColors.KerbElevated,
    onSurfaceVariant = RideColors.Dust,
    outline = RideColors.Hairline
)

private val DayColorScheme = lightColorScheme(
    primary = RideColors.DaySodium,
    onPrimary = Color.White,
    secondary = RideColors.DayReflector,
    onSecondary = Color.White,
    error = RideColors.DayBrake,
    onError = Color.White,
    background = RideColors.DayTarmac,
    onBackground = RideColors.DayInk,
    surface = RideColors.DayKerb,
    onSurface = RideColors.DayInk,
    surfaceVariant = RideColors.DayKerbElevated,
    onSurfaceVariant = RideColors.DayDust,
    outline = RideColors.DayHairline
)

@Composable
fun RideModeTheme(
    brightnessMode: BrightnessMode = BrightnessMode.NIGHT,
    isAutoDark: Boolean = true,
    content: @Composable () -> Unit
) {
    val useDayMode = when (brightnessMode) {
        BrightnessMode.DAY -> true
        BrightnessMode.NIGHT -> false
        BrightnessMode.AUTO -> !isAutoDark
    }
    val palette = if (useDayMode) DayRidePalette else NightRidePalette
    val colorScheme = if (useDayMode) DayColorScheme else NightColorScheme

    CompositionLocalProvider(LocalRidePalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RideTypography,
            content = content
        )
    }
}
