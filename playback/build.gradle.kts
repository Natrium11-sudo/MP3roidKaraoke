plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.mp3roid.karaoke.playback"
    compileSdk = 37

    defaultConfig {
        minSdk = 24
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
    api(project(":core"))
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource)
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
}
