import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.mp3roid.karaoke.tv"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.mp3roid.karaoke.tv"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.1.0-beta.1"
    }

    val signingPropsFile = rootProject.file("../.signing/signing.properties")
    val hasSigning = signingPropsFile.exists()
    val signingProps = Properties()
    if (hasSigning) signingProps.load(signingPropsFile.inputStream())

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = File(signingProps.getProperty("storeFile"))
                storePassword = File(signingProps.getProperty("storePasswordFile")).readText().trim()
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = File(signingProps.getProperty("keyPasswordFile")).readText().trim()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasSigning) signingConfig = signingConfigs.getByName("release")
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
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.common)
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
}
