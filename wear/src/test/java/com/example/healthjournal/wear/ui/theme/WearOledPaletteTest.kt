package com.example.healthjournal.wear.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WearOledPaletteTest {

    @Test
    fun oledBackground_isPureBlackAndAllSemanticTokensPassWcagAa() {
        assertEquals(0xFF000000.toInt(), WearOledPalette.OledBackground)

        val thresholds = listOf(
            "TextPrimary" to (WearOledPalette.TextPrimary to 17.0),
            "TextSecondary" to (WearOledPalette.TextSecondary to 8.5),
            "VitalsCoral" to (WearOledPalette.VitalsCoral to 6.0),
            "WorkoutsEmerald" to (WearOledPalette.WorkoutsEmerald to 8.5),
            "WaterSkyBlue" to (WearOledPalette.WaterSkyBlue to 7.0),
            "NotesBlue" to (WearOledPalette.NotesBlue to 7.0),
            "ErrorRed" to (WearOledPalette.ErrorRed to 5.5)
        )
        thresholds.forEach { (name, pair) ->
            val ratio = WearOledPalette.contrastRatio(pair.first, WearOledPalette.OledBackground)
            assertTrue("$name contrast $ratio < 4.5 WCAG AA", ratio >= 4.5)
            assertTrue("$name contrast $ratio < expected ${pair.second}", ratio >= pair.second)
        }
    }
}
