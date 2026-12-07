import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// Evaluation harness only: runs Google's ML Kit Chinese text recogniser and this project's own
// recogniser on the same images on a device and writes both results as JSON (tools/ocr-eval).
// ML Kit is a dependency of this module's instrumented tests and of nothing else; no app module
// may depend on this one.
android {
    namespace = "com.szdict.ocrbaseline"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources { noCompress += listOf("tflite") }
    // Optional evaluation-only tracer, built explicitly by tools/build_native_trace.py.
    sourceSets.getByName("androidTest").jniLibs.srcDir(layout.buildDirectory.dir("generated/nativeTrace"))
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    androidTestImplementation(project(":recognition"))
    androidTestImplementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    androidTestImplementation(kotlin("test"))
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
