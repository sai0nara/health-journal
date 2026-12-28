package com.example.healthjournal.wear.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

object WearColors {
    val Background = Color(WearOledPalette.OledBackground)
    val Surface = Color(WearOledPalette.SurfaceElevated)
    val TextPrimary = Color(WearOledPalette.TextPrimary)
    val TextSecondary = Color(WearOledPalette.TextSecondary)
    val Vitals = Color(WearOledPalette.VitalsCoral)
    val Workouts = Color(WearOledPalette.WorkoutsEmerald)
    val Water = Color(WearOledPalette.WaterSkyBlue)
    val Notes = Color(WearOledPalette.NotesBlue)
    val Error = Color(WearOledPalette.ErrorRed)
}

private val WearDarkColorScheme = ColorScheme(
    primary = WearColors.Notes,
    onPrimary = WearColors.Background,
    secondary = WearColors.Workouts,
    onSecondary = WearColors.Background,
    background = WearColors.Background,
    onBackground = WearColors.TextPrimary,
    surfaceContainer = WearColors.Surface,
    onSurface = WearColors.TextPrimary,
    onSurfaceVariant = WearColors.TextSecondary,
    error = WearColors.Error,
    onError = WearColors.Background
)

@Composable
fun WearHealthJournalTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = WearDarkColorScheme, content = content)
}
