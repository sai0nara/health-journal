package com.example.healthjournal.wear.ui.theme

import android.animation.ValueAnimator
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.foundation.ReduceMotion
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

private object SafeWearReduceMotion : ReduceMotion {
    @Composable
    override fun enabled(): Boolean {
        val context = LocalContext.current
        return remember(context) {
            runCatching {
                Settings.Global.getInt(context.contentResolver, "reduce_motion", 0) == 1
            }.getOrElse {
                !ValueAnimator.areAnimatorsEnabled()
            }
        }
    }
}

@Composable
fun WearHealthJournalTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalReduceMotion provides SafeWearReduceMotion) {
        MaterialTheme(colorScheme = WearDarkColorScheme, content = content)
    }
}
