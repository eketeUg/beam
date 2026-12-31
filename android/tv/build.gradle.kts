plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signing = rootProject.extra["beamSigning"] as java.util.Properties?

android {
    namespace = "dev.cast.tv"
    compileSdk = 34
    defaultConfig {
        applicationId = "app.beam.tv"
        minSdk = 26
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
