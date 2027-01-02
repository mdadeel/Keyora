import java.util.Properties

plugins {
    id("com.android.application")
}

// Kept out of git. Without it, release builds come out unsigned (CI, other people's checkouts)
val keystore = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

android {
    namespace = "com.keyora.ime"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.keyora.ime"
        minSdk = 26
        targetSdk = 37
        versionCode = 18
        versionName = "1.11.0"
        testInstrumentationRunner = "com.keyora.ime.DeviceTests"
    }

    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            // Keys made with the same password as the store leave keyPassword out, so fall back to it
            keyPassword = keystore.getProperty("keyPassword") ?: keystore.getProperty("storePassword")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    // An encrypted list of libraries that only Google can read; F-Droid and IzzyOnDroid reject APKs that carry it
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.security:security-crypto:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    testImplementation("junit:junit:4.13.2")
}
