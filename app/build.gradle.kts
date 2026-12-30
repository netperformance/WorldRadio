import java.util.Properties

plugins {
    id("com.android.application") version "8.13.0"
    kotlin("android") version "2.2.20"
    kotlin("plugin.compose") version "2.2.20"
    kotlin("plugin.serialization") version "2.2.20"
}

// Jede ausgelieferte APK bekommt eine neue Version: 0.1.0, dann 0.1.1, 0.1.2 und so weiter.
val version = "0.1.3"

// Der Signaturschluessel liegt nie im Repository, sondern in ../keystore/keystore.properties
// (storeFile, storePassword, keyAlias, keyPassword). Ohne ihn entsteht eine unsignierte Release-APK.
val keyFile = rootProject.file("../keystore/keystore.properties")
val hasOwnKey = keyFile.exists()
val keyProps = Properties().apply { if (hasOwnKey) keyFile.inputStream().use { load(it) } }

android {
    namespace = "de.worldradio.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "de.worldradio.app"
        minSdk = 26
        targetSdk = 36
        versionCode = version.split(".").map(String::toInt).let { (a, b, c) -> a * 10000 + b * 100 + c } // 0.1.0 wird 100
        versionName = version
    }
    signingConfigs {
        if (hasOwnKey) create("own") {
            storeFile = keyFile.resolveSibling(keyProps.getProperty("storeFile"))
            storePassword = keyProps.getProperty("storePassword")
            keyAlias = keyProps.getProperty("keyAlias")
            keyPassword = keyProps.getProperty("keyPassword")
        }
    }
    buildTypes {
        debug { if (hasOwnKey) signingConfig = signingConfigs.getByName("own") }
        release { if (hasOwnKey) signingConfig = signingConfigs.getByName("own") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources { generateLocaleConfig = false }
    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxParallelForks = 3
            it.maxHeapSize = "3g"
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("bilder", project.file("build/bilder").path)
            it.systemProperty("readme", providers.gradleProperty("readme").orNull?.let { dir -> project.file(dir).path }.orEmpty()) // Bilder der README, sonst aus
        }
    }
}

base { archivesName = "WorldRadio-$version" }

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
