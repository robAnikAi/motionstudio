plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.motionstudio.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.motionstudio.app"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "2.0.0-build"
        // The maintained FFmpeg build ships arm64-v8a (phones) and x86_64 (emulators).
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/AL2.0", "META-INF/LGPL2.1")
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation("org.jetbrains.kotlin:kotlin-stdlib:1.9.24")
    // FFmpegKit was retired upstream (binaries removed from Maven Central in April 2025);
    // this is the maintained fork with the same com.arthenica.ffmpegkit API.
    implementation("dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.7")
    // The ffmpeg-kit AAR references com.arthenica.smartexception.java.Exceptions but its POM
    // declares no dependencies, so without this the first FFmpeg call dies with
    // NoClassDefFoundError. Upstream ffmpeg-kit shipped the same artifact.
    implementation("com.arthenica:smart-exception-java:0.2.1")
}
