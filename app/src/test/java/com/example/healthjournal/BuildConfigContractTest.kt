package com.example.healthjournal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildConfigContractTest {

    @Test
    fun buildTimestamp_matchesIncludeTimestampFlag() {
        val includeTimestamp = System.getProperty("healthjournal.includeTimestamp") == "true"
        if (includeTimestamp) {
            assertTrue(
                "Expected yyyyMMdd-HHmm timestamp when -PincludeTimestamp=true, got '${BuildConfig.BUILD_TIMESTAMP}'",
                Regex("""^\d{8}-\d{4}$""").matches(BuildConfig.BUILD_TIMESTAMP)
            )
        } else {
            assertEquals(
                "Expected stable 'dev' BUILD_TIMESTAMP by default for Gradle cacheability",
                "dev",
                BuildConfig.BUILD_TIMESTAMP
            )
        }
    }
}
