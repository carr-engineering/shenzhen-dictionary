import org.gradle.kotlin.dsl.support.serviceOf
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
}

val onnxRuntime = "1.24.3"
val onnxRuntimeFramework = file("ios-frameworks/onnxruntime.xcframework")
// The reduced Android runtime (ci/onnxruntime.lock, tools/fetch_ort_android.sh): the same Java API
// with only the kernels of the shipped models. Without it, the full upstream AAR.
val reducedOnnxRuntime = file("libs/onnxruntime-android.aar")

/** Compiles the pronunciation scorer for one iOS target (ARCH-215). Android builds the same sources in `:core-native`. */
fun pronunciationLibrary(target: String, simulator: Boolean) = tasks.register("pronunciation${target.replaceFirstChar { it.uppercase() }}") {
    val sources = file("src/nativeInterop/pronunciation")
    val output = layout.buildDirectory.dir("pronunciation/$target")
    inputs.files(sources.resolve("scorer.cpp"), sources.resolve("scorer.h"))
    outputs.dir(output)
    val processes = serviceOf<ExecOperations>()
    doLast {
        val dir = output.get().asFile
        processes.exec {
            commandLine(
                "xcrun", "--sdk", if (simulator) "iphonesimulator" else "iphoneos", "clang++", "-c", "-O3", "-ffast-math", "-std=c++17", "-fvisibility=hidden",
                "-target", "arm64-apple-ios16.0" + if (simulator) "-simulator" else "", sources.resolve("scorer.cpp").path, "-o", dir.resolve("scorer.o").path,
            )
        }
        processes.exec { commandLine("xcrun", "libtool", "-static", "-o", dir.resolve("libpronunciation.a").path, dir.resolve("scorer.o").path) }
    }
}

