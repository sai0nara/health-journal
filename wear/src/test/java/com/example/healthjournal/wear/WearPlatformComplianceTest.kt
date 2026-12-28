package com.example.healthjournal.wear

import com.example.healthjournal.core.domain.CoreAppVersion
import com.example.healthjournal.wear.ui.WearRotaryDetentAccumulator
import com.example.healthjournal.wear.ui.WearViewportPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Properties

class WearPlatformComplianceTest {

    private fun resolveProjectRootDir(): File {
        val configured = System.getProperty("healthjournal.projectRootDir")
        if (!configured.isNullOrBlank()) {
            val dir = File(configured)
            if (dir.isDirectory) return dir
        }
        return if (File("wear/src/main/AndroidManifest.xml").isFile) File(".") else File("..")
    }

    @Test
    fun buildConfig_matchesSharedIdentityAndWearVersionOffset() {
        // TC-001..TC-005 parity check
        val rootDir = resolveProjectRootDir()
        val propsFile = File(rootDir, "version.properties")
        val props = Properties().apply { propsFile.inputStream().use { load(it) } }
        val parsed = CoreAppVersion.parseProperties(props)

        assertEquals("com.example.healthjournal", BuildConfig.APPLICATION_ID)
        assertEquals(parsed.versionName, BuildConfig.VERSION_NAME)
        assertEquals(parsed.wearVersionCode, BuildConfig.VERSION_CODE)
        assertEquals(20_000_000 + parsed.baseVersionCode, BuildConfig.VERSION_CODE)
    }

    @Test
    fun manifestAndGradle_areVendorNeutralWearOs3Plus() {
        // TC-006
        val rootDir = resolveProjectRootDir()
        val manifest = File(rootDir, "wear/src/main/AndroidManifest.xml").readText()
        val wearGradle = File(rootDir, "wear/build.gradle.kts").readText()

        assertTrue(wearGradle.contains("minSdk = 30"))
        assertTrue(wearGradle.contains("targetSdk = 35"))
        assertTrue(wearGradle.contains("applicationId = \"com.example.healthjournal\""))

        assertTrue(manifest.contains("android.hardware.type.watch"))
        assertTrue(manifest.contains("com.google.android.wearable.standalone"))
        assertTrue(manifest.contains("android:value=\"false\""))

        val forbiddenTokens = listOf("samsung", "galaxy", "oneui", "shealth", "com.samsung.")
        forbiddenTokens.forEach { token ->
            assertFalse("Forbidden OEM token '$token' in AndroidManifest.xml", manifest.lowercase().contains(token))
            assertFalse("Forbidden OEM token '$token' in wear/build.gradle.kts", wearGradle.lowercase().contains(token))
        }
    }

    @Test
    fun stringResources_have100PercentEnRuKeyParityAndCleanAppName() {
        val rootDir = resolveProjectRootDir()
        val enXml = File(rootDir, "wear/src/main/res/values/strings.xml").readText()
        val ruXml = File(rootDir, "wear/src/main/res/values-ru/strings.xml").readText()

        val keyRegex = Regex("""<string\s+name="([^"]+)">([^<]*)</string>""")
        val enMap = keyRegex.findAll(enXml).associate { it.groupValues[1] to it.groupValues[2] }
        val ruMap = keyRegex.findAll(ruXml).associate { it.groupValues[1] to it.groupValues[2] }

        assertEquals("EN and RU string keys must match exactly", enMap.keys, ruMap.keys)
        assertEquals("Health Journal", enMap["app_name"])
        assertEquals("Health Journal", ruMap["app_name"])
    }

    @Test
    fun manifest_registersTileAndComplicationsWithStandardWearPermissions() {
        val rootDir = resolveProjectRootDir()
        val manifest = File(rootDir, "wear/src/main/AndroidManifest.xml").readText()

        assertTrue(manifest.contains(".surfaces.TodaySummaryTileService"))
        assertTrue(manifest.contains("com.google.android.wearable.permission.BIND_TILE_PROVIDER"))
        assertTrue(manifest.contains("androidx.wear.tiles.action.BIND_TILE_PROVIDER"))

        assertTrue(manifest.contains(".surfaces.HydrationComplicationService"))
        assertTrue(manifest.contains(".surfaces.WeeklyWorkoutsComplicationService"))
        assertTrue(manifest.contains("com.google.android.wearable.permission.BIND_COMPLICATION_PROVIDER"))
        assertTrue(manifest.contains("android.support.wearable.complications.ACTION_COMPLICATION_UPDATE_REQUEST"))
        assertTrue(manifest.contains("SHORT_TEXT,RANGED_VALUE"))
    }

    @Test
    fun viewportPolicy_adaptsRoundAndSquareWithinSupportedBounds() {
        // TC-007: 192 dp round, 227 dp round, 200x240 square, 480 dp capped to 240 dp
        val smallRound = WearViewportPolicy.resolve(widthDp = 192f, heightDp = 192f, isRound = true)
        assertTrue(smallRound.isSupported)
        assertEquals(192f, smallRound.contentWidthDp, 0.01f)
        assertTrue(smallRound.horizontalPaddingDp > 0f)
        assertTrue(smallRound.useCurvedInsets)

        val largeRound = WearViewportPolicy.resolve(widthDp = 227f, heightDp = 227f, isRound = true)
        assertTrue(largeRound.isSupported)
        assertEquals(227f, largeRound.contentWidthDp, 0.01f)

        val square = WearViewportPolicy.resolve(widthDp = 200f, heightDp = 240f, isRound = false)
        assertTrue(square.isSupported)
        assertFalse(square.useCurvedInsets)
        assertEquals(200f, square.contentWidthDp, 0.01f)

        val wide = WearViewportPolicy.resolve(widthDp = 480f, heightDp = 480f, isRound = false)
        assertTrue(wide.isSupported)
        assertEquals(240f, wide.contentWidthDp, 0.01f)

        val tooSmall = WearViewportPolicy.resolve(widthDp = 180f, heightDp = 180f, isRound = true)
        assertFalse(tooSmall.isSupported)

        val tooTall = WearViewportPolicy.resolve(widthDp = 200f, heightDp = 300f, isRound = false)
        assertFalse(tooTall.isSupported)
    }

    @Test
    fun rotaryDetentAccumulator_stepsAt24DpAndResetsOnSignChange() {
        val acc = WearRotaryDetentAccumulator(detentPx = 24f)
        assertEquals(0, acc.consume(12f))
        assertEquals(1, acc.consume(12f))
        // Sign reversal discards partial positive remainder
        assertEquals(0, acc.consume(18f))
        assertEquals(0, acc.consume(-10f))
        assertEquals(-1, acc.consume(-14f))
        assertEquals(2, acc.consume(50f))
    }
}
