import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// The voices that read books aloud (MED-100, ARCH-210): NeuTTS Mini 1 through its C interface. The library is a
// large binary staged by tools/fetch-book-voice.sh, never committed. Without it the module compiles a stub and books
// are read by the system's voice. The model is in the :bookvoicepack asset pack (on demand on Google Play);
// composeApp's `direct` flavour packages the same files.
val native = file("libs/arm64-v8a/libneutts.so")
val hasNeuTts = native.isFile && file("libs/include/neutts.h").isFile

android {
    namespace = "com.szdict.bookvoice"
    compileSdk = 36
    ndkVersion = "28.2.13676358"
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets.getByName("main").kotlin.srcDir(if (hasNeuTts) "src/neutts/kotlin" else "src/stub/kotlin")
    // ndk-build comes with the NDK, so no CMake is needed; it also packages the prebuilt libneutts.so.
    if (hasNeuTts) externalNativeBuild { ndkBuild { path = file("src/main/jni/Android.mk") } }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

// A release without the voices is a build error: CI passes -PrequireBookVoice.
val checkBookVoice by tasks.registering {
    val found = hasNeuTts
    val model = rootProject.file("bookvoicepack/src/main/assets/book-voice/neutts-backbone-q8_0.gguf").isFile
    val strict = providers.gradleProperty("requireBookVoice").isPresent
    doLast {
        if (!found || !model) {
            val message = "Books: NeuTTS is not staged, the system's voice reads them; run app/tools/fetch-book-voice.sh"
            if (strict) throw GradleException(message) else logger.warn("WARNING: $message")
        }
    }
}
tasks.named("preBuild") { dependsOn(checkBookVoice) }
