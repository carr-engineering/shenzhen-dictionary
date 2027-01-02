import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Platform-shared dictionary engine, store, domain use cases and state reduction (ARCH-003, ARCH-011).
// No UI or platform SDK dependencies in commonMain. Host tests run on the JVM target.
kotlin {
    android {
        namespace = "com.szdict.core"
        compileSdk = 36
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    // Web (ARCH-026): the same store over the worker-based SQLite driver.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }
    // iOS: the bundled SQLite driver, as on Android; device and Apple-silicon simulator.
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
            api("androidx.sqlite:sqlite:2.7.1")
            // Suspending prepare/step, so the store also runs over the asynchronous web driver.
            implementation("androidx.sqlite:sqlite-async:2.7.1")
        }
        // Shared JVM-family actuals (SQLite driver, inflate, Unicode normalisation, file access) for both targets.
        jvmMain {
            kotlin.srcDir("src/jvmAndAndroidMain/kotlin")
            kotlin.srcDir("src/jvmAndNativeMain/kotlin")
            dependencies { implementation("androidx.sqlite:sqlite-bundled:2.7.1") }
        }
        androidMain {
            kotlin.srcDir("src/jvmAndAndroidMain/kotlin")
            kotlin.srcDir("src/jvmAndNativeMain/kotlin")
            dependencies {
                implementation("androidx.sqlite:sqlite-bundled:2.7.1")
                implementation(project(":core-native"))
            }
        }
        // The user's own data in a database file (USER-001); the Web keeps its part in the browser's database.
        iosMain { kotlin.srcDir("src/jvmAndNativeMain/kotlin") }
        iosMain.dependencies { implementation("androidx.sqlite:sqlite-bundled:2.7.1") }
        wasmJsMain.dependencies {
            implementation("org.jetbrains.kotlinx:kotlinx-browser:0.5.0")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
        }
    }
}

tasks.withType<Test>().configureEach {
    // Engine contract tests read the pipeline output (fixture and, when present, the real datasets).
    systemProperty("szdict.datasetDir", rootProject.file("../pipeline/out").absolutePath)
    maxHeapSize = "2g"
}
