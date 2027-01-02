plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("jacoco")
}

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.TimeZone

val versionPropertiesFile = rootProject.file("version.properties")
if (!versionPropertiesFile.isFile) {
    throw GradleException("Missing version.properties at ${versionPropertiesFile.absolutePath}")
}
val versionProps = Properties().apply {
    versionPropertiesFile.inputStream().use { load(it) }
}

fun readRequiredVersionComponent(key: String, range: IntRange): Int {
    val raw = versionProps.getProperty(key)?.trim()
        ?: throw GradleException("Missing '$key' in version.properties")
    val value = raw.toIntOrNull()
        ?: throw GradleException("Invalid integer for '$key' in version.properties: '$raw'")
    if (value !in range) {
        throw GradleException("'$key' out of range $range in version.properties: $value")
    }
    return value
}

val versionMajor = readRequiredVersionComponent("VERSION_MAJOR", 0..99)
val versionMinor = readRequiredVersionComponent("VERSION_MINOR", 0..99)
val versionPatch = readRequiredVersionComponent("VERSION_PATCH", 0..99)
val baseVersionCode = versionMajor * 10_000 + versionMinor * 100 + versionPatch
if (baseVersionCode <= 0) {
    throw GradleException("Derived base versionCode must be > 0, got $baseVersionCode")
}
val wearVersionCodeOffset = 20_000_000
val resolvedWearVersionCode = wearVersionCodeOffset + baseVersionCode
val resolvedVersionName = "$versionMajor.$versionMinor.$versionPatch"
val apkVersionName = if (versionPatch == 0) {
    "$versionMajor.$versionMinor"
} else {
    resolvedVersionName
}

val apkBuildTimestamp: String = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).apply {
    timeZone = TimeZone.getTimeZone("UTC")
}.format(Date())
val apkBuildLabel = "v$apkVersionName-$apkBuildTimestamp"
val includeBuildTimestamp = (project.findProperty("includeTimestamp") as? String) == "true"
val resolvedBuildTimestamp: String = if (includeBuildTimestamp) {
    apkBuildTimestamp
} else {
    "dev"
}

android {
    namespace = "com.example.healthjournal.wear"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.healthjournal"
        minSdk = 30
        targetSdk = 35
        versionCode = resolvedWearVersionCode
        versionName = resolvedVersionName

        buildConfigField("String", "BUILD_TIMESTAMP", "\"$resolvedBuildTimestamp\"")
        buildConfigField("String", "APK_BUILD_LABEL", "\"$apkBuildLabel\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val signingKeystorePath = System.getenv("SIGNING_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
    val signingStorePassword = System.getenv("SIGNING_STORE_PASSWORD")?.takeIf { it.isNotBlank() }
    val signingKeyAlias = System.getenv("SIGNING_KEY_ALIAS")?.takeIf { it.isNotBlank() }
    val signingKeyPassword = System.getenv("SIGNING_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
    val signingKeystoreFile = signingKeystorePath?.let { rootProject.file(it) }
    val hasReleaseSigning = signingKeystoreFile?.isFile == true &&
        signingStorePassword != null &&
        signingKeyAlias != null &&
        signingKeyPassword != null

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = signingKeystoreFile
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("dist") {
            initWith(getByName("debug"))
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    java {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(25))
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        xmlReport = true
        htmlReport = true
        abortOnError = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/LICENSE.md"
            excludes += "META-INF/LICENSE-notice.md"
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("wear-${variant.name}-$apkBuildLabel.apk")
        }
    }
}

jacoco {
    toolVersion = "0.8.14"
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    systemProperty("healthjournal.includeTimestamp", includeBuildTimestamp.toString())
    systemProperty("healthjournal.versionPropertiesPath", versionPropertiesFile.absolutePath)
    systemProperty("healthjournal.projectRootDir", rootProject.projectDir.absolutePath)
    extensions.configure(org.gradle.testing.jacoco.plugins.JacocoTaskExtension::class.java) {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
}

val jacocoExclusions = listOf(
    "**/R.class",
    "**/R$*.class",
    "**/BuildConfig.*",
    "**/Manifest*.*",
    "**/*_Impl*.*",
    "**/ComposableSingletons$*.*",
    "com/example/healthjournal/wear/WearMainActivity*",
    "com/example/healthjournal/wear/data/local/WearDatabase*",
    "com/example/healthjournal/wear/sync/PlayServicesWearDataLayerClient*",
    "com/example/healthjournal/wear/sync/WearDataLayerListenerService*",
    "com/example/healthjournal/wear/sync/WearSyncRetryWorker*",
    "com/example/healthjournal/wear/ui/screens/**",
    "com/example/healthjournal/wear/ui/components/**",
    "com/example/healthjournal/wear/ui/theme/WearTheme*",
    "com/example/healthjournal/wear/navigation/**",
    "com/example/healthjournal/wear/workout/HealthServicesWorkoutSensorController*",
    "com/example/healthjournal/wear/workout/AndroidWorkoutOngoingController*",
    "com/example/healthjournal/wear/surfaces/TodaySummaryTileService*",
    "com/example/healthjournal/wear/surfaces/HydrationComplicationService*",
    "com/example/healthjournal/wear/surfaces/WeeklyWorkoutsComplicationService*",
    "com/example/healthjournal/wear/surfaces/AndroidWearSurfaceRefreshDispatcher*",
    "com/example/healthjournal/wear/surfaces/WearSurfaceSnapshotLoader*"
)

tasks.register<org.gradle.testing.jacoco.tasks.JacocoReport>("jacocoDebugUnitTestReport") {
    group = "verification"
    description = "Generates JaCoCo XML and HTML coverage reports for Wear debug JVM unit tests."
    dependsOn("testDebugUnitTest")
    reports {
        xml.required.set(true)
        xml.outputLocation.set(
            layout.buildDirectory.file("reports/jacoco/jacocoDebugUnitTestReport/jacocoDebugUnitTestReport.xml")
        )
        html.required.set(true)
        html.outputLocation.set(
            layout.buildDirectory.dir("reports/jacoco/jacocoDebugUnitTestReport/html")
        )
    }
    val kotlinClasses = fileTree(
        layout.buildDirectory.dir("intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes")
    ) {
        exclude(jacocoExclusions)
    }
    val javaClasses = fileTree(
        layout.buildDirectory.dir("intermediates/javac/debug/compileDebugJavaWithJavac/classes")
    ) {
        exclude(jacocoExclusions)
    }
    classDirectories.setFrom(files(kotlinClasses, javaClasses))
    sourceDirectories.setFrom(files("$projectDir/src/main/java"))
    executionData.setFrom(
        fileTree(layout.buildDirectory) {
            include(
                "jacoco/testDebugUnitTest.exec",
                "outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec"
            )
        }
    )
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(project(":core-domain"))

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")

    // Vendor-neutral Wear OS 3.0+ Compose, Data Layer, Health Services, Tiles & Complications
    implementation("androidx.wear.compose:compose-material3:1.0.0-alpha29")
    implementation("androidx.wear.compose:compose-foundation:1.4.0")
    implementation("androidx.wear.compose:compose-navigation:1.4.0")
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    implementation("androidx.health:health-services-client:1.0.0-rc02")
    implementation("androidx.wear.tiles:tiles:1.4.1")
    implementation("androidx.wear.protolayout:protolayout:1.2.1")
    implementation("androidx.wear.protolayout:protolayout-material:1.2.1")
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1")

    // Room, WorkManager & Gson for offline-first Watch caching and sync queue
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    implementation("com.google.code.gson:gson:2.10.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("io.mockk:mockk:1.13.9")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
