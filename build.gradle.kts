// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    id("com.android.application") version "9.4.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    id("com.google.devtools.ksp") version "2.2.10-2.0.2" apply false
    id("org.sonarqube") version "7.6.0.18749"
}

sonar {
    properties {
        property("sonar.host.url", "https://sonarcloud.io")
        property("sonar.organization", "sai0nara")
        property("sonar.projectKey", "sai0nara_health-journal")
        property("sonar.sources", "app/src/main/java,app/src/main/res")
        property("sonar.tests", "app/src/test/java")
        property(
            "sonar.coverage.jacoco.xmlReportPaths",
            "app/build/reports/jacoco/jacocoDebugUnitTestReport/jacocoDebugUnitTestReport.xml"
        )
        property("sonar.androidLint.reportPaths", "app/build/reports/lint-results-debug.xml")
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
                "com/example/healthjournal/MainActivity*",
                "com/example/healthjournal/HealthJournalApplication*",
                "com/example/healthjournal/PermissionsRationaleActivity*",
                "com/example/healthjournal/ui/screens/**",
                "com/example/healthjournal/ui/components/**",
                "com/example/healthjournal/ui/theme/**",
                "com/example/healthjournal/ui/format/**",
                "com/example/healthjournal/health/HealthConnectManager*",
                "com/example/healthjournal/health/HealthConnectWorkoutDataSource*",
                "com/example/healthjournal/media/MlKitBarcodeAnalyzer*",
            ).joinToString(",")
        )
    }
}

tasks.matching { it.name == "sonar" }.configureEach {
    mustRunAfter(":app:lintDebug", ":app:testDebugUnitTest", ":app:jacocoDebugUnitTestReport")
}
