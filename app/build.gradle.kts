import java.util.Properties

plugins {
    id("com.android.application")
}

// Release signing is owner-local: keystore.properties (gitignored) supplies
// the keystore path and passwords; without it release builds stay unsigned
// and CI keeps building debug only. See milestone/release-checklist.md.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val hasReleaseKeystore = keystoreProperties.isNotEmpty()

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

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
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
    // Animated GIF decoding; see docs/decision.md for the history behind this choice.
    implementation("pl.droidsonroids.gif:android-gif-drawable:1.2.33")
    testImplementation("junit:junit:4.13.2")
    // Real org.json implementation for host-JVM unit tests; at runtime the
    // Android framework provides org.json, so this adds no shipped code.
    testImplementation("org.json:json:20231013")
}
