package com.example.healthjournal.wear.ui.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure ARGB OLED dark tokens matching phone `Color.kt` semantics against `#000000` AMOLED background.
 * Zero Android runtime dependencies so WCAG contrast math executes directly on JVM unit tests.
 */
object WearOledPalette {
    const val OledBackground: Int = 0xFF000000.toInt()
    const val SurfaceElevated: Int = 0xFF1A1D20.toInt()
    const val TextPrimary: Int = 0xFFE9ECEF.toInt()
    const val TextSecondary: Int = 0xFFA0AAB2.toInt()
    const val VitalsCoral: Int = 0xFFEF6C57.toInt()
    const val WorkoutsEmerald: Int = 0xFF5FB878.toInt()
    const val WaterSkyBlue: Int = 0xFF0EA5E9.toInt()
    const val NotesBlue: Int = 0xFF5D9CE6.toInt()
    const val ErrorRed: Int = 0xFFEF5350.toInt()

    fun relativeLuminance(argb: Int): Double {
        val r = linearize(((argb ushr 16) and 0xFF) / 255.0)
        val g = linearize(((argb ushr 8) and 0xFF) / 255.0)
        val b = linearize((argb and 0xFF) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun linearize(channel: Double): Double =
        if (channel <= 0.03928) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
}
