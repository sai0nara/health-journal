package com.example.healthjournal.domain

/**
 * Pure SemVer calculation and validation rules mirrored from `version.properties`
 * and `app/build.gradle.kts` (`versionCode = MAJOR * 10000 + MINOR * 100 + PATCH`).
 */
object AppVersion {
    const val MAX_MAJOR = 214_747
    val MINOR_RANGE = 0..99
    val PATCH_RANGE = 0..99

    /**
     * Validates SemVer components and computes the monotonically increasing Android `versionCode`.
     *
     * @throws IllegalArgumentException when any component is out of bounds or the derived code <= 0.
     */
    fun computeVersionCode(major: Int, minor: Int, patch: Int): Int {
        require(major in 0..MAX_MAJOR) {
            "VERSION_MAJOR must be in 0..$MAX_MAJOR, got $major"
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

    /**
     * Validates SemVer components and formats `MAJOR.MINOR.PATCH` for `BuildConfig.VERSION_NAME`.
     */
    fun formatVersionName(major: Int, minor: Int, patch: Int): String {
        computeVersionCode(major, minor, patch)
        return "$major.$minor.$patch"
    }
}
