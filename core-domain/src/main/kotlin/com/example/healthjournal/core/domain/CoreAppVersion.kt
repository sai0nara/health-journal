package com.example.healthjournal.core.domain

import java.util.Properties

data class ParsedAppVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val baseVersionCode: Int,
    val wearVersionCode: Int,
    val versionName: String,
    val apkVersionName: String
)

/**
 * Pure SemVer calculation and multi-APK validation rules shared by `:app` and `:wear`.
 *
 * `VERSION_MAJOR`, `VERSION_MINOR`, and `VERSION_PATCH` are each constrained to `0..99`
 * (`baseVersionCode` in `1..999_999`), allowing `:wear` to offset `versionCode` by
 * `+20_000_000` (`20_000_001..20_999_999`) with zero collisions.
 */
object CoreAppVersion {
    const val MAX_MAJOR = 99
    val MAJOR_RANGE = 0..MAX_MAJOR
    val MINOR_RANGE = 0..99
    val PATCH_RANGE = 0..99
    const val WEAR_VERSION_CODE_OFFSET = 20_000_000

    private val APK_TIMESTAMP_REGEX = Regex("""^\d{8}-\d{4}$""")

    fun computeBaseVersionCode(major: Int, minor: Int, patch: Int): Int {
        require(major in MAJOR_RANGE) {
            "VERSION_MAJOR must be in $MAJOR_RANGE, got $major"
        }
        require(minor in MINOR_RANGE) {
            "VERSION_MINOR must be in $MINOR_RANGE, got $minor"
        }
        require(patch in PATCH_RANGE) {
            "VERSION_PATCH must be in $PATCH_RANGE, got $patch"
        }
        val code = major * 10_000 + minor * 100 + patch
        require(code > 0) {
            "Derived versionCode must be > 0, got $code ($major.$minor.$patch)"
        }
        return code
    }

    fun computeWearVersionCode(major: Int, minor: Int, patch: Int): Int =
        WEAR_VERSION_CODE_OFFSET + computeBaseVersionCode(major, minor, patch)

    fun parseProperties(props: Properties): ParsedAppVersion {
        val major = readRequiredComponent(props, "VERSION_MAJOR", MAJOR_RANGE)
        val minor = readRequiredComponent(props, "VERSION_MINOR", MINOR_RANGE)
        val patch = readRequiredComponent(props, "VERSION_PATCH", PATCH_RANGE)
        val base = computeBaseVersionCode(major, minor, patch)
        val wear = WEAR_VERSION_CODE_OFFSET + base
        return ParsedAppVersion(
            major = major,
            minor = minor,
            patch = patch,
            baseVersionCode = base,
            wearVersionCode = wear,
            versionName = "$major.$minor.$patch",
            apkVersionName = if (patch == 0) "$major.$minor" else "$major.$minor.$patch"
        )
    }

    fun formatVersionName(major: Int, minor: Int, patch: Int): String {
        computeBaseVersionCode(major, minor, patch)
        return "$major.$minor.$patch"
    }

    fun formatApkVersionName(major: Int, minor: Int, patch: Int): String {
        computeBaseVersionCode(major, minor, patch)
        return if (patch == 0) "$major.$minor" else "$major.$minor.$patch"
    }

    fun formatApkFileName(
        buildType: String,
        major: Int,
        minor: Int,
        patch: Int,
        timestamp: String
    ): String = formatArtifactFileName("app", buildType, major, minor, patch, timestamp)

    fun formatWearApkFileName(
        buildType: String,
        major: Int,
        minor: Int,
        patch: Int,
        timestamp: String
    ): String = formatArtifactFileName("wear", buildType, major, minor, patch, timestamp)

    fun formatApkBuildLabel(
        major: Int,
        minor: Int,
        patch: Int,
        timestamp: String
    ): String {
        require(APK_TIMESTAMP_REGEX.matches(timestamp)) {
            "timestamp must match yyyyMMdd-HHmm, got '$timestamp'"
        }
        val apkVersion = formatApkVersionName(major, minor, patch)
        return "v$apkVersion-$timestamp"
    }

    private fun formatArtifactFileName(
        prefix: String,
        buildType: String,
        major: Int,
        minor: Int,
        patch: Int,
        timestamp: String
    ): String {
        require(buildType.isNotBlank()) { "buildType must not be blank" }
        val label = formatApkBuildLabel(major, minor, patch, timestamp)
        return "$prefix-$buildType-$label.apk"
    }

    private fun readRequiredComponent(props: Properties, key: String, range: IntRange): Int {
        val raw = props.getProperty(key)?.trim()
        require(!raw.isNullOrEmpty()) { "Missing or blank '$key' in version.properties" }
        val value = raw.toIntOrNull()
            ?: throw IllegalArgumentException("Invalid integer for '$key' in version.properties: '$raw'")
        require(value in range) { "'$key' out of range $range in version.properties: $value" }
        return value
    }
}
