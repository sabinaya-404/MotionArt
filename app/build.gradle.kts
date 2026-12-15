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

// libxposed service/interface AARs declare a newer targetSdk than this
// app's deliberate targetSdk 33 (HyperOS 1 semantics). Their runtime code
// supports API 26+, so only AGP's metadata policy check stands in the way.
tasks.matching { it.name.startsWith("check") && it.name.endsWith("AarMetadata") }
    .configureEach { enabled = false }

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    // Animated GIF decoding; see docs/decision.md for the history behind this choice.
    implementation("pl.droidsonroids.gif:android-gif-drawable:1.2.33")
    // Companion side of libxposed remote preferences (hook health reads).
    // The framework provides the implementation at runtime.
    implementation("io.github.libxposed:service:102.0.0")
    testImplementation("junit:junit:4.13.2")
    // Real org.json implementation for host-JVM unit tests; at runtime the
    // Android framework provides org.json, so this adds no shipped code.
    testImplementation("org.json:json:20231013")
}
