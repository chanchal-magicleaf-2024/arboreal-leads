plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.arborealbio.leads"
    compileSdk = 35
    defaultConfig {
        // A separate test app: it installs beside the earlier trial and leaves its leads alone.
        applicationId = "com.arborealbio.leads.scan"
        minSdk = 23
        targetSdk = 34
        versionCode = 3
        versionName = "0.3-scan-test"
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core:1.13.1")
    // Bundled readers: they work offline from the first launch.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-devanagari:16.0.1")
}
