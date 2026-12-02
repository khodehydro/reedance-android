import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val localPackKey: String = Properties().let { properties ->
    rootProject.file("local.properties")
        .takeIf { it.isFile }
        ?.inputStream()
        ?.use { properties.load(it) }
    properties.getProperty("REEDANCE_ENC_MAIN_KEY", "")
}
val configuredPackKey = providers.gradleProperty("REEDANCE_ENC_MAIN_KEY")
    .orElse(providers.environmentVariable("REEDANCE_ENC_MAIN_KEY"))
    .orElse(localPackKey)
    .getOrElse("")
val debugTestPackKey = "BPSD3ZmhDgXDQatI9ky7znf3Gdk0A8m0p09qJErcd7U"
fun buildConfigString(value: String) = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "com.hydro.reedance"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.hydro.reedance"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.1.4"
        buildConfigField("String", "BUILD_DATE", "\"${LocalDate.now(ZoneOffset.UTC)}\"")
        val instagramAppId = providers.gradleProperty("REEDANCE_INSTAGRAM_APP_ID")
            .orElse(providers.environmentVariable("REEDANCE_INSTAGRAM_APP_ID")).getOrElse("")
        buildConfigField("String", "INSTAGRAM_APP_ID", buildConfigString(instagramAppId))
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-demo"
            buildConfigField("String", "PACK_ENC_MAIN_KEY", buildConfigString(configuredPackKey.ifBlank { debugTestPackKey }))
            buildConfigField("boolean", "PACK_ENC_TEST_KEY", configuredPackKey.isBlank().toString())
            buildConfigField("boolean", "DEMO_BUILD", "true")
        }
        // TEST ONLY: the debug demo (same test key, assets and package, so it updates the
        // debug install in place) but not debuggable, so ART optimises it and Compose's
        // bundled baseline profiles apply. Use it to judge how the app actually feels.
        create("fastDemo") {
            initWith(getByName("debug"))
            isDebuggable = false
            isJniDebuggable = false
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug")
            buildConfigField("String", "PACK_ENC_MAIN_KEY", buildConfigString(configuredPackKey.ifBlank { debugTestPackKey }))
            buildConfigField("boolean", "PACK_ENC_TEST_KEY", configuredPackKey.isBlank().toString())
            buildConfigField("boolean", "DEMO_BUILD", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            buildConfigField("String", "PACK_ENC_MAIN_KEY", buildConfigString(configuredPackKey))
            buildConfigField("boolean", "PACK_ENC_TEST_KEY", "false")
            buildConfigField("boolean", "DEMO_BUILD", "false")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["test"].resources.srcDir("../../contracts/v1/fixtures")
    sourceSets["fastDemo"].assets.srcDir("src/debug/assets")
    sourceSets["fastDemo"].res.srcDir("src/debug/res")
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
