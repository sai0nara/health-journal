// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    id("com.android.application") version "9.4.0" apply false
    id("org.jetbrains.kotlin.jvm") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    id("com.google.devtools.ksp") version "2.2.10-2.0.2" apply false
    id("org.sonarqube") version "7.6.0.18749"
}

sonar {
    properties {
        property("sonar.host.url", "https://sonarcloud.io")
        property("sonar.organization", "sai0nara")
        property("sonar.projectKey", "sai0nara_health-journal")
        // :app:sonarResolver auto-discovers :app Android source/test sets; do not set root sonar.sources/sonar.tests or files get indexed twice.
        property(
            "sonar.coverage.jacoco.xmlReportPaths",
            "${projectDir}/app/build/reports/jacoco/jacocoDebugUnitTestReport/jacocoDebugUnitTestReport.xml"
        )
        property("sonar.androidLint.reportPaths", "${projectDir}/app/build/reports/lint-results-debug.xml")
        property("sonar.qualitygate.wait", "false")
        property(
            "sonar.coverage.exclusions",
            listOf(
                "**/R.class",
                "**/R\$*.class",
                "**/BuildConfig.*",
                "**/Manifest*.*",
                "**/*_Impl*.*",
                "**/ComposableSingletons\$*.*",
                "**/com/example/healthjournal/MainActivity*",
                "**/com/example/healthjournal/HealthJournalApplication*",
                "**/com/example/healthjournal/PermissionsRationaleActivity*",
                "**/com/example/healthjournal/ui/screens/**",
                "**/com/example/healthjournal/ui/components/**",
                "**/com/example/healthjournal/ui/theme/**",
                "**/com/example/healthjournal/ui/format/**",
                "**/com/example/healthjournal/health/HealthConnectManager*",
                "**/com/example/healthjournal/health/HealthConnectWorkoutDataSource*",
                "**/com/example/healthjournal/media/MlKitBarcodeAnalyzer*",
            ).joinToString(",")
        )
    }
}

tasks.matching { it.name == "sonar" }.configureEach {
    mustRunAfter(":app:lintDebug", ":app:testDebugUnitTest", ":app:jacocoDebugUnitTestReport")
    mustRunAfter(":core-domain:test", ":wear:lintDebug", ":wear:testDebugUnitTest")
}
