import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Version comes from ../version.properties (VERSION_NAME=major.minor.patch)
val versionProps = Properties().apply { file("../version.properties").inputStream().use { load(it) } }
val appVersion: String = versionProps.getProperty("VERSION_NAME").trim()
val appVersionCode: Int = appVersion.split(".").let { it[0].toInt() * 10000 + it[1].toInt() * 100 + it[2].toInt() }

android {
    namespace = "mw.app"
    compileSdk = 34
    defaultConfig {
        applicationId = "mw.app"
        minSdk = 26
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersion
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
