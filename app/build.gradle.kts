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
val resolvedVersionCode = versionMajor * 10_000 + versionMinor * 100 + versionPatch
if (resolvedVersionCode <= 0) {
    throw GradleException("Derived versionCode must be > 0, got $resolvedVersionCode")
}
val resolvedVersionName = "$versionMajor.$versionMinor.$versionPatch"
val apkVersionName = if (versionPatch == 0) {
    "$versionMajor.$versionMinor"
} else {
    resolvedVersionName
}

val apkBuildTimestamp: String = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).apply {
    timeZone = TimeZone.getTimeZone("UTC")
}.format(Date())
val includeBuildTimestamp = (project.findProperty("includeTimestamp") as? String) == "true"
val resolvedBuildTimestamp: String = if (includeBuildTimestamp) {
    apkBuildTimestamp
} else {
    "dev"
}

android {
    namespace = "com.example.healthjournal"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.healthjournal"
        minSdk = 26
        targetSdk = 35
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName

        buildConfigField("String", "BUILD_TIMESTAMP", "\"$resolvedBuildTimestamp\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The Allure listener breaks Compose UI tests ("No compose hierarchies found").
        // Run Compose instrumented tests with: -PcomposeRunner=true
        if ((project.findProperty("composeRunner") as? String) != "true") {
            testInstrumentationRunnerArguments["listener"] = "io.qameta.allure.kotlin.junit4.AllureJunit4"
        }
        vectorDrawables {
            useSupportLibrary = true
        }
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
        // Slim distribution build: debug-signed, non-debuggable, minified + resource-shrunk
        // so the APK stays under Drive's virus-scan budget. Dev loop keeps
        // using unminified `debug`; upload `dist` artifacts to Drive.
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

    sourceSets {
        getByName("androidTest") {
            assets.srcDir("$projectDir/schemas")
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("app-${variant.name}-v$apkVersionName-$apkBuildTimestamp.apk")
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
)

tasks.register<org.gradle.testing.jacoco.tasks.JacocoReport>("jacocoDebugUnitTestReport") {
    group = "verification"
    description = "Generates JaCoCo XML and HTML coverage reports for debug JVM unit tests."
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

tasks.register<Exec>("pullAllureResults") {
    group = "verification"
    description = "Pulls Allure results from the connected device"
    commandLine("adb", "pull", "/sdcard/Download/allure-results/.", layout.buildDirectory.dir("allure-results").get().asFile.absolutePath)
    doFirst {
        val resultsDir = layout.buildDirectory.dir("allure-results").get().asFile
        if (!resultsDir.exists()) resultsDir.mkdirs()
    }
}

dependencies {
    implementation(project(":core-domain"))

    val room_version = "2.7.1"
    val work_version = "2.9.0"

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.tracing:tracing:1.2.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.health.connect:connect-client:1.1.0-alpha11")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    // Room
    implementation("androidx.room:room-runtime:$room_version")
    implementation("androidx.room:room-ktx:$room_version")
    ksp("androidx.room:room-compiler:$room_version")
    androidTestImplementation("androidx.room:room-testing:$room_version")

    // Google Sign-In (Credential Manager)
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("com.google.android.gms:play-services-auth:21.2.0")

    // Google Drive REST API
    implementation("com.google.api-client:google-api-client-android:2.6.0")
    implementation("com.google.apis:google-api-services-drive:v3-rev20240521-2.0.0")
    implementation("com.google.auth:google-auth-library-oauth2-http:1.61.0")

    // WorkManager for sync
    implementation("androidx.work:work-runtime-ktx:$work_version")
    androidTestImplementation("androidx.work:work-testing:$work_version")

    // Google Play Services Wearable Data Layer for vendor-neutral Wear OS companion sync
    implementation("com.google.android.gms:play-services-wearable:18.2.0")

    // Health Connect
    implementation("androidx.health.connect:connect-client:1.1.0-alpha11")

    // CameraX
    val camerax_version = "1.4.0"
    implementation("androidx.camera:camera-core:$camerax_version")
    implementation("androidx.camera:camera-camera2:$camerax_version")
    implementation("androidx.camera:camera-lifecycle:$camerax_version")
    implementation("androidx.camera:camera-view:$camerax_version")
    implementation("androidx.camera:camera-extensions:$camerax_version")

    // Bundled ML Kit Barcode Scanning (offline-capable, no Play Services model download)
    implementation("com.google.mlkit:barcode-scanning:17.3.0")

    // Coil for image loading
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Gson for JSON serialization
    implementation("com.google.code.gson:gson:2.10.1")

    // Networking for token exchange
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Rich Text Editor
    implementation("com.mohamedrejeb.richeditor:richeditor-compose:1.0.0-rc10")

    // PDF Generation
    implementation("com.itextpdf:itext7-core:7.2.5")

    // Zip AES-256 encryption for full backups
    implementation("net.lingala.zip4j:zip4j:2.12.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("io.mockk:mockk:1.13.9")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.0")
    testImplementation("androidx.credentials:credentials:1.3.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("io.mockk:mockk-android:1.13.9")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("io.qameta.allure:allure-kotlin-android:2.4.0")
    androidTestImplementation("io.qameta.allure:allure-kotlin-junit4:2.4.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
