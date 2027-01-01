import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.mp3roid.karaoke"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.mp3roid.karaoke"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0-beta.1"
    }

    // Release signing is optional: without a keystore.properties in the
    // project root the release build is produced unsigned.
    // Your keystore.properties + .jks must NOT go into the repository
    // (see .gitignore and keystore.properties.example).
    val keystorePropsFile = rootProject.file("keystore.properties")
    val hasKeystore = keystorePropsFile.exists()
    val keystoreProps = Properties()
    if (hasKeystore) {
        keystoreProps.load(keystorePropsFile.inputStream())
    }
    signingConfigs {
        if (hasKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProps["storeFile"] as String)
                storePassword = keystoreProps["storePassword"] as String
                keyAlias = keystoreProps["keyAlias"] as String
                keyPassword = keystoreProps["keyPassword"] as String
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        viewBinding = false
    }
}

configurations.all {
    resolutionStrategy.dependencySubstitution {
        substitute(module("androidx.collection:collection")).using(module("androidx.collection:collection-jvm:1.5.0"))
        substitute(module("com.google.errorprone:error_prone_annotations")).using(module("com.google.errorprone:error_prone_annotations:2.36.0"))
        substitute(module("androidx.concurrent:concurrent-futures")).using(module("androidx.concurrent:concurrent-futures:1.2.0"))
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":playback"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource)
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation(libs.gson)

    // NewPipeExtractor: extracts the direct, playable stream URL from the
    // YouTube player API - the same library NewPipe itself uses.
    // Updated to a current release so YouTube's changed player/stream
    // endpoints keep working (see https://github.com/TeamNewPipe/NewPipeExtractor).
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")

    // Core library desugaring is required by NewPipeExtractor on Android
    // with a minSdk below 33.
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
}
