plugins {
    id("com.android.application")
}

android {
    namespace = "com.starboii.motionart"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.starboii.motionart"
        minSdk = 33
        targetSdk = 33
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        buildConfig = true
        aidl = true
    }

    packaging {
        resources {
            merges += "META-INF/xposed/*"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    // Animated GIF decoding; see decision.md (2026-12-14) for why this
    // replaces the platform ImageDecoder path on the target device.
    implementation("pl.droidsonroids.gif:android-gif-drawable:1.2.33")
    testImplementation("junit:junit:4.13.2")
}