// On-device text recognition (OCR with per-character alternatives) and handwriting recognition.
// commonMain holds the platform-neutral contract plus all geometry, image preparation and decoding;
// androidMain only runs the neural graphs (ONNX Runtime) and loads
// the bundled model assets.
kotlin {
    android {
        namespace = "com.szdict.recognition"
        compileSdk = 36
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        optimization {
            consumerKeepRules.file("consumer-rules.pro")
            consumerKeepRules.publish = true
        }
        // The models are assets; the app stores them uncompressed, to map them straight out of the APK.
        androidResources {
            enable = true
            noCompress += "onnx"
            // The TensorFlow Lite original of the handwriting graph lies beside the converted one, for
            // the iOS and Web builds, which still run it; Android ships only the converted one.
            ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~:!*.tflite"
        }
        withHostTest {}
        withDeviceTestBuilder { sourceSetTreeName = "test" }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    // Web: the same pipelines; the graphs run in a worker (wasmJsMain), OCR with ONNX Runtime Web and
    // handwriting with the TFLite Web runtime.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }

    // iOS: handwriting runs through the TensorFlow Lite C API (iosMain), from the static
    // TensorFlowLiteC.xcframework in ios-frameworks/ (tools/fetch_ios_frameworks.sh); OCR runs through
    // ONNX Runtime's C API, from the static onnxruntime.xcframework in the same directory (both
    // restored by tools/fetch_ios_frameworks.sh).
    // The cinterop klibs record `-framework <name> -lc++`; the framework search paths are added here
    // for this module's own binaries (tests). An app linking a static Kotlin framework links the
    // xcframeworks itself.
    listOf(iosArm64() to "ios-arm64", iosSimulatorArm64() to "ios-arm64_x86_64-simulator").forEach { (target, slice) ->
        val frameworks = file("ios-frameworks/TensorFlowLiteC.xcframework/$slice")
        val onnxRuntimeSlice = onnxRuntimeFramework.resolve(slice)
        target.compilations.getByName("main").cinterops.create("tflite") {
            definitionFile.set(file("src/nativeInterop/cinterop/tflite.def"))
            packageName("com.szdict.recognition.tflite")
            compilerOpts("-F${frameworks.absolutePath}")
        }
        target.compilations.getByName("main").cinterops.create("ort") {
            definitionFile.set(file("src/nativeInterop/cinterop/ort.def"))
            packageName("com.szdict.recognition.ort")
            compilerOpts("-F${onnxRuntimeSlice.absolutePath}")
        }
        val scorer = pronunciationLibrary(target.name, simulator = slice.endsWith("simulator"))
        target.compilations.getByName("main").cinterops.create("pronunciation") {
            definitionFile.set(file("src/nativeInterop/cinterop/pronunciation.def"))
            packageName("com.szdict.recognition.scorer")
            includeDirs(file("src/nativeInterop/pronunciation"))
            extraOpts("-libraryPath", layout.buildDirectory.dir("pronunciation/${target.name}").get().asFile.absolutePath, "-staticLibrary", "libpronunciation.a")
            tasks.named(interopProcessingTaskName).configure { inputs.files(scorer) }
        }
        target.binaries.all { linkerOpts("-F${frameworks.absolutePath}", "-F${onnxRuntimeSlice.absolutePath}") }
    }

    sourceSets {
        commonMain.dependencies {
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
        }
        androidMain.dependencies {
            // The OCR (ocr2) and handwriting (ink) graphs. Qualcomm's plugin (app/qualcomm) needs 1.24.1 or later; from 1.29 the
            // library merges network permissions.
            if (reducedOnnxRuntime.isFile) {
                implementation(files(reducedOnnxRuntime))
            } else {
                implementation("com.microsoft.onnxruntime:onnxruntime-android:$onnxRuntime")
            }
        }
        val androidHostTest by getting {
            dependencies {
                // The same Java API with desktop libraries: the host tests run the real graphs.
                implementation("com.microsoft.onnxruntime:onnxruntime:$onnxRuntime")
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        val androidDeviceTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation("androidx.test:runner:1.7.0")
                implementation("androidx.test.ext:junit:1.3.0")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
            }
        }
    }
}

tasks.withType<Test>().configureEach {
    systemProperty("recognition.goldenDir", file("src/androidHostTest/resources/golden").absolutePath)
    systemProperty("recognition.modelDir", file("src/androidMain/assets/models").absolutePath)
    // Benchmark run of the OCR pipeline on the host (Ocr2BenchmarkRun).
    for (name in listOf("RECOGNITION_OCR2_IMAGES", "RECOGNITION_OCR2_OUT", "RECOGNITION_OCR2_OPTIONS")) {
        System.getenv(name)?.let { environment(name, it); outputs.upToDateWhen { false } }
    }
    maxHeapSize = "2g"
}

// Restores the TensorFlow Lite and ONNX Runtime libraries of the iOS build (see tools/fetch_ios_frameworks.sh); a no-op once in place.
val fetchIosFrameworks = tasks.register<Exec>("fetchIosFrameworks") {
    group = "recognition"
    description = "Restores TensorFlowLiteC.xcframework and onnxruntime.xcframework (pinned URLs and SHA-256) into ios-frameworks/."
    commandLine("sh", file("tools/fetch_ios_frameworks.sh").absolutePath)
}
tasks.withType<org.jetbrains.kotlin.gradle.tasks.CInteropProcess>().configureEach { dependsOn(fetchIosFrameworks) }

// The iOS simulator tests run the real graphs on the reference images and drawings, read from the
// project directory (the simulator shares the host file system).
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest>().configureEach {
    // (The OCR test skips itself without the models of tools/fetch_ocr2_models.sh.)
    environment("SIMCTL_CHILD_RECOGNITION_MODEL_DIR", file("src/androidMain/assets/models").absolutePath)
    environment("SIMCTL_CHILD_RECOGNITION_GOLDEN_DIR", file("src/androidHostTest/resources/golden").absolutePath)
    environment("SIMCTL_CHILD_RECOGNITION_TESTDATA_DIR", file("src/androidDeviceTest/assets/testdata").absolutePath)
    // Optional OCR timing run over a directory of images (IosRecognizersTest.ocrTimingsOverADirectory).
    System.getenv("RECOGNITION_BENCH_DIR")?.let { environment("SIMCTL_CHILD_RECOGNITION_BENCH_DIR", it); outputs.upToDateWhen { false } }
}

// Restores the OCR models of the Android and iOS apps (see tools/fetch_ocr2_models.sh); a no-op once in place.
tasks.register<Exec>("fetchOcr2Models") {
    group = "recognition"
    description = "Restores the PP-OCR detector, classifier and recogniser (pinned URLs and SHA-256) into assets/models/ocr2/."
    commandLine("sh", file("tools/fetch_ocr2_models.sh").absolutePath)
}

// The Android and iOS apps cannot read images without the OCR models; a build without them only warns.
val checkOcr2Models by tasks.registering {
    val missing = listOf("det.onnx", "cls.onnx", "rec.onnx", "rec-labels.txt").filter { !file("src/androidMain/assets/models/ocr2/$it").isFile }
    doLast {
        if (missing.isNotEmpty()) logger.warn("WARNING: OCR models missing ($missing); run ./gradlew :recognition:fetchOcr2Models")
    }
}
tasks.matching { it.name == "preAndroidMainBuild" }.configureEach { dependsOn(checkOcr2Models) }

// Restores the model binaries that are too large for git (see tools/fetch_models.sh).
tasks.register<Exec>("fetchModels") {
    group = "recognition"
    description = "Restores the large model binaries (and the TFLite Web runtime of the browser build) that are not in git."
    commandLine("sh", file("tools/fetch_models.sh").absolutePath)
}

// PronunciationReferenceTest loads the scorer built for this computer from the folder with the recordings to compare.
System.getenv("PRONUNCIATION_CHECK")?.let { folder -> tasks.withType<Test>().configureEach { systemProperty("java.library.path", folder) } }
