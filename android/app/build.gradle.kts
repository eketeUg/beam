plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signing = rootProject.extra["beamSigning"] as java.util.Properties?

android {
    namespace = "dev.cast"
    compileSdk = 34
    defaultConfig {
        applicationId = "app.beam"
        minSdk = 29          // Android 10: needed for audio capture
        targetSdk = 34
        versionCode = rootProject.extra["beamVersionCode"] as Int
        versionName = rootProject.extra["beamVersionName"] as String
    }
    signingConfigs {
        if (signing != null) create("beam") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        // With the Beam key present, debug and release builds share it, so either can update the other.
        getByName("debug") { if (signing != null) signingConfig = signingConfigs.getByName("beam") }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = if (signing != null) signingConfigs.getByName("beam") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":updater"))
}
