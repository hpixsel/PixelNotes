plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "io.hpixsel.pixelnotes"
    compileSdk = 35
    defaultConfig {
        applicationId = namespace
        minSdk = 28
        targetSdk = 35
        versionCode = property("versionCode").toString().toInt()
        versionName = property("versionName").toString()
    }
    buildFeatures { compose = true; buildConfig = true }
    sourceSets["main"].java.srcDir("../shared/src")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    val signing = System.getenv("PIXEL_KEYSTORE")
    if (signing != null) {
        signingConfigs.create("distribution") {
            storeFile = file(signing)
            storePassword = System.getenv("PIXEL_PASSWORD")
            keyAlias = "pixelnotes"
            keyPassword = storePassword
        }
        buildTypes["release"].signingConfig = signingConfigs["distribution"]
    }
    buildTypes["debug"].applicationIdSuffix = ".debug"
}
kotlin { compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
}
