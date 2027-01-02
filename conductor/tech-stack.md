# Health Journal Technology Stack

## Core Technologies
- **Language:** [Kotlin](https://kotlinlang.org/) - The primary language for Android development, offering safety and expressiveness.
- **UI Framework:** [Jetpack Compose](https://developer.android.com/compose) - Modern declarative toolkit for building native UI using Material 3.
- **Database:** [Room](https://developer.android.com/training/data-storage/room) - SQLite abstraction layer for robust local data persistence.

## Architecture & Logic
- **Pattern:** MVVM (Model-View-ViewModel) - Ensures separation of concerns between UI, business logic, and data.
- **Data Serialization:** [Gson](https://github.com/google/gson) - Used with Room TypeConverters to persist multi-media collections.
- **Rich Text Editor:** [richeditor-compose](https://github.com/MohamedRejeb/Compose-Rich-Editor) - A fully-featured rich text editor library for Jetpack Compose.
- **Rich Text Rendering:** Native Jetpack Compose `AnnotatedString` combined with a custom `HtmlParser` utility and `RichTextState` for consistent formatting support.
- **Repository Pattern:** Centralizes data access from local and potentially remote sources.
- **Background Tasks:** [WorkManager](https://developer.android.com/topic/libraries/architecture/workmanager) - For reliable background synchronization with Google Drive.

## Specialized Integrations
- **Health Data:** [Health Connect](https://developer.android.com/health-and-fitness/guides/health-connect) - Unified platform for accessing and sharing health/fitness data.
- **Cloud Storage:** [Google Drive API](https://developers.google.com/drive/api) - Used for user-controlled cloud backup and synchronization.
- **Authentication:** [Credential Manager](https://developer.android.com/training/sign-in/credential-manager) - Modern API for secure user authentication, including Google Sign-In.
- **Camera:** [CameraX](https://developer.android.com/training/camerax) - Jetpack library for simplified camera integration.
- **Barcode Scanning (added 2026-11-30):** Bundled [ML Kit Barcode Scanning](https://developers.google.com/ml-kit/vision/barcode-scanning/android) (`com.google.mlkit:barcode-scanning:17.3.0`) paired with CameraX (`EAN_13`, `EAN_8`, `UPC_A`, `UPC_E`) for offline-capable on-device scanning without Google Play Services model download.
- **Food Catalog API (added 2026-11-30):** [Open Food Facts API v2](https://openfoodfacts.github.io/openfoodfacts-server/api/) via `OkHttp` + `Gson` (`User-Agent: HealthJournal/<version> (Android)`), cached locally in Room `food_catalog` with 30-day staleness refresh.

## Testing & Quality
- **Unit Testing:** JUnit 4, MockK - For robust business logic and ViewModel testing.
- **Coverage (added 2026-12-08):** Gradle `jacoco` (`0.8.14`) via `:app:jacocoDebugUnitTestReport` generating XML/HTML reports on JDK 25 (`>= 80.0%` New Code coverage gate).
- **UI Testing:** Jetpack Compose Testing - For verifying UI behavior.
- **Reporting:** [Allure](https://allurereport.org/) - Comprehensive test reporting tool.

## Build & CI
- **Build Toolchain (added 2026-12-02):** JDK 25 (`java.toolchain = 25` with Android/Kotlin `JVM_21` bytecode target) on Gradle 9.6.
- **Continuous Integration (added 2026-12-02):** GitHub Actions on `ubuntu-latest` (`gradle/actions/setup-gradle@v4`, `gradle/actions/wrapper-validation@v4`, `actions/setup-java@v4` Temurin JDK 25, `dorny/paths-filter@v3`).
- **Static Analysis & SCA Gates (added 2026-12-08):** SonarCloud via `org.sonarqube` (`7.6.0.18749`) with Android Lint + JaCoCo XML ingestion (`SonarCloud Code Analysis` GitHub App Check Run) and checksum-pinned Snyk Open Source CLI (`v1.1309.1`) scanning `distRuntimeClasspath` (`main`-only `snyk monitor`).

## Wear OS Companion (added 2026-12-24)
- **Shared Core Module (`:core-domain`):** Pure Kotlin/JVM library module (`org.jetbrains.kotlin.jvm`, JVM 21 target on JDK 25 toolchain, `gson` + JUnit 4) housing version calculation, unit conversion, vital/hydration validation, calorie estimation, tag canonicalization, note formatting, workout helpers, sync DTO contracts, clock-skew bounds, deterministic LWW merge, and queue coalescing/cap rules with zero Android framework dependencies.
- **Wear OS Companion Module (`:wear`):** Vendor-neutral Wear OS 3.0+ application (`minSdk = 30`, `targetSdk = 35`, `compileSdk = 35`) sharing `applicationId` with `:app` via `+20_000_000` multi-APK `versionCode` prefixing; zero Samsung/Galaxy/One UI Watch SDKs or vendor `<uses-feature>` filters.
- **Wear UI & Surfaces:** Wear Compose (`androidx.wear.compose:compose-material3`, `compose-foundation`, `compose-navigation`), `androidx.wear.tiles:tiles`, `androidx.wear.protolayout` (`protolayout`, `protolayout-material`), and `androidx.wear.watchface:watchface-complications-data-source-ktx`.
- **Wear Connectivity & Optional Sensors:** Google Play Services Wearable Data Layer (`com.google.android.gms:play-services-wearable`) and Wear Health Services (`androidx.health:health-services-client`) probed optionally at runtime with `BODY_SENSORS` fallback.
