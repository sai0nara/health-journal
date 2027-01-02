package com.example.healthjournal.domain

import com.example.healthjournal.core.domain.CoreAppVersion

/**
 * Pure SemVer calculation and validation rules mirrored from `version.properties`
 * and `app/build.gradle.kts`, delegating to shared `:core-domain` rules so
 * `:app` (`1..999_999`) and `:wear` (`20_000_001..20_999_999`) never collide.
 */
object AppVersion {
    const val MAX_MAJOR = CoreAppVersion.MAX_MAJOR
    val MINOR_RANGE = CoreAppVersion.MINOR_RANGE
    val PATCH_RANGE = CoreAppVersion.PATCH_RANGE
    const val WEAR_VERSION_CODE_OFFSET = CoreAppVersion.WEAR_VERSION_CODE_OFFSET

    fun computeVersionCode(major: Int, minor: Int, patch: Int): Int =
        CoreAppVersion.computeBaseVersionCode(major, minor, patch)

    fun computeWearVersionCode(major: Int, minor: Int, patch: Int): Int =
        CoreAppVersion.computeWearVersionCode(major, minor, patch)

    fun formatVersionName(major: Int, minor: Int, patch: Int): String =
        CoreAppVersion.formatVersionName(major, minor, patch)

    fun formatApkVersionName(major: Int, minor: Int, patch: Int): String =
        CoreAppVersion.formatApkVersionName(major, minor, patch)

    fun formatApkFileName(
        buildType: String,
        major: Int,
        minor: Int,
        patch: Int,
        timestamp: String
    ): String = CoreAppVersion.formatApkFileName(buildType, major, minor, patch, timestamp)
}
