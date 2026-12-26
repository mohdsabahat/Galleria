plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    // Package ID deliberately does not contain the (tentative) app name.
    namespace = "dev.sabahat.photos"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.sabahat.photos"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // Sideloaded to a Redmi Note 13 Pro (arm64) only: keeps native libs small.
        ndk { abiFilters += "arm64-v8a" }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Personal sideload build: sign with the debug key for now.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // Every addition >200 KB needs approval (see docs/DECISIONS.md).
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.recyclerview)
}
