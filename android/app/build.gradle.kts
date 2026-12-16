import java.time.LocalDate
import java.time.ZoneOffset

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Pack keys are not configured here: the app embeds Reedance Studio's fixed keys (install/StudioEmbeddedKeys.kt).
fun buildConfigString(value: String) = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "com.hydro.reedance"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.hydro.reedance"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "0.1.11"
        buildConfigField("String", "BUILD_DATE", "\"${LocalDate.now(ZoneOffset.UTC)}\"")
        // The commit the APK was built from (logged at start, shown on Setup in test builds), to tell which code a phone runs.
        val gitCommit = runCatching {
            providers.exec { commandLine("git", "rev-parse", "--short=7", "HEAD"); isIgnoreExitValue = true }
                .standardOutput.asText.get().trim()
        }.getOrDefault("").ifEmpty { "unknown" }
        buildConfigField("String", "GIT_COMMIT", buildConfigString(gitCommit))
        val instagramAppId = providers.gradleProperty("REEDANCE_INSTAGRAM_APP_ID")
            .orElse(providers.environmentVariable("REEDANCE_INSTAGRAM_APP_ID")).getOrElse("")
        buildConfigField("String", "INSTAGRAM_APP_ID", buildConfigString(instagramAppId))
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The icon in the phone's app list (not the in-app logo): `reedance.launcherIcon` in gradle.properties picks
        // logo3 (the 3D mascot) or logo2 (the drawn one) to try them on a device.
        val launcherIcon = providers.gradleProperty("reedance.launcherIcon").getOrElse("logo3")
        require(launcherIcon in setOf("logo3", "logo2")) { "reedance.launcherIcon must be logo3 or logo2, not $launcherIcon" }
        manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher_$launcherIcon"
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-demo"
            buildConfigField("boolean", "DEMO_BUILD", "true")
        }
        // TEST ONLY: the debug demo (same assets and package, so it updates the
        // debug install in place) but not debuggable, so ART optimises it and Compose's
        // bundled baseline profiles apply. Use it to judge how the app actually feels.
        create("fastDemo") {
            initWith(getByName("debug"))
            // Android Studio picks this variant on a fresh import: the debuggable `debug` build is several times
            // slower (no ART optimisation, no Baseline Profiles), which feels like laggy taps and stuck scrolling.
            isDefault = true
            isDebuggable = false
            isJniDebuggable = false
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug")
            buildConfigField("boolean", "DEMO_BUILD", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            buildConfigField("boolean", "DEMO_BUILD", "false")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["test"].resources.srcDir("../../contracts/v1/fixtures")
    sourceSets["fastDemo"].res.srcDir("src/debug/res")
    // The debug ReeView catalog (REEVIEW_ANDROID_FA.md §8.1): the fixture film for testing on a device, never in release.
    sourceSets["fastDemo"].assets.srcDir("src/debug/assets")
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1,versions/9/OSGI-INF/MANIFEST.MF}" }
}
// No test distribution keys or invented endpoints may reach a release APK.
tasks.matching { it.name.contains("Release", ignoreCase = true) && (it.name.startsWith("assemble") || it.name.startsWith("bundle") || it.name.startsWith("package")) }.configureEach {
    doFirst { error("Production publishing is not configured. Complete docs/RELEASE.md and the production installer security audit before enabling release.") }
}
dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.04.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-process:2.9.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.datastore:datastore-preferences:1.1.4")
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-session:1.6.1")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.12.1")
    implementation("org.bouncycastle:bcprov-jdk18on:1.80")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
