plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "id.atla5s.fbneo"
    compileSdk = 34

    defaultConfig {
        applicationId = "id.atla5s.fbneo"
        minSdk = 24
        // 28 keeps plain file access to ROM folders, which the core needs (it opens paths).
        targetSdk = 28
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.3.$versionCode"
    }

    signingConfigs {
        create("release") {
            val path = System.getenv("FBNEO_KEYSTORE")
            if (path != null) {
                storeFile = file(path)
                storePassword = "android"
                keyAlias = "fbneo"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            ndk { abiFilters += "arm64-v8a" }
        }
        debug {
            // x86_64 + fake core: only for the emulator test
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
            externalNativeBuild { cmake { arguments += "-DBUILD_TESTCORE=ON" } }
        }
    }

    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    // the core is loaded with dlopen by path, so native libraries must be extracted
    packaging { jniLibs { useLegacyPackaging = true } }
    buildFeatures { buildConfig = true }
    lint { disable += "ExpiredTargetSdkVersion" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].java.srcDir("src/main/kotlin")
    sourceSets["test"].java.srcDir("src/test/kotlin")
}

dependencies {
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    testImplementation("junit:junit:4.13.2")
}
