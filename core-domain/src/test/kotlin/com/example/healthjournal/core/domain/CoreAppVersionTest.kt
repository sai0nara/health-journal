package com.example.healthjournal.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Properties

class CoreAppVersionTest {

    @Test
    fun computeVersionCodes_phoneAndWearBoundaries() {
        // TC-001: lower valid boundary (0, 0, 1)
        assertEquals(1, CoreAppVersion.computeBaseVersionCode(0, 0, 1))
        assertEquals(20_000_001, CoreAppVersion.computeWearVersionCode(0, 0, 1))

        // Typical SemVer values
        assertEquals(10_200, CoreAppVersion.computeBaseVersionCode(1, 2, 0))
        assertEquals(20_010_200, CoreAppVersion.computeWearVersionCode(1, 2, 0))
        assertEquals(10_299, CoreAppVersion.computeBaseVersionCode(1, 2, 99))
        assertEquals(20_010_299, CoreAppVersion.computeWearVersionCode(1, 2, 99))

        // TC-002: upper valid boundary (99, 99, 99)
        assertEquals(99, CoreAppVersion.MAX_MAJOR)
        assertEquals(999_999, CoreAppVersion.computeBaseVersionCode(99, 99, 99))
        assertEquals(20_999_999, CoreAppVersion.computeWearVersionCode(99, 99, 99))
    }

    @Test
    fun computeVersionCodes_isStrictlyMonotonicAndDisjoint() {
        val phoneMax = CoreAppVersion.computeBaseVersionCode(99, 99, 99)
        val wearMin = CoreAppVersion.computeWearVersionCode(0, 0, 1)
        assertTrue(wearMin > phoneMax)
        assertTrue(
            CoreAppVersion.computeWearVersionCode(1, 3, 0) >
                CoreAppVersion.computeWearVersionCode(1, 2, 99)
        )
        assertTrue(
            CoreAppVersion.computeWearVersionCode(2, 0, 0) >
                CoreAppVersion.computeWearVersionCode(1, 99, 99)
        )
    }

    @Test
    fun computeVersionCodes_rejectsInvalidComponents() {
        // TC-003 & TC-004: (0,0,0), negatives, >= 100
        val invalid = listOf(
            Triple(0, 0, 0),
            Triple(-1, 0, 1),
            Triple(1, -1, 0),
            Triple(1, 0, -1),
            Triple(100, 0, 0),
            Triple(0, 100, 0),
            Triple(0, 0, 100)
        )
        invalid.forEach { (major, minor, patch) ->
            assertTrue(
                "Expected base failure for ($major, $minor, $patch)",
                runCatching { CoreAppVersion.computeBaseVersionCode(major, minor, patch) }.isFailure
            )
            assertTrue(
                "Expected wear failure for ($major, $minor, $patch)",
                runCatching { CoreAppVersion.computeWearVersionCode(major, minor, patch) }.isFailure
            )
        }
    }

    @Test
    fun parseVersionProperties_validatesMissingBlankAndNonInteger() {
        // TC-005
        val valid = Properties().apply {
            setProperty("VERSION_MAJOR", "1")
            setProperty("VERSION_MINOR", "2")
            setProperty("VERSION_PATCH", "0")
        }
        val parsed = CoreAppVersion.parseProperties(valid)
        assertEquals(10_200, parsed.baseVersionCode)
        assertEquals(20_010_200, parsed.wearVersionCode)
        assertEquals("1.2.0", parsed.versionName)
        assertEquals("1.2", parsed.apkVersionName)

        val missingMinor = Properties().apply {
            setProperty("VERSION_MAJOR", "1")
            setProperty("VERSION_PATCH", "0")
        }
        assertTrue(runCatching { CoreAppVersion.parseProperties(missingMinor) }.isFailure)

        val blankMajor = Properties().apply {
            setProperty("VERSION_MAJOR", "   ")
            setProperty("VERSION_MINOR", "2")
            setProperty("VERSION_PATCH", "0")
        }
        assertTrue(runCatching { CoreAppVersion.parseProperties(blankMajor) }.isFailure)

        val nonIntPatch = Properties().apply {
            setProperty("VERSION_MAJOR", "1")
            setProperty("VERSION_MINOR", "2")
            setProperty("VERSION_PATCH", "abc")
        }
        assertTrue(runCatching { CoreAppVersion.parseProperties(nonIntPatch) }.isFailure)
    }

    @Test
    fun formatFileNames_phoneAndWear() {
        assertEquals("1.2.0", CoreAppVersion.formatVersionName(1, 2, 0))
        assertEquals("1.2", CoreAppVersion.formatApkVersionName(1, 2, 0))
        assertEquals("1.2.3", CoreAppVersion.formatApkVersionName(1, 2, 3))
        assertEquals(
            "app-debug-v1.2-20261224-1100.apk",
            CoreAppVersion.formatApkFileName("debug", 1, 2, 0, "20261224-1100")
        )
        assertEquals(
            "wear-debug-v1.2-20261224-1100.apk",
            CoreAppVersion.formatWearApkFileName("debug", 1, 2, 0, "20261224-1100")
        )
        assertEquals(
            "v1.2-20261230-1111",
            CoreAppVersion.formatApkBuildLabel(1, 2, 0, "20261230-1111")
        )
        assertEquals(
            "v1.2.5-20261230-1111",
            CoreAppVersion.formatApkBuildLabel(1, 2, 5, "20261230-1111")
        )
        assertTrue(runCatching { CoreAppVersion.formatApkBuildLabel(1, 2, 0, "dev") }.isFailure)
        assertTrue(runCatching { CoreAppVersion.formatApkFileName(" ", 1, 2, 0, "20261224-1100") }.isFailure)
        assertTrue(runCatching { CoreAppVersion.formatWearApkFileName("dist", 1, 2, 0, "dev") }.isFailure)
    }
}
