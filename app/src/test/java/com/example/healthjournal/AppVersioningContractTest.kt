package com.example.healthjournal

import com.example.healthjournal.domain.AppVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Properties

class AppVersioningContractTest {

    @Test
    fun computeVersionCode_computesExpectedCodes() {
        assertEquals(1, AppVersion.computeVersionCode(0, 0, 1))
        assertEquals(10_200, AppVersion.computeVersionCode(1, 2, 0))
        assertEquals(10_299, AppVersion.computeVersionCode(1, 2, 99))
        assertEquals(10_300, AppVersion.computeVersionCode(1, 3, 0))
        assertEquals(20_000, AppVersion.computeVersionCode(2, 0, 0))
        assertEquals(2_147_479_999, AppVersion.computeVersionCode(AppVersion.MAX_MAJOR, 99, 99))
    }

    @Test
    fun computeVersionCode_isStrictlyMonotonicAcrossLegacyAndSemVerSteps() {
        val legacyCode = 2
        val patch0 = AppVersion.computeVersionCode(1, 2, 0)
        val patch99 = AppVersion.computeVersionCode(1, 2, 99)
        val nextMinor = AppVersion.computeVersionCode(1, 3, 0)
        val nextMajor = AppVersion.computeVersionCode(2, 0, 0)

        assertTrue(patch0 > legacyCode)
        assertTrue(patch99 > patch0)
        assertTrue(nextMinor > patch99)
        assertTrue(nextMajor > nextMinor)
    }

    @Test
    fun computeVersionCode_rejectsInvalidComponents() {
        val invalidInputs = listOf(
            Triple(0, 0, 0),
            Triple(-1, 0, 1),
            Triple(1, -1, 0),
            Triple(1, 0, -1),
            Triple(1, 100, 0),
            Triple(1, 0, 100),
            Triple(AppVersion.MAX_MAJOR + 1, 0, 0)
        )
        invalidInputs.forEach { (major, minor, patch) ->
            val failed = runCatching { AppVersion.computeVersionCode(major, minor, patch) }.isFailure
            assertTrue("Expected failure for ($major, $minor, $patch)", failed)
        }
    }

    @Test
    fun formatVersionName_formatsAndRejectsInvalid() {
        assertEquals("1.2.0", AppVersion.formatVersionName(1, 2, 0))
        assertTrue(runCatching { AppVersion.formatVersionName(0, 0, 0) }.isFailure)
        assertTrue(runCatching { AppVersion.formatVersionName(1, 100, 0) }.isFailure)
    }

    @Test
    fun buildConfig_matchesVersionPropertiesSingleSourceOfTruth() {
        val propsFile = resolveVersionPropertiesFile()
        assertTrue("Missing version.properties at ${propsFile.absolutePath}", propsFile.isFile)
        val props = Properties().apply { propsFile.inputStream().use { load(it) } }

        val major = props.getProperty("VERSION_MAJOR").trim().toInt()
        val minor = props.getProperty("VERSION_MINOR").trim().toInt()
        val patch = props.getProperty("VERSION_PATCH").trim().toInt()

        val expectedName = AppVersion.formatVersionName(major, minor, patch)
        val expectedCode = AppVersion.computeVersionCode(major, minor, patch)

        assertTrue(
            "Expected strict MAJOR.MINOR.PATCH versionName, got '${BuildConfig.VERSION_NAME}'",
            Regex("""^\d+\.\d+\.\d+$""").matches(BuildConfig.VERSION_NAME)
        )
        assertEquals(expectedName, BuildConfig.VERSION_NAME)
        assertEquals(expectedCode, BuildConfig.VERSION_CODE)
        assertTrue("Expected BuildConfig.VERSION_CODE > legacy 2", BuildConfig.VERSION_CODE > 2)
    }

    @Test
    fun appNameResources_haveNoHardcodedVersionSuffix() {
        val rootDir = resolveProjectRootDir()
        val stringFiles = listOf(
            File(rootDir, "app/src/main/res/values/strings.xml"),
            File(rootDir, "app/src/main/res/values-ru/strings.xml")
        )
        val regex = Regex("""<string\s+name="app_name">([^<]+)</string>""")
        stringFiles.forEach { file ->
            assertTrue("Missing strings.xml at ${file.absolutePath}", file.isFile)
            val match = regex.find(file.readText())
            assertTrue("Missing app_name in ${file.path}", match != null)
            assertEquals("Expected clean app_name in ${file.path}", "Health Journal", match!!.groupValues[1])
        }
    }

    private fun resolveVersionPropertiesFile(): File {
        val configured = System.getProperty("healthjournal.versionPropertiesPath")
        if (!configured.isNullOrBlank()) {
            val file = File(configured)
            if (file.isFile) return file
        }
        return sequenceOf(File("version.properties"), File("../version.properties"))
            .firstOrNull { it.isFile }
            ?: File("version.properties")
    }

    private fun resolveProjectRootDir(): File {
        val configured = System.getProperty("healthjournal.projectRootDir")
        if (!configured.isNullOrBlank()) {
            val dir = File(configured)
            if (dir.isDirectory) return dir
        }
        return if (File("app/src/main/res/values/strings.xml").isFile) File(".") else File("..")
    }
}
