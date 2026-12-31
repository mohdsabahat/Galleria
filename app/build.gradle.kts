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
        if (project.hasProperty("testCopy")) applicationIdSuffix = ".test" // -PtestCopy: beside the real app, with its own data
        minSdk = 29
        targetSdk = 35
        // Raised with every merge to main (tools/check-version.sh). The code follows from the name, so local and
        // GitHub builds of one version install over each other.
        versionName = "0.10.1"
        versionCode = versionName!!.split(".").fold(0) { code, part -> code * 100 + part.toInt() }
        // Sideloaded to a Redmi Note 13 Pro (arm64) only: keeps native libs small.
        ndk { abiFilters += "arm64-v8a" }
    }

    // Release signing comes from env vars (set by CI). Without them, fall back to the debug key.
    val keystorePath = System.getenv("KEYSTORE_PATH")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    // The test copy has a name of its own, so that the two are not mixed up.
    if (project.hasProperty("testCopy")) sourceSets.getByName("debug").res.srcDir("src/testCopy/res")

    packaging { jniLibs { useLegacyPackaging = true } } // compress native libs in the APK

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
    implementation(libs.androidx.dynamicanimation) // springs for pinch zoom (39 KB)
    implementation(libs.androidx.print) // printing a photo (about 20 KB)
    implementation(libs.androidx.litert) // M0.2 spike: measuring size
}
