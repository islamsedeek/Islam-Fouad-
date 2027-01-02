import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The signing key stays out of git. Without it, use the debug build.
val keyFile = rootProject.file("keystore.properties")
val key = Properties().apply { if (keyFile.exists()) keyFile.inputStream().use { load(it) } }

android {
    namespace = "com.islamfouad.carlauncher"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "com.islamfouad.carlauncher"
        minSdk = 26
        targetSdk = 29 // the head unit really runs Android 10
        versionCode = 31
        versionName = "1.30"
    }
    flavorDimensions += "device"
    productFlavors {
        create("car") { dimension = "device" }
        create("phone") { dimension = "device"; applicationIdSuffix = ".phone"; targetSdk = 36 } // Play Protect blocks apps made for old versions
        create("radio") { dimension = "device"; applicationIdSuffix = ".radio"; targetSdk = 36 } // the radio alone, across a phone's screen
    }
    signingConfigs {
        if (keyFile.exists()) create("release") {
            storeFile = rootProject.file(key.getProperty("storeFile"))
            storePassword = key.getProperty("storePassword")
            keyAlias = key.getProperty("keyAlias")
            keyPassword = key.getProperty("keyPassword")
        }
    }
    buildTypes { release { signingConfig = signingConfigs.findByName("release") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions { jvmTarget = "1.8" }
    lint { checkReleaseBuilds = false } // lint only objects to targetSdk 29, a Play Store rule
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    // The unit's own MediaPlayer cannot be trusted with redirected live streams.
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("com.batoulapps.adhan:adhan:1.2.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
