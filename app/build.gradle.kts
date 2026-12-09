plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.screenlocker"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example.screenlocker"
        minSdk = 28
        targetSdk = 34
        versionCode = 202612007
        versionName = "2026.12.7"
    }
    // Fixed key so every build is signed the same and installs as an update over the last one.
    signingConfigs.getByName("debug") {
        storeFile = file("screenlocker.keystore")
        storePassword = "screenlocker"
        keyAlias = "screenlocker"
        keyPassword = "screenlocker"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
// Deliberately no dependencies: no ads, no analytics, no INTERNET permission.
